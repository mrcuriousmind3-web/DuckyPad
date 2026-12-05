# 🦆 DuckyPad

**Turn your phone into a wireless touch controller for your Windows PC.**

DuckyPad is a free, open-source local-network companion: the Windows app hosts a responsive controller page, and your phone opens that page in its browser. No account, cloud relay, or mobile app-store install is needed.

[![Build Windows app](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/build.yml/badge.svg)](https://github.com/mrcuriousmind3-web/DuckyPad/actions/workflows/build.yml) · [Website](https://mrcuriousmind3-web.github.io/DuckyPad/)

## Features

- Phone-friendly gamepad layout with dual virtual sticks, D-pad, face buttons, bumpers, triggers, Start, and Select
- Connects over your existing Wi-Fi network using a short pairing PIN
- Separate PC Games and DuckStation keyboard profiles
- Self-contained Windows x64 companion build; no separate .NET runtime install required
- Original DuckyPad duck mascot and dark, touch-first interface
- No account, telemetry service, subscription, or cloud server

## Website

Visit the [DuckyPad website](https://mrcuriousmind3-web.github.io/DuckyPad/) for downloads, setup instructions, and DuckStation controls.

## Download

Open the **Actions** tab and download the latest **DuckyPad-Windows** build artifact, or download the ZIP from the Releases page.

1. Extract the ZIP to a folder.
2. Run **DuckyPad.exe**.
3. If Windows Firewall asks, allow DuckyPad on your **Private networks**.
4. Connect your phone and PC to the same Wi-Fi network.
5. On your phone, open the HTTP address displayed in the desktop app.
6. Enter the six-digit PIN shown in the desktop app.
7. Focus your game window on the PC and start playing.

**DuckyPad.exe is standalone:** the controller website and duck mascot are embedded inside the executable and unpacked automatically into your user profile on first run.

## DuckStation setup

DuckStation accepts keyboard input and lets you bind a keyboard key to each emulated controller button. DuckyPad's DuckStation profile sends the following keys:

| PlayStation control | Key sent by DuckyPad |
| --- | --- |
| Left stick | W / A / S / D |
| Right stick | T / F / G / H |
| D-pad | Arrow keys |
| Cross | K |
| Circle | L |
| Square | J |
| Triangle | I |
| L1 / R1 | Q / E |
| L2 / R2 | 1 / 3 |
| Start / Select | Enter / Backspace |
| L3 / R3 | 2 / 4 |

In DuckStation, open **Settings → Controllers**, select the controller type you use, and bind each control to the matching key above. Choose the **DuckStation** profile in the phone page. These keys match DuckStation's documented default keyboard bindings. The key labels above are the keys DuckyPad sends; DuckStation's bindings can be changed inside Settings → Controllers. Both on-screen sticks send digital direction keys, not analog axis values.

## PC Games profile

The default PC profile sends keyboard keys:

| DuckyPad control | Key |
| --- | --- |
| Left stick | W / A / S / D |
| Right stick | I / J / K / L |
| D-pad | Arrow keys |
| A / B / X / Y | Space / E / Q / R |
| L1 / R1 | Left Shift / Left Ctrl |
| L2 / R2 | Z / C |
| Start / Select | Enter / Escape |
| L3 / R3 | V / B |

Both sticks send digital up/down/left/right key presses; they do not report analog stick positions. These are keyboard inputs, not a virtual Xbox controller. Games that accept keyboard input can use this profile (and you can bind these keys in a game's own settings). **Games that require an XInput/DirectInput gamepad and do not accept keyboard input are not supported by this first release.** A virtual-gamepad driver would be needed for that compatibility; DuckyPad does not silently install one.

## How it works

The Windows companion serves the controller page on port **47821** and accepts control messages over a WebSocket on the local network. A six-digit PIN is required before a phone can send input. The companion translates button presses to Windows keyboard events using the Windows SendInput API. When the phone disconnects, held keys are released.

## Network and safety notes

- DuckyPad is designed for a trusted home/private Wi-Fi network. Do not expose port **47821** to the public internet or forward it on your router.
- The page uses local HTTP/WebSocket traffic; use it only on a network you trust.
- The pairing PIN is generated when the desktop app starts. Close DuckyPad to stop the server and invalidate that PIN.
- The game window must be focused for keyboard input to reach the game.
- Some games block synthetic keyboard input or require administrator privileges; DuckyPad runs without elevation by default.

## Build from source

Requires the .NET 10 SDK and Windows.

\`\`\`powershell
dotnet publish .\DuckyPad.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o .\publish
\`\`\`

The GitHub Actions workflow performs this publish and creates **DuckyPad.exe**, a portable ZIP, and a SHA-256 checksum for the executable. The EXE contains the web page and mascot; no extra runtime or data folder is required.

## License

MIT. See [LICENSE](LICENSE).

DuckyPad is an independent project and is not affiliated with DuckStation, Sony, or any game publisher.
