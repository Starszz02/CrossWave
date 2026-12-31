package com.eswar.audiobridge

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import rikka.shizuku.Shizuku

class ShizukuBridgeHelper(private val context: Context) {

  private val mainHandler = Handler(Looper.getMainLooper())
  private var userService: IShizukuAudioService? = null
  private var binding = false
  private var onReadyPending: (() -> Unit)? = null
  private var watchThread: Thread? = null

  private val userServiceArgs = Shizuku.UserServiceArgs(
    ComponentName("com.eswar.audiobridge", ShizukuAudioUserService::class.java.name)
  )
    .daemon(false)
    .processNameSuffix("shizuku_audio")
    .tag("AudioBridgeShizukuService")
    .version(1)

  private val serviceConnection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
      binding = false
      userService = if (service?.pingBinder() == true) {
        IShizukuAudioService.Stub.asInterface(service)
      } else {
        null
      }
      refreshStatus()
      val action = onReadyPending
      onReadyPending = null
      if (userService != null) {
        action?.invoke()
      }
    }

    override fun onServiceDisconnected(name: ComponentName?) {
      binding = false
      userService = null
      refreshStatus()
    }
  }

  private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refreshStatus() }
  private val binderDeadListener = Shizuku.OnBinderDeadListener {
    userService = null
    refreshStatus()
  }
  private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { reqCode, grantResult ->
    if (reqCode == REQ_SHIZUKU) {
      refreshStatus()
      if (grantResult == PackageManager.PERMISSION_GRANTED) {
        val pending = onReadyPending
        onReadyPending = null
        if (pending != null) ensureBoundAndRun(pending)
      } else {
        onReadyPending = null
        BridgeState.updateStreaming(false, "Shizuku denied", "Grant CrossWave permission in Shizuku to mute speaker.")
      }
    }
  }

  fun register() {
    Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
    Shizuku.addBinderDeadListener(binderDeadListener)
    Shizuku.addRequestPermissionResultListener(permissionResultListener)
    refreshStatus()
  }

  fun unregister() {
    Shizuku.removeBinderReceivedListener(binderReceivedListener)
    Shizuku.removeBinderDeadListener(binderDeadListener)
    Shizuku.removeRequestPermissionResultListener(permissionResultListener)
    stopStreaming()
    try {
      Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
    } catch (_: Throwable) {
    }
  }

  fun refreshStatus(): Boolean {
    return try {
      if (!Shizuku.pingBinder()) {
        BridgeState.updateShizukuState(false, "Shizuku not running (start Shizuku app via Wireless Debugging)")
        false
      } else if (Shizuku.isPreV11()) {
        BridgeState.updateShizukuState(false, "Update Shizuku app to v11+")
        false
      } else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
        BridgeState.updateShizukuState(false, "Shizuku running — tap Authorize or Start to grant")
        false
      } else {
        BridgeState.updateShizukuState(true, "Shizuku ready (Sender speaker muted)")
        true
      }
    } catch (_: Throwable) {
      BridgeState.updateShizukuState(false, "Shizuku app not installed or inactive")
      false
    }
  }

  fun authorizeOrRefresh() {
    try {
      if (!Shizuku.pingBinder()) {
        BridgeState.updateShizukuState(false, "Open Shizuku app and start service first")
        try {
          val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
          if (launch != null) {
            launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
          }
        } catch (_: Throwable) {
        }
        return
      }
      if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
        Shizuku.requestPermission(REQ_SHIZUKU)
      } else {
        refreshStatus()
      }
    } catch (_: Throwable) {
      BridgeState.updateShizukuState(false, "Shizuku not available")
    }
  }

  fun startMutedStream(hostsCsv: String, port: Int, chunkBytes: Int, autoReconnect: Boolean = true) {
    try {
      if (!Shizuku.pingBinder()) {
        BridgeState.updateStreaming(
          false,
          "Shizuku not running",
          "Start Shizuku via Wireless Debugging, or turn off 'Mute Sender Speaker (Shizuku)' to use standard Wi-Fi."
        )
        return
      }
      if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
        onReadyPending = { startMutedStream(hostsCsv, port, chunkBytes, autoReconnect) }
        Shizuku.requestPermission(REQ_SHIZUKU)
        return
      }
    } catch (_: Throwable) {
      BridgeState.updateStreaming(
        false,
        "Shizuku unavailable",
        "Install/start Shizuku or turn off 'Mute Sender Speaker (Shizuku)'."
      )
      return
    }

    ensureBoundAndRun {
      val svc = userService
      if (svc == null) {
        BridgeState.updateStreaming(false, "Shizuku failed", "Could not bind Shizuku audio service.")
        return@ensureBoundAndRun
      }
      BridgeState.updateStreaming(true, "Starting muted speaker stream...")
      Thread({
        val res = try {
          svc.startStream(hostsCsv, port, chunkBytes, autoReconnect)
        } catch (t: Throwable) {
          "ERROR: ${t.message ?: t.javaClass.simpleName}"
        }
        mainHandler.post {
          if (res == "OK") {
            val rateKbps = (BridgeState.SAMPLE_RATE * 2 * 16) / 1000
            BridgeState.updateStreaming(
              true,
              "Sender speaker muted • Streaming to $hostsCsv",
              kbps = rateKbps
            )
            NotificationHelper.requestTileRefresh(context)
            startWatcher(svc)
          } else {
            BridgeState.updateStreaming(false, "Shizuku error", res.removePrefix("ERROR:").trim())
          }
        }
      }, "ShizukuStart").start()
    }
  }

  fun stopStreaming() {
    watchThread?.interrupt()
    watchThread = null
    val svc = userService ?: return
    Thread({
      try {
        svc.stopStream()
      } catch (_: Throwable) {
      }
      mainHandler.post {
        if (BridgeState.uiState.value.isStreaming) {
          BridgeState.updateStreaming(false, "Stopped")
        }
        NotificationHelper.requestTileRefresh(context)
      }
    }, "ShizukuStop").start()
  }

  private fun ensureBoundAndRun(action: () -> Unit) {
    if (userService != null) {
      action()
      return
    }
    onReadyPending = action
    if (!binding) {
      binding = true
      try {
        Shizuku.bindUserService(userServiceArgs, serviceConnection)
      } catch (t: Throwable) {
        binding = false
        onReadyPending = null
        BridgeState.updateStreaming(false, "Shizuku bind error", t.message)
      }
    }
  }

  private fun startWatcher(svc: IShizukuAudioService) {
    watchThread?.interrupt()
    watchThread = Thread({
      try {
        while (!Thread.currentThread().isInterrupted) {
          Thread.sleep(1000L)
          val alive = try {
            svc.isStreaming
          } catch (_: Throwable) {
            false
          }
          val msg = try {
            svc.statusText
          } catch (_: Throwable) {
            null
          }
          mainHandler.post {
            if (!alive) {
              if (BridgeState.uiState.value.isStreaming) {
                BridgeState.updateStreaming(false, msg ?: "Disconnected from receiver")
              }
            } else if (!msg.isNullOrBlank() && BridgeState.uiState.value.isStreaming) {
              val rateKbps = if (msg.contains("Streaming")) (BridgeState.SAMPLE_RATE * 2 * 16) / 1000 else 0
              BridgeState.updateStreaming(true, msg, kbps = rateKbps)
            }
          }
          if (!alive) break
        }
      } catch (_: InterruptedException) {
      }
    }, "ShizukuWatcher").apply { isDaemon = true; start() }
  }

  companion object {
    private const val REQ_SHIZUKU = 4107
  }
}
