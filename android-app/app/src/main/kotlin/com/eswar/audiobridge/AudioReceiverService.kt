package com.eswar.audiobridge

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

private class StereoBiquadFilter(
  b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double
) {
  private val nb0 = b0 / a0
  private val nb1 = b1 / a0
  private val nb2 = b2 / a0
  private val na1 = a1 / a0
  private val na2 = a2 / a0
  private var xl1 = 0.0; private var xl2 = 0.0; private var yl1 = 0.0; private var yl2 = 0.0
  private var xr1 = 0.0; private var xr2 = 0.0; private var yr1 = 0.0; private var yr2 = 0.0

  fun process(left: DoubleArray, right: DoubleArray, frames: Int) {
    for (i in 0 until frames) {
      val xl = left[i]
      val yl = nb0 * xl + nb1 * xl1 + nb2 * xl2 - na1 * yl1 - na2 * yl2
      xl2 = xl1; xl1 = xl; yl2 = yl1; yl1 = yl
      left[i] = yl

      val xr = right[i]
      val yr = nb0 * xr + nb1 * xr1 + nb2 * xr2 - na1 * yr1 - na2 * yr2
      xr2 = xr1; xr1 = xr; yr2 = yr1; yr1 = yr
      right[i] = yr
    }
  }

  companion object {
    private const val SR = 48000.0
    fun peaking(freq: Double, gainDb: Double, q: Double): StereoBiquadFilter {
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * Math.PI * freq / SR
      val c = cos(w0); val alpha = sin(w0) / (2.0 * q)
      return StereoBiquadFilter(1.0 + alpha * a, -2.0 * c, 1.0 - alpha * a, 1.0 + alpha / a, -2.0 * c, 1.0 - alpha / a)
    }

    fun lowShelf(freq: Double, gainDb: Double): StereoBiquadFilter {
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * Math.PI * freq / SR
      val c = cos(w0); val s = sin(w0)
      val alpha = s / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0)
      val beta = 2.0 * sqrt(a) * alpha
      return StereoBiquadFilter(
        a * ((a + 1.0) - (a - 1.0) * c + beta),
        2.0 * a * ((a - 1.0) - (a + 1.0) * c),
        a * ((a + 1.0) - (a - 1.0) * c - beta),
        (a + 1.0) + (a - 1.0) * c + beta,
        -2.0 * ((a - 1.0) + (a + 1.0) * c),
        (a + 1.0) + (a - 1.0) * c - beta
      )
    }

    fun highShelf(freq: Double, gainDb: Double): StereoBiquadFilter {
      val a = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * Math.PI * freq / SR
      val c = cos(w0); val s = sin(w0)
      val alpha = s / 2.0 * sqrt((a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0)
      val beta = 2.0 * sqrt(a) * alpha
      return StereoBiquadFilter(
        a * ((a + 1.0) + (a - 1.0) * c + beta),
        -2.0 * a * ((a - 1.0) + (a + 1.0) * c),
        a * ((a + 1.0) + (a - 1.0) * c - beta),
        (a + 1.0) - (a - 1.0) * c + beta,
        2.0 * ((a - 1.0) - (a + 1.0) * c),
        (a + 1.0) - (a - 1.0) * c - beta
      )
    }
  }
}

private class MobileSoundProcessor {
  private var cachedKey = ""
  private var fSub: StereoBiquadFilter? = null
  private var fBass: StereoBiquadFilter? = null
  private var fMid: StereoBiquadFilter? = null
  private var fTreble: StereoBiquadFilter? = null
  private var leftBuf = DoubleArray(0)
  private var rightBuf = DoubleArray(0)

  fun process(buf: ByteArray, len: Int, state: BridgeUiState) {
    val frames = len / 4
    if (frames <= 0) return
    val key = "${state.subBassDb}|${state.bassDb}|${state.midsDb}|${state.trebleDb}"
    if (key != cachedKey) {
      cachedKey = key
      fSub = if (abs(state.subBassDb) >= 0.25f) StereoBiquadFilter.lowShelf(60.0, state.subBassDb.toDouble()) else null
      fBass = if (abs(state.bassDb) >= 0.25f) StereoBiquadFilter.peaking(160.0, state.bassDb.toDouble(), 0.9) else null
      fMid = if (abs(state.midsDb) >= 0.25f) StereoBiquadFilter.peaking(2500.0, state.midsDb.toDouble(), 1.1) else null
      fTreble = if (abs(state.trebleDb) >= 0.25f) StereoBiquadFilter.highShelf(8000.0, state.trebleDb.toDouble()) else null
    }

    val hasEq = fSub != null || fBass != null || fMid != null || fTreble != null
    val hasFx = hasEq || abs(state.balance) >= 0.01f || abs(state.stereoWidth - 1.0f) >= 0.01f || state.monoMode || state.smartLimiter
    if (!hasFx && abs(state.receiverGain - 1.0f) < 0.01f) return

    if (leftBuf.size < frames) {
      leftBuf = DoubleArray(frames)
      rightBuf = DoubleArray(frames)
    }
    val bb = ByteBuffer.wrap(buf, 0, len).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until frames) {
      leftBuf[i] = bb.getShort(i * 4).toDouble()
      rightBuf[i] = bb.getShort(i * 4 + 2).toDouble()
    }
    fSub?.process(leftBuf, rightBuf, frames)
    fBass?.process(leftBuf, rightBuf, frames)
    fMid?.process(leftBuf, rightBuf, frames)
    fTreble?.process(leftBuf, rightBuf, frames)

    val bal = state.balance.coerceIn(-1f, 1f).toDouble()
    val gainL = state.receiverGain.toDouble() * (1.0 - maxOf(0.0, bal))
    val gainR = state.receiverGain.toDouble() * (1.0 - maxOf(0.0, -bal))
    val width = state.stereoWidth.coerceIn(0f, 1.6f).toDouble()
    val doWidth = abs(width - 1.0) >= 0.01
    val thresh = 26000.0
    val head = 6600.0

    for (i in 0 until frames) {
      var lVal = leftBuf[i] * gainL
      var rVal = rightBuf[i] * gainR
      if (state.monoMode) {
        val mid = 0.5 * (lVal + rVal)
        lVal = mid
        rVal = mid
      } else if (doWidth) {
        val mid = 0.5 * (lVal + rVal)
        val side = 0.5 * (lVal - rVal) * width
        lVal = mid + side
        rVal = mid - side
      }
      if (state.smartLimiter) {
        val al = abs(lVal)
        if (al > thresh) {
          val over = (al - thresh) / head
          lVal = sign(lVal) * (thresh + head * (over / (1.0 + over)))
        }
        val ar = abs(rVal)
        if (ar > thresh) {
          val over = (ar - thresh) / head
          rVal = sign(rVal) * (thresh + head * (over / (1.0 + over)))
        }
      }
      bb.putShort(i * 4, lVal.toInt().coerceIn(-32768, 32767).toShort())
      bb.putShort(i * 4 + 2, rVal.toInt().coerceIn(-32768, 32767).toShort())
    }
  }
}

internal class BoundedPcmBuffer(
  private val targetBytes: Int,
  private val maxBytes: Int,
) {
  private val lock = ReentrantLock()
  private val dataChanged = lock.newCondition()
  private val buf = ByteArray(maxBytes + 16384)
  private var head = 0
  private var size = 0
  private var primed = false
  private var closed = false

  fun write(data: ByteArray, length: Int) {
    if (length <= 0) return
    val aligned = (length / FRAME_BYTES) * FRAME_BYTES
    if (aligned <= 0) return
    lock.withLock {
      if (closed) return
      var offset = 0
      var remaining = aligned
      if (remaining > maxBytes) {
        offset = remaining - targetBytes
        offset = (offset / FRAME_BYTES) * FRAME_BYTES
        remaining -= offset
        head = 0
        size = 0
      } else if (size + remaining > maxBytes) {
        val drop = ((size + remaining - targetBytes) / FRAME_BYTES) * FRAME_BYTES
        val actualDrop = minOf(drop, size)
        head = (head + actualDrop) % buf.size
        size -= actualDrop
      }
      for (i in 0 until remaining) {
        buf[(head + size + i) % buf.size] = data[offset + i]
      }
      size += remaining
      dataChanged.signalAll()
    }
  }

  fun readBlocking(out: ByteArray): Int {
    lock.withLock {
      while (!closed) {
        if (!primed) {
          if (size >= targetBytes) {
            primed = true
          } else {
            dataChanged.await(200L, TimeUnit.MILLISECONDS)
            continue
          }
        }
        if (size >= FRAME_BYTES) {
          val take = minOf((size / FRAME_BYTES) * FRAME_BYTES, (out.size / FRAME_BYTES) * FRAME_BYTES)
          for (i in 0 until take) {
            out[i] = buf[(head + i) % buf.size]
          }
          head = (head + take) % buf.size
          size -= take
          return take
        }
        primed = false
        dataChanged.await(200L, TimeUnit.MILLISECONDS)
      }
      return -1
    }
  }

  fun resetForNextClient() {
    lock.withLock {
      head = 0
      size = 0
      primed = false
      dataChanged.signalAll()
    }
  }

  fun close() {
    lock.withLock {
      closed = true
      head = 0
      size = 0
      dataChanged.signalAll()
    }
  }

  companion object {
    private const val FRAME_BYTES = 4
  }
}

class AudioReceiverService : Service() {

  companion object {
    const val ACTION_START = "com.eswar.audiobridge.receiver.START"
    const val ACTION_STOP = "com.eswar.audiobridge.receiver.STOP"
    const val EXTRA_CHUNK_BYTES = "chunk_bytes"

    private const val CHANNEL_ID = "audio_bridge_receiver"
    private const val NOTIFICATION_ID = 1002
  }

  private val running = AtomicBoolean(false)
  private var acceptThread: Thread? = null
  private var playbackThread: Thread? = null
  private var serverSocket: ServerSocket? = null
  private var clientSocket: Socket? = null
  private var audioTrack: AudioTrack? = null
  private var pcmBuffer: BoundedPcmBuffer? = null
  private var wakeLocks: StreamWakeLockManager? = null
  private var noisyReceiverRegistered = false
  @Volatile private var lastNotifStatus: String = "Listening for sender..."

  private val noisyReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY &&
        BridgeState.uiState.value.muteOnUnplug
      ) {
        BridgeState.setMuted(true)
        val msg = "Earphones unplugged — Auto-Muted"
        BridgeState.updateStreaming(true, msg)
        updateNotification(msg)
        NotificationHelper.requestTileRefresh(this@AudioReceiverService)
      }
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP, NotificationHelper.ACTION_STOP_STREAM -> {
        stopReceiving("Stopped")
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
        val chunkBytes = intent.getIntExtra(EXTRA_CHUNK_BYTES, LatencyPreset.ULTRA_LOW.chunkBytes)
        startForegroundNotification("Listening for sender phone...")
        startReceiving(chunkBytes)
      }
    }
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    stopReceiving("Stopped")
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
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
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
      serviceClass = AudioReceiverService::class.java,
      statusText = status,
      isReceiver = true
    )
  }

  private fun startReceiving(chunkBytes: Int) {
    if (running.getAndSet(true)) return
    if (wakeLocks == null) wakeLocks = StreamWakeLockManager(this)
    wakeLocks?.acquireIfEnabled()
    if (!noisyReceiverRegistered) {
      try {
        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        noisyReceiverRegistered = true
      } catch (_: Throwable) {
      }
    }
    NotificationHelper.requestTileRefresh(this)

    val targetBytes = maxOf(chunkBytes * 2, 3840)
    val maxBytes = targetBytes * 3
    val ring = BoundedPcmBuffer(targetBytes = targetBytes, maxBytes = maxBytes)
    pcmBuffer = ring

    BridgeState.updateStreaming(true, "Listening on port ${BridgeState.STREAM_PORT}...")

    playbackThread = Thread({
      Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
      try {
        val attrs = AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
          .build()
        val format = AudioFormat.Builder()
          .setSampleRate(BridgeState.SAMPLE_RATE)
          .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
          .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
          .build()
        val minBuf = AudioTrack.getMinBufferSize(
          BridgeState.SAMPLE_RATE,
          AudioFormat.CHANNEL_OUT_STEREO,
          AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
          .setAudioAttributes(attrs)
          .setAudioFormat(format)
          .setBufferSizeInBytes(maxOf(minBuf, chunkBytes * 2))
          .setTransferMode(AudioTrack.MODE_STREAM)
          .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
          .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
          track.release()
          throw IllegalStateException("AudioTrack failed to initialize.")
        }
        audioTrack = track
        track.play()

        val playBuf = ByteArray(chunkBytes)
        val soundProc = MobileSoundProcessor()
        while (running.get()) {
          val read = ring.readBlocking(playBuf)
          if (read < 0) break
          if (read > 0) {
            val curState = BridgeState.uiState.value
            if (curState.streamMuted) {
              java.util.Arrays.fill(playBuf, 0, read, 0)
            } else {
              soundProc.process(playBuf, read, curState)
            }
            track.write(playBuf, 0, read, AudioTrack.WRITE_BLOCKING)
          }
        }
      } catch (e: Exception) {
        if (running.get()) {
          BridgeState.updateStreaming(false, "Receiver failed", e.message)
          stopReceiving("Receiver failed")
        }
      }
    }, "AudioBridgePlayer").also { it.start() }

    Thread({
      val payload = "AUDIO_BRIDGE|${Build.MODEL}|${BridgeState.STREAM_PORT}".toByteArray()
      try {
        DatagramSocket().use { udp ->
          udp.broadcast = true
          val dest = InetAddress.getByName("255.255.255.255")
          val pkt = DatagramPacket(payload, payload.size, dest, BridgeState.DISCOVERY_PORT)
          while (running.get()) {
            try {
              udp.send(pkt)
            } catch (_: Exception) {
            }
            Thread.sleep(1000L)
          }
        }
      } catch (_: Exception) {
      }
    }, "AudioBridgeBeacon").apply { isDaemon = true; start() }

    acceptThread = Thread({
      try {
        val srv = ServerSocket(BridgeState.STREAM_PORT).apply {
          reuseAddress = true
          soTimeout = 1000
        }
        serverSocket = srv

        while (running.get()) {
          val conn = try {
            srv.accept()
          } catch (_: SocketTimeoutException) {
            continue
          }
          clientSocket = conn
          conn.tcpNoDelay = true
          val senderAddr = conn.inetAddress?.hostAddress ?: "sender"
          updateNotification("Playing audio from $senderAddr")
          BridgeState.updateStreaming(true, "Playing from $senderAddr")

          val netBuf = ByteArray(8192)
          val leftover = ByteArray(4)
          var leftoverLen = 0
          val input = conn.getInputStream()

          try {
            while (running.get()) {
              val n = input.read(netBuf)
              if (n <= 0) break
              if (leftoverLen > 0) {
                val combined = ByteArray(leftoverLen + n)
                System.arraycopy(leftover, 0, combined, 0, leftoverLen)
                System.arraycopy(netBuf, 0, combined, leftoverLen, n)
                val usable = (combined.size / 4) * 4
                ring.write(combined, usable)
                leftoverLen = combined.size - usable
                if (leftoverLen > 0) {
                  System.arraycopy(combined, usable, leftover, 0, leftoverLen)
                }
              } else {
                val usable = (n / 4) * 4
                ring.write(netBuf, usable)
                leftoverLen = n - usable
                if (leftoverLen > 0) {
                  System.arraycopy(netBuf, usable, leftover, 0, leftoverLen)
                }
              }
            }
          } catch (_: Exception) {
          } finally {
            ring.resetForNextClient()
            try { conn.close() } catch (_: Exception) {}
            clientSocket = null
            if (running.get()) {
              updateNotification("Waiting for sender phone...")
              BridgeState.updateStreaming(true, "Sender disconnected. Waiting on ${BridgeState.STREAM_PORT}...")
            }
          }
        }
      } catch (e: Exception) {
        if (running.get()) {
          BridgeState.updateStreaming(false, "Receiver error", e.message ?: "Port ${BridgeState.STREAM_PORT} unavailable")
        }
      } finally {
        cleanupResources()
        stopSelf()
      }
    }, "AudioBridgeReceiverServer").also { it.start() }
  }

  private fun stopReceiving(reason: String) {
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
    if (noisyReceiverRegistered) {
      noisyReceiverRegistered = false
      try { unregisterReceiver(noisyReceiver) } catch (_: Throwable) {}
    }
    pcmBuffer?.close()
    pcmBuffer = null

    try { clientSocket?.close() } catch (_: Exception) {}
    clientSocket = null

    try { serverSocket?.close() } catch (_: Exception) {}
    serverSocket = null

    try { audioTrack?.pause() } catch (_: Exception) {}
    try { audioTrack?.flush() } catch (_: Exception) {}
    try { audioTrack?.release() } catch (_: Exception) {}
    audioTrack = null
  }
}
