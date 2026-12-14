package com.eswar.audiobridge

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class AudioBridgeTileService : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    updateTileUi()
  }

  override fun onClick() {
    super.onClick()
    val state = BridgeState.uiState.value
    if (state.isStreaming) {
      sendBroadcast(Intent(ACTION_TILE_STOP_ALL).setPackage(packageName))
      startService(Intent(this, AudioBridgeService::class.java).apply { action = AudioBridgeService.ACTION_STOP })
      startService(Intent(this, AudioReceiverService::class.java).apply { action = AudioReceiverService.ACTION_STOP })
      updateTileUi()
      return
    }
    val launchIntent = Intent(this, MainActivity::class.java).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val pi = PendingIntent.getActivity(
        this,
        77,
        launchIntent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
      )
      startActivityAndCollapse(pi)
    } else {
      @Suppress("DEPRECATION")
      startActivityAndCollapse(launchIntent)
    }
  }

  private fun updateTileUi() {
    val tile = qsTile ?: return
    val state = BridgeState.uiState.value
    tile.state = if (state.isStreaming) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
    tile.label = "CrossWave"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      tile.subtitle = if (state.isStreaming) {
        if (state.streamMuted) "Streaming (Muted)" else state.eqCategory
      } else {
        "Tap to open"
      }
    }
    tile.updateTile()
  }

  companion object {
    const val ACTION_TILE_STOP_ALL = "com.eswar.audiobridge.TILE_STOP_ALL"
  }
}
