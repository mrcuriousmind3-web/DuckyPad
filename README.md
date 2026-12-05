# 🦆 DuckyPad

**Turn your phone into a real wireless gamepad for your Windows PC.**

DuckyPad is a free, open-source local-network controller. The Windows companion creates a virtual Xbox 360 controller, and your phone sends its touch input over your Wi-Fi. DuckStation and compatible PC games can see it as a gamepad — no per-button keyboard bindings.

[![Build Windows app](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/build.yml/badge.svg)](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/build.yml) · [Website](https://mrcuriousmind3-web.github.io/DuckyPad/)

## Features

- Virtual Xbox 360 / XInput gamepad visible to Windows games and emulators
- Real analog left and right sticks, D-pad, face buttons, bumpers, triggers, Start, Select, and stick clicks
- DuckStation profile changes the on-screen face labels to PlayStation symbols
- iPad Wide landscape layout anchors the D-pad and left stick on the left, action buttons and right stick on the right, and shoulders at the top corners
- Classic / retro touch layout enlarges the D-pad and face buttons and hides the right stick
- Responsive phone interface with multi-touch and landscape support
- Wi-Fi pairing or wired USB tethering mode on Android, with a six-digit PIN
- Self-contained Windows x64 EXE with a custom duck icon; no separate .NET runtime install
- Free iPhone/iPad Home Screen web app through Safari, with a dedicated icon and standalone display
- Native Android APK with a matching DuckyPad launcher icon, a fully native controller surface, and direct WebSocket input (no WebView)
- Official ViGEmBus driver installer is embedded in the EXE and launched only with your approval
- Low-overhead WebSocket input path, change-only analog updates, TCP no-delay, and live network RTT readout
- No account, cloud relay, telemetry service, or subscription

## Download and first run

Get the latest **DuckyPad.exe** from the [Releases page](https://github.com/mrcuriousmind3-web/DuckyPad/releases/tag/latest).

1. Run **DuckyPad.exe** on Windows 10 or 11.
2. On first launch, DuckyPad checks for its virtual controller driver. If it is missing, click **Install / retry driver** and approve the Windows administrator prompt. The official driver setup is bundled inside the DuckyPad EXE; you do not need to download another file.
3. After driver setup finishes, DuckyPad automatically retries and reports **Virtual Xbox 360 controller ready**. A restart may be required by Windows after the driver installation.
4. Choose one connection mode in the Android app:
   - **Wi-Fi:** connect both devices to the same Wi-Fi network and use the Windows app's **Wi-Fi** address.
   - **USB cable:** connect the phone with a data-capable USB cable, enable **USB tethering** in Android's Hotspot & tethering settings, and use the **USB tethering** address shown in the Windows app. Windows should detect the phone as a USB/RNDIS Ethernet adapter. The Windows address list refreshes automatically.
5. In the Android app, choose the same mode and enter the matching PC address plus the six-digit PIN. You can paste the entire address list copied from Windows; the Android app selects the Wi-Fi or USB-tethering line for the active mode.
6. If Windows Firewall blocks the connection, allow **DuckyPad.exe** on the network profile Windows assigned to that link. USB tethering adapters may be classified as a Public network by Windows, even though the cable is directly connected to your phone.
7. In Windows, you can verify the new device with **Test gamepad** (opens the Windows Game Controllers panel).

The app runs as a normal user. Only the driver installer requests administrator approval, because Windows requires elevation to add a virtual controller driver. The driver is a system component and may remain installed if you later delete DuckyPad.exe.

## DuckStation setup — no keyboard bindings

DuckyPad appears as a virtual **Xbox 360 Controller**. It sends true analog axes and standard gamepad button states.

1. Start DuckyPad and pair your phone.
2. Open DuckStation and go to **Settings → Controllers**.
3. Make sure the **XInput** controller source is enabled. If you prefer, you can also use DuckStation's SDL controller source.
4. Set **Controller Port 1** to **Analog Controller (DualShock)**.
5. Choose **Automatic Mapping** and select the DuckyPad / Xbox 360 controller (usually shown as **XInput/0**).
6. Choose **DuckStation / PS1** on the phone to show PlayStation-style symbols, then play.

The phone's Cross (×) is sent as Xbox A, Circle (○) as Xbox B, Square (□) as Xbox X, and Triangle (△) as Xbox Y. DuckStation's automatic mapping handles that controller layout. No keyboard keys need to be assigned.

## iPhone and iPad app — free

DuckyPad can be installed on iPhone or iPad without paying for an App Store developer account:

1. Start DuckyPad on Windows and connect both devices to the same Wi-Fi.
2. Open the local address shown in the Windows app in **Safari**.
3. Tap **Share → Add to Home Screen**.
4. Enable **Open as Web App**, then tap **Add**.

The DuckyPad icon appears on the Home Screen and launches the controller in a standalone window. This is an installable web app, not a separately signed IPA; it still connects to the Windows PC over your local Wi-Fi. Apple's guide: https://support.apple.com/guide/ipad/ipad8f1f7a29/27/ipados/27

## Android APK — Wi-Fi and USB cable modes

Download the free [DuckyPad Android APK](https://github.com/mrcuriousmind3-web/DuckyPad/releases/download/android-latest/DuckyPad-Android.apk). The Android app is fully native Kotlin: it does not open a browser or render the controller in a WebView. It offers two connection modes:

- **Wi-Fi:** keep the phone and PC on the same Wi-Fi and enter the PC's Wi-Fi address.
- **USB cable:** use a data-capable USB cable, enable **USB tethering** on Android (Settings → Hotspot & tethering → USB tethering; exact wording varies by device), and enter the **USB tethering** / RNDIS address listed in the Windows companion. This is a direct wired network link over USB tethering, not ADB and not a raw USB HID connection. No Android platform-tools install is needed.

Both Android modes use the same local WebSocket controller protocol and six-digit PIN. USB mode is wired USB tethering/RNDIS networking, not a custom USB HID/serial driver and not ADB forwarding. It can avoid Wi-Fi radio interference and may reduce network jitter, but it cannot guarantee a particular end-to-end input latency. The iPhone/iPad Home Screen web app remains Wi-Fi only. The Windows companion still creates the virtual Xbox controller. Android may ask you to allow installation from your browser or file manager.

## iPad layout

On iPad, DuckyPad automatically selects **iPad Wide** when it detects iPadOS. Rotate the iPad to landscape for the intended layout: the D-pad and left stick sit in the left thumb zone, the right stick and face buttons sit in the right thumb zone, and the L/R shoulder controls sit along the top edges. The new landscape layout uses the full visible viewport and keeps Select/Start clear of the stick labels. You can still switch to Dual sticks or Classic in the touch layout selector.

## Classic layout for older games

Choose **Classic** in the phone controller's Touch Layout switch. It hides the right analog stick and gives the D-pad and face buttons more room, which is useful for older games that mainly use a D-pad and a few buttons. The D-pad remains a separate digital control; the left stick remains analog.

DuckyPad outputs an Xbox 360 / XInput device. Games that support XInput can use it directly. Some very old PC games support only legacy DirectInput devices and may not recognize a virtual Xbox controller; compatibility depends on the game.

## Controls

| Phone control | Virtual Xbox 360 input |
| --- | --- |
| Left / right stick | Analog X/Y axes |
| D-pad | D-pad directions |
| A / B / X / Y | A / B / X / Y |
| L1 / R1 | Left / right shoulder |
| L2 / R2 | Analog triggers (0 or full press from touch) |
| L3 / R3 | Stick clicks |
| Start / Select | Start / Back |

In DuckStation mode the face-button labels are switched to PlayStation symbols, but the underlying Xbox controller mapping remains standard.

## Driver and compatibility notes

The virtual device is supplied by **ViGEmBus 1.22.0**, the final official release from Nefarius. The upstream project was archived on November 2, 2023 and is no longer actively maintained. DuckyPad pins the official release and verifies its SHA-256 before embedding it in each automated build. Compatibility with future Windows versions is not guaranteed.

Official release: [Nefarius / ViGEmBus v1.22.0](https://github.com/nefarius/ViGEmBus/releases/tag/v1.22.0)

## Network and privacy

- DuckyPad serves the phone controller on port **47821** over your local network.
- Keep the app on a trusted private Wi-Fi network. Do not expose the port to the public internet or forward it on your router.
- A six-digit PIN is generated each time the desktop app starts.
- Control traffic stays between your paired phone and PC. DuckyPad has no account, cloud relay, or telemetry service.
- When the phone disconnects, DuckyPad releases all held buttons and centers both analog sticks.

## Build from source

Requires the .NET 10 SDK and Windows. The automated build downloads the official ViGEmBus installer, checks its published SHA-256, embeds it as an application resource, and produces the self-contained EXE.

```powershell
dotnet restore .\DuckyPad.csproj
dotnet publish .\DuckyPad.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o .\publish
```

To build an EXE with the bundled driver installer, place the official verified installer at `driver\ViGEmBus_1.22.0_x64_x86_arm64.exe` before publishing.




<img width="2400" height="1080" alt="Screenshot_20261205-202311_DuckyPad" src="https://github.com/user-attachments/assets/51a30f85-b0d1-428d-9583-3ae773f0cf30" />


## License

DuckyPad is MIT licensed. Third-party components and driver notices are listed in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

DuckyPad is an independent project and is not affiliated with DuckStation, Sony, Microsoft, or any game publisher.
