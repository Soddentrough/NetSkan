package com.example.netskan

import android.app.Application
import com.example.netskan.discovery.SsdpDiscoveryEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

class ExampleUnitTest {

    @Test
    fun testIpv4Conversion() {
        val addr = InetAddress.getByName("192.168.1.100") as Inet4Address
        val intVal = NetworkUtils.ipv4ToInt(addr)
        val stringVal = NetworkUtils.intToIpv4(intVal)
        assertEquals("192.168.1.100", stringVal)
    }

    @Test
    fun testIpv4StringToIntSorting() {
        val ips = listOf("10.0.2.1", "10.0.1.254", "10.0.1.5", "10.0.2.100")
        val sorted = ips.sortedBy { NetworkUtils.ipv4ToInt(it) }
        assertEquals(listOf("10.0.1.5", "10.0.1.254", "10.0.2.1", "10.0.2.100"), sorted)
    }

    @Test
    fun testSubnetRangeAndBroadcastCalculation() {
        val slash24Addr = InetAddress.getByName("192.168.1.42") as Inet4Address
        val range24 = NetworkUtils.calculateSubnetRange(slash24Addr, 24)
        assertEquals(254, range24.size)
        assertEquals("192.168.1.1", range24.first())
        assertEquals("192.168.1.254", range24.last())
        assertEquals("192.168.1.0", NetworkUtils.calculateNetworkAddress(slash24Addr, 24))
        assertEquals("192.168.1.255", NetworkUtils.calculateBroadcastAddress(slash24Addr, 24))

        val slash22Addr = InetAddress.getByName("10.0.14.55") as Inet4Address
        assertEquals("10.0.12.0", NetworkUtils.calculateNetworkAddress(slash22Addr, 22))
        assertEquals("10.0.15.255", NetworkUtils.calculateBroadcastAddress(slash22Addr, 22))

        val slash30Addr = InetAddress.getByName("10.0.0.1") as Inet4Address
        val range30 = NetworkUtils.calculateSubnetRange(slash30Addr, 30)
        assertEquals(2, range30.size)
        assertEquals("10.0.0.1", range30.first())
        assertEquals("10.0.0.2", range30.last())
        assertEquals("10.0.0.0", NetworkUtils.calculateNetworkAddress(slash30Addr, 30))
        assertEquals("10.0.0.3", NetworkUtils.calculateBroadcastAddress(slash30Addr, 30))
    }

    @Test
    fun testMacParsingAndFormatting() {
        val colonMac = "00:1A:2B:3C:4D:5E"
        val dashMac = "00-1A-2B-3C-4D-5E"
        val invalidMac = "00:1A"

        val colonBytes = NetworkUtils.parseMacBytes(colonMac)
        assertNotNull(colonBytes)
        assertEquals(6, colonBytes!!.size)
        assertEquals(0x00.toByte(), colonBytes[0])
        assertEquals(0x1A.toByte(), colonBytes[1])
        assertEquals(0x5E.toByte(), colonBytes[5])
        assertEquals("00:1A:2B:3C:4D:5E", NetworkUtils.formatMacBytes(colonBytes))

        val dashBytes = NetworkUtils.parseMacBytes(dashMac)
        assertNotNull(dashBytes)
        assertArrayEquals(colonBytes, dashBytes)

        assertNull(NetworkUtils.parseMacBytes(invalidMac))
        assertNull(NetworkUtils.formatMacBytes(ByteArray(6) { 0 }))
        assertNull(NetworkUtils.formatMacBytes(ByteArray(6) { 0xFF.toByte() }))
    }

    @Test
    fun testIpv6Eui64MacExtraction() {
        // fe80::0211:32ff:feab:cdef -> MAC 00:11:32:AB:CD:EF (bit 1 of byte 0 flipped via XOR 0x02)
        val eui64Addr = InetAddress.getByName("fe80::0211:32ff:feab:cdef") as Inet6Address
        val extractedMac = NetworkUtils.extractMacFromIpv6Eui64(eui64Addr)
        assertEquals("00:11:32:AB:CD:EF", extractedMac)
        assertEquals("Synology", OuiDatabase.lookupVendor(extractedMac!!))

        // Non-EUI-64 privacy address should return null
        val randomAddr = InetAddress.getByName("fe80::1234:5678:9abc:def0") as Inet6Address
        assertNull(NetworkUtils.extractMacFromIpv6Eui64(randomAddr))
    }

    @Test
    fun testNetBiosResponseParserWithUnitIdMac() {
        val packet = ByteArray(57 + 18 + 6)
        packet[56] = 1 // 1 name entry
        val nameBytes = "WIN-WORKSTATION".toByteArray()
        System.arraycopy(nameBytes, 0, packet, 57, nameBytes.size)
        // Unit ID (6-byte MAC) at offset 57 + 18 = 75
        val macBytes = byteArrayOf(0x00, 0x0D, 0x3A, 0x11, 0x22, 0x33)
        System.arraycopy(macBytes, 0, packet, 75, 6)

        val info = NetworkUtils.parseNetBiosResponse(packet, packet.size)
        assertNotNull(info)
        assertEquals("WIN-WORKSTATION", info!!.hostname)
        assertEquals("00:0D:3A:11:22:33", info.mac)
        assertEquals("Microsoft", OuiDatabase.lookupVendor(info.mac!!))
    }

    @Test
    fun testOuiLookup() {
        assertEquals("Cisco", OuiDatabase.lookupVendor("00:00:0C:12:34:56"))
        assertEquals("Raspberry Pi", OuiDatabase.lookupVendor("B8:27:EB:11:22:33"))
        assertEquals("Apple", OuiDatabase.lookupVendor("3C:07:54:AA:BB:CC"))
        assertEquals("Espressif", OuiDatabase.lookupVendor("60-01-94-00-11-22"))
        assertEquals("Samsung", OuiDatabase.lookupVendor("00:07:AB:11:22:33"))
        assertEquals("Ubiquiti", OuiDatabase.lookupVendor("24:A4:3C:11:22:33"))
        assertEquals("Sony", OuiDatabase.lookupVendor("00:13:A9:11:22:33"))
        assertNull(OuiDatabase.lookupVendor("FF:FF:FF:FF:FF:FF"))
    }

    @Test
    fun testDnsPtrResponseParser() {
        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)

        dos.writeShort(0x1234)
        dos.writeShort(0x8180)
        dos.writeShort(1)
        dos.writeShort(1)
        dos.writeShort(0)
        dos.writeShort(0)

        "1.1.168.192.in-addr.arpa".split(".").forEach {
            dos.writeByte(it.length)
            dos.write(it.toByteArray())
        }
        dos.writeByte(0)
        dos.writeShort(12)
        dos.writeShort(1)

        dos.writeShort(0xC00C)
        dos.writeShort(12)
        dos.writeShort(1)
        dos.writeInt(300)
        val rdata = ByteArrayOutputStream()
        "my-fedora-host.lan".split(".").forEach {
            rdata.write(it.length)
            rdata.write(it.toByteArray())
        }
        rdata.write(0)
        val rdataBytes = rdata.toByteArray()
        dos.writeShort(rdataBytes.size)
        dos.write(rdataBytes)

        val packet = bos.toByteArray()
        val name = NetworkUtils.parseDnsResponse(packet, packet.size)
        assertEquals("my-fedora-host.lan", name)
    }

    @Test
    fun testUpnpXmlParserSingleAndMultiLine() {
        val mockXml = """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
                <device>
                    <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                    <friendlyName>
                        Living Room Sonos
                    </friendlyName>
                    <manufacturer>Sonos, Inc.</manufacturer>
                    <modelName>Move</modelName>
                </device>
            </root>
        """.trimIndent()

        val parser = SsdpDiscoveryEngine()
        val details = parser.parseUpnpXml(mockXml)

        assertEquals("Living Room Sonos", details.friendlyName)
        assertEquals("Sonos, Inc.", details.manufacturer)
        assertEquals("Move", details.modelName)
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", details.deviceType)
    }

    @Test
    fun testDeviceCategoryClassification() {
        val routerHost = Host(ip = "192.168.1.1")
        assertEquals(DeviceCategory.ROUTER, routerHost.determineCategory())

        // A Synology NAS on .1 without isGateway=true should classify as NAS, not ROUTER
        val nasOnDotOne = Host(ip = "10.0.1.1", vendor = "Synology", hostname = "DiskStation")
        assertEquals(DeviceCategory.NAS, nasOnDotOne.determineCategory(isGateway = false))
        assertEquals(DeviceCategory.ROUTER, nasOnDotOne.determineCategory(isGateway = true))

        val printerHost = Host(ip = "192.168.1.50", services = listOf("mDNS: _ipp._tcp"), openPorts = listOf(631))
        assertEquals(DeviceCategory.PRINTER, printerHost.determineCategory())

        val sonosHost = Host(ip = "192.168.1.51", vendor = "Sonos", deviceModel = "Era 100")
        assertEquals(DeviceCategory.AUDIO, sonosHost.determineCategory())

        val tvHost = Host(ip = "192.168.1.52", hostname = "LG-webOS-TV", services = listOf("cast"))
        assertEquals(DeviceCategory.SMART_TV, tvHost.determineCategory())

        val espHost = Host(ip = "192.168.1.53", vendor = "Espressif", hostname = "tasmota-plug")
        assertEquals(DeviceCategory.IOT, espHost.determineCategory())

        val nasHost = Host(ip = "192.168.1.54", hostname = "DiskStation", vendor = "Synology")
        assertEquals(DeviceCategory.NAS, nasHost.determineCategory())
    }

    @Test
    fun testEffectiveMacFallbackAndOverride() {
        val hostWithoutMac = Host(ip = "192.168.1.10")
        assertNull(hostWithoutMac.effectiveMac)

        val hostWithArpMac = Host(ip = "192.168.1.10", mac = "00:11:22:33:44:55")
        assertEquals("00:11:22:33:44:55", hostWithArpMac.effectiveMac)

        val hostWithManualMacOverride = Host(
            ip = "192.168.1.10",
            mac = "00:11:22:33:44:55",
            manualMac = "AA:BB:CC:DD:EE:FF"
        )
        assertEquals("AA:BB:CC:DD:EE:FF", hostWithManualMacOverride.effectiveMac)
    }

    @Test
    fun testHostMergingAndExportEscaping() {
        val netInfo = NetworkInfo(
            ssid = "CyberLab \"5G\"",
            subnet = "192.168.1",
            localIp = "192.168.1.10",
            gatewayIp = "192.168.1.1",
            interfaceName = "wlan0",
            prefixLength = 24,
            networkAddress = "192.168.1.0",
            broadcastAddress = "192.168.1.255"
        )

        var hosts = emptyList<Host>()
        hosts = HostMerger.mergeHostIntoList(
            hosts,
            Host(
                ip = "192.168.1.25",
                hostname = "Lab \"Server\" | Node 1",
                vendor = "Dell",
                os = "Fedora Linux",
                isReachable = true,
                openPorts = listOf(22, 80)
            ),
            netInfo
        )
        // Second update for same IP with additional service and port
        hosts = HostMerger.mergeHostIntoList(
            hosts,
            Host(
                ip = "192.168.1.25",
                deviceModel = "PowerEdge",
                isReachable = true,
                openPorts = listOf(443),
                services = listOf("mDNS: _ssh._tcp")
            ),
            netInfo
        )
        hosts = hosts.map { it.copy(customNotes = "Rack 1 | Primary \"Host\"") }

        assertEquals(1, hosts.size)
        val merged = hosts.first()
        assertEquals(listOf(22, 80, 443), merged.openPorts)
        assertEquals("PowerEdge", merged.deviceModel)
        assertEquals("Rack 1 | Primary \"Host\"", merged.customNotes)

        val json = HostMerger.generateReportJson(netInfo, hosts)
        assertTrue(json.contains("\"hostname\": \"Lab \\\"Server\\\" | Node 1\""))
        assertTrue(json.contains("\"notes\": \"Rack 1 | Primary \\\"Host\\\"\""))
        assertTrue(json.contains("\"subnet\": \"192.168.1.0/24\""))

        val csv = HostMerger.generateReportCsv(hosts)
        assertTrue(csv.contains("\"Lab \"\"Server\"\" | Node 1\""))

        val md = HostMerger.generateReportMarkdown(netInfo, hosts)
        assertTrue(md.contains("Lab \"Server\" \\| Node 1"))
    }
}