package com.eswar.audiobridge

import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class BridgeSection(val label: String) {
  PHONE_TO_LAPTOP("Phone → Laptop"),
  PHONE_TO_PHONE("Phone → Phone"),
  LAPTOP_TO_PHONE("Laptop → Phone")
}

enum class PhoneToPhoneSide(val label: String) {
  SEND("Send (This Phone)"),
  RECEIVE("Receive (3.5 mm)")
}

enum class StreamMode(val label: String) {
  USB("USB Cable"),
  WIFI("Wi-Fi / Hotspot"),
  BLUETOOTH("Bluetooth")
}

enum class LatencyPreset(val label: String, val chunkBytes: Int, val approxMs: Int) {
  // 48000 Hz * 2 channels * 2 bytes = 192000 bytes/sec (192 bytes/ms)
  ULTRA_LOW("Ultra Low (~10 ms)", 1920, 10),
  BALANCED("Balanced (~20 ms)", 3840, 20),
  STABLE("Stable (~40 ms)", 7680, 40)
}

enum class NotificationStyle(val label: String) {
  RICH("Rich Controls"),
  COMPACT("Compact"),
  MINIMAL("Minimal")
}

data class DiscoveredReceiver(
  val name: String,
  val ip: String,
  val port: Int = BridgeState.STREAM_PORT,
  val lastSeenMs: Long = System.currentTimeMillis()
)

data class EqPreset(
  val name: String,
  val subBass: Float,
  val bass: Float,
  val mids: Float,
  val treble: Float
)

val GAMING_PRESETS = listOf(
  EqPreset("Default", 0f, 0f, 0f, 0f),
  EqPreset("FPS Footsteps", -5.5f, -2.5f, 5.5f, 3.5f),
  EqPreset("Battle Royale", -3.0f, 0f, 4.0f, 2.5f),
  EqPreset("Balanced Gaming", 1.0f, 1.5f, 2.5f, 2.0f)
)

val MUSIC_GENRE_PRESETS = listOf(
  EqPreset("Balanced", 1.5f, 1.0f, 0.5f, 1.5f),
  EqPreset("Hip-Hop", 5.5f, 4.0f, -1.0f, 2.0f),
  EqPreset("EDM / Bass", 6.0f, 4.5f, -1.5f, 3.0f),
  EqPreset("Pop", 1.5f, 2.0f, 2.5f, 2.5f),
  EqPreset("Rock", 2.0f, 3.0f, 1.5f, 3.5f),
  EqPreset("R&B / Lo-Fi", 4.0f, 2.5f, 1.0f, -1.0f),
  EqPreset("Vocal", -3.0f, -1.0f, 4.5f, 2.0f),
  EqPreset("Classical", 1.0f, 0.5f, 1.5f, 3.0f)
)

data class BridgeUiState(
  val section: BridgeSection = BridgeSection.PHONE_TO_LAPTOP,
  val p2pSide: PhoneToPhoneSide = PhoneToPhoneSide.SEND,
  val mode: StreamMode = StreamMode.USB,
  val wifiHost: String = "192.168.1.100",
  val latencyPreset: LatencyPreset = LatencyPreset.ULTRA_LOW,
  val receiverGain: Float = 1.0f,
  val autoReconnect: Boolean = true,
  val autoConnect: Boolean = false,
  val muteSenderWithShizuku: Boolean = true,
  val shizukuStatus: String = "Checking Shizuku...",
  val shizukuReady: Boolean = false,
  val eqCategory: String = "Default",
  val eqLabel: String = "Default Sound",
  val subBassDb: Float = 0f,
  val bassDb: Float = 0f,
  val midsDb: Float = 0f,
  val trebleDb: Float = 0f,
  val balance: Float = 0f,
  val stereoWidth: Float = 1.0f,
  val monoMode: Boolean = false,
  val smartLimiter: Boolean = true,
  val streamMuted: Boolean = false,
  val notificationStyle: NotificationStyle = NotificationStyle.RICH,
  val notificationLockscreen: Boolean = true,
  val muteOnUnplug: Boolean = true,
  val keepWakeLock: Boolean = true,
  val isStreaming: Boolean = false,
  val statusText: String = "Ready",
  val errorText: String? = null,
  val kbps: Int = 0
)

object BridgeState {
  const val STREAM_PORT = 8888
  const val DISCOVERY_PORT = 8889
  const val SAMPLE_RATE = 48000

  private val _uiState = MutableStateFlow(BridgeUiState())
  val uiState: StateFlow<BridgeUiState> = _uiState.asStateFlow()

  fun isCurrentViewReceiving(state: BridgeUiState = _uiState.value): Boolean {
    return when (state.section) {
      BridgeSection.PHONE_TO_LAPTOP -> false
      BridgeSection.PHONE_TO_PHONE -> state.p2pSide == PhoneToPhoneSide.RECEIVE
      BridgeSection.LAPTOP_TO_PHONE -> true
    }
  }

  fun setSection(section: BridgeSection) {
    _uiState.update { it.copy(section = section, errorText = null) }
  }

  fun setPhoneToPhoneSide(side: PhoneToPhoneSide) {
    _uiState.update { it.copy(p2pSide = side, errorText = null) }
  }

  fun setMode(mode: StreamMode) {
    _uiState.update { it.copy(mode = mode, errorText = null) }
  }

  fun setWifiHost(host: String) {
    _uiState.update { it.copy(wifiHost = host, errorText = null) }
  }

  fun parseHosts(raw: String): List<String> {
    return raw.split(",")
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinct()
      .ifEmpty { listOf("127.0.0.1") }
  }

  fun toggleWifiHost(targetIp: String) {
    _uiState.update { current ->
      val currentList = current.wifiHost.split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != "192.168.1.100" }
        .toMutableList()
      if (currentList.contains(targetIp)) {
        if (currentList.size > 1) currentList.remove(targetIp)
      } else {
        currentList.add(targetIp)
      }
      val updated = if (currentList.isEmpty()) targetIp else currentList.joinToString(", ")
      current.copy(wifiHost = updated, errorText = null)
    }
  }

  fun setLatencyPreset(preset: LatencyPreset) {
    _uiState.update { it.copy(latencyPreset = preset) }
  }

  fun setReceiverGain(gain: Float) {
    _uiState.update { it.copy(receiverGain = gain.coerceIn(0.5f, 2.0f)) }
  }

  fun setAutoReconnect(enabled: Boolean) {
    _uiState.update { it.copy(autoReconnect = enabled) }
  }

  fun setAutoConnect(enabled: Boolean) {
    _uiState.update { it.copy(autoConnect = enabled) }
  }

  fun setMuteSenderWithShizuku(enabled: Boolean) {
    _uiState.update { it.copy(muteSenderWithShizuku = enabled, errorText = null) }
  }

  fun updateShizukuState(ready: Boolean, status: String) {
    _uiState.update { it.copy(shizukuReady = ready, shizukuStatus = status) }
  }

  fun applyGamingPreset(preset: EqPreset) {
    val isDefault = preset.name == "Default"
    _uiState.update {
      it.copy(
        eqCategory = if (isDefault) "Default" else "Gaming",
        eqLabel = if (isDefault) "Default Sound" else "Gaming: ${preset.name}",
        subBassDb = preset.subBass,
        bassDb = preset.bass,
        midsDb = preset.mids,
        trebleDb = preset.treble
      )
    }
  }

  fun applyMusicGenre(preset: EqPreset) {
    _uiState.update {
      it.copy(
        eqCategory = "Music",
        eqLabel = "Music: ${preset.name}",
        subBassDb = preset.subBass,
        bassDb = preset.bass,
        midsDb = preset.mids,
        trebleDb = preset.treble
      )
    }
  }

  fun setEqBands(subBass: Float? = null, bass: Float? = null, mids: Float? = null, treble: Float? = null) {
    _uiState.update { cur ->
      cur.copy(
        eqCategory = "Custom",
        eqLabel = "Custom EQ",
        subBassDb = (subBass ?: cur.subBassDb).coerceIn(-12f, 12f),
        bassDb = (bass ?: cur.bassDb).coerceIn(-12f, 12f),
        midsDb = (mids ?: cur.midsDb).coerceIn(-12f, 12f),
        trebleDb = (treble ?: cur.trebleDb).coerceIn(-12f, 12f)
      )
    }
  }

  fun setBalance(balance: Float) {
    _uiState.update { it.copy(balance = balance.coerceIn(-1f, 1f)) }
  }

  fun setStereoWidth(width: Float) {
    _uiState.update { it.copy(stereoWidth = width.coerceIn(0f, 1.6f), monoMode = false) }
  }

  fun setMonoMode(enabled: Boolean) {
    _uiState.update { it.copy(monoMode = enabled) }
  }

  fun setSmartLimiter(enabled: Boolean) {
    _uiState.update { it.copy(smartLimiter = enabled) }
  }

  fun setMuted(muted: Boolean) {
    _uiState.update { it.copy(streamMuted = muted) }
  }

  fun toggleMuted(): Boolean {
    var next = false
    _uiState.update {
      next = !it.streamMuted
      it.copy(streamMuted = next)
    }
    return next
  }

  fun cycleSoundMode() {
    val cur = _uiState.value.eqCategory
    when (cur) {
      "Default" -> applyGamingPreset(GAMING_PRESETS[1])
      "Gaming" -> applyMusicGenre(MUSIC_GENRE_PRESETS[1])
      else -> applyGamingPreset(GAMING_PRESETS[0])
    }
  }

  fun setNotificationStyle(style: NotificationStyle) {
    _uiState.update { it.copy(notificationStyle = style) }
  }

  fun setNotificationLockscreen(show: Boolean) {
    _uiState.update { it.copy(notificationLockscreen = show) }
  }

  fun setMuteOnUnplug(enabled: Boolean) {
    _uiState.update { it.copy(muteOnUnplug = enabled) }
  }

  fun setKeepWakeLock(enabled: Boolean) {
    _uiState.update { it.copy(keepWakeLock = enabled) }
  }

  fun resetNotificationAndSafetyDefaults() {
    _uiState.update {
      it.copy(
        streamMuted = false,
        notificationStyle = NotificationStyle.RICH,
        notificationLockscreen = true,
        muteOnUnplug = true,
        keepWakeLock = true
      )
    }
  }

  fun resetEqFlat() {
    _uiState.update {
      it.copy(
        eqCategory = "Default",
        eqLabel = "Default Sound",
        subBassDb = 0f,
        bassDb = 0f,
        midsDb = 0f,
        trebleDb = 0f,
        balance = 0f,
        stereoWidth = 1.0f,
        monoMode = false,
        smartLimiter = true
      )
    }
  }

  fun resetAllDefaults() {
    _uiState.update {
      it.copy(
        mode = StreamMode.USB,
        p2pSide = PhoneToPhoneSide.SEND,
        wifiHost = "192.168.1.100",
        latencyPreset = LatencyPreset.ULTRA_LOW,
        receiverGain = 1.0f,
        autoReconnect = true,
        autoConnect = false,
        muteSenderWithShizuku = true,
        eqCategory = "Default",
        eqLabel = "Default Sound",
        subBassDb = 0f,
        bassDb = 0f,
        midsDb = 0f,
        trebleDb = 0f,
        balance = 0f,
        stereoWidth = 1.0f,
        monoMode = false,
        smartLimiter = true,
        streamMuted = false,
        notificationStyle = NotificationStyle.RICH,
        notificationLockscreen = true,
        muteOnUnplug = true,
        keepWakeLock = true,
        errorText = null
      )
    }
  }

  fun updateStreaming(
    isStreaming: Boolean,
    statusText: String,
    errorText: String? = null,
    kbps: Int = 0
  ) {
    _uiState.update {
      it.copy(
        isStreaming = isStreaming,
        statusText = statusText,
        errorText = errorText,
        kbps = kbps
      )
    }
  }

  fun getLocalIpv4Addresses(): List<String> {
    val ips = mutableListOf<String>()
    try {
      val interfaces = NetworkInterface.getNetworkInterfaces() ?: return ips
      while (interfaces.hasMoreElements()) {
        val iface = interfaces.nextElement()
        if (!iface.isUp || iface.isLoopback) continue
        val addrs = iface.inetAddresses
        while (addrs.hasMoreElements()) {
          val addr = addrs.nextElement()
          if (addr is Inet4Address && !addr.isLoopbackAddress) {
            addr.hostAddress?.let { ips.add(it) }
          }
        }
      }
    } catch (_: Exception) {
    }
    return ips
  }
}
