package com.eswar.audiobridge.ui.main

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eswar.audiobridge.BridgeSection
import com.eswar.audiobridge.BridgeState
import com.eswar.audiobridge.BridgeUiState
import com.eswar.audiobridge.DiscoveredReceiver
import com.eswar.audiobridge.GAMING_PRESETS
import com.eswar.audiobridge.LatencyPreset
import com.eswar.audiobridge.MUSIC_GENRE_PRESETS
import com.eswar.audiobridge.NotificationHelper
import com.eswar.audiobridge.NotificationStyle
import com.eswar.audiobridge.PhoneToPhoneSide
import com.eswar.audiobridge.R
import com.eswar.audiobridge.StreamMode
import com.eswar.audiobridge.ui.theme.BgDark
import com.eswar.audiobridge.ui.theme.BlueAccent
import com.eswar.audiobridge.ui.theme.BorderSlate
import com.eswar.audiobridge.ui.theme.CoralStop
import com.eswar.audiobridge.ui.theme.CyanPrimary
import com.eswar.audiobridge.ui.theme.IceBlue
import com.eswar.audiobridge.ui.theme.SidebarGlass
import com.eswar.audiobridge.ui.theme.SurfaceDark
import com.eswar.audiobridge.ui.theme.SurfaceElevated
import com.eswar.audiobridge.ui.theme.TextMuted
import com.eswar.audiobridge.ui.theme.TextPrimary
import java.net.DatagramPacket
import java.net.DatagramSocket
import kotlin.math.roundToInt

private enum class UiTab(val label: String, val railBadge: String, val shortLabel: String) {
  PHONE_TO_LAPTOP("Phone → Laptop", "PC", "To PC"),
  PHONE_TO_PHONE("Phone → Phone", "P2P", "Phone"),
  LAPTOP_TO_PHONE("Laptop → Phone", "SPK", "From PC"),
  SOUND_EQ("Gaming & Music EQ", "EQ", "EQ"),
  INSTRUCTIONS("Guide", "?", "Guide")
}

private data class MobileInfoTopic(
  val title: String,
  val howItWorks: String,
  val howToConnect: String
)

private val MOBILE_INFO_TOPICS = mapOf(
  "modes" to MobileInfoTopic(
    title = "Connection Modes",
    howItWorks = "Selects how your phone sends audio to your laptop: USB Cable uses ADB port-forwarding for minimal lag, Wi-Fi streams PCM over your local network, and Bluetooth uses standard Windows A2DP.",
    howToConnect = "Pick USB for lowest-latency gaming, Wi-Fi for wireless freedom, or Bluetooth for quick wireless pairing."
  ),
  "usb" to MobileInfoTopic(
    title = "USB Cable Mode",
    howItWorks = "Routes uncompressed 48 kHz audio directly through your Type-C cable via ADB while muting your phone speaker.",
    howToConnect = "1. Turn on USB Debugging in Developer options.\n2. Plug Type-C cable into your laptop.\n3. Open CrossWave on Windows -> Phone → Laptop -> USB Cable -> Start Receiver."
  ),
  "wifi" to MobileInfoTopic(
    title = "Wi-Fi PCM Mode",
    howItWorks = "Listens for your laptop's UDP discovery beacon and streams 48 kHz PCM audio over TCP port 8888.",
    howToConnect = "1. Put phone and laptop on the same Wi-Fi or Hotspot.\n2. Click Start Receiver (Wi-Fi) on Windows.\n3. Tap the detected laptop IP chip here and tap Start."
  ),
  "bt" to MobileInfoTopic(
    title = "Bluetooth Mode",
    howItWorks = "Uses Android's built-in Bluetooth A2DP connection into Windows AudioPlaybackConnection.",
    howToConnect = "1. Tap Open Bluetooth Settings to pair with your laptop.\n2. In CrossWave on Windows, select Bluetooth -> Scan -> Start Receiver."
  ),
  "latency" to MobileInfoTopic(
    title = "Buffer Latency",
    howItWorks = "Sets the PCM chunk and playback buffer target (~10 ms Ultra Low, ~20 ms Balanced, ~40 ms Stable).",
    howToConnect = "Use ~10 ms on USB or strong Wi-Fi; switch to ~20 ms or ~40 ms if audio crackles on weak Wi-Fi."
  ),
  "target" to MobileInfoTopic(
    title = "Target IP(s) & Auto-Connect",
    howItWorks = "Automatically picks up CrossWave receivers broadcasting on your Wi-Fi and supports comma-separated multi-target streaming.",
    howToConnect = "Tap a detected chip or enter an IP manually. Enable Auto-Connect to start automatically when the receiver appears."
  ),
  "shizuku" to MobileInfoTopic(
    title = "Mute Sender Speaker (Shizuku)",
    howItWorks = "Captures internal audio via Shizuku so your phone speaker stays silent while your microphone keeps working in-game.",
    howToConnect = "1. Start Shizuku on your phone (or via CrossWave Windows USB).\n2. Tap Authorize and keep this switch ON."
  ),
  "receiver_ip" to MobileInfoTopic(
    title = "This Phone's Receiver IP",
    howItWorks = "Your phone listens on port 8888 and broadcasts its presence so your laptop or 2nd phone finds it automatically.",
    howToConnect = "Tap Start in the left rail (or button), then select this phone from Detected Receivers on the sender."
  ),
  "boost" to MobileInfoTopic(
    title = "Volume Boost",
    howItWorks = "Applies software gain from 50% to 200% on incoming receiver playback before hitting your 3.5 mm Jack Earphones or speaker.",
    howToConnect = "Tap - / + for exact 1% steps or drag the slider."
  ),
  "eq_modes" to MobileInfoTopic(
    title = "Gaming & Music Modes",
    howItWorks = "Applies instant 4-band presets tuned for competitive footsteps (Gaming) or music genres on Earphones.",
    howToConnect = "Tap Default, Gaming Mode, or Music Mode, then select a preset."
  ),
  "eq_bands" to MobileInfoTopic(
    title = "4-Band EQ & Spatial Controls",
    howItWorks = "Adjusts Sub-Bass (60 Hz), Bass (160 Hz), Footsteps/Mids (2.5 kHz), Treble (8 kHz), Stereo/Mono, L/R Balance, Width, and Smart Peak Limiter.",
    howToConnect = "Drag sliders or tap - / + for 0.5 dB steps while streaming."
  ),
  "notif_safety" to MobileInfoTopic(
    title = "Notifications & Audio Safety",
    howItWorks = "Controls active stream notification style, lockscreen controls, auto-mute if 3.5 mm Jack Earphones unplug, and Wi-Fi wake locks.",
    howToConnect = "Pick Rich, Compact, or Minimal style and keep Auto-Mute + Wake Lock enabled for reliable sessions."
  )
)

@Composable
fun AudioBridgeScreen(
  onStartStream: () -> Unit,
  onStartReceiver: () -> Unit,
  onStopActive: () -> Unit,
  onAuthorizeShizuku: () -> Unit,
  onOpenBluetoothSettings: () -> Unit,
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  val state by BridgeState.uiState.collectAsStateWithLifecycle()
  var activeTab by remember { mutableStateOf(UiTab.PHONE_TO_LAPTOP) }
  var activeInfoKey by remember { mutableStateOf<String?>(null) }
  val localIps = remember(state.section, state.p2pSide, state.isStreaming, activeTab) {
    BridgeState.getLocalIpv4Addresses()
  }
  val discovered = remember { mutableStateListOf<DiscoveredReceiver>() }
  var autoConnectFired by remember { mutableStateOf(false) }

  val shouldDiscover = !state.isStreaming && activeTab != UiTab.INSTRUCTIONS && activeTab != UiTab.SOUND_EQ && (
    (state.section == BridgeSection.PHONE_TO_LAPTOP && state.mode == StreamMode.WIFI) ||
      (state.section == BridgeSection.PHONE_TO_PHONE && state.p2pSide == PhoneToPhoneSide.SEND)
    )

  DisposableEffect(shouldDiscover, state.autoConnect) {
    if (shouldDiscover) {
      autoConnectFired = false
      var active = true
      var sock: DatagramSocket? = null
      val mainHandler = Handler(Looper.getMainLooper())
      val listener = Thread({
        try {
          sock = DatagramSocket(BridgeState.DISCOVERY_PORT).apply {
            broadcast = true
            soTimeout = 1000
          }
          val buf = ByteArray(512)
          while (active) {
            try {
              val pkt = DatagramPacket(buf, buf.size)
              sock.receive(pkt)
              val msg = String(pkt.data, 0, pkt.length).trim()
              val parts = msg.split("|")
              if (parts.size >= 3 && parts[0] == "AUDIO_BRIDGE") {
                val hostIp = pkt.address.hostAddress ?: continue
                val name = parts[1].ifBlank { hostIp }
                val port = parts[2].toIntOrNull() ?: BridgeState.STREAM_PORT
                val now = System.currentTimeMillis()
                val entry = DiscoveredReceiver(name = name, ip = hostIp, port = port, lastSeenMs = now)
                mainHandler.post {
                  val idx = discovered.indexOfFirst { it.ip == hostIp }
                  if (idx >= 0) discovered[idx] = entry else discovered.add(entry)
                  val curState = BridgeState.uiState.value
                  if (curState.wifiHost == "192.168.1.100" || curState.wifiHost.isBlank()) {
                    BridgeState.setWifiHost(hostIp)
                  }
                  if (curState.autoConnect && !autoConnectFired && !curState.isStreaming && active) {
                    autoConnectFired = true
                    BridgeState.setWifiHost(hostIp)
                    onStartStream()
                  }
                }
              }
            } catch (_: Exception) {
            }
            val cutoff = System.currentTimeMillis() - 5000L
            mainHandler.post {
              discovered.removeAll { it.lastSeenMs < cutoff }
            }
          }
        } catch (_: Exception) {
        } finally {
          try { sock?.close() } catch (_: Exception) {}
        }
      }, "CrossWaveDiscovery")
      listener.isDaemon = true
      listener.start()
      onDispose {
        active = false
        try { sock?.close() } catch (_: Exception) {}
      }
    } else {
      onDispose { }
    }
  }

  // Left-side primary action context
  val canShowRailAction = activeTab != UiTab.INSTRUCTIONS && activeTab != UiTab.SOUND_EQ
  val railActionIsBt = activeTab == UiTab.PHONE_TO_LAPTOP && state.mode == StreamMode.BLUETOOTH
  val onRailPrimaryClick: () -> Unit = {
    when {
      state.isStreaming -> onStopActive()
      railActionIsBt -> onOpenBluetoothSettings()
      activeTab == UiTab.PHONE_TO_LAPTOP -> onStartStream()
      activeTab == UiTab.PHONE_TO_PHONE && state.p2pSide == PhoneToPhoneSide.SEND -> onStartStream()
      else -> onStartReceiver()
    }
  }

  Surface(
    modifier = modifier.fillMaxSize(),
    color = BgDark
  ) {
    Row(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
    ) {
      // ------------------------------------------------------------------
      // Left-Side Frosted Glass Control Rail (Navigation + Mute + Start/Stop)
      // ------------------------------------------------------------------
      Column(
        modifier = Modifier
          .width(82.dp)
          .fillMaxHeight()
          .background(SidebarGlass)
          .border(BorderStroke(1.dp, BorderSlate.copy(alpha = 0.75f)))
          .padding(horizontal = 7.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Image(
          painter = painterResource(id = R.drawable.ic_launcher_logo),
          contentDescription = "CrossWave",
          modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(SurfaceDark)
            .border(1.dp, BorderSlate, RoundedCornerShape(9.dp))
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = "CrossWave",
          color = IceBlue,
          fontSize = 10.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = state.eqCategory,
          color = TextMuted,
          fontSize = 9.sp,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(10.dp))

        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(6.dp),
          horizontalAlignment = Alignment.CenterHorizontally
        ) {
          UiTab.entries.forEach { tab ->
            val selected = activeTab == tab
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = if (selected) BlueAccent else SurfaceDark.copy(alpha = 0.7f),
              border = BorderStroke(1.dp, if (selected) IceBlue else BorderSlate.copy(alpha = 0.7f)),
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                  if (!state.isStreaming || tab == UiTab.INSTRUCTIONS || tab == UiTab.SOUND_EQ) {
                    activeTab = tab
                    when (tab) {
                      UiTab.PHONE_TO_LAPTOP -> BridgeState.setSection(BridgeSection.PHONE_TO_LAPTOP)
                      UiTab.PHONE_TO_PHONE -> BridgeState.setSection(BridgeSection.PHONE_TO_PHONE)
                      UiTab.LAPTOP_TO_PHONE -> BridgeState.setSection(BridgeSection.LAPTOP_TO_PHONE)
                      UiTab.SOUND_EQ, UiTab.INSTRUCTIONS -> Unit
                    }
                  }
                }
            ) {
              Column(
                modifier = Modifier.padding(vertical = 8.dp, horizontal = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally
              ) {
                Text(
                  text = tab.railBadge,
                  color = if (selected) BgDark else CyanPrimary,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold
                )
                Text(
                  text = tab.shortLabel,
                  color = if (selected) BgDark else TextPrimary,
                  fontSize = 9.sp,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
          }
        }

        // Pinned Left-Thumb Controls at Bottom of Rail
        if (state.isStreaming) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (state.streamMuted) CoralStop.copy(alpha = 0.25f) else SurfaceElevated,
            border = BorderStroke(1.dp, if (state.streamMuted) CoralStop else CyanPrimary),
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .clickable {
                BridgeState.toggleMuted()
                NotificationHelper.requestTileRefresh(context)
              }
          ) {
            Text(
              text = if (state.streamMuted) "Unmute" else "Mute",
              color = if (state.streamMuted) CoralStop else IceBlue,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              textAlign = TextAlign.Center,
              modifier = Modifier.padding(vertical = 8.dp)
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
        }

        if (canShowRailAction || state.isStreaming) {
          Button(
            onClick = onRailPrimaryClick,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = if (state.isStreaming) CoralStop else BlueAccent,
              contentColor = if (state.isStreaming) TextPrimary else BgDark
            ),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = when {
                state.isStreaming -> "Stop"
                railActionIsBt -> "BT"
                else -> "Start"
              },
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1
            )
          }
        }
      }

      // ------------------------------------------------------------------
      // Right Main Content Area (Left-Aligned Controls, Zero Extra Clutter)
      // ------------------------------------------------------------------
      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxHeight()
          .padding(horizontal = 12.dp, vertical = 10.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.Start
      ) {
        // Compact Top Status Banner
        GlassCard(
          borderColor = if (state.isStreaming) CyanPrimary else BorderSlate
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = activeTab.label,
                color = IceBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
              )
              Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                if (state.kbps > 0) {
                  Text(
                    text = "${state.kbps} kbps",
                    color = TextMuted,
                    fontSize = 11.sp
                  )
                }
                Text(
                  text = state.eqLabel,
                  color = CyanPrimary,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
            Text(
              text = state.statusText,
              color = TextPrimary,
              fontSize = 14.sp,
              fontWeight = FontWeight.SemiBold
            )
            state.errorText?.let { err ->
              Text(
                text = err,
                color = CoralStop,
                style = MaterialTheme.typography.bodySmall
              )
            }
          }
        }

        when (activeTab) {
          UiTab.PHONE_TO_LAPTOP -> {
            GlassCard {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeaderWithInfo(
                  title = "Connection Mode",
                  onInfo = { activeInfoKey = "modes" }
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  StreamMode.entries.forEach { mode ->
                    val selected = state.mode == mode
                    val infoKey = when (mode) {
                      StreamMode.USB -> "usb"
                      StreamMode.WIFI -> "wifi"
                      StreamMode.BLUETOOTH -> "bt"
                    }
                    Surface(
                      shape = RoundedCornerShape(10.dp),
                      color = if (selected) SurfaceElevated else BgDark,
                      border = BorderStroke(1.dp, if (selected) CyanPrimary else BorderSlate),
                      modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !state.isStreaming) { BridgeState.setMode(mode) }
                    ) {
                      Row(
                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                      ) {
                        Text(
                          text = when (mode) {
                            StreamMode.USB -> "USB"
                            StreamMode.WIFI -> "Wi-Fi"
                            StreamMode.BLUETOOTH -> "BT"
                          },
                          color = if (selected) IceBlue else TextPrimary,
                          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                          fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        InfoBadgeButton(onClick = { activeInfoKey = infoKey })
                      }
                    }
                  }
                }
              }
            }

            if (state.mode == StreamMode.WIFI) {
              TargetReceiverCard(
                wifiHost = state.wifiHost,
                discovered = discovered,
                isStreaming = state.isStreaming,
                label = "Laptop IP(s)",
                autoConnect = state.autoConnect,
                autoReconnect = state.autoReconnect,
                onToggleAutoConnect = { BridgeState.setAutoConnect(it) },
                onToggleAutoReconnect = { BridgeState.setAutoReconnect(it) },
                onToggle = { BridgeState.toggleWifiHost(it) },
                onEdit = { BridgeState.setWifiHost(it) },
                onInfo = { activeInfoKey = "target" }
              )
            } else if (state.mode == StreamMode.USB) {
              AutoReconnectToggleCard(
                enabled = !state.isStreaming,
                checked = state.autoReconnect,
                onCheckedChange = { BridgeState.setAutoReconnect(it) },
                onInfo = { activeInfoKey = "usb" }
              )
            }

            if (state.mode != StreamMode.BLUETOOTH) {
              LatencySelectorRow(
                selected = state.latencyPreset,
                enabled = !state.isStreaming,
                onSelect = { BridgeState.setLatencyPreset(it) },
                onInfo = { activeInfoKey = "latency" }
              )
              PrimaryActionButton(
                isStreaming = state.isStreaming,
                idleLabel = "Start ${state.mode.label}",
                activeLabel = "Stop",
                onClick = { if (state.isStreaming) onStopActive() else onStartStream() }
              )
            } else {
              OutlinedButton(
                onClick = onOpenBluetoothSettings,
                border = BorderStroke(1.dp, CyanPrimary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
              ) {
                Text("Open Bluetooth Settings", color = IceBlue, fontWeight = FontWeight.SemiBold)
              }
            }
          }

          UiTab.PHONE_TO_PHONE -> {
            GlassCard {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeaderWithInfo(
                  title = "Role on This Phone",
                  onInfo = { activeInfoKey = "receiver_ip" }
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  PhoneToPhoneSide.entries.forEach { side ->
                    val selected = state.p2pSide == side
                    Surface(
                      shape = RoundedCornerShape(10.dp),
                      color = if (selected) SurfaceElevated else BgDark,
                      border = BorderStroke(1.dp, if (selected) CyanPrimary else BorderSlate),
                      modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !state.isStreaming) { BridgeState.setPhoneToPhoneSide(side) }
                    ) {
                      Text(
                        text = side.label,
                        color = if (selected) IceBlue else TextPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
                      )
                    }
                  }
                }
              }
            }

            if (state.p2pSide == PhoneToPhoneSide.SEND) {
              ShizukuSenderMuteCard(
                enabled = state.muteSenderWithShizuku,
                ready = state.shizukuReady,
                statusText = state.shizukuStatus,
                controlsEnabled = !state.isStreaming,
                onToggle = { BridgeState.setMuteSenderWithShizuku(it) },
                onAuthorize = onAuthorizeShizuku,
                onInfo = { activeInfoKey = "shizuku" }
              )
              TargetReceiverCard(
                wifiHost = state.wifiHost,
                discovered = discovered,
                isStreaming = state.isStreaming,
                label = "2nd Phone IP(s)",
                autoConnect = state.autoConnect,
                autoReconnect = state.autoReconnect,
                onToggleAutoConnect = { BridgeState.setAutoConnect(it) },
                onToggleAutoReconnect = { BridgeState.setAutoReconnect(it) },
                onToggle = { BridgeState.toggleWifiHost(it) },
                onEdit = { BridgeState.setWifiHost(it) },
                onInfo = { activeInfoKey = "target" }
              )
              LatencySelectorRow(
                selected = state.latencyPreset,
                enabled = !state.isStreaming,
                onSelect = { BridgeState.setLatencyPreset(it) },
                onInfo = { activeInfoKey = "latency" }
              )
              PrimaryActionButton(
                isStreaming = state.isStreaming,
                idleLabel = if (state.muteSenderWithShizuku) "Start Muted Phone → Phone" else "Start Phone → Phone",
                activeLabel = "Stop",
                onClick = { if (state.isStreaming) onStopActive() else onStartStream() }
              )
            } else {
              ReceiverAddressCard(localIps = localIps, onInfo = { activeInfoKey = "receiver_ip" })
              LatencySelectorRow(
                selected = state.latencyPreset,
                enabled = !state.isStreaming,
                onSelect = { BridgeState.setLatencyPreset(it) },
                onInfo = { activeInfoKey = "latency" }
              )
              ReceiverGainCard(
                gain = state.receiverGain,
                onChange = { BridgeState.setReceiverGain(it) },
                onInfo = { activeInfoKey = "boost" }
              )
              PrimaryActionButton(
                isStreaming = state.isStreaming,
                idleLabel = "Start Receiving",
                activeLabel = "Stop Receiving",
                onClick = { if (state.isStreaming) onStopActive() else onStartReceiver() }
              )
            }
          }

          UiTab.LAPTOP_TO_PHONE -> {
            ReceiverAddressCard(localIps = localIps, onInfo = { activeInfoKey = "receiver_ip" })
            LatencySelectorRow(
              selected = state.latencyPreset,
              enabled = !state.isStreaming,
              onSelect = { BridgeState.setLatencyPreset(it) },
              onInfo = { activeInfoKey = "latency" }
            )
            ReceiverGainCard(
              gain = state.receiverGain,
              onChange = { BridgeState.setReceiverGain(it) },
              onInfo = { activeInfoKey = "boost" }
            )
            PrimaryActionButton(
              isStreaming = state.isStreaming,
              idleLabel = "Listen for Laptop Audio",
              activeLabel = "Stop Listening",
              onClick = { if (state.isStreaming) onStopActive() else onStartReceiver() }
            )
          }

          UiTab.SOUND_EQ -> SoundEqPage(state = state, onInfo = { activeInfoKey = it })
          UiTab.INSTRUCTIONS -> InstructionsPage()
        }

        Spacer(modifier = Modifier.height(10.dp))
      }
    }
  }

  activeInfoKey?.let { key ->
    val topic = MOBILE_INFO_TOPICS[key]
    if (topic != null) {
      AlertDialog(
        onDismissRequest = { activeInfoKey = null },
        containerColor = SurfaceDark,
        titleContentColor = IceBlue,
        textContentColor = TextPrimary,
        title = {
          Text(text = topic.title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("HOW IT WORKS", color = CyanPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(topic.howItWorks, color = TextPrimary, fontSize = 13.sp)
            Text("HOW TO CONNECT", color = CyanPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(topic.howToConnect, color = TextMuted, fontSize = 12.sp)
          }
        },
        confirmButton = {
          TextButton(onClick = { activeInfoKey = null }) {
            Text("Got it", color = IceBlue, fontWeight = FontWeight.Bold)
          }
        }
      )
    }
  }
}

@Composable
private fun GlassCard(
  borderColor: androidx.compose.ui.graphics.Color = BorderSlate,
  content: @Composable () -> Unit
) {
  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
    border = BorderStroke(1.dp, borderColor),
    modifier = Modifier.fillMaxWidth()
  ) {
    content()
  }
}

@Composable
private fun InfoBadgeButton(onClick: () -> Unit) {
  Box(
    contentAlignment = Alignment.Center,
    modifier = Modifier
      .size(20.dp)
      .clip(CircleShape)
      .background(SurfaceElevated)
      .border(1.dp, BorderSlate, CircleShape)
      .clickable(onClick = onClick)
  ) {
    Text(
      text = "i",
      color = IceBlue,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold
    )
  }
}

@Composable
private fun SectionHeaderWithInfo(title: String, onInfo: () -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(title, color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    InfoBadgeButton(onClick = onInfo)
  }
}

@Composable
private fun ShizukuSenderMuteCard(
  enabled: Boolean,
  ready: Boolean,
  statusText: String,
  controlsEnabled: Boolean,
  onToggle: (Boolean) -> Unit,
  onAuthorize: () -> Unit,
  onInfo: () -> Unit
) {
  GlassCard(borderColor = if (enabled && ready) CyanPrimary else BorderSlate) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      SectionHeaderWithInfo(title = "Mute Sender Speaker (Shizuku)", onInfo = onInfo)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          "Keeps mobile mic active while playing audio only on receiver",
          color = TextMuted,
          fontSize = 11.sp,
          modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(
          checked = enabled,
          enabled = controlsEnabled,
          onCheckedChange = onToggle,
          colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
        )
      }
      if (enabled) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = statusText,
            color = if (ready) CyanPrimary else TextMuted,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f)
          )
          if (!ready && controlsEnabled) {
            TextButton(onClick = onAuthorize) {
              Text("Authorize", color = IceBlue, fontWeight = FontWeight.SemiBold)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SoundEqPage(state: BridgeUiState, onInfo: (String) -> Unit) {
  var subTab by remember { mutableStateOf(0) }
  var showMusicGenres by remember(state.eqCategory) {
    mutableStateOf(state.eqCategory == "Music")
  }

  Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.Start) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      listOf("Modes" to 0, "EQ & Audio" to 1, "Safety" to 2).forEach { (title, idx) ->
        val selected = subTab == idx
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = if (selected) BlueAccent else SurfaceDark,
          border = BorderStroke(1.dp, if (selected) IceBlue else BorderSlate),
          modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(10.dp))
            .clickable { subTab = idx }
        ) {
          Text(
            text = title,
            color = if (selected) BgDark else TextPrimary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp)
          )
        }
      }
    }

    if (subTab == 0) {
      GlassCard {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("Sound Modes", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
              InfoBadgeButton(onClick = { onInfo("eq_modes") })
            }
            TextButton(onClick = { BridgeState.resetEqFlat() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
              Text("Reset", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
          }

          Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (state.eqCategory == "Default") BlueAccent.copy(alpha = 0.25f) else BgDark,
            border = BorderStroke(1.dp, if (state.eqCategory == "Default") CyanPrimary else BorderSlate),
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .clickable { BridgeState.applyGamingPreset(GAMING_PRESETS.first()) }
          ) {
            Text(
              text = "Default Sound Mode (Flat)",
              color = if (state.eqCategory == "Default") IceBlue else TextPrimary,
              fontSize = 12.sp,
              fontWeight = if (state.eqCategory == "Default") FontWeight.Bold else FontWeight.Normal,
              textAlign = TextAlign.Center,
              modifier = Modifier.padding(vertical = 9.dp, horizontal = 6.dp)
            )
          }

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Gaming" to false, "Music" to true).forEach { (title, isMusic) ->
              val selected = showMusicGenres == isMusic
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (selected) SurfaceElevated else BgDark,
                border = BorderStroke(1.dp, if (selected) CyanPrimary else BorderSlate),
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(10.dp))
                  .clickable { showMusicGenres = isMusic }
              ) {
                Text(
                  text = title,
                  color = if (selected) IceBlue else TextPrimary,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                  fontSize = 12.sp,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.padding(vertical = 9.dp)
                )
              }
            }
          }

          val presets = if (showMusicGenres) MUSIC_GENRE_PRESETS else GAMING_PRESETS.drop(1)
          presets.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              pair.forEach { preset ->
                val isActive = if (showMusicGenres) {
                  state.eqLabel == "Music: ${preset.name}"
                } else {
                  state.eqLabel == "Gaming: ${preset.name}"
                }
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = if (isActive) BlueAccent.copy(alpha = 0.25f) else BgDark,
                  border = BorderStroke(1.dp, if (isActive) CyanPrimary else BorderSlate),
                  modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                      if (showMusicGenres) BridgeState.applyMusicGenre(preset)
                      else BridgeState.applyGamingPreset(preset)
                    }
                ) {
                  Text(
                    text = preset.name,
                    color = if (isActive) IceBlue else TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp)
                  )
                }
              }
            }
          }
        }
      }
    } else if (subTab == 1) {
      GlassCard {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("4-Band EQ (-12 to +12 dB)", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
              InfoBadgeButton(onClick = { onInfo("eq_bands") })
            }
            TextButton(onClick = { BridgeState.resetEqFlat() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
              Text("Reset", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
          }
          FineControlRow(
            label = "Sub-Bass (60 Hz)",
            valueText = "${if (state.subBassDb >= 0) "+" else ""}${((state.subBassDb * 10).roundToInt() / 10f)} dB",
            value = state.subBassDb,
            range = -12f..12f,
            onStep = { d -> BridgeState.setEqBands(subBass = state.subBassDb + d * 0.5f) },
            onSlide = { v -> BridgeState.setEqBands(subBass = (v * 2f).roundToInt() / 2f) }
          )
          FineControlRow(
            label = "Bass (160 Hz)",
            valueText = "${if (state.bassDb >= 0) "+" else ""}${((state.bassDb * 10).roundToInt() / 10f)} dB",
            value = state.bassDb,
            range = -12f..12f,
            onStep = { d -> BridgeState.setEqBands(bass = state.bassDb + d * 0.5f) },
            onSlide = { v -> BridgeState.setEqBands(bass = (v * 2f).roundToInt() / 2f) }
          )
          FineControlRow(
            label = "Footsteps / Mids (2.5k)",
            valueText = "${if (state.midsDb >= 0) "+" else ""}${((state.midsDb * 10).roundToInt() / 10f)} dB",
            value = state.midsDb,
            range = -12f..12f,
            onStep = { d -> BridgeState.setEqBands(mids = state.midsDb + d * 0.5f) },
            onSlide = { v -> BridgeState.setEqBands(mids = (v * 2f).roundToInt() / 2f) }
          )
          FineControlRow(
            label = "Treble (8 kHz)",
            valueText = "${if (state.trebleDb >= 0) "+" else ""}${((state.trebleDb * 10).roundToInt() / 10f)} dB",
            value = state.trebleDb,
            range = -12f..12f,
            onStep = { d -> BridgeState.setEqBands(treble = state.trebleDb + d * 0.5f) },
            onSlide = { v -> BridgeState.setEqBands(treble = (v * 2f).roundToInt() / 2f) }
          )
        }
      }

      GlassCard {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Channels, Spatial & Limiter", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Stereo" to false, "Mono (L+R)" to true).forEach { (title, isMono) ->
              val selected = state.monoMode == isMono
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (selected) BlueAccent.copy(alpha = 0.25f) else BgDark,
                border = BorderStroke(1.dp, if (selected) CyanPrimary else BorderSlate),
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(10.dp))
                  .clickable { BridgeState.setMonoMode(isMono) }
              ) {
                Text(
                  text = title,
                  color = if (selected) IceBlue else TextPrimary,
                  fontSize = 12.sp,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.padding(vertical = 9.dp)
                )
              }
            }
          }
          val balPct = (state.balance * 100).roundToInt()
          val balText = when {
            balPct <= -2 -> "L ${-balPct}%"
            balPct >= 2 -> "R $balPct%"
            else -> "Center"
          }
          FineControlRow(
            label = "L / R Balance",
            valueText = balText,
            value = state.balance,
            range = -1f..1f,
            onStep = { d -> BridgeState.setBalance(state.balance + d * 0.05f) },
            onSlide = { v -> BridgeState.setBalance(v) }
          )
          FineControlRow(
            label = "Stereo Width",
            valueText = if (state.monoMode) "Mono" else "${(state.stereoWidth * 100).roundToInt()}%",
            value = state.stereoWidth,
            range = 0f..1.6f,
            onStep = { d -> BridgeState.setStereoWidth(state.stereoWidth + d * 0.05f) },
            onSlide = { v -> BridgeState.setStereoWidth(v) }
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Smart Peak Limiter", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
              Text("Prevents harsh distortion on heavy bass or loud bursts", color = TextMuted, fontSize = 11.sp)
            }
            Switch(
              checked = state.smartLimiter,
              onCheckedChange = { BridgeState.setSmartLimiter(it) },
              colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
            )
          }
        }
      }
    } else {
      GlassCard {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("Notification Styler", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
              InfoBadgeButton(onClick = { onInfo("notif_safety") })
            }
            TextButton(
              onClick = { BridgeState.resetNotificationAndSafetyDefaults() },
              contentPadding = PaddingValues(horizontal = 6.dp)
            ) {
              Text("Reset", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NotificationStyle.entries.forEach { style ->
              val selected = state.notificationStyle == style
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (selected) BlueAccent.copy(alpha = 0.25f) else BgDark,
                border = BorderStroke(1.dp, if (selected) CyanPrimary else BorderSlate),
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(10.dp))
                  .clickable { BridgeState.setNotificationStyle(style) }
              ) {
                Text(
                  text = when (style) {
                    NotificationStyle.RICH -> "Rich"
                    NotificationStyle.COMPACT -> "Compact"
                    NotificationStyle.MINIMAL -> "Minimal"
                  },
                  color = if (selected) IceBlue else TextPrimary,
                  fontSize = 12.sp,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.padding(vertical = 9.dp)
                )
              }
            }
          }
          Text(
            text = when (state.notificationStyle) {
              NotificationStyle.RICH -> "Rich Controls: App logo, EQ details, plus Mute, Mode/Ch Switch & Stop buttons."
              NotificationStyle.COMPACT -> "Compact: Live status with Mute & Stop action buttons."
              NotificationStyle.MINIMAL -> "Minimal: Low-priority status bar indicator."
            },
            color = TextMuted,
            fontSize = 11.sp
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Show on Lockscreen", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
              Text("Allow notification controls while locked", color = TextMuted, fontSize = 11.sp)
            }
            Switch(
              checked = state.notificationLockscreen,
              onCheckedChange = { BridgeState.setNotificationLockscreen(it) },
              colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
            )
          }
        }
      }

      GlassCard {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Audio Safety & Quick Controls", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Auto-Mute on Earphone Unplug", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
              Text("Silences playback if 3.5 mm jack or BT disconnects", color = TextMuted, fontSize = 11.sp)
            }
            Switch(
              checked = state.muteOnUnplug,
              onCheckedChange = { BridgeState.setMuteOnUnplug(it) },
              colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Low-Latency Wi-Fi & Wake Lock", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
              Text("Prevents Doze from throttling Wi-Fi PCM streams", color = TextMuted, fontSize = 11.sp)
            }
            Switch(
              checked = state.keepWakeLock,
              onCheckedChange = { BridgeState.setKeepWakeLock(it) },
              colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
            )
          }
          Text(
            text = "Quick Settings Tile: Swipe down Android Quick Settings, tap Edit, and add 'CrossWave'.",
            color = TextMuted,
            fontSize = 11.sp
          )
        }
      }
    }

    OutlinedButton(
      onClick = { BridgeState.resetAllDefaults() },
      border = BorderStroke(1.dp, CoralStop.copy(alpha = 0.7f)),
      shape = RoundedCornerShape(12.dp),
      modifier = Modifier.fillMaxWidth().height(44.dp)
    ) {
      Text("Reset Everything to Default", color = CoralStop, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
  }
}

@Composable
private fun FineControlRow(
  label: String,
  valueText: String,
  value: Float,
  range: ClosedFloatingPointRange<Float>,
  onStep: (Int) -> Unit,
  onSlide: (Float) -> Unit
) {
  Column {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(label, color = TextPrimary, fontSize = 12.sp)
      Text(valueText, color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      OutlinedButton(
        onClick = { onStep(-1) },
        border = BorderStroke(1.dp, BorderSlate),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.size(width = 34.dp, height = 30.dp),
        contentPadding = PaddingValues(0.dp)
      ) {
        Text("-", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
      }
      Slider(
        value = value,
        onValueChange = onSlide,
        valueRange = range,
        colors = SliderDefaults.colors(
          thumbColor = IceBlue,
          activeTrackColor = BlueAccent,
          inactiveTrackColor = BorderSlate
        ),
        modifier = Modifier.weight(1f)
      )
      OutlinedButton(
        onClick = { onStep(1) },
        border = BorderStroke(1.dp, BorderSlate),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.size(width = 34.dp, height = 30.dp),
        contentPadding = PaddingValues(0.dp)
      ) {
        Text("+", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
      }
    }
  }
}

@Composable
private fun InstructionsPage() {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    InstructionSection(
      title = "1. Phone → Laptop (3.5 mm Jack Earphones or Speakers)",
      steps = listOf(
        "USB Cable (Lowest Lag + Mutes Phone): Enable USB Debugging, plug Type-C cable into laptop, open CrossWave on Windows -> Phone → Laptop -> USB Cable -> Start Receiver.",
        "Wireless ADB (No Cable + Mutes Phone): Plug USB once, click Enable via USB once in Windows, then unplug and click Start Receiver.",
        "Wi-Fi (Combined Extra Sound): Start Receiver (Wi-Fi) on laptop, tap the detected laptop IP here, and tap Start.",
        "Bluetooth: Pair phone and laptop in Windows Bluetooth settings, then scan and connect in Windows."
      )
    )
    InstructionSection(
      title = "2. Phone → Phone (3.5 mm Jack Phone)",
      steps = listOf(
        "Connect both phones to the same Wi-Fi or Mobile Hotspot.",
        "On the 3.5 mm phone (Earphones plugged in): open Phone → Phone -> Receive (3.5 mm) -> Start Receiving.",
        "On your gaming phone: open Phone → Phone -> Send -> enable Mute Sender Speaker (Shizuku), tap the detected phone chip -> Start.",
        "If Shizuku isn't active, toggle Mute Sender Speaker off for standard Wi-Fi mirroring."
      )
    )
    InstructionSection(
      title = "3. Laptop → Phone (External Speaker)",
      steps = listOf(
        "Connect your phone and laptop to the same Wi-Fi or Hotspot.",
        "On your phone: open Laptop → Phone -> tap Listen for Laptop Audio (unplug Earphones to use phone speaker).",
        "On CrossWave Windows: open Laptop → Phone -> click Scan Phones -> click Start."
      )
    )
    InstructionSection(
      title = "4. Gaming & Music Mode (EQ)",
      steps = listOf(
        "Open the EQ tab for Gaming presets (FPS Footsteps, Battle Royale) and Music genres (Hip-Hop, EDM / Bass, Pop, Rock, R&B / Lo-Fi, Vocal, Classical).",
        "Use - / + beside every EQ band, L/R Balance, and Stereo Width slider for fine control."
      )
    )
    InstructionSection(
      title = "Tips",
      steps = listOf(
        "Keep your phone media volume around 80–100% in USB mode for full clarity.",
        "Tap any (i) button for How it works + How to connect details."
      )
    )
  }
}

@Composable
private fun InstructionSection(title: String, steps: List<String>) {
  GlassCard {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text(title, color = IceBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
      steps.forEach { step ->
        Text("• $step", color = TextMuted, fontSize = 12.sp)
      }
    }
  }
}

@Composable
private fun AutoReconnectToggleCard(
  enabled: Boolean,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  onInfo: () -> Unit
) {
  GlassCard {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      SectionHeaderWithInfo(title = "USB Auto-Reconnect", onInfo = onInfo)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          "Retries automatically if USB briefly disconnects",
          color = TextMuted,
          fontSize = 11.sp,
          modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(
          checked = checked,
          enabled = enabled,
          onCheckedChange = onCheckedChange,
          colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
        )
      }
    }
  }
}

@Composable
private fun TargetReceiverCard(
  wifiHost: String,
  discovered: List<DiscoveredReceiver>,
  isStreaming: Boolean,
  label: String,
  autoConnect: Boolean,
  autoReconnect: Boolean,
  onToggleAutoConnect: (Boolean) -> Unit,
  onToggleAutoReconnect: (Boolean) -> Unit,
  onToggle: (String) -> Unit,
  onEdit: (String) -> Unit,
  onInfo: () -> Unit
) {
  val selectedHosts = remember(wifiHost) { BridgeState.parseHosts(wifiHost).toSet() }
  GlassCard {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      SectionHeaderWithInfo(title = "Target Receiver", onInfo = onInfo)
      if (discovered.isNotEmpty() && !isStreaming) {
        Text("Detected Receivers", color = TextMuted, fontSize = 11.sp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          discovered.forEach { target ->
            val isSel = selectedHosts.contains(target.ip)
            FilterChip(
              selected = isSel,
              onClick = { onToggle(target.ip) },
              label = { Text("${target.name} (${target.ip})", fontSize = 12.sp) },
              colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = BlueAccent.copy(alpha = 0.25f),
                selectedLabelColor = IceBlue
              )
            )
          }
        }
      }
      OutlinedTextField(
        value = wifiHost,
        onValueChange = { if (!isStreaming) onEdit(it) },
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        enabled = !isStreaming,
        colors = OutlinedTextFieldDefaults.colors(
          focusedBorderColor = CyanPrimary,
          unfocusedBorderColor = BorderSlate,
          focusedTextColor = TextPrimary,
          unfocusedTextColor = TextPrimary,
          focusedLabelColor = IceBlue,
          unfocusedLabelColor = TextMuted
        ),
        modifier = Modifier.fillMaxWidth()
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
          Text("Auto-Connect on Discovery", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
          Text("Connects automatically on Wi-Fi", color = TextMuted, fontSize = 10.sp)
        }
        Switch(
          checked = autoConnect,
          enabled = !isStreaming,
          onCheckedChange = onToggleAutoConnect,
          colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
          Text("Auto-Reconnect on Drop", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
          Text("Retries if Wi-Fi drops briefly", color = TextMuted, fontSize = 10.sp)
        }
        Switch(
          checked = autoReconnect,
          enabled = !isStreaming,
          onCheckedChange = onToggleAutoReconnect,
          colors = SwitchDefaults.colors(checkedThumbColor = IceBlue, checkedTrackColor = BlueAccent)
        )
      }
    }
  }
}

@Composable
private fun ReceiverAddressCard(localIps: List<String>, onInfo: () -> Unit) {
  @Suppress("DEPRECATION")
  val clipboard = LocalClipboardManager.current
  val displayText = if (localIps.isNotEmpty()) {
    localIps.joinToString(" • ")
  } else {
    "Connect Wi-Fi or Hotspot"
  }
  GlassCard {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      SectionHeaderWithInfo(title = "This Phone's IP (Port ${BridgeState.STREAM_PORT})", onInfo = onInfo)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          displayText,
          color = CyanPrimary,
          fontSize = 14.sp,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f)
        )
        if (localIps.isNotEmpty()) {
          TextButton(onClick = { clipboard.setText(AnnotatedString(localIps.first())) }) {
            Text("Copy", color = IceBlue, fontWeight = FontWeight.SemiBold)
          }
        }
      }
    }
  }
}

@Composable
private fun ReceiverGainCard(gain: Float, onChange: (Float) -> Unit, onInfo: () -> Unit) {
  GlassCard {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Volume Boost", color = IceBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
          InfoBadgeButton(onClick = onInfo)
        }
        Text("${(gain * 100).roundToInt()}%", color = CyanPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        OutlinedButton(
          onClick = { onChange((((gain * 100).roundToInt() - 1).coerceIn(50, 200)) / 100f) },
          border = BorderStroke(1.dp, BorderSlate),
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.size(width = 36.dp, height = 32.dp),
          contentPadding = PaddingValues(0.dp)
        ) {
          Text("-", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
          value = gain,
          onValueChange = onChange,
          valueRange = 0.5f..2.0f,
          colors = SliderDefaults.colors(
            thumbColor = IceBlue,
            activeTrackColor = BlueAccent,
            inactiveTrackColor = BorderSlate
          ),
          modifier = Modifier.weight(1f)
        )
        OutlinedButton(
          onClick = { onChange((((gain * 100).roundToInt() + 1).coerceIn(50, 200)) / 100f) },
          border = BorderStroke(1.dp, BorderSlate),
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.size(width = 36.dp, height = 32.dp),
          contentPadding = PaddingValues(0.dp)
        ) {
          Text("+", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
      }
    }
  }
}

@Composable
private fun LatencySelectorRow(
  selected: LatencyPreset,
  enabled: Boolean,
  onSelect: (LatencyPreset) -> Unit,
  onInfo: () -> Unit
) {
  GlassCard {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      SectionHeaderWithInfo(title = "Buffer Latency", onInfo = onInfo)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LatencyPreset.entries.forEach { preset ->
          val isSelected = selected == preset
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (isSelected) SurfaceElevated else BgDark,
            border = BorderStroke(1.dp, if (isSelected) CyanPrimary else BorderSlate),
            modifier = Modifier
              .weight(1f)
              .clip(RoundedCornerShape(10.dp))
              .clickable(enabled = enabled) { onSelect(preset) }
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp)
            ) {
              Text(
                text = "~${preset.approxMs} ms",
                color = if (isSelected) IceBlue else TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
              )
              Text(
                text = when (preset) {
                  LatencyPreset.ULTRA_LOW -> "Ultra"
                  LatencyPreset.BALANCED -> "Balanced"
                  LatencyPreset.STABLE -> "Stable"
                },
                color = TextMuted,
                fontSize = 10.sp
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PrimaryActionButton(
  isStreaming: Boolean,
  idleLabel: String,
  activeLabel: String,
  onClick: () -> Unit
) {
  Button(
    onClick = onClick,
    shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.buttonColors(
      containerColor = if (isStreaming) CoralStop else BlueAccent,
      contentColor = if (isStreaming) TextPrimary else BgDark
    ),
    modifier = Modifier.fillMaxWidth().height(46.dp)
  ) {
    Text(
      text = if (isStreaming) activeLabel else idleLabel,
      fontSize = 14.sp,
      fontWeight = FontWeight.Bold
    )
  }
}
