package com.example.netskan

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.*
import kotlin.coroutines.resume

class ScannerViewModel : ViewModel() {
    private val _hosts = MutableStateFlow<List<Host>>(emptyList())
    val hosts: StateFlow<List<Host>> = _hosts

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress

    private var multicastLock: WifiManager.MulticastLock? = null

    fun startScan(context: Context) {
        if (_isScanning.value) return
        
        viewModelScope.launch {
            _isScanning.value = true
            _hosts.value = emptyList()

            // Acquire MulticastLock for SSDP
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifiManager.createMulticastLock("NetSkanSSDP")
            multicastLock?.acquire()
            
            val localIp = getLocalIpAddress(context)
            if (localIp != null) {
                val subnet = localIp.substringBeforeLast(".")
                _scanProgress.value = 0f
                
                // SSDP and mDNS Discovery in background
                val ssdpJob = launch { discoverSSDP() }
                val mdnsJob = launch { discoverMDNS(context) }

                // Parallel subnet scan
                withContext(Dispatchers.IO) {
                    val completedCount = java.util.concurrent.atomic.AtomicInteger(0)
                    (1..254).map { i ->
                        launch {
                            val testIp = "$subnet.$i"
                            try {
                                val address = InetAddress.getByName(testIp)
                                if (address.isReachable(500)) {
                                    val openPorts = scanPorts(testIp)
                                    val netBiosName = discoverNetBIOS(testIp)
                                    val mac = getMacFromArp(testIp)
                                    val vendor = mac?.let { lookupVendor(it) }
                                    
                                    val dnsServers = getDnsServers(context)
                                    var dnsName: String? = null
                                    
                                    // Parallel resolver: Unicast DNS, mDNS, and LLMNR
                                    withContext(Dispatchers.IO) {
                                        val jobs = mutableListOf<Deferred<String?>>()
                                        dnsServers.forEach { server ->
                                            jobs.add(async { queryReverseDNS(testIp, server, 53) })
                                        }
                                        jobs.add(async { queryReverseDNS(testIp, "224.0.0.251", 5353) })
                                        jobs.add(async { queryReverseDNS(testIp, "224.0.0.252", 5355) })
                                        dnsName = jobs.awaitAll().filterNotNull().firstOrNull()
                                    }
                                    
                                    // Aggressive service hints
                                    var serviceHint: String? = null
                                    if (openPorts.contains(22)) serviceHint = getServiceHint(testIp, 22)
                                    if (serviceHint == null && openPorts.contains(80)) serviceHint = getServiceHint(testIp, 80)

                                    synchronized(this@ScannerViewModel) {
                                        val existing = _hosts.value.find { it.ip == testIp }
                                        val resolvedName = dnsName ?: netBiosName ?: serviceHint ?: (if (address.hostName != testIp) address.hostName else null)
                                        
                                        val host = Host(
                                            ip = testIp,
                                            hostname = existing?.hostname ?: resolvedName,
                                            mac = mac,
                                            vendor = vendor,
                                            isReachable = true,
                                            openPorts = openPorts,
                                            services = existing?.services ?: emptyList()
                                        )
                                        _hosts.value = (_hosts.value.filter { it.ip != testIp } + host).sortedBy { 
                                            it.ip.substringAfterLast(".").toIntOrNull() ?: 0 
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                            } finally {
                                val current = completedCount.incrementAndGet()
                                _scanProgress.value = current.toFloat() / 254f
                            }
                        }
                    }
                }
                ssdpJob.join()
                mdnsJob.join()
            }
            
            multicastLock?.let {
                if (it.isHeld) it.release()
            }
            _isScanning.value = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        multicastLock?.let {
            if (it.isHeld) it.release()
        }
    }

    private fun getLocalIpAddress(context: Context): String? {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork ?: return null
        val linkProperties = connectivityManager.getLinkProperties(activeNetwork) ?: return null
        
        for (linkAddress in linkProperties.linkAddresses) {
            val address = linkAddress.address
            if (address is Inet4Address && !address.isLoopbackAddress) {
                return address.hostAddress
            }
        }
        return null
    }

    private fun getMacFromArp(ip: String): String? {
        try {
            val reader = java.io.BufferedReader(java.io.FileReader("/proc/net/arp"))
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                if (line!!.contains(ip)) {
                    val parts = line!!.split("\\s+".toRegex())
                    if (parts.size >= 4) {
                        val mac = parts[3]
                        if (mac != "00:00:00:00:00:00") return mac
                    }
                }
            }
            reader.close()
        } catch (_: Exception) {}
        return null
    }

    private fun lookupVendor(mac: String): String? {
        val cleanMac = mac.uppercase().replace(":", "").take(6)
        return when (cleanMac) {
            "00000C" -> "Cisco"
            "000142" -> "Cisco"
            "00005E" -> "ICANN"
            "000420" -> "Slim Devices"
            "0005CD" -> "Denon"
            "000C29" -> "VMware"
            "001132" -> "Synology"
            "00163E" -> "Xen"
            "001788" -> "Philips Hue"
            "001A11" -> "Google"
            "001D0F" -> "TP-Link"
            "00212F" -> "Cisco"
            "002590" -> "Supermicro"
            "005056" -> "VMware"
            "0090A9" -> "Western Digital"
            "0418D6" -> "Ubiquiti"
            "04D4C4" -> "Lupus"
            "080027" -> "VirtualBox"
            "10DDB1" -> "Apple"
            "18B430" -> "Nest"
            "28D244" -> "Amazon"
            "3C0754" -> "Apple"
            "3C15C2" -> "Apple"
            "3C3786" -> "Apple"
            "3C5A37" -> "Apple"
            "3C7A2C" -> "Apple"
            "3C8D1F" -> "Apple"
            "3CA9F4" -> "Apple"
            "3CF7A4" -> "Apple"
            "406C8F" -> "Apple"
            "440010" -> "Apple"
            "44650D" -> "Amazon"
            "48AD08" -> "Apple"
            "48D705" -> "Apple"
            "4C3275" -> "Apple"
            "503237" -> "Apple"
            "542696" -> "Apple"
            "546009" -> "Apple"
            "54AE27" -> "Apple"
            "581122" -> "Apple"
            "58403E" -> "Apple"
            "5855CA" -> "Apple"
            "5C8D4E" -> "Apple"
            "5CA0D3" -> "Apple"
            "600308" -> "Apple"
            "60C547" -> "Apple"
            "60F81D" -> "Apple"
            "64200C" -> "Apple"
            "647033" -> "Apple"
            "6476BA" -> "Apple"
            "649A11" -> "Apple"
            "64A3CB" -> "Apple"
            "64B9E8" -> "Apple"
            "64C354" -> "Apple"
            "64C753" -> "Apple"
            "64E682" -> "Apple"
            "685B35" -> "Apple"
            "68644B" -> "Apple"
            "68967B" -> "Apple"
            "68AE20" -> "Apple"
            "68C90B" -> "Apple"
            "68D93C" -> "Apple"
            "6C19C0" -> "Apple"
            "6C4008" -> "Apple"
            "6C709F" -> "Apple"
            "6C8DCA" -> "Apple"
            "6C96CF" -> "Apple"
            "6CAA13" -> "Apple"
            "701124" -> "Apple"
            "7014A6" -> "Apple"
            "703EAC" -> "Apple"
            "70480F" -> "Apple"
            "705681" -> "Apple"
            "7073CB" -> "Apple"
            "7081EB" -> "Apple"
            "70A239" -> "Apple"
            "70CD60" -> "Apple"
            "70DEE2" -> "Apple"
            "70E72C" -> "Apple"
            "748114" -> "Apple"
            "74A722" -> "Apple"
            "74B587" -> "Apple"
            "74E1B6" -> "Apple"
            "7831C1" -> "Apple"
            "784F43" -> "Apple"
            "787B8A" -> "Apple"
            "78886D" -> "Apple"
            "789A18" -> "Apple"
            "78CA39" -> "Apple"
            "7C0191" -> "Apple"
            "7C04D0" -> "Apple"
            "7C11BE" -> "Apple"
            "7C6D62" -> "Apple"
            "7C6D95" -> "Apple"
            "7CD1C3" -> "Apple"
            "7CE9D3" -> "Apple"
            "804971" -> "Apple"
            "80929F" -> "Apple"
            "80EA96" -> "Apple"
            "842999" -> "Apple"
            "843835" -> "Apple"
            "84788B" -> "Apple"
            "848E0C" -> "Apple"
            "84B153" -> "Apple"
            "84FCAC" -> "Apple"
            "885395" -> "Apple"
            "8863DF" -> "Apple"
            "886441" -> "Apple"
            "88C663" -> "Apple"
            "88E9FE" -> "Apple"
            "8C2937" -> "Apple"
            "8C2D6F" -> "Apple"
            "8C5877" -> "Apple"
            "8C7B9D" -> "Apple"
            "8C8590" -> "Apple"
            "8C8E76" -> "Apple"
            "9027E4" -> "Apple"
            "903C92" -> "Apple"
            "907240" -> "Apple"
            "90840D" -> "Apple"
            "90B0ED" -> "Apple"
            "90B21F" -> "Apple"
            "90C11C" -> "Apple"
            "90FD61" -> "Apple"
            "94103E" -> "Apple"
            "949426" -> "Apple"
            "94E979" -> "Apple"
            "9801A7" -> "Apple"
            "9810E8" -> "Apple"
            "984BE1" -> "Apple"
            "985A17" -> "Apple"
            "989E43" -> "Apple"
            "98D6BB" -> "Apple"
            "98E0D9" -> "Apple"
            "98FE94" -> "Apple"
            "9C04EB" -> "Apple"
            "9C207B" -> "Apple"
            "9C35EB" -> "Apple"
            "9C4F51" -> "Apple"
            "9C8B7C" -> "Apple"
            "9CF387" -> "Apple"
            "A01828" -> "Apple"
            "A03B03" -> "Apple"
            "A04E04" -> "Apple"
            "A0999B" -> "Apple"
            "A0EDCD" -> "Apple"
            "A43135" -> "Apple"
            "A45E60" -> "Apple"
            "A46706" -> "Apple"
            "A4B197" -> "Apple"
            "A4B805" -> "Apple"
            "A4C361" -> "Apple"
            "A4D18C" -> "Apple"
            "A82066" -> "Apple"
            "A85B78" -> "Apple"
            "A8667F" -> "Apple"
            "A88808" -> "Apple"
            "A88E24" -> "Apple"
            "A896D2" -> "Apple"
            "A8BB72" -> "Apple"
            "A8FA00" -> "Apple"
            "AC162D" -> "Apple"
            "AC293A" -> "Apple"
            "AC3C0B" -> "Apple"
            "AC7F3E" -> "Apple"
            "AC87A3" -> "Apple"
            "ACBC32" -> "Apple"
            "ACCF85" -> "Apple"
            "B019C6" -> "Apple"
            "B03495" -> "Apple"
            "B0481A" -> "Apple"
            "B065BD" -> "Apple"
            "B0702D" -> "Apple"
            "B09FBA" -> "Apple"
            "B0C9C7" -> "Apple"
            "B418D1" -> "Apple"
            "B44B5E" -> "Apple"
            "B48B19" -> "Apple"
            "B4F0AB" -> "Apple"
            "B8098A" -> "Apple"
            "B817C2" -> "Apple"
            "B844D9" -> "Apple"
            "B853AC" -> "Apple"
            "B86347" -> "Apple"
            "B8782E" -> "Apple"
            "B88D12" -> "Apple"
            "B8C75D" -> "Apple"
            "B8E856" -> "Apple"
            "B8F6B1" -> "Apple"
            "BC3B61" -> "Apple"
            "BC4C64" -> "Apple"
            "BC52B7" -> "Apple"
            "BC5436" -> "Apple"
            "BC671C" -> "Apple"
            "BC926B" -> "Apple"
            "BCA920" -> "Apple"
            "BCFE34" -> "Apple"
            "C01A67" -> "Apple"
            "C0335E" -> "Apple"
            "C06394" -> "Apple"
            "C0847A" -> "Apple"
            "C09F42" -> "Apple"
            "C0A53E" -> "Apple"
            "C0D012" -> "Apple"
            "C0F2FB" -> "Apple"
            "C42C03" -> "Apple"
            "C4B301" -> "Apple"
            "C81E77" -> "Apple"
            "C82A14" -> "Apple"
            "C8334B" -> "Apple"
            "C869CD" -> "Apple"
            "C86F1D" -> "Apple"
            "C88550" -> "Apple"
            "C8B5B7" -> "Apple"
            "C8BCF8" -> "Apple"
            "C8D0F9" -> "Apple"
            "C8E7D8" -> "Apple"
            "CC088D" -> "Apple"
            "CC20E8" -> "Apple"
            "CC25EF" -> "Apple"
            "CC29F5" -> "Apple"
            "CC4463" -> "Apple"
            "CC785F" -> "Apple"
            "D0034B" -> "Apple"
            "D023DB" -> "Apple"
            "D02598" -> "Apple"
            "D03311" -> "Apple"
            "D04F7E" -> "Apple"
            "D0817A" -> "Apple"
            "D0A637" -> "Apple"
            "D0C5F3" -> "Apple"
            "D0D2B0" -> "Apple"
            "D0E140" -> "Apple"
            "D4619D" -> "Apple"
            "D4909C" -> "Apple"
            "D4A33D" -> "Apple"
            "D4F46F" -> "Apple"
            "D8004D" -> "Apple"
            "D81C79" -> "Apple"
            "D83062" -> "Apple"
            "D88F76" -> "Apple"
            "D89695" -> "Apple"
            "D8A25E" -> "Apple"
            "D8BB2C" -> "Apple"
            "D8CF9C" -> "Apple"
            "D8D1CB" -> "Apple"
            "DC0C5C" -> "Apple"
            "DC2B61" -> "Apple"
            "DC3714" -> "Apple"
            "DC415F" -> "Apple"
            "DC86D8" -> "Apple"
            "DCA904" -> "Apple"
            "DCD2FC" -> "Apple"
            "E02C0B" -> "Apple"
            "E0338E" -> "Apple"
            "E05FF1" -> "Apple"
            "E06678" -> "Apple"
            "E0ACCB" -> "Apple"
            "E0B52D" -> "Apple"
            "E0C767" -> "Apple"
            "E0C97A" -> "Apple"
            "E0F5C6" -> "Apple"
            "E0F847" -> "Apple"
            "E425E7" -> "Apple"
            "E4582D" -> "Apple"
            "E48B7F" -> "Apple"
            "E498D6" -> "Apple"
            "E4C63D" -> "Apple"
            "E4CE8F" -> "Apple"
            "E4E4AB" -> "Apple"
            "E8040B" -> "Apple"
            "E80688" -> "Apple"
            "E8802E" -> "Apple"
            "E88D19" -> "Apple"
            "E8B2AC" -> "Apple"
            "EC3586" -> "Apple"
            "ECAD44" -> "Apple"
            "F01898" -> "Apple"
            "F0766F" -> "Apple"
            "F099BF" -> "Apple"
            "F09DB7" -> "Apple"
            "F0B479" -> "Apple"
            "F0C1F1" -> "Apple"
            "F0D1A9" -> "Apple"
            "F0DBE2" -> "Apple"
            "F0F61C" -> "Apple"
            "F40F24" -> "Apple"
            "F41B71" -> "Apple"
            "F431C3" -> "Apple"
            "F437B7" -> "Apple"
            "F45C89" -> "Apple"
            "F4F15A" -> "Apple"
            "F4F951" -> "Apple"
            "F81ED3" -> "Apple"
            "F82793" -> "Apple"
            "F83880" -> "Apple"
            "F86214" -> "Apple"
            "FC253F" -> "Apple"
            "FC2A9C" -> "Apple"
            "FCB6D8" -> "Apple"
            "FCE998" -> "Apple"
            "B827EB" -> "Raspberry Pi"
            "DC215C" -> "Raspberry Pi"
            "E45F01" -> "Raspberry Pi"
            "2C3AE8" -> "Raspberry Pi"
            "D83ADD" -> "Raspberry Pi"
            "B4E62D" -> "Raspberry Pi"
            "600194" -> "Espressif"
            "18FE34" -> "Espressif"
            "240AC4" -> "Espressif"
            "2462AB" -> "Espressif"
            "24B2DE" -> "Espressif"
            "30AEA4" -> "Espressif"
            "349454" -> "Espressif"
            "40D128" -> "Espressif"
            "483FDA" -> "Espressif"
            "4C11AE" -> "Espressif"
            "5443B2" -> "Espressif"
            "545A16" -> "Espressif"
            "5C6B4F" -> "Espressif"
            "6055F9" -> "Espressif"
            "64B708" -> "Espressif"
            "68C63A" -> "Espressif"
            "70039E" -> "Espressif"
            "70B8F6" -> "Espressif"
            "74D435" -> "Espressif"
            "7C9EBD" -> "Espressif"
            "807D3A" -> "Espressif"
            "840D8E" -> "Espressif"
            "84CCA8" -> "Espressif"
            "84F3EB" -> "Espressif"
            "8C4B14" -> "Espressif"
            "90380C" -> "Espressif"
            "9097D5" -> "Espressif"
            "943CC6" -> "Espressif"
            "94B97E" -> "Espressif"
            "98CDAC" -> "Espressif"
            "A020A6" -> "Espressif"
            "A47B9D" -> "Espressif"
            "A4CF12" -> "Espressif"
            "AC67B2" -> "Espressif"
            "ACD074" -> "Espressif"
            "B0A732" -> "Espressif"
            "B8D61A" -> "Espressif"
            "BCDD26" -> "Espressif"
            "C049EF" -> "Espressif"
            "C44F33" -> "Espressif"
            "C4D8D5" -> "Espressif"
            "CC50E3" -> "Espressif"
            "D8A011" -> "Espressif"
            "DC4F22" -> "Espressif"
            "E05A1B" -> "Espressif"
            "E831CD" -> "Espressif"
            "E868E7" -> "Espressif"
            "EC94CB" -> "Espressif"
            "ECFABC" -> "Espressif"
            "F412FA" -> "Espressif"
            "F4CFA2" -> "Espressif"
            "FCF5C4" -> "Espressif"
            "BC5FF4" -> "ASRock"
            "002522" -> "ASRock"
            "7085C2" -> "ASRock"
            "D05099" -> "ASRock"
            "E03F49" -> "ASRock"
            "000C76" -> "Micro-Star"
            "001617" -> "Micro-Star"
            "0019DB" -> "Micro-Star"
            "001D92" -> "Micro-Star"
            "002185" -> "Micro-Star"
            "002421" -> "Micro-Star"
            "408D5C" -> "Micro-Star"
            "4C72B9" -> "Micro-Star"
            "8C89A5" -> "Micro-Star"
            "D43D7E" -> "Micro-Star"
            "0011D8" -> "ASUS"
            "0015F2" -> "ASUS"
            "001731" -> "ASUS"
            "0018F3" -> "ASUS"
            "001A92" -> "ASUS"
            "001BFC" -> "ASUS"
            "001E8C" -> "ASUS"
            "002354" -> "ASUS"
            "00248C" -> "ASUS"
            "002618" -> "ASUS"
            "049226" -> "ASUS"
            "08606E" -> "ASUS"
            "107B44" -> "ASUS"
            "14DAE9" -> "ASUS"
            "1C872C" -> "ASUS"
            "240A64" -> "ASUS"
            "2C56DC" -> "ASUS"
            "305A3A" -> "ASUS"
            "382C4A" -> "ASUS"
            "38D547" -> "ASUS"
            "40167E" -> "ASUS"
            "484D7E" -> "ASUS"
            "50465D" -> "ASUS"
            "54A050" -> "ASUS"
            "6045CB" -> "ASUS"
            "60A44C" -> "ASUS"
            "704D7B" -> "ASUS"
            "74D02B" -> "ASUS"
            "7824AF" -> "ASUS"
            "88D7F6" -> "ASUS"
            "902B34" -> "ASUS"
            "90E6BA" -> "ASUS"
            "AC220B" -> "ASUS"
            "AC9E17" -> "ASUS"
            "B06EBF" -> "ASUS"
            "B42E99" -> "ASUS"
            "BCEE7B" -> "ASUS"
            "C86000" -> "ASUS"
            "D017C2" -> "ASUS"
            "D850E6" -> "ASUS"
            "E0CB4E" -> "ASUS"
            "E4115B" -> "ASUS"
            "F02F74" -> "ASUS"
            "F07959" -> "ASUS"
            "F832E4" -> "ASUS"
            "FC6198" -> "ASUS"
            "0014D1" -> "Trendnet"
            "00112F" -> "Trendnet"
            "0050B6" -> "Dominion"
            "0000CA" -> "Arris"
            "001225" -> "Arris"
            "0015A8" -> "Arris"
            "001BD7" -> "Arris"
            "001DD6" -> "Arris"
            "002143" -> "Arris"
            "0023ED" -> "Arris"
            "0024D1" -> "Arris"
            "002636" -> "Arris"
            "145B10" -> "Arris"
            "3C438E" -> "Arris"
            "407009" -> "Arris"
            "44E08E" -> "Arris"
            "503955" -> "Arris"
            "5819F8" -> "Arris"
            "60AF6D" -> "Arris"
            "6455B1" -> "Arris"
            "707630" -> "Arris"
            "74E728" -> "Arris"
            "88F7C7" -> "Arris"
            "903EAB" -> "Arris"
            "94CCB9" -> "Arris"
            "986B3D" -> "Arris"
            "AC1D06" -> "Arris"
            "BC2E48" -> "Arris"
            "C83FC2" -> "Arris"
            "CC65AD" -> "Arris"
            "D404CD" -> "Arris"
            "D40598" -> "Arris"
            "DCA1A0" -> "Arris"
            "E448C7" -> "Arris"
            "E83332" -> "Arris"
            "FC51A4" -> "Arris"
            "0001E3" -> "Siemens"
            "000E8C" -> "Siemens"
            "001991" -> "Siemens"
            "001049" -> "Shure"
            "000E58" -> "Sonos"
            "000C11" -> "Sonos"
            "48A6B8" -> "Sonos"
            "5C1466" -> "Sonos"
            "949F3E" -> "Sonos"
            "B8E937" -> "Sonos"
            "0002B3" -> "Intel"
            "000347" -> "Intel"
            "000423" -> "Intel"
            "0007E9" -> "Intel"
            "0008A1" -> "Intel"
            "000CF1" -> "Intel"
            "001302" -> "Intel"
            "001320" -> "Intel"
            "001500" -> "Intel"
            "001676" -> "Intel"
            "0018DE" -> "Intel"
            "0019D1" -> "Intel"
            "001B21" -> "Intel"
            "001C25" -> "Intel"
            "001D09" -> "Intel"
            "001E64" -> "Intel"
            "001F3B" -> "Intel"
            "00215A" -> "Intel"
            "00216A" -> "Intel"
            "0022FB" -> "Intel"
            "002314" -> "Intel"
            "0024D6" -> "Intel"
            "0024D7" -> "Intel"
            "002564" -> "Intel"
            "0026C6" -> "Intel"
            "0026C7" -> "Intel"
            "009027" -> "Intel"
            "00A0C9" -> "Intel"
            "00D0B7" -> "Intel"
            "040CCE" -> "Intel"
            "04ED33" -> "Intel"
            "081196" -> "Intel"
            "0C5415" -> "Intel"
            "0C8BFD" -> "Intel"
            "0CDB87" -> "Intel"
            "1002B5" -> "Intel"
            "185E0F" -> "Intel"
            "240A64" -> "Intel"
            "247703" -> "Intel"
            "24FD52" -> "Intel"
            "281878" -> "Intel"
            "2C337A" -> "Intel"
            "2CF0A2" -> "Intel"
            "3010B3" -> "Intel"
            "3052CB" -> "Intel"
            "3413E8" -> "Intel"
            "346895" -> "Intel"
            "3C5282" -> "Intel"
            "3C71BF" -> "Intel"
            "3CF808" -> "Intel"
            "4025C2" -> "Intel"
            "40A8F0" -> "Intel"
            "441CA8" -> "Intel"
            "448500" -> "Intel"
            "484520" -> "Intel"
            "4851B7" -> "Intel"
            "4851C5" -> "Intel"
            "48A5E7" -> "Intel"
            "4C3488" -> "Intel"
            "5076AF" -> "Intel"
            "541379" -> "Intel"
            "54EE75" -> "Intel"
            "5891CF" -> "Intel"
            "5C514F" -> "Intel"
            "5C80B6" -> "Intel"
            "5C93A2" -> "Intel"
            "6036DD" -> "Intel"
            "605718" -> "Intel"
            "606720" -> "Intel"
            "641C67" -> "Intel"
            "645106" -> "Intel"
            "645D86" -> "Intel"
            "648099" -> "Intel"
            "6805CA" -> "Intel"
            "681401" -> "Intel"
            "685D43" -> "Intel"
            "687251" -> "Intel"
            "6C8814" -> "Intel"
            "70188B" -> "Intel"
            "7054D2" -> "Intel"
            "707781" -> "Intel"
            "70C94E" -> "Intel"
            "7427EA" -> "Intel"
            "74E50B" -> "Intel"
            "7824AF" -> "Intel"
            "7C5CF8" -> "Intel"
            else -> null
        }
    }

    fun performDetailedScan(host: Host) {
        viewModelScope.launch {
            // Update state to show scanning
            synchronized(this@ScannerViewModel) {
                _hosts.value = _hosts.value.map {
                    if (it.ip == host.ip) it.copy(isDetailedScanning = true, detailedScanProgress = 0f) else it
                }
            }

            val detailedResults = mutableListOf<ServiceInfo>()
            val commonPorts = mapOf(
                21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP",
                53 to "DNS", 80 to "HTTP", 110 to "POP3", 143 to "IMAP",
                443 to "HTTPS", 445 to "SMB", 3306 to "MySQL", 3389 to "RDP",
                5432 to "PostgreSQL", 5900 to "VNC", 6379 to "Redis", 
                8000 to "HTTP-Alt", 8080 to "HTTP-Proxy", 9000 to "Portainer"
            )

            val totalPorts = commonPorts.size
            val completedPorts = java.util.concurrent.atomic.AtomicInteger(0)

            withContext(Dispatchers.IO) {
                commonPorts.keys.map { port ->
                    launch {
                        val banner = getServiceHint(host.ip, port)
                        if (banner != null) {
                            synchronized(detailedResults) {
                                detailedResults.add(ServiceInfo(port, commonPorts[port] ?: "Unknown", banner))
                            }
                        }
                        
                        val current = completedPorts.incrementAndGet()
                        synchronized(this@ScannerViewModel) {
                            _hosts.value = _hosts.value.map {
                                if (it.ip == host.ip) it.copy(detailedScanProgress = current.toFloat() / totalPorts) else it
                            }
                        }
                    }
                }.joinAll()
            }

            synchronized(this@ScannerViewModel) {
                _hosts.value = _hosts.value.map {
                    if (it.ip == host.ip) {
                        it.copy(
                            detailedServices = detailedResults.sortedBy { s -> s.port },
                            isDetailedScanning = false,
                            detailedScanProgress = 1f
                        )
                    } else it
                }
            }
        }
    }

    private fun getDnsServers(context: Context): List<String> {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork ?: return emptyList()
        val linkProperties = connectivityManager.getLinkProperties(activeNetwork) ?: return emptyList()
        return linkProperties.dnsServers.mapNotNull { it.hostAddress }
    }

    private suspend fun getServiceHint(ip: String, port: Int): String? = withContext(Dispatchers.IO) {
        try {
            val socket = Socket()
            socket.connect(InetSocketAddress(ip, port), 500)
            val reader = socket.getInputStream().bufferedReader()
            val hint = when (port) {
                21 -> {
                    val banner = reader.readLine()
                    banner?.trim()
                }
                22 -> {
                    val banner = reader.readLine()
                    if (banner?.contains("Fedora", ignoreCase = true) == true) "Fedora Machine" 
                    else if (banner?.contains("Ubuntu", ignoreCase = true) == true) "Ubuntu Machine"
                    else if (banner?.contains("OpenSSH", ignoreCase = true) == true) "Linux Server"
                    else banner?.trim() ?: "SSH Server"
                }
                80, 8080 -> {
                    socket.getOutputStream().write("GET / HTTP/1.0\r\n\r\n".toByteArray())
                    val response = reader.readText()
                    val title = Regex("<title>(.*?)</title>", RegexOption.IGNORE_CASE).find(response)
                    val server = Regex("Server: (.*?)\r\n", RegexOption.IGNORE_CASE).find(response)
                    listOfNotNull(
                        title?.groupValues?.get(1)?.trim(),
                        server?.groupValues?.get(1)?.trim()
                    ).joinToString(" | ").ifEmpty { "Web Server" }
                }
                443 -> "Secure Web Server"
                445 -> "Samba/SMB Share"
                3389 -> "Windows Remote Desktop"
                5432 -> "PostgreSQL Database"
                3306 -> "MySQL Database"
                else -> "Port Open"
            }
            socket.close()
            hint
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryReverseDNS(ip: String, dnsServer: String, port: Int = 53): String? = withContext(Dispatchers.IO) {
        val ipParts = ip.split(".")
        if (ipParts.size != 4) return@withContext null
        val reverseIp = "${ipParts[3]}.${ipParts[2]}.${ipParts[1]}.${ipParts[0]}.in-addr.arpa"
        
        val bos = java.io.ByteArrayOutputStream()
        val dos = java.io.DataOutputStream(bos)
        dos.writeShort((Math.random() * 65535).toInt())
        dos.writeShort(if (port == 5353) 0x0000 else 0x0100) // mDNS has different flags
        dos.writeShort(1); dos.writeShort(0); dos.writeShort(0); dos.writeShort(0)
        reverseIp.split(".").forEach {
            dos.writeByte(it.length)
            dos.write(it.toByteArray())
        }
        dos.writeByte(0); dos.writeShort(12); dos.writeShort(1)
        
        try {
            val socket = DatagramSocket()
            socket.soTimeout = 1000
            val data = bos.toByteArray()
            socket.send(DatagramPacket(data, data.size, InetAddress.getByName(dnsServer), port))
            
            val response = ByteArray(1024)
            val packet = DatagramPacket(response, response.size)
            socket.receive(packet)
            
            // Advanced DNS parsing with compression support
            fun decodeName(data: ByteArray, startPos: Int): Pair<String, Int> {
                val sb = StringBuilder()
                var p = startPos
                var jumped = false
                var jumpPos = -1
                var safety = 0
                while (safety++ < 100) {
                    val len = data[p].toInt() and 0xFF
                    if (len == 0) {
                        if (!jumped) p++
                        break
                    }
                    if ((len and 0xC0) == 0xC0) {
                        val offset = ((len and 0x3F) shl 8) or (data[p + 1].toInt() and 0xFF)
                        if (!jumped) {
                            jumpPos = p + 2
                            jumped = true
                        }
                        p = offset
                    } else {
                        if (sb.isNotEmpty()) sb.append(".")
                        sb.append(String(data, p + 1, len))
                        p += len + 1
                    }
                }
                return Pair(sb.toString(), if (jumped) jumpPos else p)
            }

            var pos = 12
            val qName = decodeName(response, pos)
            pos = qName.second + 4
            
            if (pos + 10 < packet.length) {
                val aName = decodeName(response, pos)
                pos = aName.second
                val type = ((response[pos].toInt() and 0xFF) shl 8) or (response[pos+1].toInt() and 0xFF)
                if (type == 12) {
                    pos += 8 
                    val rdLen = ((response[pos].toInt() and 0xFF) shl 8) or (response[pos+1].toInt() and 0xFF)
                    pos += 2
                    val result = decodeName(response, pos).first
                    result.removeSuffix(".in-addr.arpa").removeSuffix(".local").removeSuffix(".")
                } else null
            } else null
        } catch (_: Exception) { null }
    }

    private suspend fun fetchUPnPName(location: String): String? = withContext(Dispatchers.IO) {
        try {
            val url = URL(location)
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 1000
            connection.readTimeout = 1000
            val xml = connection.inputStream.bufferedReader().readText()
            val match = Regex("<friendlyName>(.*?)</friendlyName>").find(xml)
            match?.groupValues?.get(1)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun scanPorts(ip: String): List<Int> = withContext(Dispatchers.IO) {
        val commonPorts = listOf(21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 3306, 3389, 5900, 8080)
        val openPorts = mutableListOf<Int>()
        
        commonPorts.forEach { port ->
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(ip, port), 100)
                
                // If it's port 80 and we don't have a name yet, try to get a hint
                if (port == 80) {
                    try {
                        socket.getOutputStream().write("GET / HTTP/1.0\r\n\r\n".toByteArray())
                        val reader = socket.getInputStream().bufferedReader()
                        val firstLine = reader.readLine()
                        if (firstLine != null && firstLine.contains("HTTP")) {
                            synchronized(this@ScannerViewModel) {
                                val existing = _hosts.value.find { it.ip == ip }
                                if (existing != null && existing.hostname == null) {
                                    val host = existing.copy(hostname = "Web Server ($ip)")
                                    _hosts.value = _hosts.value.filter { it.ip != ip } + host
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }

                socket.close()
                openPorts.add(port)
            } catch (e: Exception) {
                // Port closed or timed out
            }
        }
        openPorts
    }

    private suspend fun discoverNetBIOS(ip: String): String? = withContext(Dispatchers.IO) {
        val query = byteArrayOf(
            0x80.toByte(), 0x00.toByte(), // ID
            0x00.toByte(), 0x00.toByte(), // Flags: query
            0x00.toByte(), 0x01.toByte(), // Questions: 1
            0x00.toByte(), 0x00.toByte(), // Answer RRs: 0
            0x00.toByte(), 0x00.toByte(), // Authority RRs: 0
            0x00.toByte(), 0x00.toByte(), // Additional RRs: 0
            0x20.toByte(), // Length: 32
            0x43.toByte(), 0x4b.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x00.toByte(),
            0x00.toByte(), 0x21.toByte(), // Type: NBSTAT
            0x00.toByte(), 0x01.toByte()  // Class: IN
        )

        try {
            val socket = DatagramSocket()
            socket.soTimeout = 300
            val packet = DatagramPacket(query, query.size, InetAddress.getByName(ip), 137)
            socket.send(packet)

            val buffer = ByteArray(1024)
            val receivePacket = DatagramPacket(buffer, buffer.size)
            socket.receive(receivePacket)
            val len = receivePacket.length
            socket.close()

            // Parse response (very simplified)
            // Name starts at offset 57 if it's a standard NBSTAT response
            if (len > 57) {
                val numberOfNames = buffer[56].toInt() and 0xFF
                if (numberOfNames > 0) {
                    val nameBytes = buffer.copyOfRange(57, 57 + 15)
                    String(nameBytes).trim()
                } else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun discoverMDNS(context: Context) = suspendCancellableCoroutine<Unit> { continuation ->
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()

        fun createListener() = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val address = serviceInfo.host.hostAddress
                        val name = serviceInfo.serviceName
                        
                        if (address != null) {
                            synchronized(this@ScannerViewModel) {
                                val existing = _hosts.value.find { it.ip == address }
                                val host = (existing ?: Host(ip = address, isReachable = true)).copy(
                                    hostname = existing?.hostname ?: name,
                                    services = ((existing?.services ?: emptyList()) + "mDNS: ${serviceInfo.serviceType}").distinct()
                                )
                                _hosts.value = (_hosts.value.filter { it.ip != address } + host).sortedBy { 
                                    it.ip.substringAfterLast(".").toIntOrNull() ?: 0 
                                }
                            }
                        }
                    }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(regType: String) {}
            override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {}
        }

        val serviceTypes = listOf(
            "_workstation._tcp", 
            "_ssh._tcp",
            "_device-info._tcp",
            "_http._tcp", 
            "_googlecast._tcp", 
            "_ipp._tcp", 
            "_airplay._tcp",
            "_smb._tcp"
        )
        
        serviceTypes.forEach { type ->
            val listener = createListener()
            activeListeners.add(listener)
            try {
                nsdManager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (_: Exception) {}
        }

        continuation.invokeOnCancellation {
            activeListeners.forEach { listener ->
                try {
                    nsdManager.stopServiceDiscovery(listener)
                } catch (_: Exception) {}
            }
        }

        // Auto-stop after some time
        viewModelScope.launch {
            delay(10000)
            activeListeners.forEach { listener ->
                try {
                    nsdManager.stopServiceDiscovery(listener)
                } catch (_: Exception) {}
            }
            if (continuation.isActive) continuation.resume(Unit)
        }
    }

    private suspend fun discoverSSDP() = withContext(Dispatchers.IO) {
        val message = "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 3\r\n" +
                "ST: ssdp:all\r\n" +
                "\r\n"
        
        try {
            val group = InetAddress.getByName("239.255.255.250")
            val socket = DatagramSocket()
            socket.soTimeout = 5000
            val packet = DatagramPacket(message.toByteArray(), message.length, group, 1900)
            socket.send(packet)
            
            val receiveBuffer = ByteArray(2048)
            while (isActive) {
                try {
                    val receivePacket = DatagramPacket(receiveBuffer, receiveBuffer.size)
                    socket.receive(receivePacket)
                    val address = receivePacket.address.hostAddress
                    val response = String(receivePacket.data, 0, receivePacket.length)
                    
                    // Simple parsing for Server or ST header
                    val server = response.lines().find { it.startsWith("SERVER:", ignoreCase = true) }
                        ?.substringAfter(":")?.trim()
                    val location = response.lines().find { it.startsWith("LOCATION:", ignoreCase = true) }
                        ?.substringAfter(":")?.trim()
                    
                    if (address != null) {
                        val upnpName = location?.let { fetchUPnPName(it) }
                        
                        synchronized(this@ScannerViewModel) {
                            val existing = _hosts.value.find { it.ip == address }
                            val newServices = (existing?.services ?: emptyList()) + 
                                listOfNotNull(server, location?.let { "DLNA/UPnP: $it" })
                            val potentialName = upnpName ?: server?.substringBefore("/")
                            val host = (existing ?: Host(ip = address, isReachable = true)).copy(
                                hostname = if (existing?.hostname == null) potentialName else existing.hostname,
                                services = newServices.distinct()
                            )
                            _hosts.value = (_hosts.value.filter { it.ip != address } + host).sortedBy { 
                                it.ip.substringAfterLast(".").toIntOrNull() ?: 0 
                            }
                        }
                    }
                } catch (e: SocketTimeoutException) {
                    break
                }
            }
            socket.close()
        } catch (e: Exception) {
            // Error in discovery
        }
    }
}
