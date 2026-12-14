package com.eswar.audiobridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import kotlin.math.roundToInt

object NotificationHelper {
  const val ACTION_TOGGLE_MUTE = "com.eswar.audiobridge.notif.TOGGLE_MUTE"
  const val ACTION_CYCLE_MODE = "com.eswar.audiobridge.notif.CYCLE_MODE"
  const val ACTION_TOGGLE_MONO = "com.eswar.audiobridge.notif.TOGGLE_MONO"
  const val ACTION_STOP_STREAM = "com.eswar.audiobridge.notif.STOP_STREAM"

  private const val CHANNEL_STANDARD = "audio_bridge_styled"
  private const val CHANNEL_MINIMAL = "audio_bridge_minimal"

  fun ensureChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    mgr.createNotificationChannel(
      NotificationChannel(CHANNEL_STANDARD, "CrossWave Active Stream", NotificationManager.IMPORTANCE_LOW)
        .apply { setShowBadge(false) }
    )
    mgr.createNotificationChannel(
      NotificationChannel(CHANNEL_MINIMAL, "CrossWave Minimal", NotificationManager.IMPORTANCE_MIN)
        .apply { setShowBadge(false) }
    )
  }

  fun requestTileRefresh(context: Context) {
    try {
      TileService.requestListeningState(
        context.applicationContext,
        ComponentName(context.applicationContext, AudioBridgeTileService::class.java)
      )
    } catch (_: Throwable) {
    }
  }

  fun buildStyledNotification(
    context: Context,
    serviceClass: Class<*>,
    statusText: String,
    isReceiver: Boolean
  ): Notification {
    ensureChannels(context)
    val state = BridgeState.uiState.value
    val style = state.notificationStyle
    val channelId = if (style == NotificationStyle.MINIMAL) CHANNEL_MINIMAL else CHANNEL_STANDARD

    val openIntent = PendingIntent.getActivity(
      context,
      10,
      Intent(context, MainActivity::class.java),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    val titlePrefix = if (isReceiver) "CrossWave Receiver" else "CrossWave"
    val muteTag = if (state.streamMuted) " • MUTED" else ""
    val title = when (style) {
      NotificationStyle.MINIMAL -> "$titlePrefix$muteTag"
      NotificationStyle.COMPACT -> "$titlePrefix$muteTag"
      NotificationStyle.RICH -> "$titlePrefix (${state.eqCategory})$muteTag"
    }

    val builder = NotificationCompat.Builder(context, channelId)
      .setContentTitle(title)
      .setContentText(statusText)
      .setSmallIcon(android.R.drawable.stat_sys_headset)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openIntent)
      .setVisibility(
        if (state.notificationLockscreen) NotificationCompat.VISIBILITY_PUBLIC
        else NotificationCompat.VISIBILITY_SECRET
      )

    if (style == NotificationStyle.RICH) {
      try {
        val logo = BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
        if (logo != null) builder.setLargeIcon(logo)
      } catch (_: Throwable) {
      }
      val channelMode = if (state.monoMode) "Mono" else "Stereo"
      val detailLine = buildString {
        append(statusText)
        append("\nTuning: ").append(state.eqLabel)
        append(" | ").append(channelMode)
        if (isReceiver) {
          append(" | Boost ").append((state.receiverGain * 100).roundToInt()).append("%")
        } else if (state.kbps > 0) {
          append(" | ").append(state.kbps).append(" kbps")
        }
      }
      builder.setStyle(NotificationCompat.BigTextStyle().bigText(detailLine))
    }

    if (style != NotificationStyle.MINIMAL) {
      val muteIntent = serviceActionIntent(context, serviceClass, ACTION_TOGGLE_MUTE, 21)
      val stopIntent = serviceActionIntent(context, serviceClass, ACTION_STOP_STREAM, 22)
      builder.addAction(
        if (state.streamMuted) android.R.drawable.ic_lock_silent_mode_off else android.R.drawable.ic_lock_silent_mode,
        if (state.streamMuted) "Unmute" else "Mute",
        muteIntent
      )
      if (style == NotificationStyle.RICH) {
        val modeIntent = serviceActionIntent(
          context,
          serviceClass,
          if (isReceiver) ACTION_CYCLE_MODE else ACTION_TOGGLE_MONO,
          23
        )
        val modeLabel = if (isReceiver) {
          when (state.eqCategory) {
            "Default" -> "Mode: Default"
            "Gaming" -> "Mode: Gaming"
            "Music" -> "Mode: Music"
            else -> "Mode: Custom"
          }
        } else {
          if (state.monoMode) "Ch: Mono" else "Ch: Stereo"
        }
        builder.addAction(android.R.drawable.ic_menu_manage, modeLabel, modeIntent)
      }
      builder.addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
    }

    return builder.build()
  }

  private fun serviceActionIntent(
    context: Context,
    serviceClass: Class<*>,
    action: String,
    reqCode: Int
  ): PendingIntent {
    val intent = Intent(context, serviceClass).apply { this.action = action }
    return PendingIntent.getService(
      context,
      reqCode,
      intent,
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
  }
}
