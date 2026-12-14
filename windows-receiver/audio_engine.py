from array import array
from dataclasses import dataclass
from datetime import datetime
import json
import math
import os
import queue
import socket
import struct
import subprocess
import sys
import threading
import time
from typing import Callable
import wave

if os.name == "nt":
    import winreg

import pyaudiowpatch as pa
import sounddevice as sd

SAMPLE_RATE = 48000
CHANNELS = 2
FRAME_BYTES = 4
STREAM_PORT = 8888
DISCOVERY_PORT = 8889
EQ_MODE_PRESETS: dict[str, dict[str, float]] = {
    "Default": {"sub_bass": 0.0, "bass": 0.0, "mids": 0.0, "treble": 0.0},
    "Gaming": {"sub_bass": -5.0, "bass": -2.0, "mids": 5.0, "treble": 3.0},
    "Music": {"sub_bass": 4.0, "bass": 3.0, "mids": 0.5, "treble": 2.5},
}
GAMING_PRESETS: dict[str, dict[str, float]] = {
    "Default": {"sub_bass": 0.0, "bass": 0.0, "mids": 0.0, "treble": 0.0},
    "FPS Footsteps": {"sub_bass": -5.5, "bass": -2.5, "mids": 5.5, "treble": 3.5},
    "Battle Royale": {"sub_bass": -3.0, "bass": 0.0, "mids": 4.0, "treble": 2.5},
    "Balanced Gaming": {"sub_bass": 1.0, "bass": 1.5, "mids": 2.5, "treble": 2.0},
}
MUSIC_GENRE_PRESETS: dict[str, dict[str, float]] = {
    "Balanced": {"sub_bass": 1.5, "bass": 1.0, "mids": 0.5, "treble": 1.5},
    "Hip-Hop": {"sub_bass": 5.5, "bass": 4.0, "mids": -1.0, "treble": 2.0},
    "EDM / Bass": {"sub_bass": 6.0, "bass": 4.5, "mids": -1.5, "treble": 3.0},
    "Pop": {"sub_bass": 1.5, "bass": 2.0, "mids": 2.5, "treble": 2.5},
    "Rock": {"sub_bass": 2.0, "bass": 3.0, "mids": 1.5, "treble": 3.5},
    "R&B / Lo-Fi": {"sub_bass": 4.0, "bass": 2.5, "mids": 1.0, "treble": -1.0},
    "Vocal": {"sub_bass": -3.0, "bass": -1.0, "mids": 4.5, "treble": 2.0},
    "Classical": {"sub_bass": 1.0, "bass": 0.5, "mids": 1.5, "treble": 3.0},
}
RECORDINGS_DIR = os.path.join(os.path.expanduser("~"), "Downloads", "CrossWave Recordings")


@dataclass(frozen=True)
class SoundSettings:
    gain: float = 1.0
    sub_bass: float = 0.0
    bass: float = 0.0
    mids: float = 0.0
    treble: float = 0.0
    balance: float = 0.0
    width: float = 1.0
    mono: bool = False
    limiter: bool = True

IS_FROZEN = getattr(sys, "frozen", False)
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
BUNDLE_DIR = getattr(sys, "_MEIPASS", BASE_DIR)
APP_DIR = os.path.dirname(sys.executable) if IS_FROZEN else BASE_DIR
PROJECT_DIR = os.path.dirname(BASE_DIR)
CONFIG_DIR = (
    os.path.join(os.environ.get("LOCALAPPDATA", APP_DIR), "CrossWave")
    if IS_FROZEN
    else BASE_DIR
)

APK_CANDIDATES = [
    os.path.join(APP_DIR, "CrossWave.apk"),
    os.path.join(APP_DIR, "AudioBridge.apk"),
    os.path.join(BUNDLE_DIR, "app-debug.apk"),
    os.path.join(PROJECT_DIR, "CrossWave.apk"),
    os.path.join(PROJECT_DIR, "AudioBridge.apk"),
    os.path.join(
        PROJECT_DIR,
        "android-app",
        "app",
        "build",
        "outputs",
        "apk",
        "debug",
        "app-debug.apk",
    ),
]
APK_PATH = next((p for p in APK_CANDIDATES if os.path.isfile(p)), APK_CANDIDATES[0])
BT_SCRIPT = os.path.join(BUNDLE_DIR, "bt_sink.ps1")
ICON_PATH = os.path.join(BUNDLE_DIR, "app_icon.ico")
LOGO_PNG_PATH = os.path.join(BUNDLE_DIR, "app_logo.png")

DEFAULT_ADB_PATHS = [
    os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk", "platform-tools", "adb.exe"),
    "adb.exe",
]


def _win_flags(detached: bool = False) -> int:
    if os.name != "nt":
        return 0
    flags = subprocess.CREATE_NO_WINDOW
    if detached:
        flags |= subprocess.DETACHED_PROCESS
    return flags


def find_adb() -> str | None:
    for path in DEFAULT_ADB_PATHS:
        if path and (os.path.isfile(path) or path == "adb.exe"):
            try:
                res = subprocess.run(
                    [path, "version"],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    timeout=4,
                    creationflags=_win_flags(),
                )
                if res.returncode == 0:
                    return path
            except Exception:
                continue
    return None


def get_local_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"


def get_output_devices() -> list[tuple[int, str]]:
    devices = sd.query_devices()
    hostapis = sd.query_hostapis()
    wasapi_devices: list[tuple[int, str]] = []
    other_devices: list[tuple[int, str]] = []
    for idx, dev in enumerate(devices):
        if dev.get("max_output_channels", 0) >= 2:
            api_name = hostapis[dev["hostapi"]]["name"]
            label = f"[{api_name}] {dev['name']}"
            if "WASAPI" in api_name:
                wasapi_devices.append((idx, label))
            elif "DirectSound" in api_name or "MME" in api_name:
                other_devices.append((idx, label))
    result = wasapi_devices + other_devices
    if not result:
        for idx, dev in enumerate(devices):
            if dev.get("max_output_channels", 0) >= 1:
                result.append((idx, dev["name"]))
    return result


def get_loopback_devices() -> list[tuple[int, str, int, int]]:
    result: list[tuple[int, str, int, int]] = []
    try:
        p = pa.PyAudio()
        try:
            wasapi_info = p.get_host_api_info_by_type(pa.paWASAPI)
            default_out_idx = wasapi_info["defaultOutputDevice"]
            default_name = p.get_device_info_by_index(default_out_idx)["name"]
            for i in range(p.get_device_count()):
                dev = p.get_device_info_by_index(i)
                if dev.get("isLoopbackDevice"):
                    name = str(dev["name"])
                    rate = int(dev.get("defaultSampleRate", SAMPLE_RATE))
                    ch = max(1, int(dev.get("maxInputChannels", 2)))
                    entry = (int(dev["index"]), name, rate, ch)
                    if default_name in name:
                        result.insert(0, entry)
                    else:
                        result.append(entry)
        finally:
            p.terminate()
    except Exception:
        pass
    return result


def load_settings() -> dict:
    try:
        path = os.path.join(CONFIG_DIR, "settings.json")
        if not os.path.isfile(path) and IS_FROZEN:
            legacy = os.path.join(os.environ.get("LOCALAPPDATA", APP_DIR), "AudioBridge", "settings.json")
            if os.path.isfile(legacy):
                path = legacy
        with open(path, "r", encoding="utf-8") as f:
            return dict(json.load(f))
    except Exception:
        return {}


def save_settings(data: dict) -> None:
    try:
        os.makedirs(CONFIG_DIR, exist_ok=True)
        path = os.path.join(CONFIG_DIR, "settings.json")
        with open(path, "w", encoding="utf-8") as f:
            json.dump(data, f, indent=2)
    except Exception:
        pass


_RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
_RUN_NAME = "CrossWave"


def get_launch_at_startup() -> bool:
    if os.name != "nt":
        return False
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, _RUN_KEY, 0, winreg.KEY_READ) as key:
            winreg.QueryValueEx(key, _RUN_NAME)
            return True
    except OSError:
        return False


def set_launch_at_startup(enabled: bool) -> bool:
    if os.name != "nt":
        return False
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, _RUN_KEY, 0, winreg.KEY_SET_VALUE) as key:
            if enabled:
                if IS_FROZEN:
                    cmd = f'"{sys.executable}" --minimized'
                else:
                    pyw = os.path.join(os.path.dirname(sys.executable), "pythonw.exe")
                    runner = pyw if os.path.isfile(pyw) else sys.executable
                    script = os.path.join(BASE_DIR, "audio_bridge.py")
                    cmd = f'"{runner}" "{script}" --minimized'
                winreg.SetValueEx(key, _RUN_NAME, 0, winreg.REG_SZ, cmd)
            else:
                try:
                    winreg.DeleteValue(key, _RUN_NAME)
                except FileNotFoundError:
                    pass
        return True
    except OSError:
        return False


def ensure_adb_server(adb: str) -> None:
    try:
        with socket.create_connection(("127.0.0.1", 5037), timeout=0.25):
            return
    except OSError:
        pass
    subprocess.run(
        [adb, "start-server"],
        stdin=subprocess.DEVNULL,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        timeout=15,
        creationflags=_win_flags(detached=True),
    )


def get_physical_phone_serial(adb: str) -> str | None:
    ensure_adb_server(adb)
    for attempt in range(3):
        res = subprocess.run(
            [adb, "devices"],
            stdin=subprocess.DEVNULL,
            capture_output=True,
            text=True,
            timeout=10,
            creationflags=_win_flags(),
        )
        saw_authorizing = False
        for line in res.stdout.splitlines()[1:]:
            parts = line.strip().split()
            if len(parts) < 2 or parts[0].startswith("emulator-") or ":" in parts[0]:
                continue
            if parts[1] == "device":
                return parts[0]
            if parts[1] == "authorizing":
                saw_authorizing = True
        if not saw_authorizing or attempt == 2:
            break
        time.sleep(0.8)
    return None


SHIZUKU_PKG = "moe.shizuku.privileged.api"


def start_shizuku_over_adb(adb: str, serial: str) -> tuple[bool, str]:
    def shell(*args: str, timeout: int = 12) -> str:
        res = subprocess.run(
            [adb, "-s", serial, "shell", *args],
            stdin=subprocess.DEVNULL,
            capture_output=True,
            text=True,
            timeout=timeout,
            creationflags=_win_flags(),
        )
        return res.stdout.strip()

    if shell("pidof", "shizuku_server"):
        return True, "Shizuku is already running."

    pm_out = shell("pm", "path", SHIZUKU_PKG)
    if not pm_out.startswith("package:"):
        return False, "Shizuku app is not installed on this phone."

    base = pm_out.splitlines()[0].removeprefix("package:")
    lib_path = base.rsplit("/", 1)[0] + "/lib/arm64/libshizuku.so"
    shell(lib_path)
    time.sleep(2.0)
    if shell("pidof", "shizuku_server"):
        return True, "Shizuku started over USB!"

    shell("sh", f"/sdcard/Android/data/{SHIZUKU_PKG}/start.sh")
    time.sleep(1.5)
    if shell("pidof", "shizuku_server"):
        return True, "Shizuku started over USB!"
    return False, "Could not start shizuku_server; check Shizuku > View command on your phone."


def scan_udp_receivers(duration_s: float = 2.0) -> dict[str, str]:
    found: dict[str, str] = {}
    local_ip = get_local_ip()
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as udp:
        udp.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        udp.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        udp.bind(("", DISCOVERY_PORT))
        udp.settimeout(0.4)
        deadline = time.monotonic() + duration_s
        while time.monotonic() < deadline:
            try:
                data, addr = udp.recvfrom(512)
                msg = data.decode("utf-8", errors="ignore").strip()
                parts = msg.split("|")
                if len(parts) >= 3 and parts[0] == "AUDIO_BRIDGE":
                    ip = addr[0]
                    if ip == local_ip:
                        continue
                    found[f"{parts[1]} ({ip})"] = ip
            except socket.timeout:
                continue
    return found


def apply_gain_pcm(raw: bytes, gain: float) -> bytes:
    if abs(gain - 1.0) < 0.005 or len(raw) < FRAME_BYTES:
        return raw
    samples = array("h")
    samples.frombytes(raw)
    for i, sample in enumerate(samples):
        val = int(sample * gain)
        if val > 32767:
            val = 32767
        elif val < -32768:
            val = -32768
        samples[i] = val
    return samples.tobytes()


class _StereoBiquad:
    """Stateful second-order stereo IIR filter for 48 kHz PCM chunks."""

    def __init__(self, b0: float, b1: float, b2: float, a0: float, a1: float, a2: float) -> None:
        self.b0 = b0 / a0
        self.b1 = b1 / a0
        self.b2 = b2 / a0
        self.a1 = a1 / a0
        self.a2 = a2 / a0
        self.reset()

    def reset(self) -> None:
        self.xl1 = self.xl2 = self.yl1 = self.yl2 = 0.0
        self.xr1 = self.xr2 = self.yr1 = self.yr2 = 0.0

    @classmethod
    def high_pass(cls, freq_hz: float, q: float = 0.707) -> "_StereoBiquad":
        w0 = 2.0 * math.pi * freq_hz / SAMPLE_RATE
        cos_w0 = math.cos(w0)
        alpha = math.sin(w0) / (2.0 * q)
        return cls((1.0 + cos_w0) * 0.5, -(1.0 + cos_w0), (1.0 + cos_w0) * 0.5, 1.0 + alpha, -2.0 * cos_w0, 1.0 - alpha)

    @classmethod
    def peaking(cls, freq_hz: float, gain_db: float, q: float = 1.0) -> "_StereoBiquad":
        a = math.pow(10.0, gain_db / 40.0)
        w0 = 2.0 * math.pi * freq_hz / SAMPLE_RATE
        cos_w0 = math.cos(w0)
        alpha = math.sin(w0) / (2.0 * q)
        return cls(1.0 + alpha * a, -2.0 * cos_w0, 1.0 - alpha * a, 1.0 + alpha / a, -2.0 * cos_w0, 1.0 - alpha / a)

    @classmethod
    def low_shelf(cls, freq_hz: float, gain_db: float, slope: float = 0.85) -> "_StereoBiquad":
        a = math.pow(10.0, gain_db / 40.0)
        w0 = 2.0 * math.pi * freq_hz / SAMPLE_RATE
        cos_w0 = math.cos(w0)
        sin_w0 = math.sin(w0)
        alpha = sin_w0 / 2.0 * math.sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
        beta = 2.0 * math.sqrt(a) * alpha
        return cls(
            a * ((a + 1.0) - (a - 1.0) * cos_w0 + beta),
            2.0 * a * ((a - 1.0) - (a + 1.0) * cos_w0),
            a * ((a + 1.0) - (a - 1.0) * cos_w0 - beta),
            (a + 1.0) + (a - 1.0) * cos_w0 + beta,
            -2.0 * ((a - 1.0) + (a + 1.0) * cos_w0),
            (a + 1.0) + (a - 1.0) * cos_w0 - beta,
        )

    @classmethod
    def high_shelf(cls, freq_hz: float, gain_db: float, slope: float = 0.85) -> "_StereoBiquad":
        a = math.pow(10.0, gain_db / 40.0)
        w0 = 2.0 * math.pi * freq_hz / SAMPLE_RATE
        cos_w0 = math.cos(w0)
        sin_w0 = math.sin(w0)
        alpha = sin_w0 / 2.0 * math.sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
        beta = 2.0 * math.sqrt(a) * alpha
        return cls(
            a * ((a + 1.0) + (a - 1.0) * cos_w0 + beta),
            -2.0 * a * ((a - 1.0) + (a + 1.0) * cos_w0),
            a * ((a + 1.0) + (a - 1.0) * cos_w0 - beta),
            (a + 1.0) - (a - 1.0) * cos_w0 + beta,
            2.0 * ((a - 1.0) - (a + 1.0) * cos_w0),
            (a + 1.0) - (a - 1.0) * cos_w0 - beta,
        )

    def apply_floats(self, left: list[float], right: list[float]) -> None:
        b0, b1, b2, a1, a2 = self.b0, self.b1, self.b2, self.a1, self.a2
        xl1, xl2, yl1, yl2 = self.xl1, self.xl2, self.yl1, self.yl2
        xr1, xr2, yr1, yr2 = self.xr1, self.xr2, self.yr1, self.yr2
        for i in range(len(left)):
            x = left[i]
            y = b0 * x + b1 * xl1 + b2 * xl2 - a1 * yl1 - a2 * yl2
            xl2, xl1, yl2, yl1 = xl1, x, yl1, y
            left[i] = y

            x = right[i]
            y = b0 * x + b1 * xr1 + b2 * xr2 - a1 * yr1 - a2 * yr2
            xr2, xr1, yr2, yr1 = xr1, x, yr1, y
            right[i] = y
        self.xl1, self.xl2, self.yl1, self.yl2 = xl1, xl2, yl1, yl2
        self.xr1, self.xr2, self.yr1, self.yr2 = xr1, xr2, yr1, yr2


class StereoSoundProcessor:
    """Applies 4-band EQ, L/R balance, stereo width, smart limiter, and peak metering."""

    def __init__(self) -> None:
        self._cached_bands = (0.0, 0.0, 0.0, 0.0)
        self._sub_flt: _StereoBiquad | None = None
        self._bass_flt: _StereoBiquad | None = None
        self._mid_flt: _StereoBiquad | None = None
        self._treble_flt: _StereoBiquad | None = None

    def _sync_filters(self, cfg: SoundSettings) -> list[_StereoBiquad]:
        bands = (round(cfg.sub_bass, 1), round(cfg.bass, 1), round(cfg.mids, 1), round(cfg.treble, 1))
        if bands != self._cached_bands:
            self._cached_bands = bands
            self._sub_flt = _StereoBiquad.low_shelf(60.0, bands[0]) if abs(bands[0]) >= 0.25 else None
            self._bass_flt = _StereoBiquad.peaking(160.0, bands[1], q=0.9) if abs(bands[1]) >= 0.25 else None
            self._mid_flt = _StereoBiquad.peaking(2500.0, bands[2], q=1.1) if abs(bands[2]) >= 0.25 else None
            self._treble_flt = _StereoBiquad.high_shelf(8000.0, bands[3]) if abs(bands[3]) >= 0.25 else None
        return [f for f in (self._sub_flt, self._bass_flt, self._mid_flt, self._treble_flt) if f is not None]

    def process(self, raw: bytes, cfg: SoundSettings) -> tuple[bytes, float, float, bool]:
        if len(raw) < FRAME_BYTES:
            return raw, 0.0, 0.0, False
        filters = self._sync_filters(cfg)
        is_flat = (
            not filters
            and abs(cfg.balance) < 0.01
            and abs(cfg.width - 1.0) < 0.01
            and not cfg.mono
            and not cfg.limiter
        )
        samples = array("h")
        samples.frombytes(raw)
        n_frames = len(samples) // 2

        if is_flat and abs(cfg.gain - 1.0) < 0.005:
            pk_l = max((abs(samples[i]) for i in range(0, len(samples), 2)), default=0)
            pk_r = max((abs(samples[i + 1]) for i in range(0, len(samples), 2)), default=0)
            return raw, min(1.0, pk_l / 32767.0), min(1.0, pk_r / 32767.0), pk_l >= 32700 or pk_r >= 32700

        left = [float(samples[i]) for i in range(0, len(samples), 2)]
        right = [float(samples[i + 1]) for i in range(0, len(samples), 2)]
        for flt in filters:
            flt.apply_floats(left, right)

        bal = max(-1.0, min(1.0, cfg.balance))
        gain_l = cfg.gain * (1.0 - max(0.0, bal))
        gain_r = cfg.gain * (1.0 - max(0.0, -bal))
        width = max(0.0, min(1.6, cfg.width))
        mono = cfg.mono
        do_width = abs(width - 1.0) >= 0.01
        limiter = cfg.limiter

        pk_l = 0.0
        pk_r = 0.0
        clipped = False
        thresh = 26000.0
        head = 6600.0

        for i in range(n_frames):
            l_val = left[i] * gain_l
            r_val = right[i] * gain_r
            if mono:
                mid = 0.5 * (l_val + r_val)
                l_val = mid
                r_val = mid
            elif do_width:
                mid = 0.5 * (l_val + r_val)
                side = 0.5 * (l_val - r_val) * width
                l_val = mid + side
                r_val = mid - side

            if limiter:
                al = abs(l_val)
                if al > thresh:
                    over = (al - thresh) / head
                    l_val = math.copysign(thresh + head * (over / (1.0 + over)), l_val)
                    if al > 32767.0:
                        clipped = True
                ar = abs(r_val)
                if ar > thresh:
                    over = (ar - thresh) / head
                    r_val = math.copysign(thresh + head * (over / (1.0 + over)), r_val)
                    if ar > 32767.0:
                        clipped = True
            else:
                if abs(l_val) >= 32700.0 or abs(r_val) >= 32700.0:
                    clipped = True

            if abs(l_val) > pk_l:
                pk_l = abs(l_val)
            if abs(r_val) > pk_r:
                pk_r = abs(r_val)

            samples[i * 2] = 32767 if l_val > 32767.0 else (-32768 if l_val < -32768.0 else int(l_val))
            samples[i * 2 + 1] = 32767 if r_val > 32767.0 else (-32768 if r_val < -32768.0 else int(r_val))

        return samples.tobytes(), min(1.0, pk_l / 32767.0), min(1.0, pk_r / 32767.0), clipped


def convert_pcm_to_48k_stereo(raw: bytes, src_rate: int, src_ch: int) -> bytes:
    if src_rate == SAMPLE_RATE and src_ch == CHANNELS:
        return raw
    src = array("h")
    src.frombytes(raw)
    if src_ch <= 0 or len(src) < src_ch:
        return b""
    src_frames = len(src) // src_ch
    if src_ch != CHANNELS:
        stereo = array("h", [0]) * (src_frames * CHANNELS)
        if src_ch == 1:
            for i in range(src_frames):
                v = src[i]
                stereo[i * 2] = v
                stereo[i * 2 + 1] = v
        else:
            for i in range(src_frames):
                stereo[i * 2] = src[i * src_ch]
                stereo[i * 2 + 1] = src[i * src_ch + 1]
        src = stereo
    if src_rate == SAMPLE_RATE:
        return src.tobytes()
    dst_frames = max(1, int(round(src_frames * SAMPLE_RATE / src_rate)))
    dst = array("h", [0]) * (dst_frames * CHANNELS)
    ratio = src_frames / dst_frames
    for i in range(dst_frames):
        pos = i * ratio
        idx0 = min(src_frames - 1, int(pos))
        idx1 = min(src_frames - 1, idx0 + 1)
        frac = pos - idx0
        l0, r0 = src[idx0 * 2], src[idx0 * 2 + 1]
        l1, r1 = src[idx1 * 2], src[idx1 * 2 + 1]
        dst[i * 2] = int(l0 + (l1 - l0) * frac)
        dst[i * 2 + 1] = int(r0 + (r1 - r0) * frac)
    return dst.tobytes()


def crossfade_splice(head_drop_tail: bytearray, new_head: bytearray) -> None:
    fade_frames = min(16, len(head_drop_tail) // FRAME_BYTES, len(new_head) // FRAME_BYTES)
    for i in range(fade_frames):
        alpha = (i + 1) / (fade_frames + 1)
        off = i * FRAME_BYTES
        l_old, r_old = struct.unpack_from("<hh", head_drop_tail, off)
        l_new, r_new = struct.unpack_from("<hh", new_head, off)
        l_mix = max(-32768, min(32767, int(l_old * (1.0 - alpha) + l_new * alpha)))
        r_mix = max(-32768, min(32767, int(r_old * (1.0 - alpha) + r_new * alpha)))
        struct.pack_into("<hh", new_head, off, l_mix, r_mix)


def _start_adb_shell_capture(
    adb: str,
    serial: str,
    chunk_bytes: int,
    on_status: Callable[[str], None],
    is_running: Callable[[], bool],
) -> subprocess.Popen | None:
    if not os.path.isfile(APK_PATH):
        on_status(f"APK missing at {APK_PATH}.")
        return None
    on_status(f"Starting audio capture on {serial}...")
    push_res = subprocess.run(
        [adb, "-s", serial, "push", APK_PATH, "/data/local/tmp/audiobridge.apk"],
        stdin=subprocess.DEVNULL,
        capture_output=True,
        text=True,
        timeout=25,
        creationflags=_win_flags(),
    )
    if push_res.returncode != 0:
        on_status(f"ADB push failed: {push_res.stderr.strip() or push_res.stdout.strip()}")
        return None

    subprocess.run(
        [adb, "-s", serial, "shell", "pkill -f com.eswar.audiobridge.ShellAudioServer"],
        stdin=subprocess.DEVNULL,
        capture_output=True,
        timeout=3,
        creationflags=_win_flags(),
    )

    proc = subprocess.Popen(
        [
            adb,
            "-s",
            serial,
            "shell",
            f"CLASSPATH=/data/local/tmp/audiobridge.apk app_process / com.eswar.audiobridge.ShellAudioServer 127.0.0.1 {STREAM_PORT} {chunk_bytes}",
        ],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        creationflags=_win_flags(),
    )

    def watch_stderr() -> None:
        if not proc.stderr:
            return
        for line in proc.stderr:
            msg = line.strip()
            if msg and is_running():
                on_status(f"Phone capture: {msg}")

    threading.Thread(target=watch_stderr, daemon=True).start()
    return proc


def _stop_adb_shell_capture(
    proc: subprocess.Popen | None, adb: str | None, serial: str | None
) -> None:
    if proc:
        try:
            if proc.stdin:
                proc.stdin.write("quit\n")
                proc.stdin.flush()
            proc.terminate()
        except Exception:
            pass
    if adb and serial:
        def kill_remote() -> None:
            try:
                subprocess.run(
                    [adb, "-s", serial, "shell", "pkill -f com.eswar.audiobridge.ShellAudioServer"],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    timeout=3,
                    creationflags=_win_flags(),
                )
            except Exception:
                pass

        threading.Thread(target=kill_remote, daemon=True).start()


class AudioReceiverEngine:
    def __init__(
        self,
        on_status: Callable[[str], None],
        on_stopped: Callable[[bool], None],
        on_levels: Callable[[float, float, bool], None] | None = None,
    ) -> None:
        self.on_status = on_status
        self.on_stopped = on_stopped
        self.on_levels = on_levels
        self.running = False
        self.server_sock: socket.socket | None = None
        self.client_sock: socket.socket | None = None
        self.usb_proc: subprocess.Popen | None = None
        self.active_adb_path: str | None = None
        self.active_usb_serial: str | None = None
        self.bt_proc: subprocess.Popen | None = None
        self._rec_lock = threading.Lock()
        self._rec_wav: wave.Wave_write | None = None
        self._rec_path: str | None = None

    def is_recording(self) -> bool:
        with self._rec_lock:
            return self._rec_wav is not None

    def start_recording(self) -> str:
        with self._rec_lock:
            if self._rec_wav is not None and self._rec_path:
                return self._rec_path
            os.makedirs(RECORDINGS_DIR, exist_ok=True)
            stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
            path = os.path.join(RECORDINGS_DIR, f"CrossWave_{stamp}.wav")
            wf = wave.open(path, "wb")
            wf.setnchannels(CHANNELS)
            wf.setsampwidth(2)
            wf.setframerate(SAMPLE_RATE)
            self._rec_wav = wf
            self._rec_path = path
            return path

    def stop_recording(self) -> str | None:
        with self._rec_lock:
            wf = self._rec_wav
            path = self._rec_path
            self._rec_wav = None
            self._rec_path = None
        if wf is not None:
            try:
                wf.close()
            except Exception:
                pass
        return path

    def start(
        self,
        mode: str,
        dev_id: int | None,
        latency_label: str,
        get_sound: Callable[[], SoundSettings],
        get_delay_ms: Callable[[], int],
        is_muted: Callable[[], bool],
        get_auto_reconnect: Callable[[], bool],
        wadb_ip: str = "",
        bt_device: dict[str, str] | None = None,
    ) -> None:
        self.running = True
        if mode == "BT":
            threading.Thread(target=self._run_bt, args=(bt_device,), daemon=True).start()
        else:
            threading.Thread(
                target=self._run_pcm,
                args=(mode, dev_id, latency_label, get_sound, get_delay_ms, is_muted, get_auto_reconnect, wadb_ip),
                daemon=True,
            ).start()

    def stop(self, preserve_status: bool = False) -> None:
        self.running = False
        self.stop_recording()
        if self.on_levels:
            self.on_levels(0.0, 0.0, False)
        for sock in (self.client_sock, self.server_sock):
            if sock:
                try:
                    sock.close()
                except Exception:
                    pass
        self.client_sock = None
        self.server_sock = None
        _stop_adb_shell_capture(self.usb_proc, self.active_adb_path, self.active_usb_serial)
        self.usb_proc = None
        self.active_usb_serial = None
        if self.bt_proc:
            try:
                if self.bt_proc.stdin:
                    self.bt_proc.stdin.write("quit\n")
                    self.bt_proc.stdin.flush()
                self.bt_proc.terminate()
            except Exception:
                pass
            self.bt_proc = None
        self.on_stopped(preserve_status)

    @staticmethod
    def _blocksize_frames(latency_label: str) -> int:
        if "10 ms" in latency_label:
            return 480
        if "20 ms" in latency_label:
            return 960
        return 1920

    @staticmethod
    def _buffer_targets_bytes(latency_label: str, mode: str, delay_ms: int) -> tuple[int, int]:
        if "10 ms" in latency_label:
            base, cap = 3840, 11520
        elif "20 ms" in latency_label:
            base, cap = 5760, 15360
        else:
            base, cap = 9600, 23040
        extra = max(0, delay_ms) * 192 if mode == "WIFI" else 0
        return base + extra, cap + extra

    def _run_bt(self, bt_device: dict[str, str] | None) -> None:
        if not bt_device:
            self.on_status("Select a paired phone first (click Scan).")
            self.stop(preserve_status=True)
            return
        name = bt_device["Name"]
        self.on_status(f"Connecting Bluetooth audio sink to {name}...")
        try:
            proc = subprocess.Popen(
                [
                    "powershell",
                    "-NoProfile",
                    "-ExecutionPolicy",
                    "Bypass",
                    "-File",
                    BT_SCRIPT,
                    "-Action",
                    "connect",
                    "-DeviceId",
                    bt_device["Id"],
                ],
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                creationflags=_win_flags(),
            )
            self.bt_proc = proc
            line = proc.stdout.readline().strip() if proc.stdout else ""
            if line == "CONNECTED":
                self.on_status(f"Bluetooth connected to {name}.")
                proc.wait()
            else:
                err = proc.stderr.read().strip() if proc.stderr else "Connection failed."
                self.on_status(f"Bluetooth failed: {err}")
        except Exception as exc:
            self.on_status(f"Bluetooth error: {exc}")
        finally:
            if self.running:
                self.stop(preserve_status=True)

    def _run_discovery_beacon(self, mode: str) -> None:
        payload = f"AUDIO_BRIDGE|{socket.gethostname()}|{STREAM_PORT}".encode("utf-8")
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as udp:
                udp.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
                while self.running and mode == "WIFI":
                    try:
                        udp.sendto(payload, ("255.255.255.255", DISCOVERY_PORT))
                    except OSError:
                        pass
                    time.sleep(1.0)
        except OSError:
            pass

    def _play_socket(
        self,
        conn: socket.socket,
        dev_id: int | None,
        mode: str,
        latency_label: str,
        get_sound: Callable[[], SoundSettings],
        get_delay_ms: Callable[[], int],
        is_muted: Callable[[], bool],
    ) -> None:
        processor = StereoSoundProcessor()
        target_bytes, max_buf_bytes = self._buffer_targets_bytes(latency_label, mode, get_delay_ms())
        pcm_buf = bytearray()
        buf_lock = threading.Lock()
        state = {"primed": False, "underruns": 0, "last_l": 0, "last_r": 0}
        last_lvl_ui = 0.0
        peak_hold_l = 0.0
        peak_hold_r = 0.0
        clip_hold = False

        def audio_callback(outdata, frames, _time_info, _status) -> None:
            need = frames * FRAME_BYTES
            with buf_lock:
                avail = len(pcm_buf)
                if not state["primed"]:
                    if avail < target_bytes:
                        outdata[:need] = b"\x00" * need
                        return
                    state["primed"] = True
                take = min(avail, need)
                if take >= FRAME_BYTES:
                    take = (take // FRAME_BYTES) * FRAME_BYTES
                    chunk = bytes(pcm_buf[:take])
                    del pcm_buf[:take]
                    state["last_l"], state["last_r"] = struct.unpack_from("<hh", chunk, take - FRAME_BYTES)
                    if is_muted():
                        outdata[:take] = b"\x00" * take
                    else:
                        outdata[:take] = chunk
                else:
                    take = 0
                if take < need:
                    state["primed"] = False
                    state["underruns"] += 1

            if take < need:
                if is_muted():
                    outdata[take:need] = b"\x00" * (need - take)
                    state["last_l"] = 0
                    state["last_r"] = 0
                    return
                rem_frames = (need - take) // FRAME_BYTES
                ramp = bytearray(need - take)
                fade_steps = min(rem_frames, 32)
                last_l, last_r = state["last_l"], state["last_r"]
                for i in range(fade_steps):
                    gain = 1.0 - (i + 1) / (fade_steps + 1)
                    struct.pack_into("<hh", ramp, i * FRAME_BYTES, int(last_l * gain), int(last_r * gain))
                state["last_l"] = 0
                state["last_r"] = 0
                outdata[take:need] = bytes(ramp)

        leftover = bytearray()
        last_ui = time.monotonic()
        with sd.RawOutputStream(
            samplerate=SAMPLE_RATE,
            channels=CHANNELS,
            dtype="int16",
            device=dev_id,
            blocksize=0,
            latency="low",
            callback=audio_callback,
        ):
            while self.running:
                try:
                    data = conn.recv(8192)
                except OSError:
                    break
                if not data:
                    break
                leftover.extend(data)
                usable = (len(leftover) // FRAME_BYTES) * FRAME_BYTES
                if usable > 0:
                    chunk_in, pk_l, pk_r, clipped = processor.process(bytes(leftover[:usable]), get_sound())
                    with self._rec_lock:
                        if self._rec_wav is not None:
                            try:
                                self._rec_wav.writeframesraw(chunk_in)
                            except Exception:
                                pass
                    peak_hold_l = max(peak_hold_l, pk_l)
                    peak_hold_r = max(peak_hold_r, pk_r)
                    clip_hold = clip_hold or clipped
                    with buf_lock:
                        pcm_buf.extend(chunk_in)
                        if len(pcm_buf) > max_buf_bytes:
                            drop = ((len(pcm_buf) - target_bytes) // FRAME_BYTES) * FRAME_BYTES
                            if drop > 0:
                                splice_tail = pcm_buf[drop - min(64, drop):drop]
                                del pcm_buf[:drop]
                                if splice_tail and len(pcm_buf) >= len(splice_tail):
                                    crossfade_splice(splice_tail, pcm_buf)
                        buf_ms = int(len(pcm_buf) / 192.0)
                        underruns = state["underruns"]
                    del leftover[:usable]
                    now = time.monotonic()
                    if self.on_levels and now - last_lvl_ui >= 0.055:
                        last_lvl_ui = now
                        self.on_levels(0.0 if is_muted() else peak_hold_l, 0.0 if is_muted() else peak_hold_r, clip_hold)
                        peak_hold_l = 0.0
                        peak_hold_r = 0.0
                        clip_hold = False
                    if now - last_ui >= 1.0:
                        last_ui = now
                        tag = "USB (muted speaker)" if mode == "USB" else ("Wireless ADB (muted)" if mode == "WADB" else "Wi-Fi")
                        mute_tag = " [MUTED]" if is_muted() else ""
                        rec_tag = " [REC]" if self.is_recording() else ""
                        self.on_status(f"Streaming {tag}{mute_tag}{rec_tag} | ~{buf_ms} ms | {underruns} dropouts")

    def _run_pcm(
        self,
        mode: str,
        dev_id: int | None,
        latency_label: str,
        get_sound: Callable[[], SoundSettings],
        get_delay_ms: Callable[[], int],
        is_muted: Callable[[], bool],
        get_auto_reconnect: Callable[[], bool],
        wadb_ip: str,
    ) -> None:
        is_adb = mode in ("USB", "WADB")
        bind_host = "127.0.0.1" if is_adb else "0.0.0.0"
        chunk_bytes = self._blocksize_frames(latency_label) * FRAME_BYTES

        while self.running:
            try:
                adb: str | None = None
                serial: str | None = None
                if is_adb:
                    self.on_status("Connecting to phone via ADB...")
                    adb = find_adb()
                    if not adb:
                        self.on_status("adb.exe not found in Android SDK platform-tools.")
                        break
                    if mode == "USB":
                        serial = get_physical_phone_serial(adb)
                        if not serial:
                            if get_auto_reconnect():
                                self.on_status("Waiting for USB phone (Auto-Reconnect ON)...")
                                time.sleep(2.0)
                                continue
                            self.on_status("No USB phone detected. Plug Type-C with USB Debugging ON.")
                            break
                    else:
                        ip = wadb_ip.strip()
                        if not ip:
                            self.on_status("Enter Phone IP or click Enable via USB once.")
                            break
                        ensure_adb_server(adb)
                        serial = ip if ":" in ip else f"{ip}:5555"
                        res = subprocess.run(
                            [adb, "connect", serial],
                            stdin=subprocess.DEVNULL,
                            capture_output=True,
                            text=True,
                            timeout=10,
                            creationflags=_win_flags(),
                        )
                        if "connected" not in res.stdout.lower():
                            if get_auto_reconnect():
                                self.on_status(f"Reconnecting Wireless ADB to {serial}...")
                                time.sleep(2.0)
                                continue
                            self.on_status(f"Could not connect Wireless ADB to {serial}.")
                            break
                    fwd = subprocess.run(
                        [adb, "-s", serial, "reverse", f"tcp:{STREAM_PORT}", f"tcp:{STREAM_PORT}"],
                        stdin=subprocess.DEVNULL,
                        capture_output=True,
                        text=True,
                        timeout=10,
                        creationflags=_win_flags(),
                    )
                    if fwd.returncode != 0:
                        if get_auto_reconnect():
                            time.sleep(2.0)
                            continue
                        self.on_status(f"ADB reverse failed: {fwd.stderr.strip()}")
                        break

                srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                srv.bind((bind_host, STREAM_PORT))
                srv.listen(1)
                srv.settimeout(1.0)
                self.server_sock = srv

                if is_adb and adb and serial:
                    self.active_adb_path = adb
                    self.active_usb_serial = serial
                    self.usb_proc = _start_adb_shell_capture(
                        adb, serial, chunk_bytes, self.on_status, lambda: self.running
                    )
                    if not self.usb_proc:
                        break
                else:
                    threading.Thread(target=self._run_discovery_beacon, args=(mode,), daemon=True).start()
                    self.on_status(f"Listening on {get_local_ip()}:{STREAM_PORT}. Tap your laptop in the phone app.")

                while self.running:
                    try:
                        conn, addr = srv.accept()
                    except socket.timeout:
                        if is_adb and self.usb_proc and self.usb_proc.poll() is not None:
                            self.on_status("Phone capture disconnected.")
                            break
                        continue
                    self.client_sock = conn
                    conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    self.on_status(f"Connected ({addr[0]}). Streaming audio...")
                    self._play_socket(conn, dev_id, mode, latency_label, get_sound, get_delay_ms, is_muted)
                    try:
                        conn.close()
                    except Exception:
                        pass
                    self.client_sock = None
                    if self.running:
                        if is_adb:
                            break
                        self.on_status("Phone disconnected. Waiting to reconnect...")
            except Exception as exc:
                if self.running:
                    self.on_status(f"Receiver error: {exc}")
            finally:
                for sock in (self.client_sock, self.server_sock):
                    if sock:
                        try:
                            sock.close()
                        except Exception:
                            pass
                self.client_sock = None
                self.server_sock = None
                _stop_adb_shell_capture(self.usb_proc, self.active_adb_path, self.active_usb_serial)
                self.usb_proc = None

            if self.running and get_auto_reconnect():
                self.on_status("Reconnecting in 2 seconds...")
                time.sleep(2.0)
                continue
            break

        if self.running:
            self.stop(preserve_status=True)


class LaptopSenderEngine:
    def __init__(
        self,
        on_status: Callable[[str], None],
        on_stopped: Callable[[bool], None],
    ) -> None:
        self.on_status = on_status
        self.on_stopped = on_stopped
        self.sending = False
        self.stop_event = threading.Event()

    def start(
        self,
        target_ips: list[str],
        loopback_dev: tuple[int, str, int, int],
        get_gain: Callable[[], float],
    ) -> None:
        self.sending = True
        self.stop_event.clear()
        threading.Thread(
            target=self._run,
            args=(target_ips, loopback_dev, get_gain),
            daemon=True,
        ).start()

    def stop(self, preserve_status: bool = False) -> None:
        self.sending = False
        self.stop_event.set()
        self.on_stopped(preserve_status)

    def _run(
        self,
        target_ips: list[str],
        loopback_dev: tuple[int, str, int, int],
        get_gain: Callable[[], float],
    ) -> None:
        dev_idx, _name, src_rate, src_ch = loopback_dev
        socks: list[socket.socket] = []
        pa_inst = None
        stream = None
        q: queue.SimpleQueue[bytes] = queue.SimpleQueue()
        try:
            self.on_status(f"Connecting to {', '.join(target_ips)}...")
            for ip in target_ips:
                s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                s.settimeout(4.0)
                s.connect((ip, STREAM_PORT))
                s.settimeout(2.0)
                socks.append(s)

            pa_inst = pa.PyAudio()
            frames_per_buf = max(256, int(src_rate * 0.01))

            def on_audio(in_data, _frame_count, _time_info, _status):
                if in_data and not self.stop_event.is_set():
                    q.put(in_data)
                return (None, pa.paContinue)

            stream = pa_inst.open(
                format=pa.paInt16,
                channels=src_ch,
                rate=src_rate,
                input=True,
                input_device_index=dev_idx,
                frames_per_buffer=frames_per_buf,
                stream_callback=on_audio,
            )
            stream.start_stream()
            self.on_status(f"Streaming laptop audio -> {', '.join(target_ips)} ({src_rate} Hz)")

            while not self.stop_event.is_set():
                try:
                    chunk = q.get(timeout=0.1)
                except queue.Empty:
                    continue
                pcm = convert_pcm_to_48k_stereo(chunk, src_rate, src_ch)
                if not pcm:
                    continue
                pcm = apply_gain_pcm(pcm, get_gain())
                for s in list(socks):
                    try:
                        s.sendall(pcm)
                    except OSError:
                        socks.remove(s)
                        try:
                            s.close()
                        except OSError:
                            pass
                if not socks:
                    self.on_status("All phone receivers disconnected.")
                    break
        except Exception as exc:
            if not self.stop_event.is_set():
                self.on_status(f"Sender error: {exc}")
        finally:
            if stream is not None:
                try:
                    stream.stop_stream()
                    stream.close()
                except Exception:
                    pass
            if pa_inst is not None:
                try:
                    pa_inst.terminate()
                except Exception:
                    pass
            for s in socks:
                try:
                    s.close()
                except OSError:
                    pass
            if self.sending:
                self.stop(preserve_status=True)


class UsbToPhoneRelayEngine:
    def __init__(
        self,
        on_status: Callable[[str], None],
        on_stopped: Callable[[bool], None],
    ) -> None:
        self.on_status = on_status
        self.on_stopped = on_stopped
        self.running = False
        self.server_sock: socket.socket | None = None
        self.client_sock: socket.socket | None = None
        self.usb_proc: subprocess.Popen | None = None
        self.adb: str | None = None
        self.serial: str | None = None

    def start(self, target_ips: list[str], get_gain: Callable[[], float]) -> None:
        self.running = True
        threading.Thread(target=self._run, args=(target_ips, get_gain), daemon=True).start()

    def stop(self, preserve_status: bool = False) -> None:
        self.running = False
        for sock in (self.client_sock, self.server_sock):
            if sock:
                try:
                    sock.close()
                except Exception:
                    pass
        self.client_sock = None
        self.server_sock = None
        _stop_adb_shell_capture(self.usb_proc, self.adb, self.serial)
        self.usb_proc = None
        self.on_stopped(preserve_status)

    def _run(self, target_ips: list[str], get_gain: Callable[[], float]) -> None:
        out_socks: list[socket.socket] = []
        try:
            adb = find_adb()
            if not adb:
                self.on_status("adb.exe not found.")
                self.stop(preserve_status=True)
                return
            serial = get_physical_phone_serial(adb)
            if not serial:
                self.on_status("Connect Sender Phone via USB with USB Debugging ON.")
                self.stop(preserve_status=True)
                return
            self.adb = adb
            self.serial = serial

            fwd = subprocess.run(
                [adb, "-s", serial, "reverse", f"tcp:{STREAM_PORT}", f"tcp:{STREAM_PORT}"],
                stdin=subprocess.DEVNULL,
                capture_output=True,
                text=True,
                timeout=10,
                creationflags=_win_flags(),
            )
            if fwd.returncode != 0:
                self.on_status(f"ADB reverse failed: {fwd.stderr.strip()}")
                self.stop(preserve_status=True)
                return

            self.on_status(f"Connecting to Receiver Phone(s): {', '.join(target_ips)}...")
            for ip in target_ips:
                s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                s.settimeout(4.0)
                s.connect((ip, STREAM_PORT))
                s.settimeout(2.0)
                out_socks.append(s)

            srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            srv.bind(("127.0.0.1", STREAM_PORT))
            srv.listen(1)
            srv.settimeout(1.0)
            self.server_sock = srv

            self.usb_proc = _start_adb_shell_capture(
                adb, serial, 1920, self.on_status, lambda: self.running
            )
            if not self.usb_proc:
                self.stop(preserve_status=True)
                return

            while self.running:
                try:
                    conn, _ = srv.accept()
                    break
                except socket.timeout:
                    if self.usb_proc.poll() is not None:
                        raise RuntimeError("Sender phone capture exited.")
            else:
                return

            self.client_sock = conn
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            self.on_status(f"Relaying USB Phone ({serial}) -> {', '.join(target_ips)} (Sender muted!)")

            leftover = bytearray()
            while self.running:
                data = conn.recv(4096)
                if not data:
                    break
                leftover.extend(data)
                usable = (len(leftover) // FRAME_BYTES) * FRAME_BYTES
                if usable > 0:
                    pcm = apply_gain_pcm(bytes(leftover[:usable]), get_gain())
                    del leftover[:usable]
                    for s in list(out_socks):
                        try:
                            s.sendall(pcm)
                        except OSError:
                            out_socks.remove(s)
                            try:
                                s.close()
                            except OSError:
                                pass
                    if not out_socks:
                        self.on_status("Receiver phone disconnected.")
                        break
        except Exception as exc:
            if self.running:
                self.on_status(f"Phone-to-Phone relay error: {exc}")
        finally:
            for s in out_socks:
                try:
                    s.close()
                except OSError:
                    pass
            if self.running:
                self.stop(preserve_status=True)
