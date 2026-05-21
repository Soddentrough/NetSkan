package com.example.netskan

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class ServiceHint(
    val banner: String,
    val version: String? = null,
    val osHint: String? = null,
)

class ScannerViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = NetworkScannerRepository(application)
    
    private val _hosts = MutableStateFlow<List<Host>>(emptyList())
    val hosts: StateFlow<List<Host>> = _hosts.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress.asStateFlow()

    fun startScan() {
        if (_isScanning.value) return
        
        viewModelScope.launch {
            _isScanning.value = true
            _hosts.value = emptyList()
            _scanProgress.value = 0f

            // Start background discovery (mDNS/SSDP)
            launch { 
                repository.discoverMDNS().collect { updateHost(it) }
            }
            launch {
                repository.discoverSSDP().collect { updateHost(it) }
            }
            
            // Subnet Scan
            val localIp = repository.getLocalIp()
            if (localIp != null) {
                val subnet = localIp.substringBeforeLast(".")
                repository.scanSubnet(subnet) { progress ->
                    _scanProgress.value = progress
                }
            }

            // Listen for newly discovered hosts from the repository
            launch {
                repository.discoveredHost.collect { updateHost(it) }
            }

            // Wait a bit for background tasks to finish or just time them out
            delay(5000)
            _isScanning.value = false
        }
    }

    private fun updateHost(newHost: Host) {
        synchronized(this) {
            val currentList = _hosts.value.toMutableList()
            val index = currentList.indexOfFirst { it.ip == newHost.ip }
            
            if (index != -1) {
                val existing = currentList[index]
                currentList[index] = existing.copy(
                    hostname = newHost.hostname ?: existing.hostname,
                    mac = newHost.mac ?: existing.mac,
                    vendor = newHost.vendor ?: existing.vendor,
                    os = newHost.os ?: existing.os,
                    services = (existing.services + newHost.services).distinct(),
                    openPorts = (existing.openPorts + newHost.openPorts).distinct().sorted()
                )
            } else {
                currentList.add(newHost)
            }
            
            _hosts.value = currentList.sortedBy { 
                it.ip.substringAfterLast(".").toIntOrNull() ?: 0 
            }
        }
    }

    fun performDetailedScan(host: Host) {
        viewModelScope.launch {
            _hosts.update { list ->
                list.map { if (it.ip == host.ip) it.copy(isDetailedScanning = true, detailedScanProgress = 0f) else it }
            }

            val commonPorts = mapOf(
                21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP",
                53 to "DNS", 80 to "HTTP", 110 to "POP3", 143 to "IMAP",
                443 to "HTTPS", 445 to "SMB", 3306 to "MySQL", 3389 to "RDP",
                5432 to "PostgreSQL", 5900 to "VNC", 6379 to "Redis", 
                8000 to "HTTP-Alt", 8080 to "HTTP-Proxy", 9000 to "Portainer",
            )

            val detailedResults = mutableListOf<ServiceInfo>()
            var completed = 0
            
            withContext(Dispatchers.IO) {
                commonPorts.keys.forEach { port ->
                    val hint = repository.getServiceHint(host.ip, port)
                    if (hint != null) {
                        synchronized(detailedResults) {
                            detailedResults.add(ServiceInfo(port, commonPorts[port] ?: "Unknown", hint.banner, hint.version))
                        }
                        if (hint.osHint != null) {
                            _hosts.update { list -> list.map { if (it.ip == host.ip) it.copy(os = hint.osHint) else it } }
                        }
                    }
                    completed++
                    _hosts.update { list -> 
                        list.map { if (it.ip == host.ip) it.copy(detailedScanProgress = completed.toFloat() / commonPorts.size) else it }
                    }
                }
            }

            _hosts.update { list ->
                list.map {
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
}
