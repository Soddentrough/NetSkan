package io.github.soddentrough.netskan.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class DeviceCategory(val label: String) {
    ROUTER("Router"),
    DESKTOP("Workstation"),
    LAPTOP("Laptop"),
    MOBILE("Mobile"),
    SMART_TV("Smart TV"),
    CONSOLE("Console"),
    AUDIO("Audio"),
    PRINTER("Printer"),
    NAS("NAS"),
    IOT("IoT / Smart Home"),
    SERVER("Server"),
    GENERIC("Device")
}

/**
 * Priority-ordered hostname provenance so authoritative reverse DNS / NetBIOS / workstation names
 * are never overwritten by arbitrary mDNS service instance labels (e.g. "Cockpit Web Console").
 */
@Serializable
enum class HostnameSource(val priority: Int) {
    NONE(0),
    SYSTEM_LABEL(10),
    MDNS_SERVICE(20),
    UPNP_FRIENDLY(30),
    MDNS_WORKSTATION(40),
    NETBIOS(50),
    DNS_PTR(60),
    USER_CUSTOM(100)
}

@Serializable
enum class SecurityBadge(val label: String) {
    NEW_DEVICE("New Device"),
    NEW_OPEN_PORTS("Port Drift"),
    MAC_CHANGED("MAC Changed"),
    UNAUTHENTICATED_SERVICE("Unauth Service"),
    UNTRUSTED_TLS("Self-Signed / Expired TLS")
}

data class ServiceHint(
    val banner: String,
    val version: String? = null,
    val osHint: String? = null,
    val sslSubject: String? = null,
    val sslIssuer: String? = null,
    val tlsVerified: Boolean? = null,
    val alpnProtocol: String? = null,
    val isUnauthenticatedWarning: Boolean = false
)

@Serializable
data class ServiceInfo(
    val port: Int,
    val name: String,
    val banner: String? = null,
    val version: String? = null,
    val sslSubject: String? = null,
    val sslIssuer: String? = null,
    val tlsVerified: Boolean? = null,
    val alpnProtocol: String? = null
)

data class Host(
    val id: String = UUID.randomUUID().toString(),
    val ip: String,
    val allIps: List<String> = emptyList(),
    val ipv6Addresses: List<String> = emptyList(),
    val hostname: String? = null,
    val hostnameSource: HostnameSource = HostnameSource.NONE,
    val mac: String? = null,
    val manualMac: String? = null,
    val vendor: String? = null,
    val os: String? = null,
    val deviceCategory: DeviceCategory = DeviceCategory.GENERIC,
    val deviceModel: String? = null,
    val isReachable: Boolean = false,
    val isPinned: Boolean = false,
    val openPorts: List<Int> = emptyList(),
    val baselinePorts: List<Int> = emptyList(),
    val services: List<String> = emptyList(),
    val detailedServices: List<ServiceInfo> = emptyList(),
    val securityBadges: Set<SecurityBadge> = emptySet(),
    val isDetailedScanning: Boolean = false,
    val detailedScanProgress: Float = 0f,
    val latencyMs: Float? = null,
    val customNotes: String? = null,
    val lastSeenEpochMs: Long = System.currentTimeMillis()
) {
    val effectiveMac: String?
        get() = manualMac?.takeIf { it.isNotBlank() } ?: mac

    val isRandomizedMac: Boolean
        get() = effectiveMac?.let { MacAddress.parse(it)?.isLocallyAdministered } == true

    /**
     * Returns [deviceModel] deduplicated against [hostname] and [vendor] (including stripping
     * redundant leading vendor prefixes like "Denon AVR-X3800H" -> "AVR-X3800H").
     */
    val displayModel: String?
        get() {
            val raw = deviceModel?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (raw.equals(hostname, ignoreCase = true) || raw.equals(vendor, ignoreCase = true)) {
                return null
            }
            val v = vendor?.trim()
            val stripped = if (!v.isNullOrEmpty() && raw.startsWith("$v ", ignoreCase = true)) {
                raw.substring(v.length + 1).trim()
            } else {
                raw
            }
            return stripped.takeIf {
                it.isNotEmpty() && !it.equals(hostname, ignoreCase = true) && !it.equals(vendor, ignoreCase = true)
            }
        }

    fun determineCategory(isGateway: Boolean = false): DeviceCategory {
        if (isGateway || matchesWord(hostname, GATEWAY_WORDS)) {
            return DeviceCategory.ROUTER
        }

        val combinedText = buildString {
            hostname?.let { append(it).append(' ') }
            vendor?.let { append(it).append(' ') }
            deviceModel?.let { append(it).append(' ') }
            os?.let { append(it).append(' ') }
            services.forEach { append(it).append(' ') }
            detailedServices.forEach {
                append(it.name).append(' ')
                it.banner?.let { b -> append(b).append(' ') }
            }
        }

        val hasServiceType = { token: String ->
            services.any { it.contains(token, ignoreCase = true) }
        }

        return when {
            openPorts.contains(631) || openPorts.contains(9100) ||
                hasServiceType("_ipp.") || hasServiceType("_printer.") ||
                matchesWord(combinedText, PRINTER_WORDS) -> DeviceCategory.PRINTER

            matchesWord(combinedText, NAS_WORDS) -> DeviceCategory.NAS

            matchesWord(combinedText, CONSOLE_WORDS) -> DeviceCategory.CONSOLE

            matchesWord(combinedText, TV_WORDS) -> DeviceCategory.SMART_TV

            matchesWord(combinedText, AUDIO_WORDS) -> DeviceCategory.AUDIO

            matchesWord(combinedText, MOBILE_WORDS) -> DeviceCategory.MOBILE

            matchesWord(combinedText, LAPTOP_WORDS) -> DeviceCategory.LAPTOP

            matchesWord(combinedText, ROUTER_VENDOR_WORDS) -> DeviceCategory.ROUTER

            matchesWord(combinedText, SERVER_WORDS) || openPorts.contains(8006) -> DeviceCategory.SERVER

            openPorts.contains(3389) || matchesWord(combinedText, DESKTOP_WORDS) -> DeviceCategory.DESKTOP

            hasServiceType("_googlecast") || hasServiceType("MediaRenderer") -> DeviceCategory.SMART_TV

            hasServiceType("_spotify-connect") || hasServiceType("_raop.") -> DeviceCategory.AUDIO

            hasServiceType("_hap.") || hasServiceType("_matter") ||
                hasServiceType("_meshcop") || hasServiceType("_esphomelib") ||
                openPorts.contains(1883) || matchesWord(combinedText, IOT_WORDS) -> DeviceCategory.IOT

            openPorts.any { it in SERVER_PORTS } || hasServiceType("_ssh.") ||
                hasServiceType("_http.") || hasServiceType("_https.") -> DeviceCategory.SERVER

            else -> DeviceCategory.GENERIC
        }
    }

    companion object {
        private val SERVER_PORTS = setOf(21, 22, 25, 53, 80, 443, 3306, 5432, 6379, 8000, 8006, 8080, 8443, 9000, 9090)

        private val GATEWAY_WORDS = wordBoundaryRegex("gateway", "router", "opnsense", "pfsense", "openwrt", "fritz\\.box", "unifi")
        private val PRINTER_WORDS = wordBoundaryRegex("printer", "laserjet", "officejet", "deskjet", "pixma", "brother", "epson", "canon", "cups")
        private val NAS_WORDS = wordBoundaryRegex("synology", "diskstation", "rackstation", "qnap", "truenas", "freenas", "openmediavault", "unraid", "asustor")
        private val CONSOLE_WORDS = wordBoundaryRegex("ps5", "ps4", "playstation", "xbox", "nintendo", "steam[- ]?deck")
        private val AUDIO_WORDS = wordBoundaryRegex("sonos", "denon", "marantz", "yamaha", "bose", "homepod", "speaker", "soundbar", "shure", "wiim")
        private val TV_WORDS = wordBoundaryRegex("smart[- ]?tv", "apple[- ]?tv", "fire[- ]?tv", "android[- ]?tv", "google[- ]?tv", "roku", "bravia", "chromecast", "webos", "tizen", "shield")
        private val IOT_WORDS = wordBoundaryRegex("espressif", "esp32", "esp8266", "esphome", "philips hue", "signify", "tuya", "shelly", "tasmota", "home[- ]?assistant", "aqara", "lutron", "ecobee", "ring", "tapo", "kasa")
        private val MOBILE_WORDS = wordBoundaryRegex("iphone", "ipad", "pixel", "galaxy", "oneplus", "xiaomi", "redmi", "poco", "motorola", "nothing phone", "android")
        private val LAPTOP_WORDS = wordBoundaryRegex("macbook", "thinkpad", "xps", "zenbook", "elitebook", "latitude", "surface pro", "surface laptop", "framework", "laptop")
        private val SERVER_WORDS = wordBoundaryRegex("proxmox", "esxi", "vmware", "idrac", "ilo", "ipmi", "hypervisor", "rack", "poweredge", "proliant", "supermicro", "cockpit")
        private val DESKTOP_WORDS = wordBoundaryRegex("windows", "fedora", "ubuntu", "debian", "arch", "nixos", "imac", "mac studio", "mac mini", "workstation", "desktop", "raspberry pi")
        private val ROUTER_VENDOR_WORDS = wordBoundaryRegex("ubiquiti", "mikrotik", "netgear", "tp-link", "cisco", "arris", "commscope", "juniper", "fortinet", "ruckus", "eero", "deco", "orbi")

        private fun wordBoundaryRegex(vararg terms: String): Regex =
            Regex("\\b(?:${terms.joinToString("|")})\\b", RegexOption.IGNORE_CASE)

        private fun matchesWord(text: String?, regex: Regex): Boolean =
            text != null && regex.containsMatchIn(text)
    }
}
