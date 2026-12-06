# 🦆 DuckyPad

**Turn your phone into a customizable wireless gamepad for your Windows PC or Android TV.**

DuckyPad is a free, open-source local-network controller. Connect your phone over Wi-Fi (to Windows PC or Android TV) or USB tethering (to Windows PC), customize every stick's deadzone, response curve, button size, and on-screen placement, and play immediately.

[![Build Windows app](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/build.yml/badge.svg)](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/build.yml)
[![Build Android & TV APKs](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/android.yml/badge.svg)](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/android.yml)
· [Website](https://mrcuriousmind3-web.github.io/DuckyPad/)

---

## Downloads

<p align="left">
  <a href="https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/latest/DuckyPad.exe">
    <img src="https://img.shields.io/badge/Download_Windows_.EXE-DuckyPad.exe-ffd653?style=for-the-badge&logo=windows&logoColor=1b2232" alt="Download DuckyPad Windows EXE">
  </a>
  <a href="https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/android-latest/DuckyPad-Android.apk">
    <img src="https://img.shields.io/badge/Download_Mobile_.APK-DuckyPad--Android.apk-72e6a4?style=for-the-badge&logo=android&logoColor=1b2232" alt="Download DuckyPad Mobile APK">
  </a>
  <a href="https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/tv-latest/DuckyPad-TV.apk">
    <img src="https://img.shields.io/badge/Download_TV_.APK_(Wi--Fi_Only)-DuckyPad--TV.apk-75a8ed?style=for-the-badge&logo=androidtv&logoColor=1b2232" alt="Download DuckyPad TV APK">
  </a>
</p>

| Platform | Package | Connection Modes | Release Page |
| --- | --- | --- | --- |
| **Windows 10/11 PC (Host)** | [`DuckyPad.exe`](https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/latest/DuckyPad.exe) · [`ZIP`](https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/latest/DuckyPad-win-x64.zip) | Wi-Fi + USB Tethering | [Windows Latest](https://github.com/mrcuriousmind3-web/DuckyPad/releases/tag/latest) |
| **Android Mobile (Controller)** | [`DuckyPad-Android.apk`](https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/android-latest/DuckyPad-Android.apk) | Wi-Fi + USB Tethering (PC) / Wi-Fi (TV) | [Mobile APK Latest](https://github.com/mrcuriousmind3-web/DuckyPad/releases/tag/android-latest) |
| **Android TV / Google TV (Host)** | [`DuckyPad-TV.apk`](https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/tv-latest/DuckyPad-TV.apk) | **Wi-Fi Only** (Gamepad IME) | [TV APK Latest](https://github.com/mrcuriousmind3-web/DuckyPad/releases/tag/tv-latest) |
| **iPhone / iPad (Web App)** | Safari → Add to Home Screen | Wi-Fi Only | Served locally by PC or TV app |

---

## What's New & Key Features

- **Customizable Controller Placement (`Place`)**: Drag and drop any control (`Left Stick`, `Right Stick`, `D-Pad`, `Face Buttons`, `L1/L2`, `R1/R2`, `L3/R3`, `Select/Start`) anywhere on screen, resize individual controls (`0.60x–1.60x`), show/hide unused buttons, toggle Grid Snap, and switch between presets (**Standard**, **Classic Retro**, **FPS Claw**, **Racing**, **Custom Slot 1 & 2**). Available in both the **Android Mobile APK** and **Web/iOS controller**.
- **Customizable Controller Specs (`Specs`)**: Tune **Left & Right Stick Deadzone** (`0%–25%`), **Sensitivity** (`0.60x–1.80x`), **Response Curve** (`Linear`, `Smooth`, `Aggressive`), **Floating Touch Origin**, **Invert Y-Axis**, **8-Way D-Pad Slide**, **L2/R2 Analog Vertical Slide Triggers**, **Touch Haptics**, **PC Rumble Sync**, and **Controller Opacity**.
- **Android TV App (`DuckyPad-TV.apk`, Wi-Fi Only)**: Use your phone to control games and emulators (DuckStation, RetroArch, Android TV titles) on your Android TV / Google TV over Wi-Fi using Android's built-in Gamepad Input Method (IME) — zero extra permissions and **Wi-Fi only (no USB tethering)**.
- **Auto-Discovery & Seamless Reconnect**: Hosts advertise over local UDP (`47822`) so the mobile APK discovers nearby Windows PCs and Android TVs automatically — tap a device, enter its 6-digit PIN, and play. Brief Wi-Fi drops automatically reconnect without losing your session.
- **Windows Host Polish**: Live virtual controller input monitor inside `DuckyPad.exe`, PC rumble forwarding to mobile, one-click **Allow Firewall** helper, PIN regeneration, and selectable Host Deadzone floor.
- **Button Profiles**: Switch on-the-fly between **Xbox / PC** (`A/B/X/Y`), **DuckStation / PS1** (`×/○/□/△`), and **Nintendo** (`B/A/Y/X`) labels.

---

## Windows PC Host (`DuckyPad.exe`)

1. Download and run [**DuckyPad.exe**](https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/latest/DuckyPad.exe) on Windows 10 or 11.
2. On first launch, click **Install / retry driver** and approve the one-time administrator prompt to install the bundled **ViGEmBus 1.22.0** driver.
3. Wait until DuckyPad reports **Virtual Xbox 360 controller ready**.
4. Connect from your phone:
   - **Auto-discovery (Wi-Fi):** Open the DuckyPad mobile app and tap your PC under **Nearby PC & TV on Wi-Fi**, then enter the six-digit PIN.
   - **Manual Wi-Fi or USB tethering:** Copy the matching **Wi-Fi** or **USB tethering** address into the Android app (or open the Wi-Fi URL in Safari on iPhone/iPad).
   - **Firewall:** If your phone cannot reach the PC, click **Allow Firewall** in DuckyPad on Windows.
5. Verify inputs live inside DuckyPad's **Live Virtual Controller Input Monitor** or click **Test gamepad** (`joy.cpl`).

---

## Android TV App (`DuckyPad-TV.apk` — Wi-Fi Only)

DuckyPad TV turns your Android TV or Google TV into a **Wi-Fi-only** receiver so your mobile phone acts as the controller. It does **not** use or support USB tethering and requires **no extra permissions**.

1. Install [**DuckyPad-TV.apk**](https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/tv-latest/DuckyPad-TV.apk) on your Android TV / Google TV.
2. Open **DuckyPad TV** and ensure your TV and phone are on the **same Wi-Fi network**.
3. Follow the two on-screen setup buttons with your TV remote:
   - **1. Enable DuckyPad TV Keyboard** → turns on *DuckyPad Wi-Fi Gamepad* in Android TV Keyboard settings.
   - **2. Set Active Keyboard (Gamepad IME)** → selects *DuckyPad Wi-Fi Gamepad* as the active input method.
4. On your phone:
   - **Android APK:** Tap your TV in **Nearby PC & TV on Wi-Fi** (or type the TV's Wi-Fi address) and enter the 6-digit PIN shown on the TV.
   - **iPhone / iPad:** Open `http://<tv-wifi-ip>:47821` in Safari and enter the 6-digit PIN.
5. Test your controls on the TV's **Live Controller Preview**, then open DuckStation, RetroArch, or your Android TV game!
   - Toggle **Input Mode: Gamepad / TV Remote** if you also want `A` and `B` to act as TV Menu Select & Back.
   - Toggle **Left Stick → D-Pad Keys** to use the left analog stick as D-pad input inside IME-based games.

---

## DuckStation setup — no keyboard bindings

1. Start DuckyPad on Windows (or DuckyPad TV on Android TV) and pair your phone.
2. Open **DuckStation → Settings → Controllers**.
3. On Windows, enable the **XInput** controller source, set **Controller Port 1** to **Analog Controller (DualShock)**, and use **Automatic Mapping** (`XInput/0`).
4. On Android TV, map Port 1 buttons directly in DuckStation using your paired phone controller.
5. Switch the mobile profile to **PS1 / DuckStation** (`× / ○ / □ / △`).

---

## iPhone and iPad app — free

1. Start DuckyPad on Windows or DuckyPad TV on Android TV (same Wi-Fi).
2. Open the local `http://<ip>:47821` address in **Safari**.
3. Tap **Share → Add to Home Screen**, enable **Open as Web App**, and tap **Add**.
4. Tap **Place** or **Specs** in the top bar anytime to customize button positions, sizes, deadzones, and curves.

---

## Controls

| Phone control | Windows Xbox 360 output | Android TV Gamepad IME output |
| --- | --- | --- |
| Left / Right Stick | True analog X/Y axes | Left Stick → D-Pad directions (toggleable) |
| D-Pad (8-way slide) | D-pad directions | `KEYCODE_DPAD_UP / DOWN / LEFT / RIGHT` |
| A / B / X / Y | A / B / X / Y | `KEYCODE_BUTTON_A / B / X / Y` (or TV Select/Back) |
| L1 / R1 | Left / Right shoulder | `KEYCODE_BUTTON_L1 / R1` |
| L2 / R2 | Analog triggers (`0–255`) | `KEYCODE_BUTTON_L2 / R2` |
| L3 / R3 | Stick clicks | `KEYCODE_BUTTON_THUMBL / THUMBR` |
| Start / Select | Start / Back | `KEYCODE_BUTTON_START / SELECT` |

---

## Build from source

### Windows EXE
Requires `.NET 10 SDK` on Windows:
```powershell
dotnet restore .\DuckyPad.csproj
dotnet publish .\DuckyPad.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o .\publish
```

### Android Mobile & Android TV APKs
Requires Java 17, Android SDK (`platforms;android-35`, `build-tools;35.0.0`), and Gradle 8.9:
```bash
cd android
gradle :app:assembleDebug :tv:assembleDebug
```
Outputs:
- Mobile APK: `android/app/build/outputs/apk/debug/app-debug.apk`
- TV APK: `android/tv/build/outputs/apk/debug/tv-debug.apk`

---

## Network and privacy

- DuckyPad serves HTTP & WebSocket on port **47821** and responds to local UDP discovery on port **47822**.
- Keep the app on a trusted private local Wi-Fi network; never forward ports to the public internet.
- A fresh six-digit PIN is generated every session. No accounts, telemetry, or cloud relays are used.

## License

DuckyPad is MIT licensed. Third-party components and driver notices are listed in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
DuckyPad is an independent project and is not affiliated with DuckStation, Sony, Microsoft, Google, or any game publisher.
