package io.github.soddentrough.netskan.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.model.NetworkInfo
import io.github.soddentrough.netskan.model.ServiceInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

enum class ExportFormat(val extension: String, val mimeType: String, val title: String) {
    MARKDOWN("md", "text/markdown", "NetSkan Audit Report (Markdown)"),
    JSON("json", "application/json", "NetSkan Inventory Data (JSON)"),
    CSV("csv", "text/csv", "NetSkan Spreadsheet (CSV)")
}

@Serializable
data class AuditReportDto(
    val generatedAtIso: String,
    val networkName: String,
    val interfaceName: String?,
    val subnetCidr: String,
    val usableHostCount: Long,
    val gatewayIp: String?,
    val totalHosts: Int,
    val onlineHosts: Int,
    val hosts: List<HostExportDto>
)

@Serializable
data class HostExportDto(
    val ip: String,
    val allIps: List<String>,
    val ipv6Addresses: List<String>,
    val hostname: String?,
    val category: String,
    val vendor: String?,
    val model: String?,
    val os: String?,
    val mac: String?,
    val isRandomizedMac: Boolean,
    val isReachable: Boolean,
    val isPinned: Boolean,
    val latencyMs: Float?,
    val openPorts: List<Int>,
    val discoveryServices: List<String>,
    val inspectedServices: List<ServiceInfo>,
    val securityBadges: List<String>,
    val notes: String?
)

object ExportFormatter {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    private fun escapeMd(text: String?): String =
        text?.replace("|", "\\|")?.replace("\n", " ")?.replace("\r", "")?.ifBlank { "-" } ?: "-"

    private fun escapeCsv(text: String?): String {
        val raw = text ?: ""
        return "\"${raw.replace("\"", "\"\"")}\""
    }

    fun generateMarkdown(net: NetworkInfo?, hostList: List<Host>, timestampIso: String = Instant.now().toString()): String {
        val sb = StringBuilder()
        sb.append("# NetSkan Network Audit Report\n\n")
        sb.append("- **Generated:** $timestampIso\n")
        sb.append("- **Network:** ${escapeMd(net?.displayName ?: "Unknown")} (${escapeMd(net?.interfaceName ?: "N/A")})\n")
        sb.append("- **Subnet:** ${net?.cidrDisplay ?: "N/A"} (${net?.usableHostCount ?: 0} usable addresses)\n")
        sb.append("- **Gateway:** ${net?.gatewayIp ?: "N/A"}\n")
        sb.append("- **Hosts:** ${hostList.count { it.isReachable }} online / ${hostList.size} recorded\n\n")

        sb.append("| Status | IP Address | Hostname | Category | Vendor / Model | OS | MAC Address | Latency | Open Ports | Services & TLS | Security Alerts | Notes |\n")
        sb.append("| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n")

        for (h in hostList) {
            val status = if (h.isReachable) "ONLINE" else "OFFLINE"
            val ports = if (h.openPorts.isEmpty()) "-" else h.openPorts.joinToString(", ")
            val srv = if (h.detailedServices.isNotEmpty()) {
                h.detailedServices.joinToString("; ") { s ->
                    buildString {
                        append("${s.name}:${s.port}")
                        s.version?.let { append(" ($it)") }
                        s.banner?.takeIf { it != "Port Open" }?.let { append(" [${it.take(60)}]") }
                        if (s.tlsVerified == false) append(" [UNTRUSTED-TLS]")
                    }
                }
            } else {
                h.services.joinToString(", ").ifEmpty { "-" }
            }
            val vendorOrModel = listOfNotNull(h.vendor, h.deviceModel).distinct().joinToString(" - ").ifEmpty { "-" }
            val macStr = buildString {
                append(h.effectiveMac ?: "-")
                if (h.isRandomizedMac) append(" (Private)")
            }
            val latencyStr = h.latencyMs?.let { "%.2f ms".format(it) } ?: "-"
            val alertsStr = h.securityBadges.joinToString(", ") { it.label }.ifEmpty { "-" }

            sb.append(
                "| $status | ${escapeMd(h.ip)} | ${escapeMd(h.hostname)} | ${h.deviceCategory.label} | " +
                    "${escapeMd(vendorOrModel)} | ${escapeMd(h.os)} | ${escapeMd(macStr)} | $latencyStr | " +
                    "$ports | ${escapeMd(srv)} | ${escapeMd(alertsStr)} | ${escapeMd(h.customNotes)} |\n"
            )
        }
        return sb.toString()
    }

    fun generateJson(net: NetworkInfo?, hostList: List<Host>, timestampIso: String = Instant.now().toString()): String {
        val dto = AuditReportDto(
            generatedAtIso = timestampIso,
            networkName = net?.displayName ?: "Unknown",
            interfaceName = net?.interfaceName,
            subnetCidr = net?.cidrDisplay ?: "",
            usableHostCount = net?.usableHostCount ?: 0L,
            gatewayIp = net?.gatewayIp,
            totalHosts = hostList.size,
            onlineHosts = hostList.count { it.isReachable },
            hosts = hostList.map { h ->
                HostExportDto(
                    ip = h.ip,
                    allIps = h.allIps,
                    ipv6Addresses = h.ipv6Addresses,
                    hostname = h.hostname,
                    category = h.deviceCategory.name,
                    vendor = h.vendor,
                    model = h.deviceModel,
                    os = h.os,
                    mac = h.effectiveMac,
                    isRandomizedMac = h.isRandomizedMac,
                    isReachable = h.isReachable,
                    isPinned = h.isPinned,
                    latencyMs = h.latencyMs,
                    openPorts = h.openPorts,
                    discoveryServices = h.services,
                    inspectedServices = h.detailedServices,
                    securityBadges = h.securityBadges.map { it.name },
                    notes = h.customNotes
                )
            }
        )
        return prettyJson.encodeToString(dto)
    }

    fun generateCsv(hostList: List<Host>): String {
        val sb = StringBuilder()
        sb.append("Status,IP,AllIPs,Hostname,Category,Vendor,Model,OS,MAC,RandomizedMAC,LatencyMs,OpenPorts,BroadcastServices,InspectedBanners,SecurityAlerts,Notes\n")
        for (h in hostList) {
            val status = if (h.isReachable) "ONLINE" else "OFFLINE"
            val allIps = h.allIps.joinToString(";")
            val ports = h.openPorts.joinToString(";")
            val bcastServices = h.services.joinToString(";")
            val banners = h.detailedServices.joinToString(";") { s ->
                "${s.port}:${s.name}=${s.banner ?: ""}"
            }
            val alerts = h.securityBadges.joinToString(";") { it.label }
            val latency = h.latencyMs?.let { "%.2f".format(it) } ?: ""

            sb.append(
                listOf(
                    escapeCsv(status),
                    escapeCsv(h.ip),
                    escapeCsv(allIps),
                    escapeCsv(h.hostname),
                    escapeCsv(h.deviceCategory.name),
                    escapeCsv(h.vendor),
                    escapeCsv(h.deviceModel),
                    escapeCsv(h.os),
                    escapeCsv(h.effectiveMac),
                    escapeCsv(h.isRandomizedMac.toString()),
                    escapeCsv(latency),
                    escapeCsv(ports),
                    escapeCsv(bcastServices),
                    escapeCsv(banners),
                    escapeCsv(alerts),
                    escapeCsv(h.customNotes)
                ).joinToString(",")
            ).append('\n')
        }
        return sb.toString()
    }

    fun shareExportFile(context: Context, format: ExportFormat, content: String) {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val fileName = "netskan_audit_${System.currentTimeMillis()}.${format.extension}"
        val file = File(exportDir, fileName)
        file.writeText(content, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, format.title)
            putExtra(Intent.EXTRA_TEXT, content)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, format.title)
        context.startActivity(chooser)
    }
}
