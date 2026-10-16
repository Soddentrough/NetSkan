package com.example.netskan.discovery

import android.annotation.SuppressLint
import android.net.Network
import com.example.netskan.ServiceHint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class PortServiceInspector {

    companion object {
        private val FTP_VERSION_REGEX = Regex("(?i)ftp.*? (\\d+\\.\\d+\\.[\\w.-]+)")
        private val SSH_VERSION_REGEX = Regex("(?i)ssh-[\\d.]+-([\\w.-]+)")
        private val HTTP_TITLE_REGEX = Regex("<title>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val VERSION_REGEX = Regex("(\\d+\\.\\d+\\.[\\w.-]+)")
        private val CN_REGEX = Regex("CN=([^,]+)")
    }

    suspend fun getServiceHint(
        ip: String,
        port: Int,
        network: Network? = null
    ): ServiceHint? = withContext(Dispatchers.IO) {
        try {
            when (port) {
                21 -> inspectFtp(ip, port, network)
                22 -> inspectSsh(ip, port, network)
                80, 8080, 8000, 9000 -> inspectHttp(ip, port, isHttps = false, network = network)
                443, 8443 -> inspectHttp(ip, port, isHttps = true, network = network)
                else -> inspectGeneric(ip, port, network)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun createSocket(network: Network?): Socket =
        network?.socketFactory?.createSocket() ?: Socket()

    private fun inspectFtp(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 800)
                socket.soTimeout = 800
                val reader = socket.getInputStream().bufferedReader()
                val banner = reader.readLine()
                val version = FTP_VERSION_REGEX.find(banner ?: "")?.groupValues?.get(1)
                ServiceHint(banner?.trim() ?: "FTP Server", version)
            }
        } catch (_: Exception) { null }
    }

    private fun inspectSsh(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 800)
                socket.soTimeout = 800
                val reader = socket.getInputStream().bufferedReader()
                val banner = reader.readLine()
                val version = SSH_VERSION_REGEX.find(banner ?: "")?.groupValues?.get(1)
                val os = when {
                    banner?.contains("Fedora", ignoreCase = true) == true -> "Fedora Linux"
                    banner?.contains("Ubuntu", ignoreCase = true) == true -> "Ubuntu Linux"
                    banner?.contains("Debian", ignoreCase = true) == true -> "Debian Linux"
                    banner?.contains("Raspbian", ignoreCase = true) == true -> "Raspberry Pi OS"
                    banner?.contains("FreeBSD", ignoreCase = true) == true -> "FreeBSD"
                    banner?.contains("Windows", ignoreCase = true) == true -> "Windows"
                    banner?.contains("OpenSSH", ignoreCase = true) == true -> "Linux/Unix"
                    else -> null
                }
                ServiceHint(banner?.trim() ?: "SSH Server", version, os)
            }
        } catch (_: Exception) { null }
    }

    private fun inspectHttp(ip: String, port: Int, isHttps: Boolean, network: Network?): ServiceHint? {
        var sslSubject: String? = null
        var sslIssuer: String? = null

        return try {
            val socket: Socket = if (isHttps) {
                val trustContext = createInsecureSslContext()
                val rawSocket = createSocket(network)
                rawSocket.connect(InetSocketAddress(ip, port), 1000)
                rawSocket.soTimeout = 1200
                val sslSocket = trustContext.socketFactory.createSocket(rawSocket, ip, port, true) as SSLSocket
                sslSocket.startHandshake()

                val certInfo = extractCertInfoFromSession(sslSocket)
                sslSubject = certInfo.first
                sslIssuer = certInfo.second
                sslSocket
            } else {
                val s = createSocket(network)
                s.connect(InetSocketAddress(ip, port), 800)
                s.soTimeout = 1200
                s
            }

            socket.use { s ->
                val writer = s.getOutputStream()
                writer.write("GET / HTTP/1.1\r\nHost: $ip\r\nUser-Agent: NetSkan/1.0\r\nConnection: close\r\n\r\n".toByteArray())
                writer.flush()

                val reader = s.getInputStream().bufferedReader()
                var serverHeader: String? = null
                val bodyBuilder = StringBuilder()

                var line: String?
                var readingBody = false
                while (reader.readLine().also { line = it } != null) {
                    if (!readingBody) {
                        if (line!!.isEmpty()) {
                            readingBody = true
                        } else if (line!!.startsWith("Server:", ignoreCase = true)) {
                            serverHeader = line!!.substringAfter(":").trim()
                        }
                    } else {
                        bodyBuilder.append(line).append(' ')
                        if (bodyBuilder.length > 4096 || line!!.contains("</title>", ignoreCase = true)) {
                            break
                        }
                    }
                }

                val title = HTTP_TITLE_REGEX.find(bodyBuilder.toString())?.groupValues?.get(1)?.trim()
                val version = VERSION_REGEX.find(serverHeader ?: "")?.groupValues?.get(1) ?: sslIssuer
                val os = when {
                    serverHeader?.contains("Win32", ignoreCase = true) == true ||
                    serverHeader?.contains("Win64", ignoreCase = true) == true ||
                    serverHeader?.contains("Microsoft-IIS", ignoreCase = true) == true -> "Windows"
                    serverHeader?.contains("Fedora", ignoreCase = true) == true -> "Fedora Linux"
                    serverHeader?.contains("Ubuntu", ignoreCase = true) == true -> "Ubuntu Linux"
                    serverHeader?.contains("Debian", ignoreCase = true) == true -> "Debian Linux"
                    else -> null
                }

                val bannerParts = mutableListOf<String>()
                title?.takeIf { it.isNotEmpty() }?.let { bannerParts.add(it) }
                serverHeader?.takeIf { it.isNotEmpty() }?.let { bannerParts.add(it) }
                if (isHttps && sslSubject != null) bannerParts.add("SSL: $sslSubject")

                val banner = bannerParts.joinToString(" | ").ifEmpty {
                    if (isHttps) "Secure Web Server (HTTPS)" else "Web Server"
                }

                ServiceHint(banner, version, os, sslSubject)
            }
        } catch (_: Exception) {
            if (isHttps && (sslSubject != null || sslIssuer != null)) {
                val banner = if (sslSubject != null) "HTTPS ($sslSubject)" else "Secure Web Server (HTTPS)"
                ServiceHint(banner = banner, version = sslIssuer, sslSubject = sslSubject)
            } else null
        }
    }

    private fun inspectGeneric(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 800)
                when (port) {
                    445 -> ServiceHint("Samba/SMB Share", osHint = "Windows/Linux")
                    3389 -> ServiceHint("Windows Remote Desktop", osHint = "Windows")
                    5900 -> ServiceHint("VNC Remote Desktop")
                    3306 -> ServiceHint("MySQL Database")
                    5432 -> ServiceHint("PostgreSQL Database")
                    6379 -> ServiceHint("Redis Cache Server")
                    23 -> ServiceHint("Telnet Service")
                    25 -> ServiceHint("SMTP Mail Server")
                    53 -> ServiceHint("DNS Domain Name Server")
                    110 -> ServiceHint("POP3 Mail Server")
                    143 -> ServiceHint("IMAP Mail Server")
                    else -> ServiceHint("Port Open")
                }
            }
        } catch (_: Exception) { null }
    }

    private fun createInsecureSslContext(): SSLContext {
        @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
        val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(certs: Array<X509Certificate>, authType: String) {}
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(certs: Array<X509Certificate>, authType: String) {}
        })
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, trustAllCerts, SecureRandom())
        return sslContext
    }

    private fun extractCertInfoFromSession(sslSocket: SSLSocket): Pair<String?, String?> {
        return try {
            val certs = sslSocket.session.peerCertificates
            val x509 = certs.firstOrNull() as? X509Certificate ?: return Pair(null, null)

            val subjectDn = x509.subjectX500Principal.name
            val cnMatch = CN_REGEX.find(subjectDn)?.groupValues?.get(1)

            val altNames = try {
                x509.subjectAlternativeNames?.mapNotNull { it.getOrNull(1)?.toString() }?.distinct()?.joinToString(", ")
            } catch (_: Exception) { null }

            val issuerDn = x509.issuerX500Principal.name
            val issuerCn = CN_REGEX.find(issuerDn)?.groupValues?.get(1)

            val subjectSummary = listOfNotNull(cnMatch, altNames?.take(40)).distinct().joinToString(" | ")
            Pair(subjectSummary.ifEmpty { null }, issuerCn)
        } catch (_: Exception) {
            Pair(null, null)
        }
    }

    fun getSslCertificateInfo(ip: String, port: Int, timeoutMs: Int = 1200, network: Network? = null): Pair<String?, String?>? {
        return try {
            val sslContext = createInsecureSslContext()
            createSocket(network).use { rawSocket ->
                rawSocket.connect(InetSocketAddress(ip, port), timeoutMs)
                rawSocket.soTimeout = timeoutMs
                val sslSocket = sslContext.socketFactory.createSocket(rawSocket, ip, port, true) as SSLSocket
                sslSocket.startHandshake()
                extractCertInfoFromSession(sslSocket)
            }
        } catch (_: Exception) { null }
    }
}
