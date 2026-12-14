package com.eswar.audiobridge

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class AudioBridgeService : Service() {

  companion object {
    const val ACTION_START = "com.eswar.audiobridge.action.START"
    const val ACTION_STOP = "com.eswar.audiobridge.action.STOP"
    const val EXTRA_RESULT_CODE = "result_code"
    const val EXTRA_RESULT_DATA = "result_data"
    const val EXTRA_HOST = "host"
    const val EXTRA_CHUNK_BYTES = "chunk_bytes"

    private const val CHANNEL_ID = "audio_bridge_stream"
    private const val NOTIFICATION_ID = 1001
  }

  private val running = AtomicBoolean(false)
  private var workerThread: Thread? = null
  private var mediaProjection: MediaProjection? = null
  private var audioRecord: AudioRecord? = null
  private val activeSockets = mutableListOf<Socket>()
  private var wakeLocks: StreamWakeLockManager? = null
  @Volatile private var lastNotifStatus: String = "Streaming"

  private val projectionCallback = object : MediaProjection.Callback() {
    override fun onStop() {
      stopStreaming("Stopped by system")
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP, NotificationHelper.ACTION_STOP_STREAM -> {
        stopStreaming("Stopped")
        return START_NOT_STICKY
      }
      NotificationHelper.ACTION_TOGGLE_MUTE -> {
        BridgeState.toggleMuted()
        if (running.get()) updateNotification(lastNotifStatus)
        NotificationHelper.requestTileRefresh(this)
        return START_NOT_STICKY
      }
      NotificationHelper.ACTION_CYCLE_MODE -> {
        BridgeState.cycleSoundMode()
        if (running.get()) updateNotification(lastNotifStatus)
        NotificationHelper.requestTileRefresh(this)
        return START_NOT_STICKY
      }
      NotificationHelper.ACTION_TOGGLE_MONO -> {
        BridgeState.setMonoMode(!BridgeState.uiState.value.monoMode)
        if (running.get()) updateNotification(lastNotifStatus)
        return START_NOT_STICKY
      }
      ACTION_START -> {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
          @Suppress("DEPRECATION")
          intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val host = intent.getStringExtra(EXTRA_HOST)?.trim().orEmpty().ifEmpty { "127.0.0.1" }
        val chunkBytes = intent.getIntExtra(EXTRA_CHUNK_BYTES, LatencyPreset.ULTRA_LOW.chunkBytes)

        if (resultCode != Activity.RESULT_OK || resultData == null) {
          BridgeState.updateStreaming(false, "Permission denied", "Screen/audio capture permission is required.")
          stopSelf()
          return START_NOT_STICKY
        }

        startForegroundNotification("Connecting to $host...")
        startStreaming(resultCode, resultData, host, chunkBytes)
      }
    }
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    stopStreaming("Stopped")
    super.onDestroy()
  }

  private fun startForegroundNotification(status: String) {
    lastNotifStatus = status
    NotificationHelper.ensureChannels(this)
    val notification = buildNotification(status)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }

  private fun updateNotification(status: String) {
    lastNotifStatus = status
    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    manager.notify(NOTIFICATION_ID, buildNotification(status))
  }

  private fun buildNotification(status: String): Notification {
    return NotificationHelper.buildStyledNotification(
      context = this,
      serviceClass = AudioBridgeService::class.java,
      statusText = status,
      isReceiver = false
    )
  }

  @SuppressLint("MissingPermission")
  private fun startStreaming(resultCode: Int, resultData: Intent, host: String, chunkBytes: Int) {
    if (running.getAndSet(true)) {
      return
    }
    if (wakeLocks == null) wakeLocks = StreamWakeLockManager(this)
    wakeLocks?.acquireIfEnabled()
    NotificationHelper.requestTileRefresh(this)

    BridgeState.updateStreaming(true, "Connecting to laptop ($host)...")

    val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    val projection = projectionManager.getMediaProjection(resultCode, resultData)
    if (projection == null) {
      running.set(false)
      BridgeState.updateStreaming(false, "Failed", "Could not initialize MediaProjection.")
      stopSelf()
      return
    }
    mediaProjection = projection
    projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

    workerThread = Thread({
      Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
      val hosts = BridgeState.parseHosts(host)
      val targets = mutableListOf<Pair<Socket, OutputStream>>()
      try {
        val channelMask = AudioFormat.CHANNEL_IN_STEREO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val sampleRate = BridgeState.SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMask, encoding)
        val recordBufSize = maxOf(minBuf, chunkBytes * 2)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
          throw IllegalStateException("Sending internal game audio requires Android 10+. Use Receive mode on Android 8/9.")
        }

        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
          .addMatchingUsage(AudioAttributes.USAGE_GAME)
          .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
          .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
          .build()

        val audioFormat = AudioFormat.Builder()
          .setEncoding(encoding)
          .setSampleRate(sampleRate)
          .setChannelMask(channelMask)
          .build()

        val recorder = AudioRecord.Builder()
          .setAudioPlaybackCaptureConfig(captureConfig)
          .setAudioFormat(audioFormat)
          .setBufferSizeInBytes(recordBufSize)
          .build()

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
          recorder.release()
          throw IllegalStateException("AudioRecord failed to initialize. Check microphone permission.")
        }

        audioRecord = recorder
        recorder.startRecording()

        val buffer = ByteArray(chunkBytes)
        val label = if (hosts.size > 1) "${hosts.size} receivers" else hosts.first()

        while (running.get()) {
          targets.clear()
          for (targetHost in hosts) {
            try {
              val sock = Socket()
              sock.tcpNoDelay = true
              sock.trafficClass = 0x10
              sock.sendBufferSize = chunkBytes * 2
              sock.connect(InetSocketAddress(targetHost, BridgeState.STREAM_PORT), 3500)
              synchronized(activeSockets) { activeSockets.add(sock) }
              targets.add(sock to sock.getOutputStream())
            } catch (_: Exception) {
            }
          }

          if (targets.isEmpty()) {
            if (!BridgeState.uiState.value.autoReconnect || !running.get()) {
              throw IllegalStateException("Could not reach $label:${BridgeState.STREAM_PORT}")
            }
            updateNotification("Reconnecting to $label...")
            BridgeState.updateStreaming(true, "Reconnecting to $label...", kbps = 0)
            var waited = 0L
            while (running.get() && waited < 2000L) {
              try {
                Thread.sleep(200L)
              } catch (_: InterruptedException) {
                break
              }
              waited += 200L
            }
            continue
          }

          var bytesThisSecond = 0L
          var lastReportMs = System.currentTimeMillis()
          updateNotification("Streaming PCM audio ($label)")
          BridgeState.updateStreaming(true, "Streaming to $label", kbps = 0)

          while (running.get()) {
            val read = recorder.read(buffer, 0, buffer.size)
            if (read > 0) {
              if (BridgeState.uiState.value.streamMuted) {
                java.util.Arrays.fill(buffer, 0, read, 0)
              }
              val iter = targets.iterator()
              while (iter.hasNext()) {
                val (sock, out) = iter.next()
                try {
                  out.write(buffer, 0, read)
                } catch (_: Exception) {
                  try { out.close() } catch (_: Exception) {}
                  try { sock.close() } catch (_: Exception) {}
                  iter.remove()
                }
              }
              if (targets.isEmpty()) {
                break
              }
              bytesThisSecond += read
              val now = System.currentTimeMillis()
              val elapsed = now - lastReportMs
              if (elapsed >= 1000L) {
                val kbps = ((bytesThisSecond * 8L) / elapsed).toInt()
                val msg = "Streaming to $label ($kbps kbps)"
                BridgeState.updateStreaming(true, msg, kbps = kbps)
                updateNotification(msg)
                bytesThisSecond = 0L
                lastReportMs = now
              }
            } else if (read < 0) {
              throw IllegalStateException("AudioRecord read error: $read")
            }
          }

          targets.forEach { (sock, out) ->
            try { out.close() } catch (_: Exception) {}
            try { sock.close() } catch (_: Exception) {}
          }
          targets.clear()

          if (running.get() && BridgeState.uiState.value.autoReconnect) {
            updateNotification("Connection dropped — reconnecting to $label...")
            BridgeState.updateStreaming(true, "Reconnecting to $label...", kbps = 0)
            var waited = 0L
            while (running.get() && waited < 1800L) {
              try {
                Thread.sleep(200L)
              } catch (_: InterruptedException) {
                break
              }
              waited += 200L
            }
          } else {
            break
          }
        }
      } catch (e: Exception) {
        if (running.get()) {
          val hint = if (host == "127.0.0.1") {
            "Start the Windows CrossWave app first and ensure USB Debugging is connected."
          } else {
            "Could not reach $host:${BridgeState.STREAM_PORT}. Check Wi-Fi and Windows Firewall."
          }
          BridgeState.updateStreaming(false, "Disconnected", "${e.message ?: "Connection failed"}\n$hint")
        }
      } finally {
        targets.forEach { (sock, out) ->
          try { out.close() } catch (_: Exception) {}
          try { sock.close() } catch (_: Exception) {}
        }
        cleanupResources()
        stopSelf()
      }
    }, "AudioBridgeStreamer")
    workerThread?.start()
  }

  private fun stopStreaming(reason: String) {
    val wasRunning = running.getAndSet(false)
    cleanupResources()
    if (wasRunning) {
      BridgeState.updateStreaming(false, reason)
    }
    NotificationHelper.requestTileRefresh(this)
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  private fun cleanupResources() {
    wakeLocks?.release()
    try { audioRecord?.stop() } catch (_: Exception) {}
    try { audioRecord?.release() } catch (_: Exception) {}
    audioRecord = null

    synchronized(activeSockets) {
      activeSockets.forEach { sock ->
        try { sock.close() } catch (_: Exception) {}
      }
      activeSockets.clear()
    }

    try {
      mediaProjection?.unregisterCallback(projectionCallback)
      mediaProjection?.stop()
    } catch (_: Exception) {}
    mediaProjection = null
  }
}
