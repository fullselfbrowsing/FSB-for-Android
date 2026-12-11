# Android distribution

The default is ADB installation from an explicitly chosen connected device. The signed APK is the artifact prepared for GitHub Releases.

## Install over ADB

Install Android SDK Platform Tools, put `adb` on your PATH, and enable USB debugging on your phone. Connect it to your computer and accept the device's authorization prompt. From the repository root:

```sh
npm ci --prefix vendor/fsb/mcp
npm run build --prefix vendor/fsb/mcp
adb devices
node vendor/fsb/mcp/build/index.js install --phone --serial DEVICE_SERIAL --apk /absolute/path/to/fsb-for-android.apk
```

The installer selects that serial, installs the APK, establishes `adb reverse tcp:7225 tcp:7225`, and shows a single-use pairing QR that expires after 60 seconds. Set up your MCP client to run `node /absolute/path/to/vendor/fsb/mcp/build/index.js --phone` over stdio from the same desktop account. Open FSB for Android, choose **Scan pairing QR**, grant camera access when asked, then review the named agent and choose **Allow pairing**. If the code expires, rerun the installer for a fresh one. Use **Resume agent** after taking over the screen.

If Android restricts accessibility for this install, open **Settings → Apps → Full Self Browsing → App info → ⋮ → Allow restricted settings**. Complete the phone's prompt, then enable Full Self Browsing under Accessibility and review its device consent screen. An ADB install can still require this tap. [Android Help](https://support.google.com/android/answer/12623953)

The reverse port mapping belongs to the current ADB connection. After a phone restart or lost tunnel, reconnect the phone and run `adb -s DEVICE_SERIAL reverse tcp:7225 tcp:7225`. Use the installer again if you need a new pairing QR.

## Distribution and verification

ADB installs can continue without Android developer verification and do not require the advanced sideloading flow. For invitational non-ADB testing, Google's limited-distribution account supports sharing apps with a capped number of devices. Check the official FAQ for the current cap and use the documented invite flow. [Android developer verification FAQ](https://developer.android.com/developer-verification/guides/faq?authuser=8)

Android developer verification initially applies in Brazil, Indonesia, Singapore, and Thailand on certified devices, with broader rollout scheduled for 2027 and beyond. [Android developer verification](https://developer.android.com/developer-verification/guides)

Google's separately announced Play Protect enhanced fraud protection pilots covered Singapore, Brazil, Hong Kong, India, Kenya, Nigeria, the Philippines, South Africa, Thailand, and Vietnam. Those pilots address Internet-sourced sideloads involving sensitive permissions. [Google Play Protect pilot announcement](https://blog.google/security/how-we-kept-google-play-android-app-ecosystem-safe-2024/)

## Google Play decision

Keep this autonomous agent off Google Play. The current product uses Android Accessibility to carry out steps planned by an agent. Google Play's rules prohibit that use for apps in this category. A future deterministic scripted app would need its own product decision. [Google Play Accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491)
