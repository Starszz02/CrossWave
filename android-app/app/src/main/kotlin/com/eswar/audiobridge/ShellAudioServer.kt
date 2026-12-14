package com.eswar.audiobridge

import android.annotation.SuppressLint
import android.app.Application
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Looper
import android.os.Process
import androidx.annotation.RequiresApi
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

private class ShellFakeContext(base: Context?) : ContextWrapper(base) {
  override fun getPackageName(): String = SHELL_PACKAGE

  override fun getOpPackageName(): String = SHELL_PACKAGE

  override fun getAttributionTag(): String? = null

  override fun getApplicationContext(): Context = this

  @RequiresApi(Build.VERSION_CODES.S)
  override fun getAttributionSource(): AttributionSource {
    return AttributionSource.Builder(Process.SHELL_UID)
      .setPackageName(SHELL_PACKAGE)
      .build()
  }

  override fun getDeviceId(): Int = Context.DEVICE_ID_DEFAULT

  companion object {
    const val SHELL_PACKAGE = "com.android.shell"
  }
}

object ShellAudioServer {
  private const val SAMPLE_RATE = 48000

  @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
  internal fun initShellContext(): Context {
    try {
      val activityThreadClass = Class.forName("android.app.ActivityThread")
      var thread = activityThreadClass.getDeclaredMethod("currentActivityThread").invoke(null)
      if (thread == null) {
        thread = activityThreadClass.getDeclaredMethod("systemMain").apply {
          isAccessible = true
        }.invoke(null)
      }
      val systemContext = activityThreadClass.getDeclaredMethod("getSystemContext")
        .invoke(thread) as Context
      val baseContext = try {
        systemContext.createPackageContext(
          ShellFakeContext.SHELL_PACKAGE,
          Context.CONTEXT_IGNORE_SECURITY
        )
      } catch (_: Throwable) {
        systemContext
      }
      val fakeContext = ShellFakeContext(baseContext)

      try {
        val app = Application()
        val attachMethod = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        attachMethod.isAccessible = true
        attachMethod.invoke(app, fakeContext)

        val initialAppField = activityThreadClass.getDeclaredField("mInitialApplication")
        initialAppField.isAccessible = true
        initialAppField.set(thread, app)
      } catch (_: Throwable) {
        // Best-effort ActivityThread.mInitialApplication setup for OEM ROMs (e.g. Vivo/iQOO).
      }

      return fakeContext
    } catch (_: Throwable) {
      return ShellFakeContext(null)
    }
  }

  @SuppressLint("MissingPermission")
  @JvmStatic
  fun main(args: Array<String>) {
    val host = args.getOrNull(0)?.trim().orEmpty().ifEmpty { "127.0.0.1" }
    val port = args.getOrNull(1)?.toIntOrNull() ?: BridgeState.STREAM_PORT
    val chunkBytes = args.getOrNull(2)?.toIntOrNull()?.coerceIn(960, 16384)
      ?: LatencyPreset.ULTRA_LOW.chunkBytes

    try {
      @Suppress("DEPRECATION")
      Looper.prepareMainLooper()
    } catch (_: Throwable) {
      // Main looper may already be prepared.
    }

    val shellContext = initShellContext()
    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)

    val running = AtomicBoolean(true)
    var audioRecord: AudioRecord? = null
    var socket: Socket? = null
    var outputStream: OutputStream? = null

    fun cleanup() {
      running.set(false)
      try {
        audioRecord?.stop()
      } catch (_: Throwable) {
      }
      try {
        audioRecord?.release()
      } catch (_: Throwable) {
      }
      audioRecord = null
      try {
        outputStream?.close()
      } catch (_: Throwable) {
      }
      try {
        socket?.close()
      } catch (_: Throwable) {
      }
      socket = null
    }

    Runtime.getRuntime().addShutdownHook(Thread { cleanup() })

    val stdinWatcher = Thread({
      try {
        val reader = BufferedReader(InputStreamReader(System.`in`))
        while (running.get()) {
          val line = reader.readLine() ?: break
          if (line.trim().equals("quit", ignoreCase = true)) {
            break
          }
        }
      } catch (_: Throwable) {
      } finally {
        cleanup()
      }
    }, "ShellAudioStdinWatcher")
    stdinWatcher.isDaemon = true
    stdinWatcher.start()

    try {
      val sock = Socket()
      sock.tcpNoDelay = true
      sock.trafficClass = 0x10
      sock.sendBufferSize = chunkBytes * 2
      sock.connect(InetSocketAddress(host, port), 4000)
      socket = sock
      outputStream = sock.getOutputStream()

      val channelMask = AudioFormat.CHANNEL_IN_STEREO
      val encoding = AudioFormat.ENCODING_PCM_16BIT
      val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, channelMask, encoding)
      val recordBufSize = maxOf(minBuf, chunkBytes * 2)

      val format = AudioFormat.Builder()
        .setEncoding(encoding)
        .setSampleRate(SAMPLE_RATE)
        .setChannelMask(channelMask)
        .build()

      val builder = AudioRecord.Builder()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setContext(shellContext)
      }
      builder.setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX)
      builder.setAudioFormat(format)
      builder.setBufferSizeInBytes(recordBufSize)

      val recorder = builder.build()
      if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        recorder.release()
        throw IllegalStateException("REMOTE_SUBMIX AudioRecord failed to initialize (SDK ${Build.VERSION.SDK_INT}).")
      }
      audioRecord = recorder
      recorder.startRecording()

      println("STREAMING")
      System.out.flush()

      val buffer = ByteArray(chunkBytes)
      while (running.get()) {
        val read = recorder.read(buffer, 0, buffer.size)
        if (read > 0) {
          outputStream.write(buffer, 0, read)
        } else if (read < 0) {
          throw IllegalStateException("AudioRecord read error: $read")
        }
      }
    } catch (t: Throwable) {
      if (running.get()) {
        System.err.println("ERROR: ${t.javaClass.simpleName}: ${t.message}")
        t.printStackTrace(System.err)
        System.err.flush()
      }
    } finally {
      cleanup()
    }
  }
}
