package com.eswar.audiobridge

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager

class StreamWakeLockManager(context: Context) {
  private val appContext = context.applicationContext
  private var cpuLock: PowerManager.WakeLock? = null
  private var wifiLock: WifiManager.WifiLock? = null

  fun acquireIfEnabled() {
    if (!BridgeState.uiState.value.keepWakeLock) return
    try {
      if (cpuLock == null) {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudioBridge:StreamCpu").apply {
          setReferenceCounted(false)
        }
      }
      if (cpuLock?.isHeld == false) cpuLock?.acquire()
    } catch (_: Throwable) {
    }
    try {
      if (wifiLock == null) {
        val wm = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
          @Suppress("DEPRECATION")
          WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wm.createWifiLock(mode, "AudioBridge:StreamWifi").apply {
          setReferenceCounted(false)
        }
      }
      if (wifiLock?.isHeld == false) wifiLock?.acquire()
    } catch (_: Throwable) {
    }
  }

  fun release() {
    try {
      if (cpuLock?.isHeld == true) cpuLock?.release()
    } catch (_: Throwable) {
    }
    try {
      if (wifiLock?.isHeld == true) wifiLock?.release()
    } catch (_: Throwable) {
    }
  }
}
