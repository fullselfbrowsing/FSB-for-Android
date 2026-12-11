# Device gap

adb is not on PATH. The platform-tools binary at `~/Library/Android/sdk/platform-tools/adb` started and listed no emulator or device in state device.

The cross-app sequence is launcher, then a messaging app, then calendar.
status: not-run
The demo was not run.

Package presence was not checked. `pm list packages` is not a completed task. No emulator was started.

google-services.json is absent. FCM is not configured. A missing Firebase app is a visible notification, not a wake. The cross-app task was not run.

On 2026-12-11, SDK platform-tools ADB again listed zero devices. Pairing, biometric fills, live triggers, replay, and the signed APK installation were exercised with automated tests and harnesses where possible. No Pixel, Samsung, or logged-in third-party app was available for on-device acceptance. No Fly deployment was performed.

On 2026-12-11, after the Wi-Fi pairing work, SDK platform-tools ADB listed zero devices again. Wi-Fi pairing, the pinned reconnect after a server restart, and refusal of an altered fingerprint were not run on a phone. No emulator was started and the app was not installed or launched. The automated cover is `lan-tls.test.ts`, `lan-listener.test.ts`, `lan-start.test.ts`, `pair-qr.test.ts`, and `install-phone.test.ts` in `vendor/fsb/mcp/test`, the Android `PairingPayloadTest`, `PinnedTlsTest`, `BridgeClientTest`, and `ConsentShellTest`, and `scripts/check-lan-interop.mjs`, which ran the phone's Kotlin bridge client on the desktop JVM against the real listener on this computer's private address: a wrong fingerprint was refused, the right one paired, the client reconnected with its stored secret and fingerprint, and it answered a request from the server.

Not covered without a phone: Android's own TLS stack reading the server's certificate, the camera reading the denser Wi-Fi code from a terminal, the consent and failure wording on a screen, the computer's firewall prompt, and an access point between two real devices. The signed release candidate in `.context/release/` was built before this work and does not contain it. A debug APK was assembled from the current source and not installed.
