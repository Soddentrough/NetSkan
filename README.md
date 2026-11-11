# NetSkan

NetSkan is a local area network (LAN) scanner and security posture auditor for **Android 15–17 (API 35–37)** built with Kotlin, Jetpack Compose, Navigation 3, and non-blocking Java NIO / POSIX sockets.

---

## Core Capabilities

- **Reactive Multi-Interface Monitoring**
  - Continuously observes active interfaces (Wi-Fi with SSID via `ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)`, Ethernet, VPN, and Cellular) without blocking latches.
  - Binds TCP `SocketChannel`s, UDP multicast/unicast sockets, DNS resolvers, and `NsdManager.DiscoveryRequest` listeners directly to the selected `android.net.Network`.
  - Properly requests Android 17 (`targetSdk = 37`) `ACCESS_LOCAL_NETWORK` alongside `NEARBY_WIFI_DEVICES` and `ACCESS_FINE_LOCATION`, displaying clear diagnostic status when permissions are missing.

- **Non-Blocking NIO & Unprivileged ICMP Subnet Sweep**
  - Multiplexes concurrent TCP `OP_CONNECT` probes (`80, 443, 22, 445, 53, 8080, 62078, 5000, 8443`) on a single-thread Java NIO `Selector`, detecting both open ports (`SYN-ACK`) and closed-port `RST` (`ECONNREFUSED`) responses with sub-millisecond `System.nanoTime()` RTTs.
  - Pairs TCP probing with unprivileged `SOCK_DGRAM` `IPPROTO_ICMP` Echo requests (`Os.poll`) bound to the target `Network` so firewalled hosts with zero open TCP ports are still discovered.
  - Uses unsigned 32-bit `Ipv4Address` arithmetic across `/0`–`/32` (including RFC 3021 `/31` point-to-point links).
  - **Transparent Large-Subnet Policy**: Networks up to `/23` (510 usable hosts) scan directly. Networks larger than `/23` (e.g. `/22` = 1,022 hosts or `/16` = 65,534 hosts) never silently truncate; NetSkan prompts the user to choose between a fast **Local `/24` Neighborhood** sweep (around the device's IP + gateway + saved hosts) or a **Full CIDR** sweep.

- **RFC-Compliant Multi-Protocol Discovery**
  - **mDNS / DNS-SD**: Runs `NsdManager` `DiscoveryRequest`s in two 9-type waves (18 service types total across TCP and UDP, including `_matter._tcp`, `_matterc._udp`, `_meshcop._udp`, `_googlecast._tcp`, `_raop._tcp`, `_workstation._tcp`, `_smb._tcp`, and `_ipp._tcp`), capturing dual-stack IPv4/IPv6 addresses, TXT metadata, Avahi/RAOP MAC hints, and IPv6 SLAAC EUI-64 hardware MACs.
  - **SSDP / UPnP**: Sends `ssdp:all` and `upnp:rootdevice` `M-SEARCH` queries over IPv4 multicast and downloads XML device descriptions (bounded to 64 KiB) to extract `<friendlyName>`, `<manufacturer>`, and `<modelName>`.
  - **Reverse DNS, mDNS-QU, & LLMNR**: Queries interface DNS servers (`0x0100`), unicast-response mDNS (`224.0.0.251:5353`, `QCLASS = 0x8001` per RFC 6762 §5.4), and LLMNR (`224.0.0.252:5355`, `Flags = 0x0000` per RFC 4795 §2.1.1), following `CNAME -> PTR` chains and verifying DNS Transaction IDs.
  - **NetBIOS (`NBSTAT`)**: Parses the full RFC 1002 §4.2.18 Node Status name table—distinguishing unique workstation/server names from `WORKGROUP` group entries—and extracts the 6-byte hardware MAC (`Unit ID`) trailer.
  - **Hostname Provenance Priority**: Authoritative `DNS_PTR` and `NETBIOS` hostnames are never overwritten by lower-priority mDNS service instance labels.

- **Full IEEE MA-L OUI Hardware Database & LAA Detection**
  - Ships a binary-packed `oui_db.bin` (`NSD1` format, ~604 KiB) containing **40,425 IEEE MA-L OUI prefixes** and **19,834 vendors** queried via $O(\log N)$ primitive `IntArray` binary search.
  - Detects IEEE 802 Locally Administered (`U/L` bit) randomized private MAC addresses explicitly instead of misreporting them as unknown hardware.

- **Deep Service Banner Grabbing & TLS Trust Verification**
  - Inspects 22 common TCP ports plus any additional open ports discovered during sweeping.
  - Performs real protocol handshakes and banner extraction for HTTP, HTTPS, SSH, FTP, Telnet, SMTP (`25`/`587`), POP3, IMAP, MySQL/MariaDB (binary v10 handshake version parsing), VNC (`RFB`), and Redis (`PING` -> `+PONG` unauthenticated warning vs `-NOAUTH`).
  - Configures TLS **SNI** (`SNIHostName`) and **ALPN** (`h2`, `http/1.1`), extracting X.509 Subject CN/SANs and Issuers while validating trust against Android's system `X509TrustManager` (`CA Trusted` vs `Self-Signed / Untrusted`).

- **Persistent SQLite Inventory, Baseline Drift Alerts, & Offline Wake-on-LAN**
  - Stores per-network device inventories in a local WAL-mode SQLite database (`netskan_inventory.db`), retaining pinned hosts, manual MAC assignments, and asset notes across app restarts so **Wake-on-LAN** works when target machines are powered off.
  - Flags security and baseline drift badges: `New Device`, `Port Drift` (comparing current open TCP ports against saved baseline ports), `MAC Changed`, `Unauth Service`, and `Self-Signed / Expired TLS`.

- **Adaptive UI, GPU Radar HUD, & File Export**
  - Responsive layout using **Navigation 3** (`NavDisplay` with Predictive Back) on compact screens and a synchronized two-pane split view on wide screens (`>= 840dp`).
  - High-contrast Dark and WCAG-compliant Light themes with tabular monospace numerals and a GPU RenderThread-accelerated Polar Topology Radar HUD (`drawWithCache` + `graphicsLayer`).
  - Exports real `.md` (Markdown Audit Report), `.json` (`kotlinx.serialization` `AuditReportDto`), and `.csv` (RFC 4180) files via Android `FileProvider`.

---

## Project Structure

```text
app/src/main/java/io/github/soddentrough/netskan/
├── MainActivity.kt                      # Edge-to-edge host & Android 15–17 runtime permissions
├── ScannerViewModel.kt                  # StateFlows, /23 large-subnet prompt, filters, service scan
├── model/
│   ├── NetworkPrimitives.kt             # Unboxed Ipv4Address, MacAddress, CidrCalculator, NetworkInfo
│   └── HostModels.kt                    # Host, DeviceCategory, HostnameSource, SecurityBadge, ServiceInfo
├── data/
│   ├── OuiDatabase.kt                   # Binary NSD1 reader (40,425 IEEE OUIs) & LAA MAC detector
│   ├── HostMerger.kt                    # Multi-homed/late-MAC merger & baseline drift detector
│   ├── InventoryStore.kt                # SqliteInventoryStore (WAL) & InMemoryInventoryStore
│   ├── ExportFormatter.kt               # Markdown, kotlinx.serialization JSON, CSV & FileProvider export
│   └── NetworkScannerRepository.kt      # ScannerBackend implementation & reactive NetworkCallback
├── discovery/
│   ├── SubnetScanner.kt                 # Single-thread NIO Selector TCP + SOCK_DGRAM ICMP sweeper
│   ├── NameResolutionEngine.kt          # Reverse DNS, mDNS-QU, LLMNR & NetBIOS NBSTAT resolver
│   ├── MdnsDiscoveryEngine.kt           # Two-wave NsdManager DiscoveryRequest + EUI-64 MAC engine
│   ├── SsdpDiscoveryEngine.kt           # UPnP M-SEARCH & bounded 64 KiB XML description parser
│   ├── PortServiceInspector.kt          # Protocol banner grabber + SNI/ALPN & X509TrustManager verifier
│   └── WakeOnLanManager.kt              # Directed subnet + broadcast UDP magic packet sender
├── util/
│   ├── ProtocolParsers.kt               # Pure RFC packet builders & response parsers
│   └── NetSkanLogger.kt                 # Unit-test-safe structured logger
└── ui/
    ├── icons/NetSkanSymbols.kt          # Zero-dependency Material Symbols vector icons
    ├── theme/                           # Dark & Light Cyberpunk palettes and tabular typography
    ├── components/                      # TopologyRadarHud, HostItem, ServiceCard, Dialogs
    └── screens/                         # NetSkanApp (Nav3 + Adaptive 2-pane), MainScreen, HostDetailScreen
```

---

## Building & Testing

Requirements: **JDK 21** and **Android SDK Platform 37**.

```bash
# Run JVM unit tests (unsigned IPv4, CIDR /31../16, 40k OUI DB, DNS/LLMNR/mDNS/NBSTAT, Merger, ViewModel)
./gradlew testDebugUnitTest

# Run Android Lint static analysis
./gradlew lintDebug

# Build minified R8 release APK
./gradlew assembleRelease
```

---

## Permissions

- `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` / `CHANGE_WIFI_MULTICAST_STATE`: Required for LAN socket probing and mDNS/SSDP multicast reception.
- `ACCESS_LOCAL_NETWORK` (Android 17 / API 37+): Required by Android 17 to communicate with local LAN addresses.
- `NEARBY_WIFI_DEVICES` & `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`: Used by Android's `ConnectivityManager` / `WifiInfo` to disclose the connected Wi-Fi SSID label (LAN scanning still functions by IP/interface if Location is declined).

---

## License

For authorized network administration, security auditing, and educational use.
