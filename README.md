# NetSentinel

A network monitor and firewall for Android in the spirit of GlassWire and Little Snitch. It shows which apps use the network, lets you block or allow them per network type or per domain, and alerts you when something changes. It needs no root: everything runs on the phone through a local `VpnService`. There's no server, and your traffic never leaves the device through NetSentinel.

- **Min SDK** 29 (Android 10) · **Target SDK** 35
- Kotlin · Jetpack Compose · Material 3 · Room · Coroutines · WorkManager

## Features

### Real-time monitoring
- Live download/upload speed in a persistent notification, with the speed drawn as the status-bar icon
- Smooth live graph (last 5 minutes, 1 hour or 24 hours). Tap any point to see which apps were using the network at that moment.
- Per-app live speed and "using the network now" list
- Live connections grouped by app: host, port, protocol, duration, bytes, TLS lock icon and tracker badges
- DNS log of every lookup each app makes
- Current network type: Wi-Fi name, mobile, roaming, metered

### Usage statistics
- Per-app usage for today, 7 days, 30 days or the billing cycle, using Android's `NetworkStatsManager` with Usage Access
- Wi-Fi vs mobile, foreground vs background, download vs upload
- Stacked daily bar chart. Tap a day to see that day's apps.
- Usage per Wi-Fi network (SSID)
- Mobile data plan: allowance, cycle start day, warning threshold, projection, days left, and an optional automatic block at the limit
- Works without Usage Access too, from NetSentinel's own measurements

### Firewall
- Per-app blocking for Wi-Fi, mobile data and roaming separately
- **Little Snitch–style prompts:** new apps can be set to *Allow*, *Ask* or *Block*. *Ask* holds the connection and shows a heads-up prompt with Allow, Block, 15 minutes, Wi-Fi only and "not while the screen is off" choices. The app's SYN retransmission picks up your decision.
- Per-domain, per-IP, IP range (CIDR), port and country rules, for one app or all apps, limited to Wi-Fi or mobile, with optional expiry
- Lockdown mode: only allowed apps can connect
- Block while the screen is off, per app or for all apps
- Temporary access (15 minutes or 1 hour)
- Block newly installed apps until you approve them
- Bypass the firewall for specific apps (VoIP, banking)
- Per-app download speed limits
- Profiles (Default, Strict, Travel, plus your own) that switch automatically by Wi-Fi network
- Rules apply immediately: open connections are re-checked and reset when a new rule blocks them.
- Optional QUIC blocking, so apps fall back to TCP, where host names are visible
- Rule import and export

### Privacy & security
- Domain blocklists for trackers, ads, and malware/phishing: a curated built-in list, plus downloadable lists such as Hagezi, StevenBlack, URLhaus and Phishing Army, or your own URL
- Encrypted DNS over HTTPS via Cloudflare, Google, Quad9, AdGuard, Mullvad or a custom provider
- TLS SNI and HTTP Host inspection to name connections, without decrypting them
- Unencrypted (plain HTTP) traffic detection and alerts
- A privacy score for each app, based on trackers, unencrypted traffic and countries contacted
- IP geolocation (opt-in) with a dot-matrix world map of where data goes, plus country blocking
- Unsecured Wi-Fi warnings, and evil-twin detection: a known network that changes its security type
- DNS server change alerts

### Alerts
New app online, app contacting a new server, data plan thresholds, hourly usage spikes, heavy background use, new Wi-Fi network, roaming, unsafe Wi-Fi, new device on your Wi-Fi, and unencrypted traffic. All alerts are kept in an inbox. Quiet hours are supported.

### Network tools
Speed test (latency, jitter, download, upload against Cloudflare), ping, traceroute, DNS lookup (any record type, compared across servers), WHOIS, port scanner, public IP and ISP info with a DNS privacy check, and Wi-Fi details (signal, band, channel, security, known networks).

### Devices on your network
Scans the Wi-Fi subnet and guesses device types (router, phone, TV or Chromecast, camera, printer, NAS, computer) from open services. Scans repeat every 30 minutes and alert when a new device appears. You can rename devices.

### Everything else
- Home-screen widgets for live speed and a firewall toggle
- Quick Settings tiles for the firewall and lockdown mode
- Always-on VPN support and start on boot
- App lock with fingerprint or screen lock
- A remote dashboard: a token-protected web page served on your LAN, so you can watch the phone's stats from a computer
- Weekly report notification
- Backup and restore (JSON); export connections, DNS and usage as CSV
- Packet capture to a PCAP file that opens in Wireshark
- SOCKS5 proxy chaining, to use the firewall together with a proxy or VPN provider
- Material You or a custom dark and light theme, and edge-to-edge layout
- Guided onboarding that explains each permission

## How it works

```
 apps ──► tun (VpnService) ──► Forwarder ──► RuleEngine ──► protected socket ──► internet
                                  │   ▲            │
                                  │   └─ DNS cache ◄┘ (IP → host from intercepted DNS)
                                  └─► ConnectionLogger ─► Room DB ─► UI / alerts
```

- **`vpn/Forwarder.kt`** is a userspace TCP/UDP stack. It ends each app flow locally, runs it through the rule engine, and opens a matching `protect()`ed socket. TCP gets a small state machine (handshake, windowing, retransmission, FIN/RST). UDP is relayed per flow. DNS is intercepted to log and filter queries, optionally over DoH.
- **`vpn/RuleEngine.kt`** decides each connection from in-memory snapshots (app rules, domain rules, blocklists, network state, screen state), so the packet path never touches the database.
- **`monitor/TrafficMonitor.kt`** samples `TrafficStats` every second. It subtracts bytes that passed through the tun device, so VPN traffic isn't counted twice.
- **`data/UsageRepository.kt`** wraps `NetworkStatsManager` for the per-app history.

## Building

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

The tests cover the packet engine (checksums, TCP/UDP round trips, DNS and SNI parsing) and render the screenshots in `screenshots/` with Robolectric and Roborazzi.

## Continuous integration

`.github/workflows/android.yml` runs on every push to `main`, on pull requests and on demand. It runs the tests, builds debug and release APKs plus a release App Bundle (`.aab`, the format Google Play requires), and uploads them as workflow artifacts. To release, push a version tag, for example:

```bash
git tag v1.0.1
git push origin v1.0.1
```

The workflow builds that version and creates the GitHub release with the APKs and the AAB attached. Release notes come from `.github/release-notes/<tag>.md` if that file exists; otherwise GitHub generates them. Publishing a release from the GitHub website also works: the workflow then attaches the APK to it.

To sign releases with your own key instead of the debug key, add these repository secrets: `NS_KEYSTORE_BASE64` (the keystore file, base64-encoded), `NS_KEYSTORE_PASSWORD`, `NS_KEY_ALIAS` and `NS_KEY_PASSWORD`.

## Known limitations

- **ICMP** (ping from other apps) can't be forwarded without root, so it doesn't work while the firewall is on. NetSentinel's own tools still work, because NetSentinel is excluded from its own VPN.
- **One VPN at a time** is an Android restriction. To combine the firewall with another VPN, use the SOCKS5 chaining option. WireGuard chaining isn't built in.
- **MAC addresses and vendors** of network devices are hidden from apps on Android 10+, so devices are identified by IP, host name and open services. ARP-spoofing detection isn't possible for the same reason.
- **HTTPS decryption** isn't done, by design. Host names come from DNS and the TLS SNI.
- **Root/iptables mode** isn't implemented. The firewall always uses the local VPN.
- The remote dashboard is LAN-only, and there's no cloud account or multi-device sync.
- IP geolocation is opt-in and sends server IP addresses (not your traffic) to `ipwho.is`, falling back to `ipinfo.io`.
- Google Play restricts `QUERY_ALL_PACKAGES`, so publishing there would need a declaration.
