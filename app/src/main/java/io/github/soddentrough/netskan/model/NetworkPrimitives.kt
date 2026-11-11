package io.github.soddentrough.netskan.model

import android.net.Network
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Unboxed unsigned 32-bit IPv4 primitive eliminating String.split(".") heap churn
 * and fixing signed 32-bit comparison/overflow bugs on 128.0.0.0..255.255.255.255.
 */
@JvmInline
value class Ipv4Address(val raw: UInt) : Comparable<Ipv4Address> {

    override fun compareTo(other: Ipv4Address): Int = this.raw.compareTo(other.raw)

    fun format(): String {
        val b0 = (raw shr 24) and 0xFFu
        val b1 = (raw shr 16) and 0xFFu
        val b2 = (raw shr 8) and 0xFFu
        val b3 = raw and 0xFFu
        return "$b0.$b1.$b2.$b3"
    }

    fun toBytes(): ByteArray = byteArrayOf(
        ((raw shr 24) and 0xFFu).toByte(),
        ((raw shr 16) and 0xFFu).toByte(),
        ((raw shr 8) and 0xFFu).toByte(),
        (raw and 0xFFu).toByte()
    )

    fun toInet4Address(): Inet4Address = InetAddress.getByAddress(toBytes()) as Inet4Address

    override fun toString(): String = format()

    companion object {
        fun fromInet4(addr: Inet4Address): Ipv4Address {
            val b = addr.address
            val v = ((b[0].toUInt() and 0xFFu) shl 24) or
                ((b[1].toUInt() and 0xFFu) shl 16) or
                ((b[2].toUInt() and 0xFFu) shl 8) or
                (b[3].toUInt() and 0xFFu)
            return Ipv4Address(v)
        }

        /**
         * Zero-regex fast parser for dotted-quad IPv4 strings. Returns null for IPv6 or malformed strings.
         */
        fun parse(text: String?): Ipv4Address? {
            if (text.isNullOrEmpty() || text.length > 15) return null
            var result = 0u
            var currentOctet = 0u
            var digitsInOctet = 0
            var dots = 0

            for (i in text.indices) {
                val ch = text[i]
                when {
                    ch in '0'..'9' -> {
                        if (digitsInOctet > 0 && currentOctet == 0u) return null // reject leading zeros like 01
                        currentOctet = currentOctet * 10u + (ch - '0').toUInt()
                        if (currentOctet > 255u) return null
                        digitsInOctet++
                    }
                    ch == '.' -> {
                        if (digitsInOctet == 0 || dots >= 3) return null
                        result = (result shl 8) or currentOctet
                        currentOctet = 0u
                        digitsInOctet = 0
                        dots++
                    }
                    else -> return null
                }
            }
            if (dots != 3 || digitsInOctet == 0) return null
            return Ipv4Address((result shl 8) or currentOctet)
        }

        /**
         * Unsigned sort key helper for arbitrary IP strings (sorts IPv4 numerically first, IPv6 lexicographically after).
         */
        fun sortKey(ipString: String): ULong {
            val ipv4 = parse(ipString)
            return ipv4?.raw?.toULong() ?: (0x1_0000_0000uL + (ipString.hashCode().toUInt()).toULong())
        }
    }
}

/**
 * Unboxed 48-bit IEEE 802 MAC address stored in the lower 48 bits of a [Long].
 */
@JvmInline
value class MacAddress(val raw: Long) {

    /**
     * IEEE 802 U/L bit (bit 1 of first octet): true indicates a Locally Administered / Randomized private MAC.
     */
    val isLocallyAdministered: Boolean
        get() = (raw and 0x0200_0000_0000L) != 0L

    val isMulticast: Boolean
        get() = (raw and 0x0100_0000_0000L) != 0L

    /**
     * Upper 24-bit Organizationally Unique Identifier (MA-L).
     */
    val oui24: Int
        get() = ((raw ushr 24) and 0xFF_FFFFL).toInt()

    fun toBytes(): ByteArray = byteArrayOf(
        ((raw ushr 40) and 0xFFL).toByte(),
        ((raw ushr 32) and 0xFFL).toByte(),
        ((raw ushr 24) and 0xFFL).toByte(),
        ((raw ushr 16) and 0xFFL).toByte(),
        ((raw ushr 8) and 0xFFL).toByte(),
        (raw and 0xFFL).toByte()
    )

    fun format(): String {
        val chars = CharArray(17)
        var pos = 0
        for (octetIdx in 5 downTo 0) {
            val byteVal = ((raw ushr (octetIdx * 8)) and 0xFFL).toInt()
            chars[pos++] = HEX_DIGITS[(byteVal ushr 4) and 0x0F]
            chars[pos++] = HEX_DIGITS[byteVal and 0x0F]
            if (octetIdx > 0) chars[pos++] = ':'
        }
        return String(chars)
    }

    override fun toString(): String = format()

    companion object {
        private val HEX_DIGITS = "0123456789ABCDEF".toCharArray()

        fun fromBytes(bytes: ByteArray, offset: Int = 0): MacAddress? {
            if (offset < 0 || bytes.size < offset + 6) return null
            var v = 0L
            for (i in 0 until 6) {
                v = (v shl 8) or (bytes[offset + i].toLong() and 0xFFL)
            }
            if (v == 0L || v == 0xFFFF_FFFF_FFFFL) return null
            return MacAddress(v)
        }

        fun parse(text: String?): MacAddress? {
            if (text.isNullOrBlank()) return null
            var value = 0L
            var hexCount = 0
            for (i in text.indices) {
                val ch = text[i]
                if (ch == ':' || ch == '-' || ch == '.' || ch.isWhitespace()) continue
                val nibble = when (ch) {
                    in '0'..'9' -> ch - '0'
                    in 'a'..'f' -> ch - 'a' + 10
                    in 'A'..'F' -> ch - 'A' + 10
                    else -> return null
                }
                if (hexCount >= 12) return null
                value = (value shl 4) or nibble.toLong()
                hexCount++
            }
            if (hexCount != 12) return null
            if (value == 0L || value == 0xFFFF_FFFF_FFFFL) return null
            return MacAddress(value)
        }
    }
}

enum class ScanScope {
    /** Scan every usable address in the interface CIDR block. */
    FULL_SUBNET,
    /** Scan only the local /24 neighborhood around localIp (plus gatewayIp) on large networks (> /23). */
    LOCAL_NEIGHBORHOOD_24
}

data class SubnetDetails(
    val networkAddress: Ipv4Address,
    val broadcastAddress: Ipv4Address,
    val firstUsable: Ipv4Address,
    val lastUsable: Ipv4Address,
    val usableHostCount: Long,
    val prefixLength: Int
) {
    /** User policy: networks larger than /23 (prefixLength < 23, > 510 hosts) prompt before full sweep. */
    val isLargeSubnet: Boolean
        get() = prefixLength in 1..22
}

object CidrCalculator {
    const val LARGE_SUBNET_MIN_PREFIX_WITHOUT_PROMPT = 23

    fun prefixMask(prefixLength: Int): UInt = when {
        prefixLength <= 0 -> 0u
        prefixLength >= 32 -> 0xFFFF_FFFFu
        else -> 0xFFFF_FFFFu shl (32 - prefixLength)
    }

    fun calculate(ip: Ipv4Address, prefixLength: Int): SubnetDetails {
        val clampedPrefix = prefixLength.coerceIn(0, 32)
        val mask = prefixMask(clampedPrefix)
        val networkRaw = ip.raw and mask
        val broadcastRaw = networkRaw or mask.inv()

        return when (clampedPrefix) {
            32 -> SubnetDetails(
                networkAddress = ip,
                broadcastAddress = ip,
                firstUsable = ip,
                lastUsable = ip,
                usableHostCount = 1L,
                prefixLength = 32
            )
            // RFC 3021 point-to-point /31 links: both addresses are usable host endpoints
            31 -> SubnetDetails(
                networkAddress = Ipv4Address(networkRaw),
                broadcastAddress = Ipv4Address(broadcastRaw),
                firstUsable = Ipv4Address(networkRaw),
                lastUsable = Ipv4Address(broadcastRaw),
                usableHostCount = 2L,
                prefixLength = 31
            )
            else -> {
                val first = networkRaw + 1u
                val last = broadcastRaw - 1u
                val count = (last.toULong() - first.toULong() + 1uL).toLong()
                SubnetDetails(
                    networkAddress = Ipv4Address(networkRaw),
                    broadcastAddress = Ipv4Address(broadcastRaw),
                    firstUsable = Ipv4Address(first),
                    lastUsable = Ipv4Address(last),
                    usableHostCount = count,
                    prefixLength = clampedPrefix
                )
            }
        }
    }

    /**
     * Generates exact scan target IPs for [scope] without silent truncation.
     * Caps extreme misconfigured masks (e.g. /8 = 16.7M IPs) only at 65,534 (/16 ceiling) to prevent OOM.
     */
    fun generateTargets(
        localIp: Ipv4Address,
        prefixLength: Int,
        scope: ScanScope = ScanScope.FULL_SUBNET,
        gatewayIp: Ipv4Address? = null,
        extraSeedIps: Collection<Ipv4Address> = emptyList()
    ): List<Ipv4Address> {
        val effectivePrefix = if (scope == ScanScope.LOCAL_NEIGHBORHOOD_24 && prefixLength < 24) {
            24
        } else {
            prefixLength.coerceAtLeast(16)
        }

        val details = calculate(localIp, effectivePrefix)
        val count = details.usableHostCount.coerceAtMost(65_534L).toInt()
        val result = LinkedHashSet<Ipv4Address>(count + extraSeedIps.size + 2)

        // Prioritize gateway and seed IPs first so key infrastructure appears immediately
        if (gatewayIp != null) result.add(gatewayIp)
        result.add(localIp)
        result.addAll(extraSeedIps)

        var cursor = details.firstUsable.raw
        for (i in 0 until count) {
            result.add(Ipv4Address(cursor))
            cursor += 1u
        }
        return result.toList()
    }
}

enum class TransportKind {
    WIFI,
    ETHERNET,
    VPN,
    CELLULAR,
    OTHER
}

data class NetworkInfo(
    val displayName: String,
    val ssid: String?,
    val localIp: String?,
    val ipv6Addresses: List<String> = emptyList(),
    val gatewayIp: String? = null,
    val interfaceName: String? = null,
    val prefixLength: Int = 24,
    val networkAddress: String? = null,
    val broadcastAddress: String? = null,
    val startIp: String? = null,
    val endIp: String? = null,
    val usableHostCount: Long = 254L,
    val dnsServers: List<String> = emptyList(),
    val transport: TransportKind = TransportKind.WIFI,
    val network: Network? = null
) {
    val cidrDisplay: String
        get() = "${networkAddress ?: localIp ?: "0.0.0.0"}/$prefixLength"

    /** True when the subnet is larger than /23 (> 510 usable hosts). */
    val isLargeSubnet: Boolean
        get() = prefixLength in 1..22

    /** Stable logical network identifier used to scope persisted host inventories & baselines. */
    val inventoryKey: String
        get() {
            val cleanSsid = ssid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
            return when {
                cleanSsid != null -> "wifi:$cleanSsid:${networkAddress ?: ""}/$prefixLength"
                networkAddress != null -> "${transport.name.lowercase()}:${interfaceName ?: "if"}:$networkAddress/$prefixLength"
                else -> "default"
            }
        }
}
