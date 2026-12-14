import ctypes
import json
import os
import re
import subprocess
import sys
import threading
import tkinter as tk
from tkinter import messagebox

import customtkinter as ctk
from PIL import Image

from audio_engine import (
    APK_PATH,
    BT_SCRIPT,
    EQ_MODE_PRESETS,
    GAMING_PRESETS,
    ICON_PATH,
    LOGO_PNG_PATH,
    MUSIC_GENRE_PRESETS,
    AudioReceiverEngine,
    LaptopSenderEngine,
    SoundSettings,
    _win_flags,
    find_adb,
    get_launch_at_startup,
    get_local_ip,
    get_loopback_devices,
    get_output_devices,
    get_physical_phone_serial,
    load_settings,
    save_settings,
    scan_udp_receivers,
    set_launch_at_startup,
    start_shizuku_over_adb,
)
from tray_helper import GlobalHotkeyManager, SystemTrayIcon

# Pure Midnight Blue & Ice-Blue Liquid Glass Palette
BG_DARK = "#060D1A"
SIDEBAR_BG = "#0A1529"
CARD_BG = "#101E36"
CARD_ALT = "#172A4A"
BORDER_COLOR = "#2B4C7E"
BORDER_GLOW = "#38BDF8"
CYAN = "#38BDF8"
ICE_BLUE = "#7DD3FC"
BLUE = "#0EA5E9"
BLUE_HOVER = "#38BDF8"
RED = "#EF4444"
RED_HOVER = "#F87171"
AMBER = "#F59E0B"
TEXT_MAIN = "#F1F5F9"
TEXT_MUTED = "#8FB3D9"

MODE_LABELS = {
    "USB": "USB Cable",
    "WADB": "Wireless ADB",
    "WIFI": "Wi-Fi",
    "BT": "Bluetooth",
}
LABEL_TO_MODE = {v: k for k, v in MODE_LABELS.items()}

TAB_SUBTITLES = {
    "Phone → Laptop": "Listen to Android audio on your 3.5 mm Jack Earphones or speakers",
    "Laptop → Phone": "Use your phone(s) as a wireless speaker over Wi-Fi",
    "Gaming Mode": "Low-latency tactical EQ presets, 4-band sliders & spatial controls",
    "Music Mode": "One-click genre tuning for Earphones & full soundstage control",
    "Guide": "Quick setup & troubleshooting across Windows and mobile",
}

INFO_TOPICS: dict[str, dict[str, str]] = {
    "output_latency": {
        "title": "Output Device, Latency & Boost",
        "how_it_works": (
            "CrossWave decodes incoming 48 kHz stereo PCM audio and streams it directly through "
            "Windows WASAPI to your 3.5 mm Jack Earphones or speakers using the selected buffer size "
            "(~10 ms, ~20 ms, or ~40 ms) and real-time software gain boost."
        ),
        "how_to_connect": (
            "1. Plug in your 3.5 mm Jack Earphones or select your Windows speaker.\n"
            "2. Pick the [Windows WASAPI] output entry for lowest lag.\n"
            "3. Keep Ultra Low (~10 ms) for USB gaming; switch to Balanced (~20 ms) or Stable (~40 ms) "
            "if Wi-Fi or Bluetooth output crackles.\n"
            "4. Use Boost (- / + in 1% steps) and optional tray/auto-start toggles."
        ),
    },
    "connection_modes": {
        "title": "Connection Modes Overview",
        "how_it_works": (
            "Choose how phone audio reaches your laptop: USB Cable or Wireless ADB capture system audio "
            "directly over ADB while muting the phone speaker; Wi-Fi broadcasts UDP discovery for shared "
            "PCM playback; Bluetooth opens a Windows A2DP audio sink."
        ),
        "how_to_connect": (
            "• USB Cable: Lowest lag, wired Type-C, mutes phone speaker.\n"
            "• Wireless ADB: Cable-free ADB over Wi-Fi, mutes phone speaker.\n"
            "• Wi-Fi: App-to-app PCM stream (keeps phone mic & lets you adjust Sync Delay).\n"
            "• Bluetooth: Standard Windows A2DP receiver for paired phones."
        ),
    },
    "USB": {
        "title": "USB Cable Mode",
        "how_it_works": (
            "Runs CrossWave's lightweight ShellAudioServer over ADB port-forwarding on your Type-C cable, "
            "capturing uncompressed 48 kHz stereo audio at ~10 ms latency while muting the phone's speaker."
        ),
        "how_to_connect": (
            "1. On your phone, enable Settings > Developer options > USB debugging.\n"
            "2. Plug in your Type-C cable and tap Allow USB debugging if prompted.\n"
            "3. Click Check USB Phone (optional) to verify detection.\n"
            "4. Click Start Receiver in the left sidebar — no manual Start needed on the phone."
        ),
    },
    "WADB": {
        "title": "Wireless ADB Mode",
        "how_it_works": (
            "Uses the same low-latency ADB audio capture and phone speaker mute as USB Cable, but routes "
            "ADB over your local Wi-Fi network on port 5555 so you can unplug the cable."
        ),
        "how_to_connect": (
            "1. Connect phone and laptop to the same Wi-Fi network.\n"
            "2. Plug in USB once, choose Wireless ADB, and click Enable via USB once.\n"
            "3. Once the Phone IP appears, unplug the USB cable.\n"
            "4. Click Start Receiver in the left sidebar."
        ),
    },
    "WIFI": {
        "title": "Wi-Fi PCM Mode",
        "how_it_works": (
            "Your laptop broadcasts a UDP discovery beacon while listening on TCP port 8888. The CrossWave "
            "mobile app captures playback audio and streams PCM over Wi-Fi with adjustable Sync Delay."
        ),
        "how_to_connect": (
            "1. Connect phone and laptop to the same Wi-Fi or Mobile Hotspot.\n"
            "2. Click Start Receiver in the left sidebar.\n"
            "3. Open CrossWave on your phone -> Phone → Laptop -> Wi-Fi.\n"
            "4. Tap your detected Laptop IP (or type it) and tap Start Wi-Fi."
        ),
    },
    "BT": {
        "title": "Bluetooth Receiver Mode",
        "how_it_works": (
            "Activates Windows AudioPlaybackConnection (A2DP sink) so Windows receives stereo audio from "
            "your paired Android phone and plays it out of your laptop's active sound device."
        ),
        "how_to_connect": (
            "1. Pair your phone and laptop in Windows Bluetooth Settings first.\n"
            "2. Click Scan to list paired phones and select yours.\n"
            "3. Click Start Receiver in the left sidebar.\n"
            "Note: Standard Bluetooth adds wireless codec latency; use USB Cable for gaming."
        ),
    },
    "stream_controls": {
        "title": "Receiver Controls, Recording & L/R Meters",
        "how_it_works": (
            "Start/Stop controls the active Phone → Laptop audio engine, Mute silences laptop output without "
            "dropping the phone connection, Rec .wav writes processed 48 kHz audio to Downloads\\CrossWave Recordings, "
            "and L/R meters show live post-EQ output peaks and CLIP warnings."
        ),
        "how_to_connect": (
            "1. Use Start Receiver / Stop Receiver at the bottom-left anytime from any tab.\n"
            "2. Global hotkeys work in-game: Ctrl+Alt+M (Mute), Ctrl+Alt+Up/Down (Boost ±1%), Ctrl+Alt+P (Cycle Mode).\n"
            "3. If CLIP lights up red, lower Boost or enable Smart Peak Limiter."
        ),
    },
    "laptop_to_phone": {
        "title": "Laptop → Phone (External Speaker)",
        "how_it_works": (
            "Captures your laptop's live sound via Windows WASAPI Loopback and streams low-latency PCM over "
            "Wi-Fi to one or more Android phones running CrossWave in receiver mode."
        ),
        "how_to_connect": (
            "1. Connect laptop and phone(s) to the same Wi-Fi or Mobile Hotspot.\n"
            "2. On your phone, open CrossWave -> Laptop → Phone -> tap Listen for Laptop Audio.\n"
            "3. On Windows, pick your WASAPI Loopback source, wait for auto-scan (or click Scan Phones / Add IP).\n"
            "4. Adjust Phone Boost if needed and click Start Laptop → Phone."
        ),
    },
    "gaming_eq": {
        "title": "Gaming Mode & Per-Mode Profiles",
        "how_it_works": (
            "Applies real-time DSP presets tuned for competitive clarity—reducing muddy sub-bass while "
            "boosting 2.5 kHz footsteps and 8 kHz directional cues. Per-Mode Profiles remembers separate EQ "
            "settings per connection mode (USB, Wireless ADB, Wi-Fi, Bluetooth)."
        ),
        "how_to_connect": (
            "1. Pick Default, FPS Footsteps, Battle Royale, or Balanced Gaming.\n"
            "2. Fine-tune any band with sliders or - / + buttons (switches to Custom).\n"
            "3. Check Per-Mode Profiles if you want different tunings saved per connection type."
        ),
    },
    "four_band_eq": {
        "title": "4-Band Equalizer (-12 dB to +12 dB)",
        "how_it_works": (
            "Processes stereo audio in real time across four biquad filter bands: Sub-Bass (60 Hz), "
            "Bass (160 Hz), Footsteps / Mids (2.5 kHz), and Treble (8 kHz) in 0.5 dB precision steps."
        ),
        "how_to_connect": (
            "1. Drag any slider or click - / + for exact 0.5 dB adjustments while audio is playing.\n"
            "2. Watch the L/R meters in the left sidebar to avoid clipping when boosting frequencies."
        ),
    },
    "spatial_protection": {
        "title": "Channels, Spatial Width & Peak Limiter",
        "how_it_works": (
            "Adjusts Left/Right ear balance, mid-side Stereo Width (0% narrow to 160% wide), Mono L+R fold-down, "
            "and Smart Peak Limiter soft-clipping protection to keep Earphones safe during sudden loud bursts."
        ),
        "how_to_connect": (
            "1. Use L / R Balance if one earphone side sounds louder.\n"
            "2. Raise Stereo Width slightly for wider soundstage, or enable Mono Audio to combine L+R.\n"
            "3. Keep Smart Peak Limiter checked to prevent harsh distortion."
        ),
    },
    "music_genres": {
        "title": "Music Mode Genres (Earphone Tuning)",
        "how_it_works": (
            "One-click genre curves automatically move all four live EQ sliders (Balanced, Hip-Hop, EDM / Bass, "
            "Pop, Rock, R&B / Lo-Fi, Vocal, Classical) so you can customize any genre further without starting from scratch."
        ),
        "how_to_connect": (
            "1. Click any genre pill to apply its curve immediately to the live stream.\n"
            "2. Fine-tune the 4-band sliders or Stereo Width below, and keep Smart Peak Limiter enabled for heavy bass."
        ),
    },
}

INSTRUCTIONS_TEXT = """1. PHONE -> LAPTOP (3.5 mm Jack Earphones or Speakers)

• USB Cable (Lowest Lag + Mutes Phone Speaker)
  1. Turn on Settings > Developer options > USB debugging on your phone.
  2. Connect your Type-C cable and tap Allow USB debugging if prompted.
  3. Select USB Cable and your 3.5 mm Jack Earphones output, then click Start Receiver.

• Wireless ADB (No Cable + Mutes Phone Speaker)
  1. Connect phone and laptop to the same Wi-Fi, plug USB in once.
  2. Select Wireless ADB and click Enable via USB once.
  3. Unplug the USB cable and click Start Receiver.

• Wi-Fi (Extra Sound / Laptop Speakers)
  1. Select Wi-Fi and pick your 3.5 mm Jack Earphones or Laptop Speakers.
  2. Click Start Receiver, then on your phone open Phone -> Laptop -> Wi-Fi and tap your laptop.

• Bluetooth (Windows A2DP Receiver)
  1. Pair phone and laptop in Windows Bluetooth settings.
  2. Select Bluetooth, click Scan, pick your phone, and click Start Receiver.

• Gaming Mode, Music Mode & Fine Controls
  • Open Gaming Mode for Default, FPS Footsteps, Battle Royale, Balanced Gaming, plus L/R Balance, Stereo Width, Smart Peak Limiter, and Per-Mode Profiles.
  • Open Music Mode for dedicated genres (Balanced, Hip-Hop, EDM / Bass, Pop, Rock, R&B / Lo-Fi, Vocal, Classical) and live 4-band sliders.
  • Click any (i) info button beside a control for How it works + How to connect details.
  • Click Rec .wav in the sidebar to save uncompressed 48 kHz audio to Downloads\\CrossWave Recordings.
  • Global Hotkeys (work in-game): Ctrl+Alt+M (Mute), Ctrl+Alt+Up/Down (Boost ±1%), Ctrl+Alt+P (Cycle Default / Gaming / Music).


2. LAPTOP -> PHONE (Use Phone as External Speaker)

  1. Connect phone and laptop to the same Wi-Fi or Mobile Hotspot.
  2. On your phone, open the Laptop -> Phone tab and tap Listen for Laptop Audio.
  3. On the Laptop -> Phone tab here, detected phones appear automatically (or click Scan Phones),
     click Add if adding another IP to Target IP(s), and click Start Laptop -> Phone.


3. PHONE -> PHONE (Direct Mobile App Only)

  • Install the CrossWave Android app on both phones (plug USB in under Phone -> Laptop -> Install APK on Phone).
  • Connect both phones to the same Wi-Fi or Mobile Hotspot and use the Phone -> Phone tab directly inside the mobile app."""


def _apply_windows_glass_frame(root: ctk.CTk) -> None:
    if os.name != "nt":
        return
    try:
        hwnd = ctypes.windll.user32.GetParent(root.winfo_id()) or root.winfo_id()
        dark = ctypes.c_int(1)
        ctypes.windll.dwmapi.DwmSetWindowAttribute(hwnd, 20, ctypes.byref(dark), ctypes.sizeof(dark))
        # Caption color matching Midnight Blue (#060D1A -> COLORREF 0x001A0D06)
        caption = ctypes.c_int(0x001A0D06)
        ctypes.windll.dwmapi.DwmSetWindowAttribute(hwnd, 35, ctypes.byref(caption), ctypes.sizeof(caption))
    except Exception:
        pass


class CrossWaveWindow:
    def __init__(self, root: ctk.CTk, start_minimized: bool = False) -> None:
        self.root = root
        self.root.title("CrossWave")
        self.root.geometry("960x640")
        self.root.resizable(False, False)
        self.root.configure(fg_color=BG_DARK)
        self.root.after(20, lambda: _apply_windows_glass_frame(self.root))

        saved = load_settings()
        self.output_devices = get_output_devices()
        self.loopback_devices = get_loopback_devices()
        self.bt_devices: list[dict[str, str]] = []
        self.discovered_phones: dict[str, str] = {}
        self.auto_scanning = False
        self._closing = False
        self._usb_auto_suppressed = False
        self._shizuku_checked_serial: str | None = None
        self._adb_cached = find_adb()
        self._clip_after_id: str | None = None
        self._info_win: ctk.CTkToplevel | None = None
        self.mode_profiles: dict[str, dict] = dict(saved.get("mode_profiles", {}))

        self.tab_var = ctk.StringVar(value="Phone → Laptop")
        self.page_title_var = ctk.StringVar(value="Phone → Laptop")
        self.page_subtitle_var = ctk.StringVar(value=TAB_SUBTITLES["Phone → Laptop"])
        self.mode_var = ctk.StringVar(value=saved.get("mode", "USB"))
        self.mode_pill_var = ctk.StringVar(value=MODE_LABELS.get(self.mode_var.get(), "USB Cable"))
        self.latency_var = ctk.StringVar(value=saved.get("latency", "Ultra Low (~10 ms)"))
        self.device_var = ctk.StringVar(value=saved.get("device", ""))
        self.gaming_preset_var = ctk.StringVar(
            value=saved.get("gaming_preset", "Default")
            if saved.get("gaming_preset") in (*GAMING_PRESETS, "Custom")
            else "Default"
        )
        self.music_genre_var = ctk.StringVar(
            value=saved.get("music_genre", "Hip-Hop")
            if saved.get("music_genre") in MUSIC_GENRE_PRESETS
            else "Hip-Hop"
        )
        self.active_tuning_var = ctk.StringVar(value=saved.get("active_tuning", "Default Sound"))
        self.eq_mode_var = ctk.StringVar(value=saved.get("eq_mode", "Default"))
        self.sub_bass_var = ctk.DoubleVar(value=float(saved.get("sub_bass", 0.0)))
        self.bass_var = ctk.DoubleVar(value=float(saved.get("bass", 0.0)))
        self.mids_var = ctk.DoubleVar(value=float(saved.get("mids", 0.0)))
        self.treble_var = ctk.DoubleVar(value=float(saved.get("treble", 0.0)))
        self.balance_var = ctk.DoubleVar(value=float(saved.get("balance", 0.0)))
        self.width_var = ctk.DoubleVar(value=float(saved.get("width", 1.0)))
        self.mono_var = ctk.BooleanVar(value=bool(saved.get("mono", False)))
        self.limiter_var = ctk.BooleanVar(value=bool(saved.get("limiter", True)))
        self.per_mode_profiles_var = ctk.BooleanVar(value=bool(saved.get("per_mode_profiles", False)))
        self.music_genre_btns: dict[str, ctk.CTkButton] = {}
        self.nav_btns: dict[str, ctk.CTkButton] = {}

        self.sub_bass_lbl = ctk.StringVar(value=f"{self.sub_bass_var.get():+.1f} dB")
        self.bass_lbl = ctk.StringVar(value=f"{self.bass_var.get():+.1f} dB")
        self.mids_lbl = ctk.StringVar(value=f"{self.mids_var.get():+.1f} dB")
        self.treble_lbl = ctk.StringVar(value=f"{self.treble_var.get():+.1f} dB")
        self.balance_lbl = ctk.StringVar(value=self._format_balance(self.balance_var.get()))
        self.width_lbl = ctk.StringVar(value=f"{int(round(self.width_var.get() * 100))}%")

        self.wadb_ip_var = ctk.StringVar(value=saved.get("wadb_ip", ""))
        self.bt_device_var = ctk.StringVar()
        self.gain_var = ctk.DoubleVar(value=float(saved.get("gain", 1.0)))
        self.gain_label_var = ctk.StringVar(value=f"{int(round(self.gain_var.get() * 100))}%")
        self.sync_delay_var = ctk.IntVar(value=int(saved.get("sync_delay", 0)))
        self.sync_delay_label_var = ctk.StringVar(value=f"{self.sync_delay_var.get()} ms")
        self.muted_var = ctk.BooleanVar(value=False)
        self.auto_reconnect_var = ctk.BooleanVar(value=bool(saved.get("auto_reconnect", True)))
        self.usb_auto_start_var = ctk.BooleanVar(value=bool(saved.get("usb_auto_start", False)))
        self.shizuku_auto_start_var = ctk.BooleanVar(value=bool(saved.get("shizuku_auto_start", True)))
        self.close_to_tray_var = ctk.BooleanVar(value=bool(saved.get("close_to_tray", False)))
        self.startup_var = ctk.BooleanVar(value=get_launch_at_startup())
        self.rx_status_var = ctk.StringVar(value="Ready.")

        self.lb_var = ctk.StringVar()
        self.found_phone_var = ctk.StringVar()
        self.target_ips_var = ctk.StringVar(value=saved.get("target_ips", ""))
        self.tx_gain_var = ctk.DoubleVar(value=float(saved.get("tx_gain", 1.0)))
        self.tx_gain_label_var = ctk.StringVar(value=f"{int(round(self.tx_gain_var.get() * 100))}%")
        self.tx_status_var = ctk.StringVar(value="Listening for phones on Wi-Fi...")

        self.receiver = AudioReceiverEngine(
            on_status=lambda msg: self.root.after(0, lambda: self.rx_status_var.set(msg)),
            on_stopped=lambda preserve: self.root.after(0, lambda: self._on_rx_stopped(preserve)),
            on_levels=lambda l, r, clip: self.root.after(0, lambda: self._update_levels(l, r, clip)),
        )
        self.sender = LaptopSenderEngine(
            on_status=lambda msg: self.root.after(0, lambda: self.tx_status_var.set(msg)),
            on_stopped=lambda preserve: self.root.after(0, lambda: self._on_tx_stopped(preserve)),
        )

        self._build_ui()
        self.hotkeys = GlobalHotkeyManager(
            {
                "mute": lambda: self.root.after(0, self._toggle_mute),
                "boost_up": lambda: self.root.after(0, lambda: self._step_boost(self.gain_var, self.gain_label_var, 1)),
                "boost_down": lambda: self.root.after(0, lambda: self._step_boost(self.gain_var, self.gain_label_var, -1)),
                "preset": lambda: self.root.after(0, self._cycle_preset),
            }
        )
        self.hotkeys.start()
        self.tray = SystemTrayIcon(
            icon_path=ICON_PATH,
            tooltip="CrossWave",
            on_show=lambda: self.root.after(0, self._restore_from_tray),
            on_toggle_rx=lambda: self.root.after(0, self._toggle_rx),
            on_toggle_mute=lambda: self.root.after(0, self._toggle_mute),
            on_exit=lambda: self.root.after(0, self._exit_app),
            get_state=lambda: (bool(self.receiver.running), bool(self.muted_var.get())),
        )
        self.tray.start()
        threading.Thread(target=self._usb_watch_loop, daemon=True).start()
        self.root.protocol("WM_DELETE_WINDOW", self._on_close)
        if start_minimized:
            self.root.after(100, self.root.withdraw)

    @staticmethod
    def _format_balance(bal: float) -> str:
        pct = int(round(bal * 100))
        if abs(pct) < 2:
            return "Center"
        return f"L {abs(pct)}%" if pct < 0 else f"R {pct}%"

    def _current_profile_dict(self) -> dict:
        return {
            "gain": round(float(self.gain_var.get()), 2),
            "eq_mode": self.eq_mode_var.get(),
            "gaming_preset": self.gaming_preset_var.get(),
            "music_genre": self.music_genre_var.get(),
            "active_tuning": self.active_tuning_var.get(),
            "sub_bass": round(float(self.sub_bass_var.get()), 1),
            "bass": round(float(self.bass_var.get()), 1),
            "mids": round(float(self.mids_var.get()), 1),
            "treble": round(float(self.treble_var.get()), 1),
            "balance": round(float(self.balance_var.get()), 2),
            "width": round(float(self.width_var.get()), 2),
            "mono": bool(self.mono_var.get()),
            "limiter": bool(self.limiter_var.get()),
        }

    def _apply_profile_dict(self, p: dict) -> None:
        self.gain_var.set(float(p.get("gain", 1.0)))
        self.gain_label_var.set(f"{int(round(self.gain_var.get() * 100))}%")
        self.eq_mode_var.set(p.get("eq_mode", "Default"))
        self.gaming_preset_var.set(p.get("gaming_preset", "Default"))
        self.music_genre_var.set(p.get("music_genre", "Hip-Hop"))
        self.active_tuning_var.set(p.get("active_tuning", "Default Sound"))
        self.sub_bass_var.set(float(p.get("sub_bass", 0.0)))
        self.bass_var.set(float(p.get("bass", 0.0)))
        self.mids_var.set(float(p.get("mids", 0.0)))
        self.treble_var.set(float(p.get("treble", 0.0)))
        self.balance_var.set(float(p.get("balance", 0.0)))
        self.width_var.set(float(p.get("width", 1.0)))
        self.mono_var.set(bool(p.get("mono", False)))
        self.limiter_var.set(bool(p.get("limiter", True)))
        self._refresh_eq_labels()
        self._refresh_music_genre_buttons()

    def _get_sound_settings(self) -> SoundSettings:
        return SoundSettings(
            gain=float(self.gain_var.get()),
            sub_bass=float(self.sub_bass_var.get()),
            bass=float(self.bass_var.get()),
            mids=float(self.mids_var.get()),
            treble=float(self.treble_var.get()),
            balance=float(self.balance_var.get()),
            width=float(self.width_var.get()),
            mono=bool(self.mono_var.get()),
            limiter=bool(self.limiter_var.get()),
        )

    def _persist(self) -> None:
        self.mode_profiles[self.mode_var.get()] = self._current_profile_dict()
        save_settings(
            {
                "mode": self.mode_var.get(),
                "latency": self.latency_var.get(),
                "device": self.device_var.get(),
                "eq_mode": self.eq_mode_var.get(),
                "gaming_preset": self.gaming_preset_var.get(),
                "music_genre": self.music_genre_var.get(),
                "active_tuning": self.active_tuning_var.get(),
                "sub_bass": round(float(self.sub_bass_var.get()), 1),
                "bass": round(float(self.bass_var.get()), 1),
                "mids": round(float(self.mids_var.get()), 1),
                "treble": round(float(self.treble_var.get()), 1),
                "balance": round(float(self.balance_var.get()), 2),
                "width": round(float(self.width_var.get()), 2),
                "mono": bool(self.mono_var.get()),
                "limiter": bool(self.limiter_var.get()),
                "per_mode_profiles": bool(self.per_mode_profiles_var.get()),
                "mode_profiles": self.mode_profiles,
                "wadb_ip": self.wadb_ip_var.get().strip(),
                "gain": round(float(self.gain_var.get()), 2),
                "sync_delay": int(self.sync_delay_var.get()),
                "auto_reconnect": bool(self.auto_reconnect_var.get()),
                "usb_auto_start": bool(self.usb_auto_start_var.get()),
                "shizuku_auto_start": bool(self.shizuku_auto_start_var.get()),
                "close_to_tray": bool(self.close_to_tray_var.get()),
                "target_ips": self.target_ips_var.get().strip(),
                "tx_gain": round(float(self.tx_gain_var.get()), 2),
            }
        )

    def _step_boost(self, var: ctk.DoubleVar, label_var: ctk.StringVar, delta_pct: int) -> None:
        pct = max(50, min(200, int(round(var.get() * 100)) + delta_pct))
        var.set(pct / 100.0)
        label_var.set(f"{pct}%")

    def _build_boost_row(
        self,
        parent: ctk.CTkBaseClass,
        label_text: str,
        var: ctk.DoubleVar,
        label_var: ctk.StringVar,
        slider_width: int = 190,
    ) -> ctk.CTkFrame:
        row = ctk.CTkFrame(parent, fg_color="transparent")
        ctk.CTkLabel(row, text=label_text, text_color=TEXT_MUTED, width=78, anchor="w").pack(side="left")
        ctk.CTkButton(
            row,
            text="-",
            width=28,
            height=26,
            corner_radius=8,
            fg_color=CARD_ALT,
            hover_color=BORDER_COLOR,
            border_color=BORDER_COLOR,
            border_width=1,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(size=14, weight="bold"),
            command=lambda: self._step_boost(var, label_var, -1),
        ).pack(side="left", padx=(0, 4))
        ctk.CTkSlider(
            row,
            from_=0.5,
            to=2.0,
            number_of_steps=150,
            variable=var,
            command=lambda v: label_var.set(f"{int(round(v * 100))}%"),
            button_color=ICE_BLUE,
            button_hover_color=CYAN,
            progress_color=BLUE,
            fg_color=BG_DARK,
            width=slider_width,
        ).pack(side="left", padx=4)
        ctk.CTkButton(
            row,
            text="+",
            width=28,
            height=26,
            corner_radius=8,
            fg_color=CARD_ALT,
            hover_color=BORDER_COLOR,
            border_color=BORDER_COLOR,
            border_width=1,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(size=14, weight="bold"),
            command=lambda: self._step_boost(var, label_var, 1),
        ).pack(side="left", padx=(4, 8))
        ctk.CTkLabel(
            row, textvariable=label_var, text_color=ICE_BLUE, font=ctk.CTkFont(weight="bold"), width=46
        ).pack(side="left")
        return row

    def _info_btn(self, parent: ctk.CTkBaseClass, topic_key: str, text: str = "i") -> ctk.CTkButton:
        return ctk.CTkButton(
            parent,
            text=text,
            width=24 if len(text) == 1 else 68,
            height=24,
            corner_radius=12,
            fg_color=CARD_ALT,
            hover_color=BLUE,
            border_color=BORDER_COLOR,
            border_width=1,
            text_color=ICE_BLUE,
            font=ctk.CTkFont(family="Segoe UI", size=11, weight="bold"),
            command=lambda k=topic_key: self._show_info(k),
        )

    def _show_info(self, topic_key: str) -> None:
        info = INFO_TOPICS.get(topic_key)
        if not info:
            return
        if self._info_win is not None and self._info_win.winfo_exists():
            self._info_win.destroy()

        win = ctk.CTkToplevel(self.root)
        self._info_win = win
        win.title(info["title"])
        win.geometry("460x320")
        win.resizable(False, False)
        win.configure(fg_color=BG_DARK)
        win.transient(self.root)
        win.grab_set()
        win.after(10, lambda: _apply_windows_glass_frame(win))

        self.root.update_idletasks()
        x = self.root.winfo_x() + (960 - 460) // 2
        y = self.root.winfo_y() + (640 - 320) // 2
        win.geometry(f"460x320+{x}+{y}")

        outer = ctk.CTkFrame(
            win,
            fg_color=CARD_BG,
            border_color=BORDER_GLOW,
            border_width=1,
            corner_radius=14,
        )
        outer.pack(fill="both", expand=True, padx=14, pady=14)

        hdr = ctk.CTkFrame(outer, fg_color="transparent")
        hdr.pack(fill="x", padx=16, pady=(14, 8))
        ctk.CTkLabel(
            hdr,
            text=info["title"],
            font=ctk.CTkFont(family="Segoe UI", size=15, weight="bold"),
            text_color=ICE_BLUE,
        ).pack(side="left")

        body = ctk.CTkScrollableFrame(
            outer,
            fg_color="transparent",
            scrollbar_button_color=CARD_ALT,
            scrollbar_button_hover_color=BLUE,
        )
        body.pack(fill="both", expand=True, padx=10, pady=(0, 8))

        ctk.CTkLabel(
            body, text="HOW IT WORKS", font=ctk.CTkFont(size=11, weight="bold"), text_color=CYAN
        ).pack(anchor="w", padx=6, pady=(2, 2))
        ctk.CTkLabel(
            body,
            text=info["how_it_works"],
            font=ctk.CTkFont(size=12),
            text_color=TEXT_MAIN,
            wraplength=390,
            justify="left",
        ).pack(anchor="w", padx=6, pady=(0, 10))

        ctk.CTkLabel(
            body, text="HOW TO CONNECT", font=ctk.CTkFont(size=11, weight="bold"), text_color=CYAN
        ).pack(anchor="w", padx=6, pady=(2, 2))
        ctk.CTkLabel(
            body,
            text=info["how_to_connect"],
            font=ctk.CTkFont(size=12),
            text_color=TEXT_MUTED,
            wraplength=390,
            justify="left",
        ).pack(anchor="w", padx=6, pady=(0, 6))

        ctk.CTkButton(
            outer,
            text="Got it",
            height=32,
            width=96,
            corner_radius=10,
            fg_color=BLUE,
            hover_color=BLUE_HOVER,
            text_color=BG_DARK,
            font=ctk.CTkFont(size=12, weight="bold"),
            command=win.destroy,
        ).pack(anchor="e", padx=16, pady=(0, 12))
        win.bind("<Escape>", lambda _e: win.destroy())

    def _card(self, parent: ctk.CTkBaseClass) -> ctk.CTkFrame:
        return ctk.CTkFrame(
            parent,
            fg_color=CARD_BG,
            border_color=BORDER_COLOR,
            border_width=1,
            corner_radius=14,
        )

    def _card_header(self, card: ctk.CTkFrame, title: str, info_key: str) -> ctk.CTkFrame:
        hdr = ctk.CTkFrame(card, fg_color="transparent")
        hdr.pack(fill="x", padx=14, pady=(10, 6))
        ctk.CTkLabel(
            hdr,
            text=title,
            font=ctk.CTkFont(family="Segoe UI", size=12, weight="bold"),
            text_color=ICE_BLUE,
        ).pack(side="left")
        self._info_btn(hdr, info_key).pack(side="right")
        return hdr

    def _build_ui(self) -> None:
        if os.path.isfile(ICON_PATH):
            try:
                self.root.iconbitmap(ICON_PATH)
            except Exception:
                pass

        shell = ctk.CTkFrame(self.root, fg_color="transparent")
        shell.pack(fill="both", expand=True, padx=14, pady=14)

        # ------------------------------------------------------------------
        # Left Liquid Glass Sidebar (5 Tabs + Start/Stop + Mute/Rec + L/R)
        # ------------------------------------------------------------------
        sidebar = ctk.CTkFrame(
            shell,
            width=232,
            fg_color=SIDEBAR_BG,
            border_color=BORDER_COLOR,
            border_width=1,
            corner_radius=16,
        )
        sidebar.pack(side="left", fill="y", padx=(0, 12))
        sidebar.pack_propagate(False)

        brand = ctk.CTkFrame(sidebar, fg_color="transparent")
        brand.pack(fill="x", padx=14, pady=(14, 10))
        if os.path.isfile(LOGO_PNG_PATH):
            try:
                pil_logo = Image.open(LOGO_PNG_PATH)
                self._logo_img = ctk.CTkImage(light_image=pil_logo, dark_image=pil_logo, size=(32, 32))
                ctk.CTkLabel(brand, image=self._logo_img, text="").pack(side="left", padx=(0, 9))
            except Exception:
                pass
        title_col = ctk.CTkFrame(brand, fg_color="transparent")
        title_col.pack(side="left", fill="x", expand=True)
        ctk.CTkLabel(
            title_col,
            text="CrossWave",
            font=ctk.CTkFont(family="Segoe UI", size=18, weight="bold"),
            text_color=TEXT_MAIN,
            anchor="w",
        ).pack(anchor="w")
        ctk.CTkLabel(
            title_col,
            textvariable=self.active_tuning_var,
            font=ctk.CTkFont(family="Segoe UI", size=11, weight="bold"),
            text_color=CYAN,
            anchor="w",
        ).pack(anchor="w")

        nav_frame = ctk.CTkFrame(sidebar, fg_color="transparent")
        nav_frame.pack(fill="x", padx=12, pady=(2, 8))
        for tab_name in ("Phone → Laptop", "Laptop → Phone", "Gaming Mode", "Music Mode", "Guide"):
            btn = ctk.CTkButton(
                nav_frame,
                text=f"  {tab_name}",
                anchor="w",
                height=36,
                corner_radius=10,
                fg_color="transparent",
                hover_color=CARD_ALT,
                border_width=1,
                border_color=SIDEBAR_BG,
                text_color=TEXT_MAIN,
                font=ctk.CTkFont(family="Segoe UI", size=13, weight="bold"),
                command=lambda t=tab_name: self._on_tab_change(t),
            )
            btn.pack(fill="x", pady=3)
            self.nav_btns[tab_name] = btn

        # Pinned Receiver Controls & Live Meters at Sidebar Bottom
        dock = ctk.CTkFrame(
            sidebar,
            fg_color=CARD_BG,
            border_color=BORDER_COLOR,
            border_width=1,
            corner_radius=14,
        )
        dock.pack(side="bottom", fill="x", padx=12, pady=(6, 12))

        dock_hdr = ctk.CTkFrame(dock, fg_color="transparent")
        dock_hdr.pack(fill="x", padx=10, pady=(8, 6))
        ctk.CTkLabel(
            dock_hdr,
            text="Stream & Meters",
            font=ctk.CTkFont(size=11, weight="bold"),
            text_color=ICE_BLUE,
        ).pack(side="left")
        self._info_btn(dock_hdr, "stream_controls").pack(side="right")

        self.rx_btn = ctk.CTkButton(
            dock,
            text="Start Receiver",
            command=self._toggle_rx,
            fg_color=BLUE,
            hover_color=BLUE_HOVER,
            text_color=BG_DARK,
            font=ctk.CTkFont(size=13, weight="bold"),
            height=40,
            corner_radius=10,
        )
        self.rx_btn.pack(fill="x", padx=10, pady=(0, 6))

        sub_btns = ctk.CTkFrame(dock, fg_color="transparent")
        sub_btns.pack(fill="x", padx=10, pady=(0, 8))
        self.mute_btn = ctk.CTkButton(
            sub_btns,
            text="Mute",
            command=self._toggle_mute,
            fg_color=CARD_ALT,
            hover_color=BORDER_COLOR,
            border_color=BORDER_COLOR,
            border_width=1,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(size=12, weight="bold"),
            height=30,
            corner_radius=8,
        )
        self.mute_btn.pack(side="left", fill="x", expand=True, padx=(0, 4))
        self.rec_btn = ctk.CTkButton(
            sub_btns,
            text="Rec .wav",
            command=self._toggle_record,
            fg_color=CARD_ALT,
            hover_color=BORDER_COLOR,
            border_color=BORDER_COLOR,
            border_width=1,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(size=12, weight="bold"),
            height=30,
            corner_radius=8,
        )
        self.rec_btn.pack(side="right", fill="x", expand=True, padx=(4, 0))

        l_row = ctk.CTkFrame(dock, fg_color="transparent")
        l_row.pack(fill="x", padx=10, pady=(0, 3))
        ctk.CTkLabel(l_row, text="L", text_color=TEXT_MUTED, font=ctk.CTkFont(size=10, weight="bold"), width=12).pack(side="left")
        self.meter_l = ctk.CTkProgressBar(l_row, height=7, fg_color=BG_DARK, progress_color=CYAN)
        self.meter_l.set(0.0)
        self.meter_l.pack(side="left", fill="x", expand=True, padx=(4, 0))

        r_row = ctk.CTkFrame(dock, fg_color="transparent")
        r_row.pack(fill="x", padx=10, pady=(0, 6))
        ctk.CTkLabel(r_row, text="R", text_color=TEXT_MUTED, font=ctk.CTkFont(size=10, weight="bold"), width=12).pack(side="left")
        self.meter_r = ctk.CTkProgressBar(r_row, height=7, fg_color=BG_DARK, progress_color=CYAN)
        self.meter_r.set(0.0)
        self.meter_r.pack(side="left", fill="x", expand=True, padx=(4, 6))
        self.clip_lbl = ctk.CTkLabel(
            r_row, text="CLIP", text_color=TEXT_MUTED, font=ctk.CTkFont(size=10, weight="bold"), width=30
        )
        self.clip_lbl.pack(side="right")

        ctk.CTkButton(
            dock,
            text="Reset All Settings",
            height=26,
            corner_radius=8,
            fg_color="transparent",
            hover_color=CARD_ALT,
            border_color=BORDER_COLOR,
            border_width=1,
            text_color=TEXT_MUTED,
            font=ctk.CTkFont(size=11, weight="bold"),
            command=self._reset_all,
        ).pack(fill="x", padx=10, pady=(0, 8))

        # ------------------------------------------------------------------
        # Right Main Content Area
        # ------------------------------------------------------------------
        right = ctk.CTkFrame(shell, fg_color="transparent")
        right.pack(side="left", fill="both", expand=True)

        top_bar = ctk.CTkFrame(right, fg_color="transparent")
        top_bar.pack(fill="x", pady=(2, 10))
        ctk.CTkLabel(
            top_bar,
            textvariable=self.page_title_var,
            font=ctk.CTkFont(family="Segoe UI", size=18, weight="bold"),
            text_color=TEXT_MAIN,
        ).pack(side="left")
        ctk.CTkLabel(
            top_bar,
            textvariable=self.page_subtitle_var,
            font=ctk.CTkFont(family="Segoe UI", size=11),
            text_color=TEXT_MUTED,
        ).pack(side="right", pady=(4, 0))

        self.content = ctk.CTkFrame(right, fg_color="transparent")
        self.content.pack(fill="both", expand=True)

        self.page_p2l = self._build_p2l_page(self.content)
        self.page_l2p = self._build_l2p_page(self.content)
        self.page_gaming = self._build_gaming_page(self.content)
        self.page_music = self._build_music_page(self.content)
        self.page_help = self._build_help_page(self.content)

        self._on_tab_change("Phone → Laptop")
        self._on_mode_pill(self.mode_pill_var.get())
        self._refresh_music_genre_buttons()

    # ------------------------------------------------------------------
    # Page 1: Phone -> Laptop
    # ------------------------------------------------------------------
    def _build_p2l_page(self, parent: ctk.CTkFrame) -> ctk.CTkFrame:
        page = ctk.CTkFrame(parent, fg_color="transparent")

        out_card = self._card(page)
        out_card.pack(fill="x", pady=(0, 10))
        self._card_header(out_card, "Output Device, Latency & Boost", "output_latency")

        labels = [label for _, label in self.output_devices] or ["No output devices found"]
        if self.device_var.get() not in labels:
            self.device_var.set(self._pick_default_device(labels))

        top_out = ctk.CTkFrame(out_card, fg_color="transparent")
        top_out.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkOptionMenu(
            top_out,
            values=labels,
            variable=self.device_var,
            fg_color=BG_DARK,
            button_color=CARD_ALT,
            button_hover_color=BORDER_COLOR,
            dropdown_fg_color=CARD_BG,
            text_color=TEXT_MAIN,
            height=34,
            corner_radius=8,
        ).pack(side="left", fill="x", expand=True, padx=(0, 8))
        ctk.CTkOptionMenu(
            top_out,
            values=["Ultra Low (~10 ms)", "Balanced (~20 ms)", "Stable (~40 ms)"],
            variable=self.latency_var,
            fg_color=BG_DARK,
            button_color=CARD_ALT,
            dropdown_fg_color=CARD_BG,
            width=165,
            height=34,
        ).pack(side="right")

        boost_row = self._build_boost_row(out_card, "Boost", self.gain_var, self.gain_label_var, slider_width=230)
        boost_row.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkButton(
            boost_row,
            text="Reset",
            width=64,
            height=26,
            corner_radius=8,
            fg_color=CARD_ALT,
            hover_color=BORDER_COLOR,
            border_color=BORDER_COLOR,
            border_width=1,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(size=11, weight="bold"),
            command=self._reset_p2l,
        ).pack(side="right")

        opts_row1 = ctk.CTkFrame(out_card, fg_color="transparent")
        opts_row1.pack(fill="x", padx=14, pady=(0, 6))
        for text, var, cmd in (
            ("Auto-Reconnect", self.auto_reconnect_var, None),
            ("USB Auto-Start", self.usb_auto_start_var, None),
            ("Shizuku Auto-Start", self.shizuku_auto_start_var, None),
        ):
            ctk.CTkCheckBox(
                opts_row1,
                text=text,
                variable=var,
                command=cmd,
                fg_color=BLUE,
                hover_color=BLUE_HOVER,
                border_color=BORDER_COLOR,
                text_color=TEXT_MUTED,
                font=ctk.CTkFont(size=12),
            ).pack(side="left", padx=(0, 18))

        opts_row2 = ctk.CTkFrame(out_card, fg_color="transparent")
        opts_row2.pack(fill="x", padx=14, pady=(0, 10))
        for text, var, cmd in (
            ("Close to Tray", self.close_to_tray_var, None),
            ("Start with Windows", self.startup_var, self._toggle_startup),
        ):
            ctk.CTkCheckBox(
                opts_row2,
                text=text,
                variable=var,
                command=cmd,
                fg_color=BLUE,
                hover_color=BLUE_HOVER,
                border_color=BORDER_COLOR,
                text_color=TEXT_MUTED,
                font=ctk.CTkFont(size=12),
            ).pack(side="left", padx=(0, 18))

        mode_card = self._card(page)
        mode_card.pack(fill="x", pady=(0, 10))
        mode_hdr = self._card_header(mode_card, "Connection Mode (Click i for How it Works & Connect)", "connection_modes")
        for key, lbl in (("BT", "BT i"), ("WIFI", "Wi-Fi i"), ("WADB", "W-ADB i"), ("USB", "USB i")):
            self._info_btn(mode_hdr, key, text=lbl).pack(side="right", padx=(0, 6))

        ctk.CTkSegmentedButton(
            mode_card,
            values=list(MODE_LABELS.values()),
            variable=self.mode_pill_var,
            command=self._on_mode_pill,
            fg_color=BG_DARK,
            selected_color=BLUE,
            selected_hover_color=BLUE_HOVER,
            unselected_color=BG_DARK,
            unselected_hover_color=CARD_ALT,
            text_color=TEXT_MAIN,
            height=34,
            corner_radius=10,
        ).pack(fill="x", padx=14, pady=(0, 8))

        self.mode_ctrl_holder = ctk.CTkFrame(mode_card, fg_color="transparent")
        self.mode_ctrl_holder.pack(fill="x", padx=14, pady=(0, 10))

        self.usb_frame = ctk.CTkFrame(self.mode_ctrl_holder, fg_color="transparent")
        ctk.CTkButton(
            self.usb_frame, text="Check USB Phone", command=self._check_usb_phone,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            height=32, corner_radius=8
        ).pack(side="left", padx=(0, 8))
        ctk.CTkButton(
            self.usb_frame, text="Install APK on Phone", command=self._install_apk,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            height=32, corner_radius=8
        ).pack(side="left", padx=(0, 8))
        ctk.CTkButton(
            self.usb_frame, text="Start Shizuku via USB", command=self._start_shizuku_manual,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            height=32, corner_radius=8
        ).pack(side="left")
        self._info_btn(self.usb_frame, "USB").pack(side="right")

        self.wadb_frame = ctk.CTkFrame(self.mode_ctrl_holder, fg_color="transparent")
        ctk.CTkLabel(self.wadb_frame, text="Phone IP", text_color=TEXT_MUTED).pack(side="left", padx=(0, 6))
        ctk.CTkEntry(
            self.wadb_frame, textvariable=self.wadb_ip_var, placeholder_text="192.168.1.x",
            fg_color=BG_DARK, border_color=BORDER_COLOR, width=165, height=32
        ).pack(side="left", padx=(0, 8))
        ctk.CTkButton(
            self.wadb_frame, text="Enable via USB once", command=self._enable_wireless_adb,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            height=32, corner_radius=8
        ).pack(side="left")
        self._info_btn(self.wadb_frame, "WADB").pack(side="right")

        self.wifi_frame = ctk.CTkFrame(self.mode_ctrl_holder, fg_color="transparent")
        ctk.CTkLabel(
            self.wifi_frame,
            text=f"Laptop IP: {get_local_ip()} (auto-discovered)",
            text_color=ICE_BLUE,
            font=ctk.CTkFont(size=12, weight="bold"),
        ).pack(side="left", padx=(0, 12))
        ctk.CTkLabel(self.wifi_frame, text="Sync Delay", text_color=TEXT_MUTED).pack(side="left", padx=(4, 4))
        ctk.CTkButton(
            self.wifi_frame, text="-", width=26, height=26, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_delay(-5),
        ).pack(side="left", padx=(0, 2))
        ctk.CTkSlider(
            self.wifi_frame, from_=0, to=150, variable=self.sync_delay_var,
            command=lambda v: self.sync_delay_label_var.set(f"{int(round(v))} ms"),
            button_color=ICE_BLUE, progress_color=BLUE, fg_color=BG_DARK, width=105,
        ).pack(side="left", padx=4)
        ctk.CTkButton(
            self.wifi_frame, text="+", width=26, height=26, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_delay(5),
        ).pack(side="left", padx=(2, 4))
        ctk.CTkLabel(self.wifi_frame, textvariable=self.sync_delay_label_var, text_color=ICE_BLUE, width=44).pack(side="left")
        self._info_btn(self.wifi_frame, "WIFI").pack(side="right")

        self.bt_frame = ctk.CTkFrame(self.mode_ctrl_holder, fg_color="transparent")
        ctk.CTkLabel(self.bt_frame, text="Phone", text_color=TEXT_MUTED).pack(side="left", padx=(0, 6))
        self.bt_menu = ctk.CTkOptionMenu(
            self.bt_frame, values=["Click Scan..."], variable=self.bt_device_var,
            fg_color=BG_DARK, button_color=CARD_ALT, dropdown_fg_color=CARD_BG, width=250, height=32
        )
        self.bt_menu.pack(side="left", padx=(0, 8))
        ctk.CTkButton(
            self.bt_frame, text="Scan", command=self._scan_bt,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            width=82, height=32
        ).pack(side="left")
        self._info_btn(self.bt_frame, "BT").pack(side="right")

        rx_status = self._card(page)
        rx_status.pack(fill="both", expand=True)
        ctk.CTkLabel(
            rx_status, text="Live Receiver Status", font=ctk.CTkFont(size=11, weight="bold"), text_color=TEXT_MUTED
        ).pack(anchor="w", padx=14, pady=(10, 4))
        ctk.CTkLabel(
            rx_status,
            textvariable=self.rx_status_var,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(size=13),
            wraplength=650,
            justify="left",
        ).pack(anchor="w", padx=14, pady=(0, 12))

        return page

    def _pick_default_device(self, labels: list[str]) -> str:
        for lbl in labels:
            if "WASAPI" in lbl and any(k in lbl for k in ("IEM", "Headphone", "Headset", "Earphone")):
                return lbl
        for lbl in labels:
            if "WASAPI" in lbl and "Speaker" in lbl:
                return lbl
        return labels[0]

    # ------------------------------------------------------------------
    # Page 2: Laptop -> Phone (External Speaker)
    # ------------------------------------------------------------------
    def _build_l2p_page(self, parent: ctk.CTkFrame) -> ctk.CTkFrame:
        page = ctk.CTkFrame(parent, fg_color="transparent")

        src_card = self._card(page)
        src_card.pack(fill="x", pady=(0, 10))
        self._card_header(src_card, "Laptop Audio Source (WASAPI Loopback)", "laptop_to_phone")
        lb_labels = [name for _, name, _, _ in self.loopback_devices] or ["No WASAPI loopback device"]
        self.lb_var.set(lb_labels[0])
        ctk.CTkOptionMenu(
            src_card, values=lb_labels, variable=self.lb_var,
            fg_color=BG_DARK, button_color=CARD_ALT, dropdown_fg_color=CARD_BG, height=34
        ).pack(fill="x", padx=14, pady=(0, 12))

        dst_card = self._card(page)
        dst_card.pack(fill="x", pady=(0, 10))
        self._card_header(dst_card, "Receiving Phone(s) on Wi-Fi", "laptop_to_phone")

        scan_row = ctk.CTkFrame(dst_card, fg_color="transparent")
        scan_row.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkLabel(scan_row, text="Detected", text_color=TEXT_MUTED, width=78, anchor="w").pack(side="left")
        self.found_menu = ctk.CTkOptionMenu(
            scan_row, values=["Auto-scanning..."], variable=self.found_phone_var,
            fg_color=BG_DARK, button_color=CARD_ALT, dropdown_fg_color=CARD_BG, width=300, height=34
        )
        self.found_menu.pack(side="left", fill="x", expand=True, padx=(0, 8))
        ctk.CTkButton(
            scan_row, text="Scan Phones", command=lambda: self._scan_phones(manual=True),
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            width=112, height=34
        ).pack(side="right")

        ip_row = ctk.CTkFrame(dst_card, fg_color="transparent")
        ip_row.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkLabel(ip_row, text="Target IP(s)", text_color=TEXT_MUTED, width=78, anchor="w").pack(side="left")
        ctk.CTkEntry(
            ip_row, textvariable=self.target_ips_var, placeholder_text="192.168.1.45 (comma-separated for multi)",
            fg_color=BG_DARK, border_color=BORDER_COLOR, height=34
        ).pack(side="left", fill="x", expand=True, padx=(0, 8))
        ctk.CTkButton(
            ip_row, text="Add", command=lambda: self._add_found_ip(self.found_phone_var, self.target_ips_var),
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            width=74, height=34
        ).pack(side="right")

        tx_boost_row = self._build_boost_row(
            dst_card, "Phone Boost", self.tx_gain_var, self.tx_gain_label_var, slider_width=230
        )
        tx_boost_row.pack(fill="x", padx=14, pady=(0, 12))
        ctk.CTkButton(
            tx_boost_row, text="Reset", width=64, height=26, corner_radius=8,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, border_color=BORDER_COLOR, border_width=1,
            text_color=TEXT_MAIN, font=ctk.CTkFont(size=11, weight="bold"),
            command=self._reset_l2p,
        ).pack(side="right")

        self.tx_btn = ctk.CTkButton(
            page,
            text="Start Laptop → Phone",
            command=self._toggle_tx,
            fg_color=BLUE,
            hover_color=BLUE_HOVER,
            text_color=BG_DARK,
            font=ctk.CTkFont(size=14, weight="bold"),
            height=44,
            corner_radius=12,
        )
        self.tx_btn.pack(fill="x", pady=(0, 10))

        tx_status = self._card(page)
        tx_status.pack(fill="both", expand=True)
        ctk.CTkLabel(
            tx_status,
            textvariable=self.tx_status_var,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(size=12),
            wraplength=650,
            justify="left",
        ).pack(anchor="w", padx=14, pady=12)

        return page

    # ------------------------------------------------------------------
    # Page 3: Gaming Mode (4-Band EQ + Channels/Spatial)
    # ------------------------------------------------------------------
    def _build_fine_eq_sliders(self, parent: ctk.CTkFrame) -> None:
        for title, var, lbl_var in (
            ("Sub-Bass (60 Hz)", self.sub_bass_var, self.sub_bass_lbl),
            ("Bass (160 Hz)", self.bass_var, self.bass_lbl),
            ("Footsteps / Mids (2.5k)", self.mids_var, self.mids_lbl),
            ("Treble (8 kHz)", self.treble_var, self.treble_lbl),
        ):
            row = ctk.CTkFrame(parent, fg_color="transparent")
            row.pack(fill="x", padx=14, pady=(0, 7))
            ctk.CTkLabel(row, text=title, text_color=TEXT_MAIN, width=165, anchor="w").pack(side="left")
            ctk.CTkButton(
                row, text="-", width=26, height=24, corner_radius=6,
                fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
                command=lambda vr=var, lv=lbl_var: self._step_eq_band(vr, lv, -0.5),
            ).pack(side="left", padx=(0, 4))
            ctk.CTkSlider(
                row,
                from_=-12.0,
                to=12.0,
                number_of_steps=48,
                variable=var,
                command=lambda _v, lv=lbl_var, vr=var: self._on_eq_band_drag(vr, lv),
                button_color=ICE_BLUE,
                button_hover_color=CYAN,
                progress_color=BLUE,
                fg_color=BG_DARK,
            ).pack(side="left", fill="x", expand=True, padx=4)
            ctk.CTkButton(
                row, text="+", width=26, height=24, corner_radius=6,
                fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
                command=lambda vr=var, lv=lbl_var: self._step_eq_band(vr, lv, 0.5),
            ).pack(side="left", padx=(4, 6))
            ctk.CTkLabel(row, textvariable=lbl_var, text_color=ICE_BLUE, font=ctk.CTkFont(weight="bold"), width=58).pack(side="right")

    def _build_gaming_page(self, parent: ctk.CTkFrame) -> ctk.CTkFrame:
        page = ctk.CTkFrame(parent, fg_color="transparent")

        mode_card = self._card(page)
        mode_card.pack(fill="x", pady=(0, 10))
        self._card_header(mode_card, "Gaming EQ Profile", "gaming_eq")
        ctk.CTkSegmentedButton(
            mode_card,
            values=[*GAMING_PRESETS.keys(), "Custom"],
            variable=self.gaming_preset_var,
            command=self._on_gaming_preset_select,
            fg_color=BG_DARK,
            selected_color=BLUE,
            selected_hover_color=BLUE_HOVER,
            unselected_color=BG_DARK,
            unselected_hover_color=CARD_ALT,
            text_color=TEXT_MAIN,
            height=34,
            corner_radius=10,
        ).pack(fill="x", padx=14, pady=(0, 10))

        bands_card = self._card(page)
        bands_card.pack(fill="x", pady=(0, 10))
        self._card_header(bands_card, "4-Band Equalizer (-12 dB to +12 dB)", "four_band_eq")
        self._build_fine_eq_sliders(bands_card)

        spatial_card = self._card(page)
        spatial_card.pack(fill="both", expand=True)
        self._card_header(spatial_card, "Channels, Spatial & Clip Protection", "spatial_protection")

        bal_row = ctk.CTkFrame(spatial_card, fg_color="transparent")
        bal_row.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkLabel(bal_row, text="L / R Balance", text_color=TEXT_MAIN, width=130, anchor="w").pack(side="left")
        ctk.CTkButton(
            bal_row, text="-", width=26, height=24, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_balance(-0.05),
        ).pack(side="left", padx=(0, 4))
        ctk.CTkSlider(
            bal_row,
            from_=-1.0,
            to=1.0,
            number_of_steps=40,
            variable=self.balance_var,
            command=lambda v: self.balance_lbl.set(self._format_balance(float(v))),
            button_color=ICE_BLUE,
            progress_color=BLUE,
            fg_color=BG_DARK,
        ).pack(side="left", fill="x", expand=True, padx=4)
        ctk.CTkButton(
            bal_row, text="+", width=26, height=24, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_balance(0.05),
        ).pack(side="left", padx=(4, 6))
        ctk.CTkButton(
            bal_row, text="Center", width=62, height=24, fg_color=CARD_ALT, hover_color=BORDER_COLOR,
            command=self._center_balance
        ).pack(side="right", padx=(6, 0))
        ctk.CTkLabel(bal_row, textvariable=self.balance_lbl, text_color=ICE_BLUE, font=ctk.CTkFont(weight="bold"), width=58).pack(side="right")

        wid_row = ctk.CTkFrame(spatial_card, fg_color="transparent")
        wid_row.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkLabel(wid_row, text="Stereo Width / Spatial", text_color=TEXT_MAIN, width=130, anchor="w").pack(side="left")
        ctk.CTkButton(
            wid_row, text="-", width=26, height=24, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_width(-0.05),
        ).pack(side="left", padx=(0, 4))
        ctk.CTkSlider(
            wid_row,
            from_=0.0,
            to=1.6,
            number_of_steps=32,
            variable=self.width_var,
            command=lambda v: self._on_width_drag(float(v)),
            button_color=ICE_BLUE,
            progress_color=BLUE,
            fg_color=BG_DARK,
        ).pack(side="left", fill="x", expand=True, padx=4)
        ctk.CTkButton(
            wid_row, text="+", width=26, height=24, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_width(0.05),
        ).pack(side="left", padx=(4, 6))
        ctk.CTkLabel(wid_row, textvariable=self.width_lbl, text_color=ICE_BLUE, font=ctk.CTkFont(weight="bold"), width=58).pack(side="right")

        toggles_row = ctk.CTkFrame(spatial_card, fg_color="transparent")
        toggles_row.pack(fill="x", padx=14, pady=(0, 10))
        ctk.CTkCheckBox(
            toggles_row, text="Mono Audio (L+R)", variable=self.mono_var, command=self._on_mono_toggle,
            fg_color=BLUE, hover_color=BLUE_HOVER, border_color=BORDER_COLOR, text_color=TEXT_MAIN
        ).pack(side="left", padx=(0, 12))
        ctk.CTkCheckBox(
            toggles_row, text="Smart Peak Limiter", variable=self.limiter_var,
            fg_color=BLUE, hover_color=BLUE_HOVER, border_color=BORDER_COLOR, text_color=TEXT_MAIN
        ).pack(side="left", padx=(0, 12))
        ctk.CTkCheckBox(
            toggles_row, text="Per-Mode Profiles", variable=self.per_mode_profiles_var,
            fg_color=BLUE, hover_color=BLUE_HOVER, border_color=BORDER_COLOR, text_color=TEXT_MAIN
        ).pack(side="left")
        ctk.CTkButton(
            toggles_row, text="Reset Gaming", width=102, height=26, fg_color=CARD_ALT, hover_color=BORDER_COLOR,
            command=lambda: self._on_gaming_preset_select("Default", reset_spatial=True)
        ).pack(side="right")

        return page

    # ------------------------------------------------------------------
    # Page 4: Music Mode (Genre Presets + Live Music EQ)
    # ------------------------------------------------------------------
    def _build_music_page(self, parent: ctk.CTkFrame) -> ctk.CTkFrame:
        page = ctk.CTkFrame(parent, fg_color="transparent")

        genre_card = self._card(page)
        genre_card.pack(fill="x", pady=(0, 10))
        hdr = self._card_header(genre_card, "Music Mode Genres (1-Click Earphone Tuning)", "music_genres")
        ctk.CTkButton(
            hdr, text="Reset Music", width=96, height=24, fg_color=CARD_ALT, hover_color=BORDER_COLOR,
            border_color=BORDER_COLOR, border_width=1, font=ctk.CTkFont(size=11, weight="bold"),
            command=lambda: self._on_gaming_preset_select("Default", reset_spatial=True)
        ).pack(side="right", padx=(0, 8))

        genres = list(MUSIC_GENRE_PRESETS.keys())
        for row_genres in (genres[:4], genres[4:]):
            g_row = ctk.CTkFrame(genre_card, fg_color="transparent")
            g_row.pack(fill="x", padx=14, pady=(0, 7))
            for g_name in row_genres:
                btn = ctk.CTkButton(
                    g_row,
                    text=g_name,
                    height=32,
                    corner_radius=8,
                    fg_color=CARD_ALT,
                    hover_color=BORDER_COLOR,
                    text_color=TEXT_MAIN,
                    font=ctk.CTkFont(size=12, weight="bold"),
                    command=lambda gn=g_name: self._on_music_genre_select(gn),
                )
                btn.pack(side="left", fill="x", expand=True, padx=4)
                self.music_genre_btns[g_name] = btn

        bands_card = self._card(page)
        bands_card.pack(fill="x", pady=(0, 10))
        self._card_header(bands_card, "Live Music EQ Sliders (Synced with Active Genre)", "four_band_eq")
        self._build_fine_eq_sliders(bands_card)

        music_opts = self._card(page)
        music_opts.pack(fill="both", expand=True)
        self._card_header(music_opts, "Soundstage & Protection", "spatial_protection")
        wid_row = ctk.CTkFrame(music_opts, fg_color="transparent")
        wid_row.pack(fill="x", padx=14, pady=(0, 8))
        ctk.CTkLabel(wid_row, text="Stereo Width", text_color=TEXT_MAIN, width=130, anchor="w").pack(side="left")
        ctk.CTkButton(
            wid_row, text="-", width=26, height=24, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_width(-0.05),
        ).pack(side="left", padx=(0, 4))
        ctk.CTkSlider(
            wid_row, from_=0.0, to=1.6, number_of_steps=32, variable=self.width_var,
            command=lambda v: self._on_width_drag(float(v)),
            button_color=ICE_BLUE, progress_color=BLUE, fg_color=BG_DARK,
        ).pack(side="left", fill="x", expand=True, padx=4)
        ctk.CTkButton(
            wid_row, text="+", width=26, height=24, corner_radius=6,
            fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN, font=ctk.CTkFont(weight="bold"),
            command=lambda: self._step_width(0.05),
        ).pack(side="left", padx=(4, 6))
        ctk.CTkLabel(wid_row, textvariable=self.width_lbl, text_color=ICE_BLUE, font=ctk.CTkFont(weight="bold"), width=58).pack(side="right")

        lim_row = ctk.CTkFrame(music_opts, fg_color="transparent")
        lim_row.pack(fill="x", padx=14, pady=(0, 10))
        ctk.CTkCheckBox(
            lim_row, text="Mono Audio (L+R)", variable=self.mono_var, command=self._on_mono_toggle,
            fg_color=BLUE, hover_color=BLUE_HOVER, border_color=BORDER_COLOR, text_color=TEXT_MAIN
        ).pack(side="left", padx=(0, 18))
        ctk.CTkCheckBox(
            lim_row, text="Smart Peak Limiter (Protects Earphones on Hip-Hop / EDM)",
            variable=self.limiter_var, fg_color=BLUE, hover_color=BLUE_HOVER, border_color=BORDER_COLOR, text_color=TEXT_MAIN
        ).pack(side="left")

        return page

    # ------------------------------------------------------------------
    # Page 5: Guide
    # ------------------------------------------------------------------
    def _build_help_page(self, parent: ctk.CTkFrame) -> ctk.CTkFrame:
        page = ctk.CTkFrame(parent, fg_color="transparent")
        card = self._card(page)
        card.pack(fill="both", expand=True)
        box = ctk.CTkTextbox(
            card,
            fg_color=CARD_BG,
            text_color=TEXT_MAIN,
            font=ctk.CTkFont(family="Segoe UI", size=12),
            wrap="word",
            border_width=0,
        )
        box.pack(fill="both", expand=True, padx=12, pady=12)
        box.insert("1.0", INSTRUCTIONS_TEXT)
        box.configure(state="disabled")
        return page

    # ------------------------------------------------------------------
    # Handlers & Auto-Scan
    # ------------------------------------------------------------------
    def _on_tab_change(self, choice: str) -> None:
        self.tab_var.set(choice)
        self.page_title_var.set(choice)
        self.page_subtitle_var.set(TAB_SUBTITLES.get(choice, ""))

        for name, btn in self.nav_btns.items():
            if name == choice:
                btn.configure(
                    fg_color=BLUE,
                    hover_color=BLUE_HOVER,
                    border_color=ICE_BLUE,
                    text_color=BG_DARK,
                )
            else:
                btn.configure(
                    fg_color="transparent",
                    hover_color=CARD_ALT,
                    border_color=SIDEBAR_BG,
                    text_color=TEXT_MAIN,
                )

        for p in (self.page_p2l, self.page_l2p, self.page_gaming, self.page_music, self.page_help):
            p.pack_forget()
        if choice == "Phone → Laptop":
            self.page_p2l.pack(fill="both", expand=True)
        elif choice == "Laptop → Phone":
            self.page_l2p.pack(fill="both", expand=True)
            self._scan_phones(manual=False)
        elif choice == "Gaming Mode":
            self.page_gaming.pack(fill="both", expand=True)
        elif choice == "Music Mode":
            self.page_music.pack(fill="both", expand=True)
        else:
            self.page_help.pack(fill="both", expand=True)

    def _on_mode_pill(self, label: str) -> None:
        prev_mode = self.mode_var.get()
        mode = LABEL_TO_MODE.get(label, "USB")
        if self.per_mode_profiles_var.get() and prev_mode != mode:
            self.mode_profiles[prev_mode] = self._current_profile_dict()
            if mode in self.mode_profiles:
                self._apply_profile_dict(self.mode_profiles[mode])
        self.mode_var.set(mode)
        for f in (self.usb_frame, self.wadb_frame, self.wifi_frame, self.bt_frame):
            f.pack_forget()
        if mode == "USB":
            self.usb_frame.pack(fill="x")
            self.rx_status_var.set("USB mode ready. Plug Type-C with USB Debugging ON and click Start Receiver.")
        elif mode == "WADB":
            self.wadb_frame.pack(fill="x")
            self.rx_status_var.set("Wireless ADB ready. Enable via USB once, then unplug and click Start Receiver.")
        elif mode == "WIFI":
            self.wifi_frame.pack(fill="x")
            self.rx_status_var.set(f"Wi-Fi ready. Click Start Receiver to broadcast {get_local_ip()}.")
        else:
            self.bt_frame.pack(fill="x")
            self.rx_status_var.set("Bluetooth ready. Click Scan to pick your paired phone.")

    def _toggle_mute(self) -> None:
        muted = not self.muted_var.get()
        self.muted_var.set(muted)
        if muted:
            self.mute_btn.configure(text="Muted", fg_color=AMBER, border_color=AMBER, text_color=BG_DARK)
        else:
            self.mute_btn.configure(text="Mute", fg_color=CARD_ALT, border_color=BORDER_COLOR, text_color=TEXT_MAIN)

    def _selected_device_id(self) -> int | None:
        label = self.device_var.get()
        for idx, text in self.output_devices:
            if text == label:
                return idx
        return None

    def _check_usb_common(self, set_status) -> None:
        adb = find_adb()
        if not adb:
            messagebox.showerror("ADB Missing", "adb.exe not found in Android SDK platform-tools.")
            return
        set_status("Checking USB phone...")

        def work() -> None:
            try:
                serial = get_physical_phone_serial(adb)
                msg = (
                    f"USB phone connected: {serial}"
                    if serial
                    else "No USB phone found. Enable USB Debugging and tap Allow on your phone."
                )
            except Exception as exc:
                msg = f"USB check failed: {exc}"
            self.root.after(0, lambda: set_status(msg))

        threading.Thread(target=work, daemon=True).start()

    def _check_usb_phone(self) -> None:
        self._check_usb_common(self.rx_status_var.set)

    def _install_apk_common(self, set_status) -> None:
        adb = find_adb()
        if not adb:
            messagebox.showerror("ADB Missing", "adb.exe not found.")
            return
        if not os.path.isfile(APK_PATH):
            messagebox.showerror("APK Missing", f"APK not found at:\n{APK_PATH}")
            return
        set_status("Checking connected USB phone...")

        def work() -> None:
            try:
                serial = get_physical_phone_serial(adb)
                if not serial:
                    self.root.after(0, lambda: set_status("No USB phone found. Plug Type-C with USB Debugging ON."))
                    return
                self.root.after(0, lambda: set_status(f"Installing CrossWave ({os.path.basename(APK_PATH)}) on {serial}..."))
                res = subprocess.run(
                    [adb, "-s", serial, "install", "-r", APK_PATH],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    timeout=60,
                    creationflags=_win_flags(),
                )
                msg = (
                    f"CrossWave installed on {serial}!"
                    if res.returncode == 0
                    else f"Install failed: {res.stderr.strip() or res.stdout.strip()}"
                )
            except Exception as exc:
                msg = f"Install error: {exc}"
            self.root.after(0, lambda: set_status(msg))

        threading.Thread(target=work, daemon=True).start()

    def _install_apk(self) -> None:
        self._install_apk_common(self.rx_status_var.set)

    def _start_shizuku_manual(self) -> None:
        adb = find_adb()
        if not adb:
            messagebox.showerror("ADB Missing", "adb.exe not found.")
            return
        self.rx_status_var.set("Checking Shizuku on connected USB phone...")

        def work() -> None:
            try:
                serial = get_physical_phone_serial(adb)
                if not serial:
                    self.root.after(0, lambda: self.rx_status_var.set("No USB phone detected. Plug Type-C with USB Debugging ON."))
                    return
                ok, msg = start_shizuku_over_adb(adb, serial)
                self._shizuku_checked_serial = serial if ok else None
            except Exception as exc:
                msg = f"Shizuku USB error: {exc}"
            self.root.after(0, lambda: self.rx_status_var.set(msg))

        threading.Thread(target=work, daemon=True).start()

    def _enable_wireless_adb(self) -> None:
        adb = find_adb()
        if not adb:
            messagebox.showerror("ADB Missing", "adb.exe not found.")
            return
        self.rx_status_var.set("Enabling Wireless ADB on connected USB phone...")

        def work() -> None:
            try:
                serial = get_physical_phone_serial(adb)
                if not serial:
                    self.root.after(0, lambda: self.rx_status_var.set("Plug USB once with USB Debugging ON first."))
                    return
                ip_res = subprocess.run(
                    [adb, "-s", serial, "shell", "ip", "-f", "inet", "addr", "show", "wlan0"],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    timeout=8,
                    creationflags=_win_flags(),
                )
                m = re.search(r"inet\s+(\d+\.\d+\.\d+\.\d+)", ip_res.stdout)
                if not m:
                    self.root.after(0, lambda: self.rx_status_var.set("Connect phone to Wi-Fi first, then retry."))
                    return
                ip = m.group(1)
                tcp_res = subprocess.run(
                    [adb, "-s", serial, "tcpip", "5555"],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    timeout=10,
                    creationflags=_win_flags(),
                )
                if tcp_res.returncode != 0:
                    err = tcp_res.stderr.strip() or tcp_res.stdout.strip()
                    self.root.after(0, lambda: self.rx_status_var.set(f"Wireless ADB failed: {err}"))
                    return
                self.root.after(0, lambda: (
                    self.wadb_ip_var.set(ip),
                    self._persist(),
                    self.rx_status_var.set(f"Wireless ADB ready on {ip}:5555. Unplug USB and click Start Receiver."),
                ))
            except Exception as exc:
                self.root.after(0, lambda: self.rx_status_var.set(f"Wireless ADB error: {exc}"))

        threading.Thread(target=work, daemon=True).start()

    def _scan_bt(self) -> None:
        self.rx_status_var.set("Scanning paired Bluetooth devices...")

        def work() -> None:
            try:
                res = subprocess.run(
                    ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", BT_SCRIPT, "-Action", "list"],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    timeout=15,
                    creationflags=_win_flags(),
                )
                if res.returncode != 0:
                    self.root.after(0, lambda: self.rx_status_var.set(f"Scan failed: {res.stderr.strip()}"))
                    return
                parsed = json.loads(res.stdout.strip() or "[]")
                if isinstance(parsed, dict):
                    parsed = [parsed]
                self.bt_devices = parsed
                names = [d["Name"] for d in parsed]

                def update() -> None:
                    if names:
                        self.bt_menu.configure(values=names)
                        self.bt_device_var.set(names[0])
                        self.rx_status_var.set(f"Found {len(names)} paired phone(s). Click Start Receiver.")
                    else:
                        self.rx_status_var.set("No paired Bluetooth phones found. Pair in Windows Bluetooth settings first.")

                if not self._closing:
                    try:
                        self.root.after(0, update)
                    except RuntimeError:
                        pass
            except Exception as exc:
                self.root.after(0, lambda: self.rx_status_var.set(f"Bluetooth error: {exc}"))

        threading.Thread(target=work, daemon=True).start()

    def _step_delay(self, delta_ms: int) -> None:
        val = max(0, min(150, int(self.sync_delay_var.get()) + delta_ms))
        self.sync_delay_var.set(val)
        self.sync_delay_label_var.set(f"{val} ms")

    def _step_eq_band(self, var: ctk.DoubleVar, lbl_var: ctk.StringVar, delta_db: float) -> None:
        val = max(-12.0, min(12.0, round((float(var.get()) + delta_db) * 2.0) / 2.0))
        var.set(val)
        self._on_eq_band_drag(var, lbl_var)

    def _step_balance(self, delta: float) -> None:
        val = max(-1.0, min(1.0, round((float(self.balance_var.get()) + delta) * 20.0) / 20.0))
        self.balance_var.set(val)
        self.balance_lbl.set(self._format_balance(val))

    def _on_width_drag(self, val: float) -> None:
        self.mono_var.set(False)
        self.width_lbl.set(f"{int(round(val * 100))}%")

    def _on_mono_toggle(self) -> None:
        self._refresh_eq_labels()

    def _step_width(self, delta: float) -> None:
        self.mono_var.set(False)
        val = max(0.0, min(1.6, round((float(self.width_var.get()) + delta) * 20.0) / 20.0))
        self.width_var.set(val)
        self.width_lbl.set(f"{int(round(val * 100))}%")

    def _refresh_music_genre_buttons(self) -> None:
        active = self.music_genre_var.get() if self.eq_mode_var.get() == "Music" else ""
        for name, btn in self.music_genre_btns.items():
            if name == active:
                btn.configure(fg_color=BLUE, hover_color=BLUE_HOVER, text_color=BG_DARK)
            else:
                btn.configure(fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN)

    def _refresh_eq_labels(self) -> None:
        self.sub_bass_lbl.set(f"{self.sub_bass_var.get():+.1f} dB")
        self.bass_lbl.set(f"{self.bass_var.get():+.1f} dB")
        self.mids_lbl.set(f"{self.mids_var.get():+.1f} dB")
        self.treble_lbl.set(f"{self.treble_var.get():+.1f} dB")
        self.balance_lbl.set(self._format_balance(float(self.balance_var.get())))
        self.width_lbl.set("Mono" if self.mono_var.get() else f"{int(round(self.width_var.get() * 100))}%")

    def _apply_band_dict(self, vals: dict[str, float]) -> None:
        self.sub_bass_var.set(vals["sub_bass"])
        self.bass_var.set(vals["bass"])
        self.mids_var.set(vals["mids"])
        self.treble_var.set(vals["treble"])
        self._refresh_eq_labels()

    def _on_gaming_preset_select(self, choice: str, reset_spatial: bool = False) -> None:
        if choice in GAMING_PRESETS:
            self._apply_band_dict(GAMING_PRESETS[choice])
            self.gaming_preset_var.set(choice)
            if choice == "Default":
                self.eq_mode_var.set("Default")
                self.active_tuning_var.set("Default Sound")
            else:
                self.eq_mode_var.set("Gaming")
                self.active_tuning_var.set(f"Gaming: {choice}")
        if reset_spatial:
            self.balance_var.set(0.0)
            self.width_var.set(1.0)
            self.mono_var.set(False)
            self.limiter_var.set(True)
            self._refresh_eq_labels()
        self._refresh_music_genre_buttons()

    def _on_music_genre_select(self, genre: str) -> None:
        if genre in MUSIC_GENRE_PRESETS:
            self._apply_band_dict(MUSIC_GENRE_PRESETS[genre])
            self.music_genre_var.set(genre)
            self.eq_mode_var.set("Music")
            self.gaming_preset_var.set("Custom")
            self.active_tuning_var.set(f"Music: {genre}")
            self._refresh_music_genre_buttons()

    def _on_eq_band_drag(self, var: ctk.DoubleVar, lbl_var: ctk.StringVar) -> None:
        lbl_var.set(f"{float(var.get()):+.1f} dB")
        self.eq_mode_var.set("Custom")
        self.gaming_preset_var.set("Custom")
        self.active_tuning_var.set("Custom EQ")
        self._refresh_music_genre_buttons()

    def _center_balance(self) -> None:
        self.balance_var.set(0.0)
        self.balance_lbl.set("Center")

    def _reset_p2l(self) -> None:
        self.gain_var.set(1.0)
        self.gain_label_var.set("100%")
        self.latency_var.set("Ultra Low (~10 ms)")
        self.sync_delay_var.set(0)
        self.sync_delay_label_var.set("0 ms")
        if self.muted_var.get():
            self._toggle_mute()
        self.rx_status_var.set("Phone → Laptop controls reset to default.")

    def _reset_l2p(self) -> None:
        self.tx_gain_var.set(1.0)
        self.tx_gain_label_var.set("100%")
        self.tx_status_var.set("Laptop → Phone boost reset to 100%.")

    def _reset_all(self) -> None:
        self._reset_p2l()
        self._reset_l2p()
        self._on_gaming_preset_select("Default", reset_spatial=True)
        self._persist()
        self.rx_status_var.set("All CrossWave settings reset to defaults.")

    def _cycle_preset(self) -> None:
        cur = self.eq_mode_var.get()
        if cur == "Default":
            self._on_gaming_preset_select("FPS Footsteps")
            self.rx_status_var.set("Sound Mode: Gaming (FPS Footsteps)")
        elif cur == "Gaming":
            genre = self.music_genre_var.get()
            self._on_music_genre_select(genre)
            self.rx_status_var.set(f"Sound Mode: Music ({genre})")
        else:
            self._on_gaming_preset_select("Default")
            self.rx_status_var.set("Sound Mode: Default Sound")

    def _toggle_startup(self) -> None:
        ok = set_launch_at_startup(bool(self.startup_var.get()))
        if ok:
            state = "enabled (starts minimized in tray)" if self.startup_var.get() else "disabled"
            self.rx_status_var.set(f"Launch with Windows {state}.")
        else:
            self.startup_var.set(get_launch_at_startup())
            self.rx_status_var.set("Could not update Windows startup setting.")

    def _toggle_record(self) -> None:
        if self.receiver.is_recording():
            path = self.receiver.stop_recording()
            self.rec_btn.configure(text="Rec .wav", fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN)
            if path:
                self.rx_status_var.set(f"Saved recording: {path}")
            return
        if not self.receiver.running:
            self.rx_status_var.set("Start Receiver first to record audio.")
            return
        path = self.receiver.start_recording()
        self.rec_btn.configure(text="Stop Rec", fg_color=RED, hover_color=RED_HOVER, text_color=TEXT_MAIN)
        self.rx_status_var.set(f"Recording to {os.path.basename(path)}...")

    def _update_levels(self, left: float, right: float, clipped: bool) -> None:
        self.meter_l.set(left)
        self.meter_r.set(right)
        color = RED if clipped else (AMBER if max(left, right) > 0.85 else CYAN)
        self.meter_l.configure(progress_color=color)
        self.meter_r.configure(progress_color=color)
        if clipped:
            self.clip_lbl.configure(text_color=RED)
            if self._clip_after_id:
                try:
                    self.root.after_cancel(self._clip_after_id)
                except Exception:
                    pass
            self._clip_after_id = self.root.after(1200, lambda: self.clip_lbl.configure(text_color=TEXT_MUTED))

    def _toggle_rx(self) -> None:
        if self.receiver.running:
            self._usb_auto_suppressed = True
            self.receiver.stop(preserve_status=False)
        else:
            self._usb_auto_suppressed = False
            self._start_rx()

    def _start_rx(self) -> None:
        self._persist()
        self.rx_btn.configure(text="Stop Receiver", fg_color=RED, hover_color=RED_HOVER, text_color=TEXT_MAIN)
        bt_match = next((d for d in self.bt_devices if d["Name"] == self.bt_device_var.get()), None)
        self.receiver.start(
            mode=self.mode_var.get(),
            dev_id=self._selected_device_id(),
            latency_label=self.latency_var.get(),
            get_sound=self._get_sound_settings,
            get_delay_ms=lambda: int(self.sync_delay_var.get()),
            is_muted=lambda: bool(self.muted_var.get()),
            get_auto_reconnect=lambda: bool(self.auto_reconnect_var.get()),
            wadb_ip=self.wadb_ip_var.get(),
            bt_device=bt_match,
        )

    def _usb_watch_loop(self) -> None:
        import time

        while not self._closing:
            time.sleep(2.5)
            try:
                if self._closing or (not self.usb_auto_start_var.get() and not self.shizuku_auto_start_var.get()):
                    continue
            except RuntimeError:
                break
            adb = self._adb_cached or find_adb()
            if not adb:
                continue
            self._adb_cached = adb
            try:
                serial = get_physical_phone_serial(adb)
            except Exception:
                serial = None
            if not serial:
                self._usb_auto_suppressed = False
                self._shizuku_checked_serial = None
                continue

            if self.shizuku_auto_start_var.get() and self._shizuku_checked_serial != serial:
                self._shizuku_checked_serial = serial
                try:
                    ok, msg = start_shizuku_over_adb(adb, serial)
                    if ok and "started" in msg.lower():
                        self.root.after(0, lambda m=msg: self.rx_status_var.set(m))
                except Exception:
                    pass

            if (
                self.usb_auto_start_var.get()
                and self.mode_var.get() == "USB"
                and not self.receiver.running
                and not self._usb_auto_suppressed
            ):
                self.root.after(0, self._auto_start_usb)

    def _auto_start_usb(self) -> None:
        if not self._closing and not self.receiver.running and self.mode_var.get() == "USB":
            self.rx_status_var.set("USB phone detected — auto-starting...")
            self._start_rx()

    def _on_rx_stopped(self, preserve: bool) -> None:
        self.rx_btn.configure(text="Start Receiver", fg_color=BLUE, hover_color=BLUE_HOVER, text_color=BG_DARK)
        self.rec_btn.configure(text="Rec .wav", fg_color=CARD_ALT, hover_color=BORDER_COLOR, text_color=TEXT_MAIN)
        self.meter_l.set(0.0)
        self.meter_r.set(0.0)
        self.clip_lbl.configure(text_color=TEXT_MUTED)
        if not preserve:
            self.rx_status_var.set("Stopped.")

    def _scan_phones(self, manual: bool = True) -> None:
        if self.auto_scanning:
            return
        self.auto_scanning = True
        if manual:
            self.tx_status_var.set("Scanning Wi-Fi for phones...")

        def work() -> None:
            try:
                found = scan_udp_receivers(duration_s=2.0 if manual else 1.5)
            except Exception as exc:
                if manual:
                    self.root.after(0, lambda: self.tx_status_var.set(f"Scan error: {exc}"))
                found = {}
            finally:
                self.auto_scanning = False

            def update() -> None:
                if found:
                    self.discovered_phones.update(found)
                labels = list(self.discovered_phones.keys())
                if labels:
                    self.found_menu.configure(values=labels)
                    if self.found_phone_var.get() not in labels:
                        self.found_phone_var.set(labels[0])
                    if not self.target_ips_var.get().strip():
                        self.target_ips_var.set(self.discovered_phones[labels[0]])
                    self.tx_status_var.set(f"Detected {len(labels)} phone(s). Click Start Laptop → Phone.")
                elif manual:
                    self.tx_status_var.set("No phones found. Open CrossWave on your phone -> Laptop → Phone -> Listen, then Scan.")

            if not self._closing:
                try:
                    self.root.after(0, update)
                except RuntimeError:
                    pass

        threading.Thread(target=work, daemon=True).start()

    def _add_found_ip(self, found_var: ctk.StringVar, target_var: ctk.StringVar) -> None:
        ip = self.discovered_phones.get(found_var.get())
        if not ip:
            return
        existing = [x.strip() for x in target_var.get().split(",") if x.strip()]
        if ip not in existing:
            existing.append(ip)
        target_var.set(", ".join(existing))

    def _toggle_tx(self) -> None:
        if self.sender.sending:
            self.sender.stop(preserve_status=False)
            return
        ips = [x.strip() for x in self.target_ips_var.get().split(",") if x.strip()]
        if not ips:
            self.tx_status_var.set("Enter Target IP(s) or click Scan Phones first.")
            return
        if not self.loopback_devices:
            self.tx_status_var.set("No Windows WASAPI loopback device found.")
            return
        dev = next((d for d in self.loopback_devices if d[1] == self.lb_var.get()), self.loopback_devices[0])
        self._persist()
        self.tx_btn.configure(text="Stop Laptop → Phone", fg_color=RED, hover_color=RED_HOVER, text_color=TEXT_MAIN)
        self.sender.start(ips, dev, get_gain=lambda: float(self.tx_gain_var.get()))

    def _on_tx_stopped(self, preserve: bool) -> None:
        self.tx_btn.configure(text="Start Laptop → Phone", fg_color=BLUE, hover_color=BLUE_HOVER, text_color=BG_DARK)
        if not preserve:
            self.tx_status_var.set("Stopped.")

    def _restore_from_tray(self) -> None:
        if self._closing:
            return
        self.root.deiconify()
        self.root.lift()
        self.root.focus_force()

    def _on_close(self) -> None:
        if self.close_to_tray_var.get():
            self._persist()
            self.root.withdraw()
            return
        self._exit_app()

    def _exit_app(self) -> None:
        if self._closing:
            return
        self._closing = True
        self._persist()
        self.hotkeys.stop()
        self.tray.stop()
        self.sender.stop(preserve_status=True)
        self.receiver.stop(preserve_status=True)
        self.root.destroy()


def main() -> None:
    ctk.set_appearance_mode("dark")
    root = ctk.CTk()
    CrossWaveWindow(root, start_minimized="--minimized" in sys.argv)
    root.mainloop()


if __name__ == "__main__":
    main()
