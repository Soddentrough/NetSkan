package io.github.soddentrough.netskan

import android.net.Network
import io.github.soddentrough.netskan.data.*
import io.github.soddentrough.netskan.model.*
import io.github.soddentrough.netskan.util.ProtocolParsers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.Inet6Address
import java.net.InetAddress

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

class NetSkanCoreTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun ipv4Address_unsignedSortingAndValidation() {
        val rawIps = listOf(
            "192.168.1.100",
            "10.0.0.1",
            "255.255.255.254",
            "172.16.0.1",
            "128.0.0.1",
            "192.168.1.2"
        )
        val sorted = rawIps.sortedBy { Ipv4Address.sortKey(it) }
        assertEquals(
            listOf(
                "10.0.0.1",
                "128.0.0.1",
                "172.16.0.1",
                "192.168.1.2",
                "192.168.1.100",
                "255.255.255.254"
            ),
            sorted
        )

        assertNull(Ipv4Address.parse(""))
        assertNull(Ipv4Address.parse("192.168.01.1")) // leading zero rejected
        assertNull(Ipv4Address.parse("256.0.0.1"))
        assertNull(Ipv4Address.parse("fe80::1"))
        assertEquals("192.168.50.254", Ipv4Address.parse("192.168.50.254")?.format())
    }

    @Test
    fun macAddress_parsingAndLocallyAdministeredBit() {
        val uniMac = MacAddress.parse("bc-24-11-aa-bb-cc")
        assertNotNull(uniMac)
        assertEquals("BC:24:11:AA:BB:CC", uniMac!!.format())
        assertFalse(uniMac.isLocallyAdministered)
        assertEquals(0xBC2411, uniMac.oui24)

        val laaMac = MacAddress.parse("DA:A1:19:01:02:03")
        assertNotNull(laaMac)
        assertTrue(laaMac!!.isLocallyAdministered)

        assertNull(MacAddress.parse("00:00:00:00:00:00"))
        assertNull(MacAddress.parse("FF:FF:FF:FF:FF:FF"))
        assertNull(MacAddress.parse("not-a-mac"))
    }

    @Test
    fun cidrCalculator_handlesRfc3021AndLargeSubnetsWithoutTruncation() {
        val ip31 = Ipv4Address.parse("10.10.10.4")!!
        val net31 = CidrCalculator.calculate(ip31, 31)
        assertEquals(2L, net31.usableHostCount)
        assertEquals("10.10.10.4", net31.firstUsable.format())
        assertEquals("10.10.10.5", net31.lastUsable.format())
        assertFalse(net31.isLargeSubnet)

        val net23 = CidrCalculator.calculate(Ipv4Address.parse("192.168.10.5")!!, 23)
        assertEquals(510L, net23.usableHostCount)
        assertFalse("/23 should NOT trigger large subnet warning", net23.isLargeSubnet)

        val local22 = Ipv4Address.parse("10.0.14.55")!!
        val gw22 = Ipv4Address.parse("10.0.12.1")!!
        val net22 = CidrCalculator.calculate(local22, 22)
        assertEquals(1022L, net22.usableHostCount)
        assertTrue("/22 (> /23) MUST trigger large subnet warning", net22.isLargeSubnet)
        assertEquals("10.0.12.1", net22.firstUsable.format())
        assertEquals("10.0.15.254", net22.lastUsable.format())

        val fullTargets = CidrCalculator.generateTargets(local22, 22, ScanScope.FULL_SUBNET, gw22)
        assertEquals(1022, fullTargets.size)
        assertTrue("Full /22 sweep must include localIp 10.0.14.55", fullTargets.contains(local22))
        assertTrue("Full /22 sweep must include upper end 10.0.15.254", fullTargets.contains(Ipv4Address.parse("10.0.15.254")))

        val neighborhoodTargets = CidrCalculator.generateTargets(local22, 22, ScanScope.LOCAL_NEIGHBORHOOD_24, gw22)
        // 254 addresses in 10.0.14.0/24 + gateway 10.0.12.1 = 255 targets
        assertEquals(255, neighborhoodTargets.size)
        assertEquals(gw22, neighborhoodTargets.first())
        assertTrue(neighborhoodTargets.contains(local22))
    }

    @Test
    fun ouiDatabase_loadsFullIeeeTableAndResolvesPreviouslyCollidingVendors() {
        assertTrue("OUI database must contain > 35,000 IEEE MA-L entries", OuiDatabase.entryCount > 35_000)

        val google = OuiDatabase.lookupVendor("54:60:09:11:22:33")
        val ubiquiti = OuiDatabase.lookupVendor("68:72:51:11:22:33")
        val microsoft = OuiDatabase.lookupVendor("28:18:78:11:22:33")
        val hp = OuiDatabase.lookupVendor("64:51:06:11:22:33")
        val proxmox = OuiDatabase.lookupVendor("BC:24:11:11:22:33")

        assertNotNull(google)
        assertTrue("Expected Google, got $google", google!!.contains("Google", ignoreCase = true))
        assertNotNull(ubiquiti)
        assertTrue("Expected Ubiquiti, got $ubiquiti", ubiquiti!!.contains("Ubiquiti", ignoreCase = true))
        assertNotNull(microsoft)
        assertTrue("Expected Microsoft, got $microsoft", microsoft!!.contains("Microsoft", ignoreCase = true))
        assertNotNull(hp)
        assertTrue("Expected Hewlett Packard, got $hp", hp!!.contains("Hewlett", ignoreCase = true) || hp.contains("HP", ignoreCase = true))
        assertNotNull(proxmox)
        assertTrue("Expected Proxmox, got $proxmox", proxmox!!.contains("Proxmox", ignoreCase = true))

        val randomized = OuiDatabase.resolve("DA:FE:99:11:22:33")
        assertTrue(randomized.isLocallyAdministered)
        assertEquals("Randomized (Private MAC)", randomized.displayLabel)
    }

    @Test
    fun protocolParsers_dnsLlmnrMdnsFlagsAndCnameChain() {
        val (_, dnsPkt) = ProtocolParsers.buildPtrQueryPacket("192.168.1.42", port = 53, transactionId = 0x1234)!!
        assertEquals(0x01, dnsPkt[2].toInt() and 0xFF) // RD = 1 for standard DNS
        assertEquals(0x00, dnsPkt[3].toInt() and 0xFF)

        val (_, llmnrPkt) = ProtocolParsers.buildPtrQueryPacket("192.168.1.42", port = 5355, transactionId = 0x2222)!!
        assertEquals("RFC 4795 LLMNR query flags must be 0x0000", 0x00, llmnrPkt[2].toInt() and 0xFF)
        assertEquals(0x00, llmnrPkt[3].toInt() and 0xFF)

        val (_, mdnsPkt) = ProtocolParsers.buildPtrQueryPacket("192.168.1.42", port = 5353, transactionId = 0x3333)!!
        assertEquals(0x00, mdnsPkt[2].toInt() and 0xFF)
        // QCLASS for mDNS must have QU bit set (0x8001)
        val qClassHi = mdnsPkt[mdnsPkt.size - 2].toInt() and 0xFF
        val qClassLo = mdnsPkt[mdnsPkt.size - 1].toInt() and 0xFF
        assertEquals(0x8001, (qClassHi shl 8) or qClassLo)

        // Construct synthetic DNS response with ANCOUNT = 2: RR#1 = CNAME (type 5), RR#2 = PTR (type 12) -> "workstation.local"
        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)
        dos.writeShort(0x4567) // TXID
        dos.writeShort(0x8180) // Standard response, no error
        dos.writeShort(1)      // QDCOUNT = 1
        dos.writeShort(2)      // ANCOUNT = 2
        dos.writeShort(0)
        dos.writeShort(0)

        fun writeDomain(name: String) {
            for (part in name.split('.')) {
                val bytes = part.encodeToByteArray()
                dos.writeByte(bytes.size)
                dos.write(bytes)
            }
            dos.writeByte(0)
        }

        writeDomain("42.1.168.192.in-addr.arpa")
        dos.writeShort(12)
        dos.writeShort(1)

        // Answer 1: CNAME -> alias.arpa
        dos.writeShort(0xC00C) // pointer to question name
        dos.writeShort(5)      // CNAME
        dos.writeShort(1)
        dos.writeInt(60)
        val cnameTarget = ByteArrayOutputStream().also { tmp ->
            val d = DataOutputStream(tmp)
            for (part in listOf("42", "subnet0", "arpa")) {
                d.writeByte(part.length)
                d.writeBytes(part)
            }
            d.writeByte(0)
        }.toByteArray()
        dos.writeShort(cnameTarget.size)
        dos.write(cnameTarget)

        // Answer 2: PTR -> "ryzen-box.local"
        dos.writeShort(0xC00C)
        dos.writeShort(12) // PTR
        dos.writeShort(1)
        dos.writeInt(60)
        val ptrTarget = ByteArrayOutputStream().also { tmp ->
            val d = DataOutputStream(tmp)
            for (part in listOf("ryzen-box", "local")) {
                d.writeByte(part.length)
                d.writeBytes(part)
            }
            d.writeByte(0)
        }.toByteArray()
        dos.writeShort(ptrTarget.size)
        dos.write(ptrTarget)

        val respBytes = bos.toByteArray()
        assertNull("Mismatched TXID must be rejected", ProtocolParsers.parseDnsPtrResponse(respBytes, respBytes.size, expectedTxId = 0x9999))
        assertEquals("ryzen-box", ProtocolParsers.parseDnsPtrResponse(respBytes, respBytes.size, expectedTxId = 0x4567))
    }

    @Test
    fun protocolParsers_netBiosSkipsWorkgroupAndExtractsUnitIdMac() {
        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)
        dos.writeShort(0x1111)
        dos.writeShort(0x8400)
        dos.writeShort(0) // QDCOUNT = 0 (common in Samba/Windows NBSTAT replies)
        dos.writeShort(1) // ANCOUNT = 1
        dos.writeShort(0)
        dos.writeShort(0)

        // Uncompressed 32-byte encoded '*' RR_NAME
        dos.writeByte(0x20)
        dos.writeByte(0x43)
        dos.writeByte(0x4B)
        repeat(30) { dos.writeByte(0x41) }
        dos.writeByte(0x00)

        dos.writeShort(0x0021) // NBSTAT
        dos.writeShort(0x0001) // IN
        dos.writeInt(120)      // TTL

        // RDATA: 2 names (2 * 18 = 36) + 1 count byte + 6-byte Unit ID MAC = 43 bytes
        dos.writeShort(43)
        dos.writeByte(2)

        // Entry 0: Group name "WORKGROUP      " + suffix 0x00 + flags 0x8400 (Group bit 0x8000 set)
        dos.write("WORKGROUP      ".encodeToByteArray())
        dos.writeByte(0x00)
        dos.writeShort(0x8400)

        // Entry 1: Unique name "THREADRIPPER   " + suffix 0x20 + flags 0x0400 (Unique)
        dos.write("THREADRIPPER   ".encodeToByteArray())
        dos.writeByte(0x20)
        dos.writeShort(0x0400)

        // 6-byte Unit ID MAC trailer: BC:24:11:01:02:03
        dos.write(byteArrayOf(0xBC.toByte(), 0x24, 0x11, 0x01, 0x02, 0x03))

        val pkt = bos.toByteArray()
        val parsed = ProtocolParsers.parseNetBiosResponse(pkt, pkt.size)
        assertNotNull(parsed)
        assertEquals("THREADRIPPER", parsed!!.hostname)
        assertEquals("WORKGROUP", parsed.workgroup)
        assertEquals("BC:24:11:01:02:03", parsed.mac)
    }

    @Test
    fun protocolParsers_eui64MdnsAndUpnpParsing() {
        val eui64 = InetAddress.getByName("fe80::be24:11ff:fe01:0203") as Inet6Address
        assertEquals("BC:24:11:01:02:03", ProtocolParsers.extractMacFromIpv6Eui64(eui64))

        val wsHint = ProtocolParsers.parseMdnsServiceInstance("fedora-dev [bc:24:11:44:55:66]", "_workstation._tcp.")
        assertEquals("fedora-dev", wsHint.workstationHostname)
        assertEquals("BC:24:11:44:55:66", wsHint.extractedMac)

        val raopHint = ProtocolParsers.parseMdnsServiceInstance("546009AABBCC@Office Speaker", "_raop._tcp.")
        assertEquals("Office Speaker", raopHint.cleanDisplayName)
        assertNull("RAOP label must not overwrite workstation DNS hostname", raopHint.workstationHostname)
        assertEquals("54:60:09:AA:BB:CC", raopHint.extractedMac)

        val xml = """
            <root><device>
                <friendlyName>AT&amp;T &quot;Fiber&quot; BGW320</friendlyName>
                <manufacturer>Arris &amp; CommScope</manufacturer>
                <modelName>BGW320-505</modelName>
            </device></root>
        """.trimIndent()
        val upnp = ProtocolParsers.parseUpnpXml(xml)
        assertEquals("AT&T \"Fiber\" BGW320", upnp.friendlyName)
        assertEquals("Arris & CommScope", upnp.manufacturer)
        assertEquals("BGW320-505", upnp.modelName)
    }

    @Test
    fun deviceCategory_eliminatesSubstringAndDotOneFalsePositives() {
        // Non-gateway .1 host on a /22 network must NOT become ROUTER
        val nonGatewayDotOne = Host(ip = "10.0.2.1", hostname = "haproxy-node", openPorts = listOf(80, 443))
        assertEquals(DeviceCategory.SERVER, nonGatewayDotOne.determineCategory(isGateway = false))

        // "netview" must NOT match "tv"
        val netview = Host(ip = "10.0.2.50", hostname = "netview-collector")
        assertEquals(DeviceCategory.GENERIC, netview.determineCategory(isGateway = false))

        // True gateway is classified as ROUTER
        assertEquals(DeviceCategory.ROUTER, Host(ip = "10.0.0.1").determineCategory(isGateway = true))
    }

    @Test
    fun hostMerger_collapsesLateMacMultiHomedEntriesAndRespectsHostnamePriority() {
        val net = NetworkInfo(displayName = "LAN", ssid = "LAN", localIp = "192.168.1.10", gatewayIp = "192.168.1.1")
        var list = emptyList<Host>()

        // Step 1: Two separate IP-only entries discovered during NIO TCP sweep
        val first = Host(id = "stable-id-1", ip = "192.168.1.50", hostname = "nas.lan", hostnameSource = HostnameSource.DNS_PTR, isReachable = true)
        val second = Host(id = "temp-id-2", ip = "192.168.1.51", isReachable = true)
        list = HostMerger.mergeHostIntoList(list, first, net)
        list = HostMerger.mergeHostIntoList(list, second, net)
        assertEquals(2, list.size)

        // Step 2: Both interfaces later reveal the same MAC or mDNS multi-IP announcement
        list = HostMerger.mergeHostIntoList(
            list,
            Host(
                ip = "192.168.1.50",
                allIps = listOf("192.168.1.50", "192.168.1.51"),
                mac = "BC:24:11:99:88:77",
                hostname = "TimeMachine Share",
                hostnameSource = HostnameSource.MDNS_SERVICE,
                isReachable = true
            ),
            net
        )

        assertEquals("Both multi-homed entries must collapse into 1 Host", 1, list.size)
        val merged = list.single()
        assertEquals("Primary Host.id must be preserved", "stable-id-1", merged.id)
        assertEquals(listOf("192.168.1.50", "192.168.1.51"), merged.allIps)
        assertEquals("Authoritative DNS_PTR must beat MDNS_SERVICE", "nas.lan", merged.hostname)
    }

    @Test
    fun exportFormatter_roundTripsJsonAndEscapesSpecialCharacters() {
        val net = NetworkInfo(displayName = "Corp \"WiFi\"", ssid = "Corp", localIp = "10.0.0.5", usableHostCount = 254)
        val hosts = listOf(
            Host(
                ip = "10.0.0.10",
                hostname = "redis|box",
                isReachable = true,
                openPorts = listOf(6379),
                securityBadges = setOf(SecurityBadge.UNAUTHENTICATED_SERVICE),
                customNotes = "Line 1\n\"Quoted\""
            )
        )

        val jsonStr = ExportFormatter.generateJson(net, hosts, "2026-11-11T00:00:00Z")
        val decoded = Json.decodeFromString<AuditReportDto>(jsonStr)
        assertEquals(1, decoded.totalHosts)
        assertEquals("redis|box", decoded.hosts.single().hostname)
        assertEquals(listOf("UNAUTHENTICATED_SERVICE"), decoded.hosts.single().securityBadges)

        val mdStr = ExportFormatter.generateMarkdown(net, hosts, "2026-11-11T00:00:00Z")
        assertTrue("Markdown pipe must be escaped", mdStr.contains("redis\\|box"))

        val csvStr = ExportFormatter.generateCsv(hosts)
        assertTrue("CSV embedded quotes must be doubled", csvStr.contains("\"\"Quoted\"\""))
    }

    @Test
    fun scannerViewModel_promptsOnLargeSubnetsAndPersistsInventory() = runTest {
        val largeNet = NetworkInfo(
            displayName = "Campus-WiFi",
            ssid = "Campus-WiFi",
            localIp = "10.20.3.44",
            gatewayIp = "10.20.0.1",
            interfaceName = "wlan0",
            prefixLength = 22, // > /23 -> must prompt!
            networkAddress = "10.20.0.0",
            usableHostCount = 1022L
        )
        var lastRequestedScope: ScanScope? = null

        val fakeBackend = object : ScannerBackend {
            val netFlow = MutableStateFlow(listOf(largeNet))
            override fun observeNetworks(): Flow<List<NetworkInfo>> = netFlow
            override suspend fun queryCurrentNetworks(): List<NetworkInfo> = netFlow.value
            override fun acquireMulticastLock() = Unit
            override fun releaseMulticastLock() = Unit
            override fun scanSubnetFlow(
                networkInfo: NetworkInfo,
                scope: ScanScope,
                seedIps: List<String>,
                onProgress: (Float) -> Unit
            ): Flow<Host> {
                lastRequestedScope = scope
                onProgress(1f)
                return flowOf(
                    Host(ip = "10.20.0.1", mac = "68:72:51:AA:BB:CC", isReachable = true),
                    Host(ip = "10.20.3.99", hostname = "lab-srv", hostnameSource = HostnameSource.DNS_PTR, isReachable = true, openPorts = listOf(22))
                )
            }

            override fun discoverMdnsFlow(network: Network?): Flow<Host> = emptyFlow()
            override fun discoverSsdpFlow(network: Network?): Flow<Host> = emptyFlow()
            override suspend fun inspectPort(ip: String, port: Int, hostname: String?, network: Network?): ServiceHint? = null
            override suspend fun measureLatency(ip: String, preferredPort: Int, network: Network?): Float = 2.0f
            override suspend fun sendWakeOnLan(mac: String, broadcastIp: String?, network: Network?): Boolean = true
        }

        val store = InMemoryInventoryStore()
        val vm = ScannerViewModel(fakeBackend, store)

        // Requesting scan on /22 must NOT scan immediately; it must surface largeSubnetPrompt
        vm.requestScan()
        assertNotNull("Expected /22 network to trigger largeSubnetPrompt", vm.largeSubnetPrompt.value)
        assertNull(lastRequestedScope)

        // Confirming Local /24 Neighborhood executes scan and persists inventory
        vm.confirmLargeSubnetScan(ScanScope.LOCAL_NEIGHBORHOOD_24)
        assertNull(vm.largeSubnetPrompt.value)
        assertEquals(ScanScope.LOCAL_NEIGHBORHOOD_24, lastRequestedScope)
        assertEquals(2, vm.hosts.value.size)

        val persisted = store.loadHostsForNetwork(largeNet.inventoryKey)
        assertEquals(2, persisted.size)
        assertFalse("Reloaded persisted inventory starts offline until confirmed reachable", persisted.first().isReachable)
    }

    @Test
    fun hostModels_consoleClassificationAndDisplayModelDeduplication() {
        val ps5WithSpotify = Host(
            ip = "192.168.0.112",
            hostname = "PS5-79FAD2",
            services = listOf("mDNS: _spotify-connect._tcp (PS5-79FAD2)")
        )
        assertEquals(DeviceCategory.CONSOLE, ps5WithSpotify.determineCategory())

        val denonAvr = Host(
            ip = "192.168.0.171",
            hostname = "Home-Theater",
            vendor = "Denon",
            deviceModel = "Denon AVR-X3800H"
        )
        assertEquals("AVR-X3800H", denonAvr.displayModel)

        val routerDup = Host(
            ip = "192.168.0.1",
            hostname = "Archer BE900",
            vendor = "TP-Link",
            deviceModel = "Archer BE900"
        )
        assertNull(routerDup.displayModel)
    }
}
