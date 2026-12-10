# Android 14 authentication investigation

GitHub-hosted x86_64 Android 14 emulator, diagnostic debug build, no account credentials used. Run https://github.com/Joshbond123/tor-proton-email/actions/runs/48492093880

- Installation, launch, and navigation to sign-in and registration: observed.
- Tor bootstrap: app reported 100% on direct transport. This does not prove process-wide Tor-only routing or ISP invisibility.
- Proton signup-flow initialization: FAILED with HTTP 422, before account creation.
- An independent, unauthenticated diagnostic POST using the app's own `android-mail@1.0.0` version and its Tor HTTP tunnel returned Proton error **5003**: the app version is no longer supported. This is a server-side compatibility rejection; it is not evidence that credentials are incorrect. The archived Proton Rust source indicates new-login and new-signup flows both initialize a new API session, but the version in that archive has not been independently verified as byte-identical to this build's dependency.
- Login, registration completion, 2FA, mailbox and network-leak tests: NOT TESTED. Do not treat navigation to a form as a successful authentication test.
- A safe release requires a genuinely updated, supported Proton integration and confirmation of third-party client compatibility with Proton. Raising the header version alone to impersonate a newer official client would not establish compatibility or fix underlying security issues.
- Existing human-verification WebView interception changes requests into GETs and drops response details, so verification needs a separate correctly routed implementation and test.
- Some Proton Rust source versions contain a fallback async resolver, and WebView paths are not proven to be contained by the proxy. A complete DNS, IP, IPv6 and third-party network capture is required before claiming Tor-only enforcement.
- Direct mode can be identifiable as Tor by a network operator. Transports are not guaranteed undetectable; device/account metadata can still identify users.
