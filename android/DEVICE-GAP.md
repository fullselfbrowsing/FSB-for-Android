# Device gap

adb is not on PATH. The platform-tools binary at `~/Library/Android/sdk/platform-tools/adb` started and listed no emulator or device in state device.

The cross-app sequence is launcher, then a messaging app, then calendar.
status: not-run
The demo was not run.

Package presence was not checked. `pm list packages` is not a completed task. No emulator was started.

google-services.json is absent. FCM is not configured. A missing Firebase app is a visible notification, not a wake. The cross-app task was not run.

On 2026-12-11, SDK platform-tools ADB again listed zero devices. Pairing, biometric fills, live triggers, replay, and the signed APK installation were exercised with automated tests and harnesses where possible. No Pixel, Samsung, or logged-in third-party app was available for on-device acceptance. No Fly deployment was performed.
