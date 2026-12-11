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

The installer selects that serial, installs the APK, establishes `adb reverse tcp:7225 tcp:7225`, and shows a single-use pairing QR that expires after 60 seconds. For a connected phone the QR is a Wi-Fi code, described in the next section. Add `--usb` for the cable code. An emulator always gets the cable code. Set up your MCP client to run `node /absolute/path/to/vendor/fsb/mcp/build/index.js --phone` over stdio from the same desktop account. Open FSB for Android, choose **Scan pairing QR**, grant camera access when asked, then review the named agent and choose **Allow pairing**. If the code expires, rerun the installer for a fresh one. Use **Resume agent** after taking over the screen.

If Android restricts accessibility for this install, open **Settings → Apps → Full Self Browsing → App info → ⋮ → Allow restricted settings**. Complete the phone's prompt, then enable Full Self Browsing under Accessibility and review its device consent screen. An ADB install can still require this tap. [Android Help](https://support.google.com/android/answer/12623953)

The reverse port mapping is the cable path and belongs to the current ADB connection. After a phone restart or lost tunnel, reconnect the phone and run `adb -s DEVICE_SERIAL reverse tcp:7225 tcp:7225`. For a new cable code run `node vendor/fsb/mcp/build/index.js pair --phone --usb`. A phone paired over Wi-Fi does not use this mapping.

## Pair over Wi-Fi

Once the app is installed, the phone and the computer work without the cable when both are on the same Wi-Fi network. The first install still uses ADB or a manual sideload.

1. Start your agent with FSB in phone mode: the MCP client runs `node /absolute/path/to/vendor/fsb/mcp/build/index.js --phone` over stdio. In phone mode the server listens for the phone on port 7227.
2. In a terminal on the same computer, from the repository root, run:

   ```sh
   node vendor/fsb/mcp/build/index.js pair --phone
   ```

   It prints a pairing QR, this computer's address, and the port.
3. On the phone, open FSB for Android and choose **Scan pairing QR**. The review screen names the computer's address on its Task line. Check that it is the address the terminal printed, then choose **Allow pairing**. The code expires after 60 seconds and works once.
4. Unplug the cable.

The connection is encrypted. The first time it runs, the server creates a key and a self-signed certificate in `~/.fsb/lan-identity.json`. The QR carries that certificate's SHA-256 fingerprint, and the phone connects only to a server that presents exactly that certificate, when it pairs and every time it reconnects. The listener accepts connections from private network addresses only. A device on the same network cannot pair without a fresh code from your terminal, and a cable code is not accepted over Wi-Fi.

Scan only a code from your own terminal. A Wi-Fi code decides which computer on the network drives the phone.

Options:

- `pair --phone --usb` prints the cable code instead. The phone then dials through `adb reverse tcp:7225 tcp:7225`.
- `pair --phone --host 192.168.1.23` names this computer's address. Use it when a VPN hides the Wi-Fi address or the computer is on several networks. The address must be a private IPv4 address.
- `--phone --no-lan` starts the server without the Wi-Fi listener.
- `install --phone` accepts `--usb` and `--host` with the same meaning.

When the phone does not connect:

- The terminal says nothing is listening on port 7227. The server is not running in phone mode. Start your agent, then run `pair --phone` again.
- The computer's firewall asks whether `node` may accept incoming connections. Allow it. The listener is TCP port 7227.
- Guest and corporate Wi-Fi often block traffic between devices on the same network. Use a network you control, or pair over the cable with `--usb`.
- The phone shows "Could not reach the computer on this Wi-Fi. Scan a fresh code." The computer's address changed, or the phone is on another network. Run `pair --phone` again and scan the new code. The phone does not search for the computer on its own.
- Only one server process holds port 7227. A second agent session started in phone mode waits and takes over the listener when the first exits. The phone is attached to the process that holds the port.
- Deleting `~/.fsb/lan-identity.json` makes the server create a new certificate. Every phone paired over Wi-Fi must then pair again.

Port 7227 is separate from the two ports a browser FSB install uses on the same computer, 7225 and 7226, so the phone's listener does not compete with that install for a port.

The two installs still share one state file, `~/.fsb/bridge-auth.json`. The phone server adds pairing tokens and phone bindings to it. A browser FSB server that does not know those fields rejects the whole file, which can drop the browser extension's pairing, and when it rewrites the file the phone's binding is lost. This applies to the cable path as well. Until the phone state has its own file, give the phone server its own home directory when a browser FSB install runs under the same account:

```sh
HOME=/absolute/path/to/fsb-phone-home node vendor/fsb/mcp/build/index.js pair --phone
```

Set the same `HOME` in the MCP client's entry for the `--phone` server. Both commands must use the same directory, because the pairing code and the certificate are read from it.

As of 2026-12-11 this path is covered by automated tests and by `node --import tsx scripts/check-lan-interop.mjs`, which runs the phone's own client against the real listener on one computer. It has not been run on a phone. See `android/DEVICE-GAP.md`.

## Distribution and verification

ADB installs can continue without Android developer verification and do not require the advanced sideloading flow. For invitational non-ADB testing, Google's limited-distribution account supports sharing apps with a capped number of devices. Check the official FAQ for the current cap and use the documented invite flow. [Android developer verification FAQ](https://developer.android.com/developer-verification/guides/faq?authuser=8)

Android developer verification initially applies in Brazil, Indonesia, Singapore, and Thailand on certified devices, with broader rollout scheduled for 2027 and beyond. [Android developer verification](https://developer.android.com/developer-verification/guides)

Google's separately announced Play Protect enhanced fraud protection pilots covered Singapore, Brazil, Hong Kong, India, Kenya, Nigeria, the Philippines, South Africa, Thailand, and Vietnam. Those pilots address Internet-sourced sideloads involving sensitive permissions. [Google Play Protect pilot announcement](https://blog.google/security/how-we-kept-google-play-android-app-ecosystem-safe-2024/)

## Google Play decision

Keep this autonomous agent off Google Play. The current product uses Android Accessibility to carry out steps planned by an agent. Google Play's rules prohibit that use for apps in this category. A future deterministic scripted app would need its own product decision. [Google Play Accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491)
