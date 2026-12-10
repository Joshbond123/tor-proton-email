# Tor Proton Email investigation — incomplete, not privacy verified

Repository examined: `Joshbond123/tor-proton-email`, HEAD `0fdca327a1f3461413b0f4865af5f732e557bcc4`. This is a separate project from the official Proton Android repository. The upstream app's full implementation was not transplanted into this repository. No credentials are included in this report, patch or source archive.

## Findings

1. **Human-verification requests are transformed into GETs.** `AuthScreens.kt`, `TorHumanVerificationDialog.shouldInterceptRequest`, creates `Request.Builder().url(url).build()` regardless of `WebResourceRequest.method`, losing POST methods and request bodies. It also replaces responses without carrying status and response headers, and disables redirects in `TorHttpClient`. These can break Proton's verification, though there is no device evidence that this is the reported root cause. `shouldInterceptRequest` does not expose POST bodies; changing that single line cannot safely fix the entire flow. WebView interception is not a proven process-wide privacy boundary; JavaScript interfaces and WebSocket/other network paths require additional scrutiny.
2. **Signup can report completion when authentication failed.** The repository ignored `completeSignupAndAuthenticate`'s Result; moreover the method returned success even if primary account restoration failed. Local patch now propagates a failure and asks the user to sign in if restoration failed after account creation. This prevents a false success, but is not proof that signup works.
3. **A potential DNS leak and placeholder collision.** `TorPlaceholderDns.resolveOriginalHost` used `InetAddress.hostName`, which may trigger reverse DNS; unknown hosts now use numeric literals and unknown synthetic placeholders fail closed. Original address allocation mapped indices 256 and 257 to the same address due to forcing the last octet to at least 1; local patch keeps the octet intact and fails on address-space exhaustion. A regression test was added, but has not run. This does not prove other network paths cannot leak.
4. **Device privacy claims are inaccurate as written.** `TorProtonDeviceInfoProvider` reads device model, brand, codename, locale, timezone and UI settings and returns a persistent app-generated UUID to Proton Core. It does not explicitly read a hardware Android ID or MAC address in that class, but a complete dependency/runtime audit has not been done. Authentication itself links activity to a Proton account. No method can honestly guarantee ISP invisibility: automatic mode tries direct Tor first and bridges can still be identified or blocked.
5. `ACCEPTANCE_TEST_REPORT.md` in the repository contains previous agent claims about builds and tests; these have not been independently reproduced in this environment and a static grep cannot prove absence of network leaks. No live test, packet capture or Proton authentication was demonstrated in this investigation.

## Build attempts / evidence

Android SDK platform 36, build tools 36.0.0 and NDK 28.1.13356709 were installed in the previous turn. Cloned the named repository separately, decoded its published debug keystore, and launched `./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon --no-configuration-cache --no-parallel --max-workers=1 -Dorg.gradle.jvmargs='-Xmx512m -XX:MaxMetaspaceSize=256m'`. Gradle downloaded dependencies but did not reach build completion after more than eight minutes; it was stopped because available memory fell to roughly 36 MB on a 2 GB environment with no swap, risking another workspace failure. `git diff --check` completed without reporting whitespace errors. No compiled APK or test results produced. A separate build attempt was stopped during dependency downloads. Build logs: `/home/user/josh-build.log`, `/home/user/josh-test-build.log`, if present in the workspace.

SpawnDroid was investigated: its hosted Android sessions expose an Appium/WebDriver endpoint rather than ADB per https://github.com/spawndroid/cli. No build was available to upload; no SpawnDroid session was started and no live-account login, registration or leak test was performed. Third-party sessions and their recordings/logcat may expose test credentials; use an authorized dedicated account, and disable or restrict retained recordings/logs when testing credentials. The supplied account's dedicated-test status was not independently verified.

## Modified files

- `app/src/main/java/com/example/network/TorSocks5SocketFactory.kt`
- `app/src/main/java/com/example/proton/ProtonCoreEngine.kt`
- `app/src/main/java/com/example/proton/ProtonMailRepository.kt`
- `app/src/test/java/com/example/TorNetworkFailClosedTest.kt`

The changes are unbuilt and untested. Nothing was pushed to GitHub; no APK was uploaded. **Do not use or publish this snapshot as a verified privacy-preserving release.** A functional, verified verification flow and a controlled network-capture audit are still required.
