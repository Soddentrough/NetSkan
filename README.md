# NetSkan 📡

NetSkan is a high-performance, modular network scanner for Android 15+ (API 35+) designed with a vibrant **Cyberpunk / Cyber-Security** aesthetic. It provides rapid local network discovery, intelligent device classification, deep service probing with banner grabbing, and network utility tools.

---

## ✨ Features

- 🌐 **Multi-Interface Support**:
  - Automatically identifies active networks: Wi-Fi (with SSID via `NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)`), Ethernet, VPN, and Mobile data.
  - Interactive interface switcher that binds sockets, UDP broadcasts, and DNS queries directly to the selected `android.net.Network`.

- ⚡ **Optimized Subnet Sweep**:
  - Parallel socket probing on common candidate ports (`80, 443, 22, 445, 53, 8080`) combined with TCP `RST` (`ECONNREFUSED`) detection and ICMP/Echo reachability so firewalled hosts with zero open ports are still reliably discovered.
  - 32-bit IPv4 integer sorting and exact CIDR network/broadcast calculation across `/24`, `/22`, `/16`, or `/30` subnet masks.

- 📡 **Multi-Protocol Discovery**:
  - **mDNS (Multicast DNS)**: Uses Android's modern `NsdManager.registerServiceInfoCallback` API for concurrent resolution across 15 service types, extracting device models, TXT MAC hints, and IPv6 SLAAC EUI-64 hardware MAC addresses.
  - **SSDP / UPnP**: Asynchronously downloads and parses XML device descriptions (`LOCATION: http://...`) in parallel without blocking the UDP receive loop to extract `<friendlyName>`, `<manufacturer>`, and `<modelName>`.
  - **NetBIOS (`NBSTAT`)**: Queries UDP port 137 to resolve Windows/Samba hostnames and extracts the 6-byte hardware MAC address (`Unit ID`) from the response trailer—even on Android 10+.
  - **Reverse DNS**: Sends asynchronous PTR queries directly to interface DNS resolvers, mDNS (`224.0.0.251:5353`), and LLMNR (`224.0.0.252:5355`).

- 🏷️ **Smart Device Classification**:
  - Automatically classifies devices into **Router**, **Desktop**, **Laptop**, **Mobile**, **Smart TV**, **Audio**, **Printer**, **NAS**, **IoT**, or **Server**, dynamically updating classifications as service banners and OS hints arrive.

- 🔍 **Deep Service Inspection & Banner Grabbing**:
  - Probes 19 common security and service ports (HTTP, HTTPS, SSH, FTP, SMB, Telnet, RDP, VNC, MySQL, PostgreSQL, Redis, etc.).
  - **Web & Single-Pass TLS Inspection**: Extracts page `<title>` tags, `Server` headers, and X.509 SSL certificate Subject Common Names (CN), Subject Alternative Names (SAN), and Issuers in a single TLS handshake.

- ⚡ **Wake-on-LAN (WOL) & Device Notes**:
  - Directed subnet broadcast delivery (UDP ports 9 & 7) using exact CIDR broadcast calculation.
  - **Manual MAC Assignment & Custom Notes**: Assign MAC addresses (unlocking WOL and OUI vendor lookup when `/proc/net/arp` is restricted) and attach custom asset notes to any host.

- 📊 **Multi-Format Export**:
  - One-tap sharing to properly escaped Markdown Audit Reports, JSON data files, or CSV spreadsheets.

- 🎨 **Cyberpunk UI**:
  - High-contrast neon Cyan, Purple, and Green palette with customized Material 3 components.
  - Fully compatible Dark and Light modes with a smooth rotating Radar Sweep animation during active scans.

---

## 🛠️ Architecture

NetSkan is structured into modular components:

```
com.example.netskan/
├── Host.kt                          # Data models and DeviceCategory heuristics
├── OuiDatabase.kt                   # IEEE OUI hardware vendor database
├── NetworkScannerRepository.kt      # Network capability & discovery orchestrator
├── ScannerViewModel.kt              # UI StateFlows, filter logic, and export generators
├── discovery/
│   ├── SubnetScanner.kt             # Parallel subnet sweeper with TCP RST & ICMP liveness
│   ├── MdnsDiscoveryEngine.kt       # Concurrent NsdManager ServiceInfoCallback & EUI-64 parser
│   ├── SsdpDiscoveryEngine.kt       # Parallel UPnP SSDP multicast & XML description fetcher
│   ├── PortServiceInspector.kt      # Deep socket banner grabber & single-pass TLS inspector
│   └── WakeOnLanManager.kt          # Directed subnet magic packet broadcaster
└── ui/
    ├── screens/
    │   ├── MainScreen.kt            # TopAppBar, network bar, filter row, host list
    │   └── HostDetailScreen.kt      # Device details, ping test, WOL, notes, service cards
    ├── components/
    │   ├── HostItem.kt              # Category icons, host status, and host cards
    │   ├── ServiceCard.kt           # Service banners and protocol action launchers
    │   ├── ManualMacDialog.kt       # MAC editor for Android 10+ privacy workaround
    │   └── RadarSweep.kt            # Animated radar sweep canvas
    └── theme/                       # Material 3 Color, Theme, and Typography
```

---

## 🚀 Getting Started

1. Clone the repository.
2. Open in **Android Studio**.
3. Build and run on an Android device or emulator (**minSdk 35, targetSdk 37, Java 21**).
4. Grant Location & Nearby Wi-Fi Devices permissions when prompted to display the Wi-Fi SSID.

---

## 📝 License

This project is for personal network security tasks and educational purposes.
