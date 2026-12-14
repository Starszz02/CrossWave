package com.eswar.audiobridge

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Looper
import android.os.Process
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class ShizukuAudioUserService : IShizukuAudioService.Stub() {

  private val running = AtomicBoolean(false)
  private var worker: Thread? = null
  private var audioRecord: AudioRecord? = null
  private val sockets = mutableListOf<Socket>()
  @Volatile private var statusMessage: String = "Stopped"

  @SuppressLint("MissingPermission")
  override fun startStream(hostsCsv: String?, port: Int, chunkBytes: Int, autoReconnect: Boolean): String {
    stopStream()

    val targets = hostsCsv.orEmpty()
      .split(",")
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinct()
    if (targets.isEmpty()) {
      return "ERROR: Enter target receiver phone IP first."
    }

    try {
      @Suppress("DEPRECATION")
      if (Looper.myLooper() == null) Looper.prepareMainLooper()
    } catch (_: Throwable) {
    }

    val safeChunk = chunkBytes.coerceIn(960, 16384)
    val shellContext = ShellAudioServer.initShellContext()

    try {
      val channelMask = AudioFormat.CHANNEL_IN_STEREO
      val encoding = AudioFormat.ENCODING_PCM_16BIT
      val sampleRate = 48000
      val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMask, encoding)
      val recBufSize = maxOf(minBuf, safeChunk * 2)

      val format = AudioFormat.Builder()
        .setEncoding(encoding)
        .setSampleRate(sampleRate)
        .setChannelMask(channelMask)
        .build()

      val builder = AudioRecord.Builder()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setContext(shellContext)
      }
      builder.setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX)
      builder.setAudioFormat(format)
      builder.setBufferSizeInBytes(recBufSize)

      val recorder = builder.build()
      if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        recorder.release()
        return "ERROR: REMOTE_SUBMIX failed to initialize on SDK ${Build.VERSION.SDK_INT}."
      }

      audioRecord = recorder
      recorder.startRecording()
      running.set(true)
      statusMessage = "Connecting to ${targets.joinToString(", ")}..."

      worker = Thread({
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val buffer = ByteArray(safeChunk)
        try {
          while (running.get()) {
            val outs = mutableListOf<OutputStream>()
            closeSockets()
            for (host in targets) {
              try {
                val sock = Socket().apply {
                  tcpNoDelay = true
                  trafficClass = 0x10
                  sendBufferSize = safeChunk * 2
                  connect(InetSocketAddress(host, port), 3500)
                }
                synchronized(sockets) { sockets.add(sock) }
                outs.add(sock.getOutputStream())
              } catch (_: Throwable) {
              }
            }

            if (outs.isEmpty()) {
              if (!autoReconnect || !running.get()) {
                statusMessage = "Could not reach ${targets.joinToString(", ")}"
                break
              }
              statusMessage = "Reconnecting to ${targets.joinToString(", ")}..."
              sleepStep(2000L)
              continue
            }

            statusMessage = "Sender speaker muted • Streaming to ${targets.joinToString(", ")}"
            while (running.get()) {
              val read = recorder.read(buffer, 0, buffer.size)
              if (read > 0) {
                val iter = outs.iterator()
                while (iter.hasNext()) {
                  try {
                    iter.next().write(buffer, 0, read)
                  } catch (_: Throwable) {
                    iter.remove()
                  }
                }
                if (outs.isEmpty()) break
              } else if (read < 0) {
                break
              }
            }

            if (running.get() && autoReconnect) {
              statusMessage = "Connection lost — reconnecting to ${targets.joinToString(", ")}..."
              sleepStep(1800L)
            } else {
              break
            }
          }
        } catch (t: Throwable) {
          statusMessage = "Error: ${t.message ?: t.javaClass.simpleName}"
        } finally {
          stopStream()
        }
      }, "ShizukuAudioStreamer").also { it.start() }

      return "OK"
    } catch (t: Throwable) {
      stopStream()
      return "ERROR: ${t.message ?: t.javaClass.simpleName}"
    }
  }

  private fun sleepStep(totalMs: Long) {
    var waited = 0L
    while (running.get() && waited < totalMs) {
      try {
        Thread.sleep(200L)
      } catch (_: InterruptedException) {
        return
      }
      waited += 200L
    }
  }

  override fun stopStream() {
    running.set(false)
    statusMessage = "Stopped"
    try {
      audioRecord?.stop()
    } catch (_: Throwable) {
    }
    try {
      audioRecord?.release()
    } catch (_: Throwable) {
    }
    audioRecord = null
    closeSockets()
    worker = null
  }

  override fun isStreaming(): Boolean = running.get()

  override fun getStatusText(): String = statusMessage

  override fun destroy() {
    stopStream()
    System.exit(0)
  }

  private fun closeSockets() {
    synchronized(sockets) {
      for (s in sockets) {
        try {
          s.close()
        } catch (_: Throwable) {
        }
      }
      sockets.clear()
    }
  }
}
