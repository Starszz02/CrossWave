package com.eswar.audiobridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeConfigTest {
  @Test
  fun latencyPresetsMatchSampleRate() {
    // 48000 Hz * 2 ch * 2 bytes = 192000 bytes/sec (192 bytes/ms)
    assertEquals(1920, LatencyPreset.ULTRA_LOW.chunkBytes)
    assertEquals(3840, LatencyPreset.BALANCED.chunkBytes)
    assertEquals(7680, LatencyPreset.STABLE.chunkBytes)
  }

  @Test
  fun stateUpdatesSectionsModeAndHost() {
    BridgeState.setSection(BridgeSection.PHONE_TO_PHONE)
    BridgeState.setPhoneToPhoneSide(PhoneToPhoneSide.RECEIVE)
    assertTrue(BridgeState.isCurrentViewReceiving())

    BridgeState.setPhoneToPhoneSide(PhoneToPhoneSide.SEND)
    assertFalse(BridgeState.isCurrentViewReceiving())

    BridgeState.setSection(BridgeSection.LAPTOP_TO_PHONE)
    assertTrue(BridgeState.isCurrentViewReceiving())

    BridgeState.setSection(BridgeSection.PHONE_TO_LAPTOP)
    assertFalse(BridgeState.isCurrentViewReceiving())

    BridgeState.setMode(StreamMode.BLUETOOTH)
    assertEquals(StreamMode.BLUETOOTH, BridgeState.uiState.value.mode)
    BridgeState.setMode(StreamMode.USB)
    assertEquals(StreamMode.USB, BridgeState.uiState.value.mode)

    BridgeState.setReceiverGain(3.0f)
    assertEquals(2.0f, BridgeState.uiState.value.receiverGain, 0.001f)
    BridgeState.setReceiverGain(0.1f)
    assertEquals(0.5f, BridgeState.uiState.value.receiverGain, 0.001f)
    BridgeState.setReceiverGain(1.0f)

    assertEquals(listOf("192.168.1.10", "192.168.1.20"), BridgeState.parseHosts("192.168.1.10, 192.168.1.20, 192.168.1.10"))
  }

  @Test
  fun boundedBufferEnforcesMaxAndPrebuffers() {
    val buf = BoundedPcmBuffer(targetBytes = 16, maxBytes = 32)
    val chunk = ByteArray(24) { (it + 1).toByte() }
    buf.write(chunk, chunk.size)
    buf.write(chunk, chunk.size)

    val out = ByteArray(32)
    val read = buf.readBlocking(out)
    assertEquals(24, read)
    assertEquals(1.toByte(), out[0])
    assertEquals(24.toByte(), out[23])
    buf.close()
  }
}
