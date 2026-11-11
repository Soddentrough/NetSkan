package io.github.soddentrough.netskan.discovery

import android.annotation.SuppressLint
import android.net.Network
import io.github.soddentrough.netskan.model.ServiceHint
import io.github.soddentrough.netskan.util.NetSkanLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.*

/**
 * Active service inspector performing genuine protocol banner grabbing across 20 security/admin ports,
 * single-pass TLS certificate + ALPN + SNI inspection, and explicit verification against Android's
 * system X.509 trust store so self-signed or expired LAN certs are accurately flagged.
 */
class PortServiceInspector {

    companion object {
        val INSPECTED_PORTS: Map<Int, String> = linkedMapOf(
            21 to "FTP",
            22 to "SSH",
            23 to "Telnet",
            25 to "SMTP",
            53 to "DNS",
            80 to "HTTP",
            110 to "POP3",
            143 to "IMAP",
            443 to "HTTPS",
            445 to "SMB",
            631 to "IPP Printing",
            1883 to "MQTT",
            3306 to "MySQL / MariaDB",
            3389 to "RDP",
            5000 to "HTTP / UPnP-DSM",
            5432 to "PostgreSQL",
            5900 to "VNC",
            6379 to "Redis",
            8000 to "HTTP-Alt",
            8080 to "HTTP-Proxy",
            8443 to "HTTPS-Alt",
            9000 to "Portainer / Web"
        )

        private val FTP_VERSION_REGEX = Regex("(?i)ftp.*? (\\d+\\.\\d+[\\w.-]*)")
        private val SSH_VERSION_REGEX = Regex("(?i)ssh-[\\d.]+-([\\w.-]+)")
        private val HTTP_TITLE_REGEX = Regex("<title>\\s*(.*?)\\s*</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val VERSION_REGEX = Regex("(\\d+\\.\\d+[\\w.-]*)")
        private val CN_REGEX = Regex("CN=([^,]+)")
    }

    private val systemTrustManager: X509TrustManager? by lazy {
        runCatching {
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(null as KeyStore?)
            tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        }.getOrNull()
    }

    // Reused lazy SSLContext so we never re-seed SecureRandom on every port scan
    private val probeSslContext: SSLContext by lazy {
        @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
        val captureManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                // Handshake succeeds so LAN/IoT self-signed certs can be inspected;
                // actual trust validity is explicitly evaluated via verifyChainAgainstSystemTrust()!
            }
        }
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(captureManager), SecureRandom())
        }
    }

    suspend fun getServiceHint(
        ip: String,
        port: Int,
        hostname: String? = null,
        network: Network? = null
    ): ServiceHint? = withContext(Dispatchers.IO) {
        try {
            when (port) {
                21 -> inspectLineGreeting(ip, port, network, "FTP Server", FTP_VERSION_REGEX)
                22 -> inspectSsh(ip, port, network)
                23 -> inspectTelnet(ip, port, network)
                25 -> inspectLineGreeting(ip, port, network, "SMTP Mail Server", VERSION_REGEX)
                110 -> inspectLineGreeting(ip, port, network, "POP3 Mail Server", VERSION_REGEX)
                143 -> inspectLineGreeting(ip, port, network, "IMAP Mail Server", VERSION_REGEX)
                80, 631, 5000, 8000, 8080, 9000 -> inspectHttp(ip, port, isHttps = false, hostname = hostname, network = network)
                443, 8443 -> inspectHttp(ip, port, isHttps = true, hostname = hostname, network = network)
                3306 -> inspectMysql(ip, port, network)
                5900 -> inspectVnc(ip, port, network)
                6379 -> inspectRedis(ip, port, network)
                else -> inspectTcpConnectService(ip, port, network)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetSkanLogger.d("PortInspector", "Port $port on $ip probe failed: ${e.message}")
            null
        }
    }

    private fun createSocket(network: Network?): Socket =
        network?.socketFactory?.createSocket() ?: Socket()

    private fun inspectLineGreeting(
        ip: String,
        port: Int,
        network: Network?,
        fallbackLabel: String,
        versionRegex: Regex
    ): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 850)
                socket.soTimeout = 850
                val rawLine = readSingleAsciiLine(socket.getInputStream(), maxBytes = 512)
                val cleanBanner = rawLine?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackLabel
                val version = versionRegex.find(cleanBanner)?.groupValues?.getOrNull(1)
                ServiceHint(banner = cleanBanner, version = version)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspectSsh(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 850)
                socket.soTimeout = 850
                val banner = readSingleAsciiLine(socket.getInputStream(), maxBytes = 256)?.trim()
                val version = SSH_VERSION_REGEX.find(banner ?: "")?.groupValues?.getOrNull(1)
                val os = when {
                    banner?.contains("Fedora", ignoreCase = true) == true -> "Fedora Linux"
                    banner?.contains("Ubuntu", ignoreCase = true) == true -> "Ubuntu Linux"
                    banner?.contains("Debian", ignoreCase = true) == true -> "Debian Linux"
                    banner?.contains("Raspbian", ignoreCase = true) == true -> "Raspberry Pi OS"
                    banner?.contains("FreeBSD", ignoreCase = true) == true -> "FreeBSD"
                    banner?.contains("Windows", ignoreCase = true) == true -> "Windows"
                    banner?.contains("Dropbear", ignoreCase = true) == true -> "Embedded Linux (Dropbear)"
                    banner?.contains("OpenSSH", ignoreCase = true) == true -> "Linux / Unix"
                    else -> null
                }
                ServiceHint(banner = banner?.ifEmpty { "SSH Server" } ?: "SSH Server", version = version, osHint = os)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspectTelnet(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 850)
                socket.soTimeout = 700
                val buf = ByteArray(256)
                val n = runCatching { socket.getInputStream().read(buf) }.getOrDefault(0)
                val printable = buildString {
                    for (i in 0 until n) {
                        val b = buf[i].toInt() and 0xFF
                        if (b in 0x20..0x7E) append(b.toChar())
                    }
                }.trim()
                ServiceHint(
                    banner = printable.ifEmpty { "Telnet Service (Unencrypted Terminal)" },
                    isUnauthenticatedWarning = true
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspectVnc(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 850)
                socket.soTimeout = 800
                val line = readSingleAsciiLine(socket.getInputStream(), maxBytes = 64)?.trim()
                val rfbVer = if (line != null && line.startsWith("RFB", ignoreCase = true)) {
                    line.removePrefix("RFB").trim()
                } else null
                ServiceHint(
                    banner = line?.takeIf { it.isNotEmpty() } ?: "VNC Remote Framebuffer",
                    version = rfbVer
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Reads MySQL / MariaDB Initial Handshake Packet v10 (payload[0] == 0x0A, followed by NUL-terminated server version).
     */
    private fun inspectMysql(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 850)
                socket.soTimeout = 800
                val buf = ByteArray(160)
                val n = runCatching { socket.getInputStream().read(buf) }.getOrDefault(0)
                if (n > 6 && (buf[4].toInt() and 0xFF) == 0x0A) {
                    var end = 5
                    while (end < n && buf[end].toInt() != 0) end++
                    val verStr = String(buf, 5, end - 5, Charsets.UTF_8).trim()
                    val dbProduct = if (verStr.contains("MariaDB", ignoreCase = true)) "MariaDB" else "MySQL"
                    ServiceHint(banner = "$dbProduct Handshake v10 ($verStr)", version = verStr.take(28))
                } else {
                    ServiceHint(banner = "MySQL / MariaDB Port Open")
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Sends RESP `PING` to Redis (6379) to distinguish unauthenticated open Redis (`+PONG`) from protected (`-NOAUTH`).
     */
    private fun inspectRedis(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 850)
                socket.soTimeout = 700
                socket.getOutputStream().apply {
                    write("*1\r\n$4\r\nPING\r\n".encodeToByteArray())
                    flush()
                }
                val reply = readSingleAsciiLine(socket.getInputStream(), maxBytes = 128)?.trim()
                when {
                    reply?.startsWith("+PONG", ignoreCase = true) == true ->
                        ServiceHint(
                            banner = "Redis Server (+PONG — Unauthenticated Access!)",
                            isUnauthenticatedWarning = true
                        )
                    reply?.startsWith("-NOAUTH", ignoreCase = true) == true ->
                        ServiceHint(banner = "Redis Server (Authentication Required)")
                    reply != null && reply.isNotEmpty() ->
                        ServiceHint(banner = "Redis: ${reply.take(80)}")
                    else ->
                        ServiceHint(banner = "Redis Port Open")
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inspectHttp(
        ip: String,
        port: Int,
        isHttps: Boolean,
        hostname: String?,
        network: Network?
    ): ServiceHint? {
        var sslSubject: String? = null
        var sslIssuer: String? = null
        var tlsVerified: Boolean? = null
        var alpn: String? = null

        val validHostHeader = hostname
            ?.takeIf { it.isNotBlank() && !it.contains(' ') && it != "This Device" && it != "Network Gateway" }
            ?: ip

        return try {
            val socket: Socket = if (isHttps) {
                val raw = createSocket(network)
                raw.connect(InetSocketAddress(ip, port), 1000)
                raw.soTimeout = 1300
                val ssl = probeSslContext.socketFactory.createSocket(raw, validHostHeader, port, true) as SSLSocket
                ssl.sslParameters = ssl.sslParameters.apply {
                    applicationProtocols = arrayOf("http/1.1")
                    if (validHostHeader != ip && validHostHeader.all { it.isLetterOrDigit() || it == '.' || it == '-' }) {
                        serverNames = listOf(SNIHostName(validHostHeader))
                    }
                }
                ssl.startHandshake()
                val certDetails = inspectPeerCertificate(ssl)
                sslSubject = certDetails.subject
                sslIssuer = certDetails.issuer
                tlsVerified = certDetails.isTrusted
                alpn = runCatching { ssl.applicationProtocol }.getOrNull()?.takeIf { it.isNotBlank() }
                ssl
            } else {
                createSocket(network).apply {
                    connect(InetSocketAddress(ip, port), 850)
                    soTimeout = 1200
                }
            }

            socket.use { s ->
                val req = "GET / HTTP/1.1\r\n" +
                    "Host: $validHostHeader\r\n" +
                    "User-Agent: NetSkan/2.0\r\n" +
                    "Accept: text/html,*/*\r\n" +
                    "Connection: close\r\n\r\n"
                s.getOutputStream().apply {
                    write(req.encodeToByteArray())
                    flush()
                }

                val reader = s.getInputStream().bufferedReader(Charsets.UTF_8)
                val statusLine = reader.readLine()?.trim()
                var serverHeader: String? = null
                val body = StringBuilder(2048)
                var inBody = false
                var headerCount = 0

                while (true) {
                    val line = reader.readLine() ?: break
                    if (!inBody) {
                        if (line.isEmpty()) {
                            inBody = true
                        } else if (++headerCount <= 64 && line.startsWith("Server:", ignoreCase = true)) {
                            serverHeader = line.substringAfter(':').trim()
                        }
                    } else {
                        body.append(line).append(' ')
                        if (body.length > 4096 || line.contains("</title>", ignoreCase = true)) break
                    }
                }

                val title = HTTP_TITLE_REGEX.find(body)?.groupValues?.getOrNull(1)
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                val version = VERSION_REGEX.find(serverHeader ?: "")?.groupValues?.getOrNull(1)
                val os = detectOsFromHttpServer(serverHeader)

                val statusShort = statusLine?.removePrefix("HTTP/1.1 ")?.removePrefix("HTTP/1.0 ")?.trim()
                val bannerParts = buildList {
                    if (!title.isNullOrEmpty()) add(title)
                    if (!serverHeader.isNullOrEmpty()) add(serverHeader)
                    if (title.isNullOrEmpty() && !statusShort.isNullOrEmpty()) add("HTTP $statusShort")
                }

                val banner = bannerParts.joinToString(" | ").ifEmpty {
                    if (isHttps) "HTTPS Server" else "HTTP Server"
                }

                ServiceHint(
                    banner = banner,
                    version = version,
                    osHint = os,
                    sslSubject = sslSubject,
                    sslIssuer = sslIssuer,
                    tlsVerified = tlsVerified,
                    alpnProtocol = alpn
                )
            }
        } catch (_: Exception) {
            if (isHttps && (sslSubject != null || sslIssuer != null)) {
                ServiceHint(
                    banner = "TLS Endpoint",
                    sslSubject = sslSubject,
                    sslIssuer = sslIssuer,
                    tlsVerified = tlsVerified,
                    alpnProtocol = alpn
                )
            } else {
                null
            }
        }
    }

    private fun inspectTcpConnectService(ip: String, port: Int, network: Network?): ServiceHint? {
        return try {
            createSocket(network).use { socket ->
                socket.connect(InetSocketAddress(ip, port), 800)
                when (port) {
                    53 -> ServiceHint("DNS Resolver (TCP/53)")
                    445 -> ServiceHint("SMB / CIFS File Share (TCP/445)", osHint = "Windows / Samba")
                    1883 -> ServiceHint("MQTT Broker (Plaintext TCP/1883)")
                    3389 -> ServiceHint("Remote Desktop Protocol (RDP/3389)", osHint = "Windows")
                    5432 -> ServiceHint("PostgreSQL Database (TCP/5432)")
                    else -> ServiceHint("TCP Port $port Open")
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class CertInspection(
        val subject: String?,
        val issuer: String?,
        val isTrusted: Boolean
    )

    private fun inspectPeerCertificate(sslSocket: SSLSocket): CertInspection {
        return try {
            val certs = sslSocket.session.peerCertificates.filterIsInstance<X509Certificate>().toTypedArray()
            val leaf = certs.firstOrNull() ?: return CertInspection(null, null, false)

            val subjectCn = CN_REGEX.find(leaf.subjectX500Principal.name)?.groupValues?.getOrNull(1)
            val sanList = runCatching {
                leaf.subjectAlternativeNames
                    ?.mapNotNull { it.getOrNull(1)?.toString() }
                    ?.distinct()
                    ?.take(3)
                    ?.joinToString(", ")
            }.getOrNull()

            val issuerCn = CN_REGEX.find(leaf.issuerX500Principal.name)?.groupValues?.getOrNull(1)
            val isTrusted = verifyChainAgainstSystemTrust(certs)

            val subjectSummary = listOfNotNull(subjectCn, sanList).distinct().joinToString(" | ").ifEmpty { null }
            CertInspection(subject = subjectSummary, issuer = issuerCn, isTrusted = isTrusted)
        } catch (_: Exception) {
            CertInspection(null, null, false)
        }
    }

    private fun verifyChainAgainstSystemTrust(chain: Array<X509Certificate>): Boolean {
        if (chain.isEmpty()) return false
        return try {
            chain.first().checkValidity()
            val sysTm = systemTrustManager ?: return false
            sysTm.checkServerTrusted(chain, chain.first().publicKey.algorithm.ifEmpty { "RSA" })
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun detectOsFromHttpServer(serverHeader: String?): String? {
        if (serverHeader.isNullOrBlank()) return null
        return when {
            serverHeader.contains("Microsoft-IIS", true) ||
                serverHeader.contains("Win32", true) ||
                serverHeader.contains("Win64", true) -> "Windows"
            serverHeader.contains("Fedora", true) -> "Fedora Linux"
            serverHeader.contains("Ubuntu", true) -> "Ubuntu Linux"
            serverHeader.contains("Debian", true) -> "Debian Linux"
            serverHeader.contains("FreeBSD", true) -> "FreeBSD"
            else -> null
        }
    }

    private fun readSingleAsciiLine(stream: InputStream, maxBytes: Int): String? {
        val sb = StringBuilder(minOf(maxBytes, 128))
        var count = 0
        while (count < maxBytes) {
            val b = stream.read()
            if (b < 0 || b == '\n'.code) break
            if (b != '\r'.code && b in 0x20..0x7E) {
                sb.append(b.toChar())
            }
            count++
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }
}
