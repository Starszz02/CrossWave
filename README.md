# CrossWave

**Low-latency bidirectional audio streamer between Android and Windows** — built for listening to Android game and media audio on your laptop's **3.5 mm Jack Earphones** or speakers, streaming laptop audio back to your phone(s), or routing **Phone → Phone** cleanly.

![CrossWave Midnight Blue Liquid Glass UI](docs/liquid_glass_ui_preview.jpg)

---

## What CrossWave Is & Why I Created It

- **What it is:** A lightweight Android + Windows audio streamer and DSP tool supporting three directions—**Phone → Laptop**, **Phone → Phone**, and **Laptop → Phone**—over USB Cable, Wireless ADB, Wi-Fi PCM, and Bluetooth.
- **Why I created it:** My primary Type-C phone has **no 3.5 mm headphone jack**, while I already had a **laptop** and an **older phone with a 3.5 mm jack**. Instead of dealing with Bluetooth gaming lag, I built CrossWave to channel my Type-C phone's audio cleanly into those existing devices so I can use wired **3.5 mm Jack Earphones** with ultra-low latency (muting the gaming phone's speaker while keeping its mic active), tune Gaming/Music EQ live, and even use a phone as a wireless laptop speaker.

---

## How It Works

CrossWave streams uncompressed **48 kHz, 16-bit stereo PCM** audio between Android and Windows with selectable buffer targets (**~10 ms Ultra Low**, **~20 ms Balanced**, **~40 ms Stable**) and real-time DSP tuning.

```mermaid
flowchart LR
    subgraph Android["Android Mobile App (CrossWave)"]
        Capture["System Audio Capture\n(ADB / MediaProjection / Shizuku)"]
        MobRx["Phone Receiver\n(AudioTrack + Boost)"]
    end

    subgraph Modes["Transport Modes"]
        USB["USB Cable / Wireless ADB\n(ShellAudioServer · Port Forward / 5555)"]
        WiFi["Wi-Fi PCM\n(TCP 8888 · UDP 8889 Discovery)"]
        BT["Bluetooth A2DP\n(Windows AudioPlaybackConnection)"]
    end

    subgraph Windows["Windows Desktop App (960×640 Liquid Glass)"]
        DSP["Real-Time DSP\n(4-Band EQ · Width · Balance · Limiter)"]
        WASAPIOut["WASAPI Output\n(3.5 mm Jack Earphones / Speakers)"]
        Loopback["WASAPI Loopback\n(Laptop Audio Source)"]
    end

    Capture --> USB --> DSP --> WASAPIOut
    Capture --> WiFi --> DSP
    Capture --> BT --> WASAPIOut
    Loopback --> WiFi --> MobRx
    Capture -. "Phone → Phone (Wi-Fi)" .-> MobRx
```

### Connection Modes Compared

| Mode | Direction | Phone Speaker Muted? | Typical Latency | Best For |
| :--- | :--- | :--- | :--- | :--- |
| **USB Cable (ADB)** | Phone → Laptop | Yes | Ultra Low (`~10 ms` buffer) | Competitive gaming with 3.5 mm Jack Earphones |
| **Wireless ADB** | Phone → Laptop | Yes | Low (Wi-Fi ADB port `5555`) | Cable-free gaming while keeping phone silent |
| **Wi-Fi (PCM)** | Phone ↔ Laptop / Phone → Phone | Optional (Shizuku on P2P) | Low–Balanced (adjustable Sync Delay) | Wireless multi-device streaming & Laptop → Phone |
| **Bluetooth (A2DP)** | Phone → Laptop | Yes (A2DP sink) | Standard Bluetooth codec lag | Casual music listening without cables |

*(Note: When playing Windows audio out to standard Bluetooth headphones/speakers without a low-latency codec, hardware Bluetooth A2DP delay still applies beyond the app's software buffer.)*

---

## Interface Highlights

### Windows (`960×640` Liquid Glass Sidebar)
- **Midnight Blue & Ice-Blue Liquid Glass** theme (`#060D1A`, `#101E36`, `#0EA5E9`, `#38BDF8`).
- **Left Sidebar:** Logo + active tuning badge, **5 tabs** (`Phone → Laptop`, `Laptop → Phone`, `Gaming Mode`, `Music Mode`, `Guide`), plus pinned **Start/Stop Receiver**, **Mute**, **Rec .wav**, **L / R / CLIP** live meters, and **Reset All**.
- **`(i)` Info Popups:** Every control group (`Output & Latency`, `USB`, `Wireless ADB`, `Wi-Fi`, `Bluetooth`, `Equalizer`, `Spatial`, `Laptop → Phone`, `Stream & Meters`) includes an inline `(i)` button explaining **How it works** and **How to connect**.

### Android Mobile App (Left-Side Control Rail)
- Clean **left-side frosted glass rail** (`To PC`, `Phone`, `From PC`, `EQ`, `Guide`) with pinned left-thumb **Mute** and **Start/Stop** controls, left-aligned cards, and `(i)` help dialogs.

---

## Quick Start

### Launch on Windows
- Double-click **`CrossWave.exe`** or **`Start_CrossWave.bat`** in the project root.

### 1. Phone → Laptop
1. On Android, enable **Settings > Developer options > USB debugging** (for USB / Wireless ADB).
2. In **Phone → Laptop**, pick **USB Cable**, **Wireless ADB**, **Wi-Fi**, or **Bluetooth**, select your **Windows WASAPI** **3.5 mm Jack Earphones / Speakers** output, and click **Start Receiver**.
3. Use **Mute**, **Rec .wav** (saves 48 kHz `.wav` to `Downloads\CrossWave Recordings`), and **Boost** (`50%–200%` in `1%` steps).

### 2. Laptop → Phone (Use Phone as Wireless Speaker)
1. Connect both devices to the same Wi-Fi or Mobile Hotspot.
2. On Android, open **From PC** (`Laptop → Phone`) in the left rail and tap **Start**.
3. On Windows, open **Laptop → Phone**, pick your **WASAPI Loopback** source, select the detected phone (or add comma-separated IPs), and click **Start Laptop → Phone**.

### 3. Phone → Phone (Mobile App Only)
1. Install **`CrossWave.apk`** on both phones (via **Phone → Laptop → Install APK on Phone**).
2. Connect both phones to the same Wi-Fi/Hotspot and use the **Phone** (`Phone → Phone`) tab—optionally enabling **Shizuku** to mute the sending phone's speaker while keeping its mic active.

---

## Equalizer, DSP & Global Hotkeys

- **4-Band Equalizer (`-12 dB` to `+12 dB`, `0.5 dB` steps):** Sub-Bass (`60 Hz`), Bass (`160 Hz`), Footsteps / Mids (`2.5 kHz`), and Treble (`8 kHz`).
- **Gaming Mode Presets:** `Default`, `FPS Footsteps`, `Battle Royale`, `Balanced Gaming`, plus **Per-Mode Profiles**.
- **Music Mode Genres:** `Balanced`, `Hip-Hop`, `EDM / Bass`, `Pop`, `Rock`, `R&B / Lo-Fi`, `Vocal`, `Classical`.
- **Spatial & Protection:** `L / R Balance`, `Stereo Width` (`0%–160%`), `Mono Audio (L+R)`, and `Smart Peak Limiter`.
- **Windows In-Game Global Hotkeys:**
  - `Ctrl + Alt + M` — Toggle Mute
  - `Ctrl + Alt + Up` / `Down` — Adjust Boost `±1%`
  - `Ctrl + Alt + P` — Cycle `Default` → `Gaming` → `Music`

---

## Run & Build from Source

### Windows (`windows-receiver/`)
```powershell
cd windows-receiver
pip install -r requirements.txt
python audio_bridge.py
```

Build standalone `CrossWave.exe` with PyInstaller:
```powershell
python -m PyInstaller --noconfirm --onefile --windowed --name CrossWave `
  --icon windows-receiver/app_icon.ico `
  --paths windows-receiver `
  --add-data "windows-receiver/bt_sink.ps1;." `
  --add-data "windows-receiver/app_icon.ico;." `
  --add-data "windows-receiver/app_logo.png;." `
  --add-data "CrossWave.apk;." `
  --collect-all customtkinter `
  windows-receiver/audio_bridge.py
```

### Android (`android-app/`)
```powershell
cd android-app
.\gradlew.bat assembleDebug
```

---

## Troubleshooting

- **USB phone not detected:** Confirm **USB Debugging** is enabled and tap **Allow** on your phone's RSA prompt; click **Check USB Phone** in CrossWave.
- **Wi-Fi discovery or stream blocked:** Allow Python / `CrossWave.exe` through **Windows Defender Firewall** on Private networks for **TCP `8888`** and **UDP `8889`**.
- **Crackling in Wi-Fi or Bluetooth mode:** Switch Latency from `Ultra Low (~10 ms)` to `Balanced (~20 ms)` or `Stable (~40 ms)` (and adjust `Sync Delay` in Wi-Fi mode).

---

## License

Copyright (c) 2026 Eswar Dinesh — Licensed under the [MIT License](LICENSE).
