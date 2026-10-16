package com.example.netskan

enum class DeviceCategory {
    ROUTER,
    DESKTOP,
    LAPTOP,
    MOBILE,
    SMART_TV,
    AUDIO,
    PRINTER,
    NAS,
    IOT,
    SERVER,
    GENERIC
}

data class ServiceHint(
    val banner: String,
    val version: String? = null,
    val osHint: String? = null,
    val sslSubject: String? = null
)

data class ServiceInfo(
    val port: Int,
    val name: String,
    val banner: String? = null,
    val version: String? = null,
    val sslSubject: String? = null
)

data class Host(
    val ip: String,
    val allIps: List<String> = emptyList(),
    val hostname: String? = null,
    val mac: String? = null,
    val manualMac: String? = null,
    val vendor: String? = null,
    val os: String? = null,
    val deviceCategory: DeviceCategory = DeviceCategory.GENERIC,
    val deviceModel: String? = null,
    val isReachable: Boolean = false,
    val openPorts: List<Int> = emptyList(),
    val services: List<String> = emptyList(),
    val detailedServices: List<ServiceInfo> = emptyList(),
    val isDetailedScanning: Boolean = false,
    val detailedScanProgress: Float = 0f,
    val latencyMs: Long? = null,
    val customNotes: String? = null
) {
    val effectiveMac: String?
        get() = manualMac?.takeIf { it.isNotBlank() } ?: mac

    fun determineCategory(isGateway: Boolean = false): DeviceCategory {
        if (isGateway || hostname?.contains("gateway", ignoreCase = true) == true || hostname?.contains("router", ignoreCase = true) == true) {
            return DeviceCategory.ROUTER
        }

        val allText = listOfNotNull(
            hostname,
            vendor,
            deviceModel,
            os,
            services.joinToString(" "),
            detailedServices.joinToString(" ") { "${it.name} ${it.banner}" }
        ).joinToString(" ").lowercase()

        return when {
            allText.contains("printer") || allText.contains("ipp") || allText.contains("cups") || allText.contains("brother") || allText.contains("epson") || allText.contains("canon") || openPorts.contains(631) || openPorts.contains(9100) -> DeviceCategory.PRINTER
            allText.contains("synology") || allText.contains("qnap") || allText.contains("truenas") || allText.contains("freenas") || allText.contains("openmediavault") -> DeviceCategory.NAS
            allText.contains("sonos") || allText.contains("denon") || allText.contains("spotify") || allText.contains("airplay") || allText.contains("raop") || allText.contains("speaker") || allText.contains("audio") || allText.contains("shure") -> DeviceCategory.AUDIO
            allText.contains("tv") || allText.contains("roku") || allText.contains("bravia") || allText.contains("chromecast") || allText.contains("googlecast") || allText.contains("firetv") || allText.contains("apple tv") || allText.contains("webos") || allText.contains("tizen") -> DeviceCategory.SMART_TV
            allText.contains("espressif") || allText.contains("esp32") || allText.contains("esp8266") || allText.contains("esphome") || allText.contains("hue") || allText.contains("tuya") || allText.contains("shelly") || allText.contains("tasmota") || allText.contains("homeassistant") || allText.contains("matter") || allText.contains("hap") || allText.contains("nest") -> DeviceCategory.IOT
            allText.contains("iphone") || allText.contains("ipad") || allText.contains("android") || allText.contains("pixel") || allText.contains("galaxy") || allText.contains("samsung") || allText.contains("oneplus") || allText.contains("xiaomi") || allText.contains("phone") -> DeviceCategory.MOBILE
            allText.contains("macbook") || allText.contains("thinkpad") || allText.contains("laptop") -> DeviceCategory.LAPTOP
            allText.contains("windows") || openPorts.contains(3389) || openPorts.contains(445) -> DeviceCategory.DESKTOP
            allText.contains("linux") || allText.contains("fedora") || allText.contains("ubuntu") || allText.contains("debian") || allText.contains("arch") || allText.contains("raspberry") -> DeviceCategory.DESKTOP
            allText.contains("ubiquiti") || allText.contains("netgear") || allText.contains("tp-link") || allText.contains("cisco") || allText.contains("arris") || ip.endsWith(".1") -> DeviceCategory.ROUTER
            openPorts.contains(22) || openPorts.contains(80) || openPorts.contains(443) || openPorts.contains(3306) || openPorts.contains(5432) || openPorts.contains(8080) -> DeviceCategory.SERVER
            else -> DeviceCategory.GENERIC
        }
    }
}
