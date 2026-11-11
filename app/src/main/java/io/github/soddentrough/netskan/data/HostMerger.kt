package io.github.soddentrough.netskan.data

import io.github.soddentrough.netskan.model.*

object HostMerger {

    /**
     * Merges [incoming] into [currentList] without ever producing duplicate IP or MAC entries,
     * preserving stable [Host.id] across multi-homed IP updates, and respecting [HostnameSource] priority.
     */
    fun mergeHostIntoList(
        currentList: List<Host>,
        incoming: Host,
        currentNetwork: NetworkInfo?,
        hasExistingBaseline: Boolean = false
    ): List<Host> {
        val labeledIncoming = applySystemLabels(incoming, currentNetwork)
        val effectiveNewMac = labeledIncoming.effectiveMac

        // Find ALL existing entries that match either by MAC or by primary/secondary IP.
        // If two separate IP-only entries are later linked by discovering their shared MAC,
        // combining all matching indices cleanly collapses them into a single Host with one stable ID!
        val matchingIndices = currentList.indices.filter { idx ->
            val candidate = currentList[idx]
            val macMatches = effectiveNewMac != null &&
                candidate.effectiveMac != null &&
                candidate.effectiveMac.equals(effectiveNewMac, ignoreCase = true)
            val ipMatches = candidate.ip == labeledIncoming.ip ||
                candidate.allIps.contains(labeledIncoming.ip) ||
                labeledIncoming.allIps.contains(candidate.ip)
            macMatches || ipMatches
        }

        val updatedList = ArrayList<Host>(currentList.size + 1)

        if (matchingIndices.isNotEmpty()) {
            val primaryIdx = matchingIndices.first()
            var acc = currentList[primaryIdx]

            // Fold any secondary previously-split entries first
            for (extraIdx in matchingIndices.drop(1)) {
                acc = combineTwoHosts(acc, currentList[extraIdx], currentNetwork)
            }
            // Fold the new incoming update
            val merged = combineTwoHosts(acc, labeledIncoming, currentNetwork)

            for (idx in currentList.indices) {
                if (idx == primaryIdx) {
                    updatedList.add(merged)
                } else if (idx !in matchingIndices) {
                    updatedList.add(currentList[idx])
                }
            }
        } else {
            updatedList.addAll(currentList)
            val allIps = (listOf(labeledIncoming.ip) + labeledIncoming.allIps)
                .filter { it.isNotBlank() }
                .distinct()
                .sortedBy { Ipv4Address.sortKey(it) }

            val resolvedVendor = labeledIncoming.vendor
                ?: labeledIncoming.effectiveMac?.let { OuiDatabase.resolve(it).displayLabel }

            val badges = LinkedHashSet(labeledIncoming.securityBadges)
            if (hasExistingBaseline && labeledIncoming.isReachable) {
                badges.add(SecurityBadge.NEW_DEVICE)
            }

            val initialized = labeledIncoming.copy(
                allIps = allIps,
                vendor = resolvedVendor,
                securityBadges = badges
            )
            updatedList.add(
                initialized.copy(
                    deviceCategory = initialized.determineCategory(
                        isGateway = initialized.ip == currentNetwork?.gatewayIp
                    )
                )
            )
        }

        return updatedList.sortedBy { Ipv4Address.sortKey(it.ip) }
    }

    private fun applySystemLabels(host: Host, net: NetworkInfo?): Host {
        val isLocal = net?.localIp != null && host.ip == net.localIp
        if (isLocal) {
            val localModel = runCatching { android.os.Build.MODEL?.takeIf { it.isNotBlank() } }.getOrNull()
            val localRelease = runCatching { android.os.Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } }.getOrNull()
            val localOs = if (localRelease != null) "Android $localRelease" else host.os
            return host.copy(
                hostname = host.hostname ?: "This Device",
                hostnameSource = if (host.hostname == null) HostnameSource.SYSTEM_LABEL else host.hostnameSource,
                deviceModel = host.deviceModel ?: localModel,
                os = host.os ?: localOs
            )
        }
        if (host.hostname != null) return host
        return if (net?.gatewayIp != null && host.ip == net.gatewayIp) {
            host.copy(hostname = "Network Gateway", hostnameSource = HostnameSource.SYSTEM_LABEL)
        } else {
            host
        }
    }

    private fun combineTwoHosts(existing: Host, update: Host, net: NetworkInfo?): Host {
        val mergedIps = (existing.allIps + existing.ip + update.ip + update.allIps)
            .filter { it.isNotBlank() }
            .distinct()
            .sortedBy { Ipv4Address.sortKey(it) }

        val mergedIpv6 = (existing.ipv6Addresses + update.ipv6Addresses)
            .filter { it.isNotBlank() }
            .distinct()

        // Prefer keeping existing primary IP if it is already reachable & valid IPv4 so UI display doesn't jump;
        // upgrade to IPv4 if existing had an IPv6 fallback and update brings an IPv4 address.
        val existingIsIpv4 = Ipv4Address.parse(existing.ip) != null
        val updateIsIpv4 = Ipv4Address.parse(update.ip) != null
        val chosenPrimaryIp = when {
            !existingIsIpv4 && updateIsIpv4 -> update.ip
            !existing.isReachable && update.isReachable && updateIsIpv4 -> update.ip
            else -> existing.ip
        }

        // Select hostname strictly by provenance priority
        val (chosenHostname, chosenSource) = when {
            update.hostname != null && update.hostnameSource.priority >= existing.hostnameSource.priority ->
                update.hostname to update.hostnameSource
            existing.hostname != null ->
                existing.hostname to existing.hostnameSource
            update.hostname != null ->
                update.hostname to update.hostnameSource
            else -> null to HostnameSource.NONE
        }

        // Detect hardware MAC change on an existing IP (e.g. gateway ARP spoofing / NIC swap)
        val badges = LinkedHashSet<SecurityBadge>()
        badges.addAll(existing.securityBadges)
        badges.addAll(update.securityBadges)

        if (existing.mac != null && update.mac != null &&
            !existing.mac.equals(update.mac, ignoreCase = true) &&
            existing.ip == update.ip
        ) {
            badges.add(SecurityBadge.MAC_CHANGED)
        }

        val mergedPorts = (existing.openPorts + update.openPorts).distinct().sorted()
        val baseline = existing.baselinePorts.ifEmpty { update.baselinePorts }
        if (baseline.isNotEmpty() && mergedPorts.any { it !in baseline }) {
            badges.add(SecurityBadge.NEW_OPEN_PORTS)
        }

        val mergedMac = update.mac ?: existing.mac
        val mergedManualMac = existing.manualMac ?: update.manualMac
        val effectiveMac = mergedManualMac?.takeIf { it.isNotBlank() } ?: mergedMac
        val resolvedVendor = update.vendor
            ?: existing.vendor
            ?: effectiveMac?.let { OuiDatabase.resolve(it).displayLabel }

        val mergedDetailedServices = if (update.detailedServices.isNotEmpty()) {
            val byPort = LinkedHashMap<Int, ServiceInfo>()
            existing.detailedServices.forEach { byPort[it.port] = it }
            update.detailedServices.forEach { byPort[it.port] = it }
            byPort.values.sortedBy { it.port }
        } else {
            existing.detailedServices
        }

        val combined = existing.copy(
            id = existing.id,
            ip = chosenPrimaryIp,
            allIps = mergedIps,
            ipv6Addresses = mergedIpv6,
            hostname = chosenHostname,
            hostnameSource = chosenSource,
            mac = mergedMac,
            manualMac = mergedManualMac,
            vendor = resolvedVendor,
            os = update.os ?: existing.os,
            deviceModel = update.deviceModel ?: existing.deviceModel,
            isReachable = existing.isReachable || update.isReachable,
            isPinned = existing.isPinned || update.isPinned,
            openPorts = mergedPorts,
            baselinePorts = baseline,
            services = (existing.services + update.services).filter { it.isNotBlank() }.distinct(),
            detailedServices = mergedDetailedServices,
            securityBadges = badges,
            latencyMs = update.latencyMs ?: existing.latencyMs,
            customNotes = existing.customNotes ?: update.customNotes,
            lastSeenEpochMs = maxOf(existing.lastSeenEpochMs, update.lastSeenEpochMs)
        )

        val isGateway = net?.gatewayIp != null &&
            (combined.ip == net.gatewayIp || combined.allIps.contains(net.gatewayIp))
        return combined.copy(deviceCategory = combined.determineCategory(isGateway = isGateway))
    }
}
