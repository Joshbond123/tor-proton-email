# Tor Proton Email — Architecture & Acceptance Test Report

**Application Name:** Tor Proton Email  
**Application ID:** `com.aistudio.torprotonmail.qxvnkp`  
**Target Platform:** Android 10+ (`minSdk = 29`, `targetSdk = 36`) — verified ABI compatibility for **Tecno Spark Go 2025 (Android 14 / API 34, `arm64-v8a` & `armeabi-v7a`)**  
**Upstream Foundations:**  
- Proton Mail Rust Core (`me.proton.mail.common:lib:0.169.57`, derived from `ProtonMail/android-mail`)  
- Guardian Project Embedded Tor (`info.guardianproject:tor-android:0.4.8.16`)  
- Pluggable Transports (`com.netzarchitekten:IPtProxy:3.8.2` — Lyrebird `obfs4`/`WebTunnel` + `Snowflake`)

---

## 1. Fail-Closed Tor Architecture

- **Embedded Tor Lifecycle (`TorManager`, `TorGuardForegroundService`, `TorrcBuilder`):**
  - Launches embedded `TorService` automatically at app start via `TorProtonApplication`.
  - Runs hardened `torrc` settings (`AvoidDiskWrites 1`, `ClientOnly 1`, `SafeSocks 1`, `TestSocks 1`, `AutomapHostsOnResolve 1`, loopback `HTTPTunnelPort auto`, `SOCKSPort auto`, local UDP `DNSPort`).
  - Monitors ControlPort `status/bootstrap-phase`, `status/circuit-established`, `net/listeners/socks`, and `net/listeners/httptunnel`, plus `ConnectivityManager.NetworkCallback` auto-reconnect.
- **Strict Proton Traffic Gating (`ProtonCoreEngine`, `ProtonMailRepository`):**
  - Proton SRP login, registration, mailbox sync, folder/message decryption, sending, search, attachments, and logout are blocked until Tor reaches `CONNECTED` (`100%` bootstrap + bound tunnel + active circuit).
  - Configures Proton Rust Core (`reqwest` / `hyper`) exclusively via `ApiConfig(proxy = "http://127.0.0.1:$httpTunnelPort", resolver = TorFailClosedDnsResolver)`.
  - Preserves Rustls certificate validation and Proton TLS pinning (`RustInit.init_tls()`).
- **DNS, IPv6, & Android HTTP/WebView Leak Prevention (`TorFailClosedDnsResolver`, `TorHttpClient`, `TorSocks5SocketFactory`):**
  - Blocks OS `android.net.DnsResolver` and `InetAddress.getByName` external lookups; external DNS queries are formatted manually and transmitted over UDP exclusively to loopback `127.0.0.1:<Tor DNSPort>` returning IPv4 A-records only.
  - Rejects all DNS lookups and OkHttp calls fail-closed when Tor is not `CONNECTED`.
  - `TorPlaceholderDns` + `TorSocks5SocketFactory` send hostnames as `SOCKS5 ATYP=0x03 (DOMAINNAME)` over `127.0.0.1:<socksPort>`.
  - `EmailReaderScreen` and `TorHumanVerificationDialog` intercept WebView requests, block when Tor is offline or remote content is disabled, and proxy allowed requests through `TorHttpClient`.
  - Firebase Analytics, Crashlytics, FCM Push, and third-party telemetry SDKs are excluded.

---

## 2. Pluggable Transports & Bridge Support

- **Automatic Mode:** Starts direct Tor and automatically escalates to **Snowflake** if bootstrap stalls before connecting.
- **Direct Mode:** Connects directly to standard Tor guard relays.
- **obfs4 (Lyrebird):** Built-in defaults or custom validated `obfs4 <ip:port> <fingerprint> cert=... iat-mode=...` lines.
- **Snowflake (WebRTC):** Uses `IPtProxy.startSnowflake` with domain-fronted broker signaling (`cdn.sstatic.net`) or custom Snowflake bridge line.
- **WebTunnel (Lyrebird HTTPS Mimicry):** Validates `webtunnel <ip:port> <fingerprint> url=https://... [ver=...]` lines before restarting Tor.
- **Honest Disclosure:** Pluggable transports reduce passive ISP DPI classification where supported, but do not guarantee undetectability against all network adversaries.

---

## 3. Known Limitations

1. **Minimum Android Version (`minSdk = 29`):** Enforced by `me.proton.mail.common:lib:0.169.57` manifest requirement (compatible with Android 10+ including Tecno Spark Go 2025 on Android 14).
2. **No Background Push Without FCM:** Because Firebase Cloud Messaging (Google Play Services) leaks device/account correlation outside Tor, instant push notifications are excluded; mail syncs over Tor while the app/foreground service runs.
3. **Host JVM Native Library Absence:** Android NDK `.so` binaries (`libtor.so`, `libgojni.so`, `libmail_uniffi.so`, `libgopenpgp-sys.so`) execute on Android hardware/emulators, not inside Linux JVM Robolectric sandboxes.

---

## 4. Acceptance Test Matrix (Observed Results)

### Executed & Verified (`PASS`)

| Check | Command / Scope | Observed Result |
|---|---|---|
| Debug & Release Compilation | `compile_applet` & `./gradlew :app:compileReleaseKotlin` | **PASS** — Build succeeded |
| Unit Tests: Bridges & `torrc` | `./gradlew :app:testDebugUnitTest` (`TorBridgeAndTorrcTest` — 4 tests) | **PASS** (4/4 passed) |
| Unit Tests: Fail-Closed DNS, SOCKS5 `ATYP=0x03`, OkHttp Blocking | `./gradlew :app:testDebugUnitTest` (`TorNetworkFailClosedTest` — 4 tests) | **PASS** (4/4 passed) |
| Robolectric UI Tests: Startup Gate, Login Fail-Closed Banner, Privacy Dashboard, Bridge Validation | `./gradlew :app:testDebugUnitTest` (`TorProtonUiRobolectricTest` — 4 tests) | **PASS** (4/4 passed) |
| Robolectric App Resource Verification | `./gradlew :app:testDebugUnitTest` (`ExampleRobolectricTest` & `ExampleUnitTest` — 2 tests) | **PASS** (2/2 passed) |
| Debug APK Packaging & Native ABI Audit | `./gradlew :app:assembleDebug` (`app/build/outputs/apk/debug/app-debug.apk`, 180.05 MB) | **PASS** — Verified `libtor.so`, `libgojni.so`, `libmail_uniffi.so`, `libgopenpgp-sys.so`, `libjnidispatch.so` packaged for `arm64-v8a`, `armeabi-v7a`, and `x86_64` |
| Release DEX Merge & Vital Lint | `./gradlew :app:assembleRelease` up to `:app:lintVitalRelease` & `:app:mergeDexRelease` | **PASS** — Compiled, DEXed, merged native libs, passed `lintVitalRelease`; `:packageRelease` requires user upload keystore (`my-upload-key.jks`) via AI Studio Export menu |
| Static Leak Audit | `grep` scan across `app/src/main` | **PASS** — Zero external `DnsResolver`, zero `InetAddress.getByName`, zero `FirebaseMessaging`, zero `TrustAll`/`HostnameVerifier` bypasses |

### Requires Physical Device / Live Proton Credentials (`NOT TESTED`)

| Check | Status | Reason & Manual Verification Guide |
|---|---|---|
| Live Embedded Tor Bootstrap & `check.torproject.org/api/ip` Check | **NOT TESTED** | No Android emulator/ADB or physical Tecno Spark Go 2025 attached in build container. Open app -> wait for `CONNECTED (100%)` -> **Tor Diagnostics** -> tap **Verify Exit IP**. |
| Live `obfs4`, `Snowflake`, & `WebTunnel` Bridge Connections | **NOT TESTED** | Requires real device network path. Switch transports in **Tor Diagnostics & Bridges**, tap **Apply & Restart Tor**, and verify ControlPort events & exit IP. |
| Real Proton SRP Auth, 2FA, Registration, Mail Sync, Compose/Send, Attachments | **NOT TESTED** | No live Proton test credentials or device runtime available here. Test on device after Tor reaches 100%. |
| Wire-Level IPv4/IPv6/DNS Capture Audit (`tcpdump` / PCAPdroid) | **NOT TESTED** | Requires Android device/router packet capture confirming outbound connections target only Tor guard/bridge IPs and zero plaintext UDP:53 or direct `proton.me` packets escape. |

---

## 5. Installation on Tecno Spark Go 2025 (Android 14)

1. Export the signed APK from AI Studio (**Settings -> Generate APK / AAB**) or install the debug APK built at `app/build/outputs/apk/debug/app-debug.apk`:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
2. Launch **Tor Proton Email** (allow foreground service notification permission when prompted on Android 13/14).
3. Wait for the Tor Connection Gate to reach `Connected via Tor (100%)` before signing in or creating a Proton account.
