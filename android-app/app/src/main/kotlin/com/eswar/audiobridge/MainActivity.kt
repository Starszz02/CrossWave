package com.eswar.audiobridge

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.eswar.audiobridge.ui.main.AudioBridgeScreen
import com.eswar.audiobridge.ui.theme.PhoneAudioBridgeTheme

class MainActivity : ComponentActivity() {

  private var pendingAction: (() -> Unit)? = null
  private lateinit var shizukuHelper: ShizukuBridgeHelper

  private val tileStopReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      if (intent?.action == AudioBridgeTileService.ACTION_TILE_STOP_ALL) {
        stopActiveService()
      }
    }
  }

  private val permissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { grants ->
    val state = BridgeState.uiState.value
    if (BridgeState.isCurrentViewReceiving(state)) {
      pendingAction?.invoke()
      pendingAction = null
      return@registerForActivityResult
    }
    val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
      ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    if (micGranted) {
      launchMediaProjectionPrompt()
    } else {
      BridgeState.updateStreaming(false, "Permission needed", "Audio permission is required to capture playback.")
    }
  }

  private val mediaProjectionLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult()
  ) { result ->
    val data = result.data
    if (result.resultCode == RESULT_OK && data != null) {
      val state = BridgeState.uiState.value
      val host = if (state.section == BridgeSection.PHONE_TO_LAPTOP && state.mode == StreamMode.USB) {
        "127.0.0.1"
      } else {
        state.wifiHost
      }
      val serviceIntent = Intent(this, AudioBridgeService::class.java).apply {
        action = AudioBridgeService.ACTION_START
        putExtra(AudioBridgeService.EXTRA_RESULT_CODE, result.resultCode)
        putExtra(AudioBridgeService.EXTRA_RESULT_DATA, data)
        putExtra(AudioBridgeService.EXTRA_HOST, host)
        putExtra(AudioBridgeService.EXTRA_CHUNK_BYTES, state.latencyPreset.chunkBytes)
      }
      ContextCompat.startForegroundService(this, serviceIntent)
    } else {
      BridgeState.updateStreaming(false, "Cancelled", "Capture permission was cancelled.")
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    shizukuHelper = ShizukuBridgeHelper(this)
    shizukuHelper.register()
    val stopFilter = IntentFilter(AudioBridgeTileService.ACTION_TILE_STOP_ALL)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      registerReceiver(tileStopReceiver, stopFilter, Context.RECEIVER_NOT_EXPORTED)
    } else {
      @Suppress("DEPRECATION")
      registerReceiver(tileStopReceiver, stopFilter)
    }
    enableEdgeToEdge()
    setContent {
      PhoneAudioBridgeTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          AudioBridgeScreen(
            onStartStream = ::requestPermissionsAndStartSender,
            onStartReceiver = ::requestPermissionsAndStartReceiver,
            onStopActive = ::stopActiveService,
            onAuthorizeShizuku = { shizukuHelper.authorizeOrRefresh() },
            onOpenBluetoothSettings = {
              startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
          )
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    shizukuHelper.refreshStatus()
    NotificationHelper.requestTileRefresh(this)
  }

  override fun onDestroy() {
    try {
      unregisterReceiver(tileStopReceiver)
    } catch (_: Throwable) {
    }
    shizukuHelper.unregister()
    super.onDestroy()
  }

  private fun requestPermissionsAndStartSender() {
    val state = BridgeState.uiState.value
    if (state.section == BridgeSection.PHONE_TO_PHONE &&
      state.p2pSide == PhoneToPhoneSide.SEND &&
      state.muteSenderWithShizuku
    ) {
      shizukuHelper.startMutedStream(
        hostsCsv = state.wifiHost,
        port = BridgeState.STREAM_PORT,
        chunkBytes = state.latencyPreset.chunkBytes,
        autoReconnect = state.autoReconnect
      )
      return
    }
    val needed = mutableListOf<String>()
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      needed.add(Manifest.permission.RECORD_AUDIO)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      needed.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (needed.isNotEmpty()) {
      permissionLauncher.launch(needed.toTypedArray())
    } else {
      launchMediaProjectionPrompt()
    }
  }

  private fun requestPermissionsAndStartReceiver() {
    val startAction = {
      val state = BridgeState.uiState.value
      val serviceIntent = Intent(this, AudioReceiverService::class.java).apply {
        action = AudioReceiverService.ACTION_START
        putExtra(AudioReceiverService.EXTRA_CHUNK_BYTES, state.latencyPreset.chunkBytes)
      }
      ContextCompat.startForegroundService(this, serviceIntent)
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      pendingAction = startAction
      permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    } else {
      startAction()
    }
  }

  private fun launchMediaProjectionPrompt() {
    val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
  }

  private fun stopActiveService() {
    shizukuHelper.stopStreaming()
    startService(Intent(this, AudioBridgeService::class.java).apply {
      action = AudioBridgeService.ACTION_STOP
    })
    startService(Intent(this, AudioReceiverService::class.java).apply {
      action = AudioReceiverService.ACTION_STOP
    })
    NotificationHelper.requestTileRefresh(this)
  }
}
