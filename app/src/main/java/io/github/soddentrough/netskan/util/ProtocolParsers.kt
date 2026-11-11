package io.github.soddentrough.netskan.util

import io.github.soddentrough.netskan.model.Ipv4Address
import io.github.soddentrough.netskan.model.MacAddress
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.Inet6Address
import kotlin.random.Random

data class NetBiosInfo(
    val hostname: String?,
    val workgroup: String?,
    val mac: String?
)

data class UpnpDeviceDetails(
    val friendlyName: String?,
    val manufacturer: String?,
    val modelName: String?,
    val deviceType: String?
)

data class MdnsNameHints(
    val cleanDisplayName: String?,
    val workstationHostname: String?,
    val extractedMac: String?
)

object ProtocolParsers {

    private val TAG_OPTIONS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val FRIENDLY_NAME_REGEX = Regex("<friendlyName>\\s*(.*?)\\s*</friendlyName>", TAG_OPTIONS)
    private val MANUFACTURER_REGEX = Regex("<manufacturer>\\s*(.*?)\\s*</manufacturer>", TAG_OPTIONS)
    private val MODEL_NAME_REGEX = Regex("<modelName>\\s*(.*?)\\s*</modelName>", TAG_OPTIONS)
    private val DEVICE_TYPE_REGEX = Regex("<deviceType>\\s*(.*?)\\s*</deviceType>", TAG_OPTIONS)

    // Avahi _workstation._tcp format: "my-hostname [aa:bb:cc:dd:ee:ff]"
    private val WORKSTATION_MAC_REGEX = Regex("^(.+?)\\s*\\[([0-9A-Fa-f:.-]{12,17})]$")
    // AirPlay / RAOP format: "D4909C112233@Living Room Apple TV"
    private val RAOP_PREFIX_REGEX = Regex("^([0-9A-Fa-f]{12})@(.+)$")

    /**
     * Extracts hardware MAC address from an IPv6 SLAAC EUI-64 address (bytes 11..12 == FF:FE).
     */
    fun extractMacFromIpv6Eui64(inet6: Inet6Address): String? {
        val addr = inet6.address
        if (addr.size != 16) return null
        if ((addr[11].toInt() and 0xFF) == 0xFF && (addr[12].toInt() and 0xFF) == 0xFE) {
            val macBytes = byteArrayOf(
                (addr[8].toInt() xor 0x02).toByte(),
                addr[9],
                addr[10],
                addr[13],
                addr[14],
                addr[15]
            )
            return MacAddress.fromBytes(macBytes)?.format()
        }
        return null
    }

    /**
     * Parses Avahi `_workstation._tcp` ("hostname [mac]") and RAOP ("MAC@Name") service names
     * without polluting the host's canonical DNS hostname with arbitrary service instance labels.
     */
    fun parseMdnsServiceInstance(serviceName: String, serviceType: String): MdnsNameHints {
        val trimmed = serviceName.trim()
        val wsMatch = WORKSTATION_MAC_REGEX.matchEntire(trimmed)
        if (wsMatch != null) {
            val host = wsMatch.groupValues[1].trim().takeIf { it.isNotEmpty() }
            val mac = MacAddress.parse(wsMatch.groupValues[2])?.format()
            return MdnsNameHints(
                cleanDisplayName = host,
                workstationHostname = host,
                extractedMac = mac
            )
        }

        val raopMatch = RAOP_PREFIX_REGEX.matchEntire(trimmed)
        if (raopMatch != null) {
            val mac = MacAddress.parse(raopMatch.groupValues[1])?.format()
            val friendly = raopMatch.groupValues[2].trim().takeIf { it.isNotEmpty() }
            return MdnsNameHints(
                cleanDisplayName = friendly,
                workstationHostname = null,
                extractedMac = mac
            )
        }

        val isWorkstationType = serviceType.contains("_workstation", ignoreCase = true)
        return MdnsNameHints(
            cleanDisplayName = trimmed.takeIf { it.isNotEmpty() },
            workstationHostname = if (isWorkstationType) trimmed.takeIf { it.isNotEmpty() } else null,
            extractedMac = null
        )
    }

    /**
     * Builds a DNS / mDNS / LLMNR Reverse PTR query packet:
     * - Standard DNS (port 53): Flags = 0x0100 (RD = 1), QCLASS = 0x0001 (IN)
     * - mDNS (port 5353, RFC 6762 §5.4): Flags = 0x0000, QCLASS = 0x8001 (IN | QU unicast-response bit)
     * - LLMNR (port 5355, RFC 4795 §2.1.1): Flags = 0x0000 (C=0, OC=0, T=0), QCLASS = 0x0001 (IN)
     */
    fun buildPtrQueryPacket(ip: String, port: Int, transactionId: Int = Random.nextInt(1, 0x10000)): Pair<Int, ByteArray>? {
        val parsed = Ipv4Address.parse(ip) ?: return null
        val b = parsed.toBytes()
        val reverseName = "${b[3].toInt() and 0xFF}.${b[2].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[0].toInt() and 0xFF}.in-addr.arpa"

        val bos = ByteArrayOutputStream(64)
        val dos = DataOutputStream(bos)
        dos.writeShort(transactionId and 0xFFFF)
        val flags = when (port) {
            5353, 5355 -> 0x0000 // RFC 6762 mDNS & RFC 4795 LLMNR require flags = 0 in queries
            else -> 0x0100       // Standard DNS: Recursion Desired
        }
        dos.writeShort(flags)
        dos.writeShort(1) // QDCOUNT
        dos.writeShort(0) // ANCOUNT
        dos.writeShort(0) // NSCOUNT
        dos.writeShort(0) // ARCOUNT

        for (label in reverseName.split('.')) {
            val labelBytes = label.encodeToByteArray()
            dos.writeByte(labelBytes.size)
            dos.write(labelBytes)
        }
        dos.writeByte(0)
        dos.writeShort(12) // QTYPE = PTR
        val qClass = if (port == 5353) 0x8001 else 0x0001 // Request unicast mDNS reply via QU bit
        dos.writeShort(qClass)
        dos.flush()
        return transactionId to bos.toByteArray()
    }

    /**
     * Parses a DNS/mDNS/LLMNR response, verifying optional [expectedTxId], checking RCODE == 0,
     * and iterating all Answer RRs so CNAME -> PTR delegation chains resolve cleanly.
     */
    fun parseDnsPtrResponse(data: ByteArray, length: Int, expectedTxId: Int? = null): String? {
        if (length < 12) return null
        try {
            val txId = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
            if (expectedTxId != null && expectedTxId != 0 && txId != (expectedTxId and 0xFFFF)) {
                return null
            }

            val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
            val rcode = flags and 0x000F
            if (rcode != 0) return null

            val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
            val anCount = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
            if (anCount <= 0) return null

            fun decodeDomainName(startPos: Int): Pair<String, Int>? {
                val sb = StringBuilder()
                var p = startPos
                var jumped = false
                var postJumpPos = -1
                var hops = 0

                while (hops++ < 64 && p < length) {
                    val len = data[p].toInt() and 0xFF
                    if (len == 0) {
                        if (!jumped) p += 1
                        return sb.toString() to (if (jumped) postJumpPos else p)
                    }
                    if ((len and 0xC0) == 0xC0) {
                        if (p + 1 >= length) return null
                        val offset = ((len and 0x3F) shl 8) or (data[p + 1].toInt() and 0xFF)
                        if (offset >= length) return null
                        if (!jumped) {
                            postJumpPos = p + 2
                            jumped = true
                        }
                        p = offset
                    } else {
                        if ((len and 0xC0) != 0 || p + 1 + len > length) return null
                        if (sb.isNotEmpty()) sb.append('.')
                        sb.append(String(data, p + 1, len, Charsets.UTF_8))
                        p += len + 1
                    }
                }
                return null
            }

            var pos = 12
            repeat(qdCount) {
                val qName = decodeDomainName(pos) ?: return null
                pos = qName.second + 4 // QTYPE (2) + QCLASS (2)
                if (pos > length) return null
            }

            repeat(anCount) {
                val rrName = decodeDomainName(pos) ?: return null
                pos = rrName.second
                if (pos + 10 > length) return null
                val rrType = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                val rdLength = ((data[pos + 8].toInt() and 0xFF) shl 8) or (data[pos + 9].toInt() and 0xFF)
                pos += 10
                if (pos + rdLength > length) return null

                if (rrType == 12) { // PTR
                    val ptrTarget = decodeDomainName(pos)?.first
                    val cleaned = ptrTarget
                        ?.removeSuffix(".")
                        ?.removeSuffix(".in-addr.arpa")
                        ?.removeSuffix(".local")
                        ?.trim()
                    if (!cleaned.isNullOrEmpty()) return cleaned
                }
                pos += rdLength
            }
        } catch (_: Exception) {
            return null
        }
        return null
    }

    /**
     * Builds an RFC 1002 NBSTAT (`*` wildcard node status) request packet.
     */
    fun buildNetBiosWildcardQuery(transactionId: Int = Random.nextInt(1, 0x10000)): Pair<Int, ByteArray> {
        val query = byteArrayOf(
            ((transactionId ushr 8) and 0xFF).toByte(),
            (transactionId and 0xFF).toByte(),
            0x00, 0x00, // Flags = 0 (unicast NBSTAT request)
            0x00, 0x01, // QDCOUNT = 1
            0x00, 0x00, // ANCOUNT = 0
            0x00, 0x00, // NSCOUNT = 0
            0x00, 0x00, // ARCOUNT = 0
            0x20,       // Encoded 32-byte NetBIOS wildcard '*' ('C','K','A' * 30)
            0x43, 0x4B, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x00,       // Root label
            0x00, 0x21, // QTYPE = NBSTAT (0x0021)
            0x00, 0x01  // QCLASS = IN (0x0001)
        )
        return transactionId to query
    }

    /**
     * RFC 1002 §4.2.18 Node Status Response parser.
     * Dynamically skips RR_NAME (supporting both uncompressed 34-byte names and 2-byte 0xC0 pointers),
     * distinguishes Unique workstation/server names from Group/Workgroup entries, strips control chars,
     * and extracts the 6-byte Unit ID MAC trailer when non-zero.
     */
    fun parseNetBiosResponse(buffer: ByteArray, length: Int): NetBiosInfo? {
        if (length < 12) return null

        fun skipName(start: Int): Int {
            var p = start
            var safety = 0
            while (safety++ < 32 && p < length) {
                val len = buffer[p].toInt() and 0xFF
                if (len == 0) return p + 1
                if ((len and 0xC0) == 0xC0) return p + 2
                p += len + 1
            }
            return -1
        }

        val qdCount = ((buffer[4].toInt() and 0xFF) shl 8) or (buffer[5].toInt() and 0xFF)
        var pos = 12
        repeat(qdCount) {
            pos = skipName(pos)
            if (pos < 0 || pos + 4 > length) return null
            pos += 4
        }

        // Answer RR_NAME
        pos = skipName(pos)
        if (pos < 0 || pos + 11 > length) return null

        // Skip RR_TYPE (2), RR_CLASS (2), TTL (4), RDLENGTH (2)
        pos += 10
        val numberOfNames = buffer[pos].toInt() and 0xFF
        pos += 1
        if (numberOfNames <= 0 || pos + numberOfNames * 18 > length) return null

        var primaryHostname: String? = null
        var fallbackUniqueName: String? = null
        var workgroup: String? = null

        for (i in 0 until numberOfNames) {
            val entryOffset = pos + i * 18
            val rawChars = StringBuilder(15)
            for (cIdx in 0 until 15) {
                val b = buffer[entryOffset + cIdx].toInt() and 0xFF
                if (b in 0x20..0x7E) rawChars.append(b.toChar())
            }
            val cleanName = rawChars.toString().trim()
            if (cleanName.isEmpty() || cleanName.startsWith("__MSBROWSE__")) continue

            val suffixType = buffer[entryOffset + 15].toInt() and 0xFF
            val nameFlags = ((buffer[entryOffset + 16].toInt() and 0xFF) shl 8) or
                (buffer[entryOffset + 17].toInt() and 0xFF)
            val isGroup = (nameFlags and 0x8000) != 0

            if (!isGroup) {
                if (suffixType == 0x20 || suffixType == 0x00) {
                    if (primaryHostname == null || suffixType == 0x00) {
                        primaryHostname = cleanName
                    }
                } else if (fallbackUniqueName == null) {
                    fallbackUniqueName = cleanName
                }
            } else if (suffixType == 0x00 && workgroup == null) {
                workgroup = cleanName
            }
        }

        val unitIdOffset = pos + numberOfNames * 18
        val mac = if (length >= unitIdOffset + 6) {
            MacAddress.fromBytes(buffer, unitIdOffset)?.format()
        } else {
            null
        }

        val resolvedHost = primaryHostname ?: fallbackUniqueName
        return if (resolvedHost != null || mac != null || workgroup != null) {
            NetBiosInfo(hostname = resolvedHost, workgroup = workgroup, mac = mac)
        } else {
            null
        }
    }

    fun parseUpnpXml(xml: String): UpnpDeviceDetails {
        fun unescapeXml(s: String?): String? = s
            ?.replace("&amp;", "&")
            ?.replace("&lt;", "<")
            ?.replace("&gt;", ">")
            ?.replace("&quot;", "\"")
            ?.replace("&#39;", "'")
            ?.replace("&apos;", "'")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        return UpnpDeviceDetails(
            friendlyName = unescapeXml(FRIENDLY_NAME_REGEX.find(xml)?.groupValues?.get(1)),
            manufacturer = unescapeXml(MANUFACTURER_REGEX.find(xml)?.groupValues?.get(1)),
            modelName = unescapeXml(MODEL_NAME_REGEX.find(xml)?.groupValues?.get(1)),
            deviceType = unescapeXml(DEVICE_TYPE_REGEX.find(xml)?.groupValues?.get(1))
        )
    }
}
