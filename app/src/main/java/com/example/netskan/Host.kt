package com.example.netskan

data class ServiceInfo(
    val port: Int,
    val name: String,
    val banner: String? = null,
    val version: String? = null
)

data class Host(
    val ip: String,
    val allIps: List<String> = emptyList(),
    val hostname: String? = null,
    val mac: String? = null,
    val vendor: String? = null,
    val os: String? = null,
    val isReachable: Boolean = false,
    val openPorts: List<Int> = emptyList(),
    val services: List<String> = emptyList(),
    val detailedServices: List<ServiceInfo> = emptyList(),
    val isDetailedScanning: Boolean = false,
    val detailedScanProgress: Float = 0f
)
