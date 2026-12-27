package com.watchcompanion.app.ble.zepp

import com.watchcompanion.app.ble.protocol.hexToByteArray
import com.watchcompanion.app.ble.protocol.toHexString
import com.watchcompanion.app.ble.protocol.zepp.B163Ecdh
import com.watchcompanion.app.ble.protocol.zepp.ChannelV2Framer
import com.watchcompanion.app.ble.protocol.zepp.GdspCodecs
import com.watchcompanion.app.ble.protocol.zepp.O4gCipher
import com.watchcompanion.app.ble.protocol.zepp.ZeppAlarmRecord
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.ble.protocol.zepp.ZeppControlCodecs
import com.watchcompanion.app.ble.protocol.zepp.ZeppSettingWriteItem
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Golden hex parity tests against `core/tests/fixtures/zepp/` plus end-to-end
 * [FakeHelioStrapSimulator] verification of Phase 2 auth, o4g, GDSP Mod 75, and controls.
 */
class ZeppProtocolTest {
    private val authKey = "00112233445566778899aabbccddeeff".hexToByteArray()
    private val clientPriv = "0102030405060708090a0b0c0d0e0f101112131415161701".hexToByteArray()
    private val expectedClientPub =
        "4cf4b3447bc04fc8ea30ca292501d580535043fe010000001ea7f935199d5f167f06c6583fe14c35dbc6255803000000"
    private val strapPriv = "1112131415161718191a1b1c1d1e1f202122232425262701".hexToByteArray()
    private val expectedStrapPub =
        "5d93f6cdba40a68ada39619fc2c221a933d6764f03000000cf1f44d83e88628e076611d98631c524716f9c6c02000000"
    private val expectedShared = "1c03e07a163c24df0f6630ef5c89f7b216a58f6306000000"
    private val expectedSessionKey = "0f7712dc18dc91c59e3c25d8caddeeff"
    private val random16 = "a0a1a2a3a4a5a6a7a8a9aaabacadaeaf".hexToByteArray()
    private val expectedChallenge = "05cf086a82c0b745a749daabb28a7a8db32f79cf5112f0f508a3d6350a137a074b"

    @Test
    fun `b163 ecdh and o4g match golden fixtures`() {
        val clientKp = B163Ecdh.generateKeypair(clientPriv)
        val strapKp = B163Ecdh.generateKeypair(strapPriv)
        assertEquals(expectedClientPub, clientKp.publicKey48.toHexString())
        assertEquals(expectedStrapPub, strapKp.publicKey48.toHexString())

        val shared = B163Ecdh.computeSharedSecret(clientPriv, strapKp.publicKey48)
        assertEquals(expectedShared, shared.toHexString())

        val crypto = O4gCipher.deriveSessionCrypto(shared, authKey)
        assertEquals(2061501212L, crypto.r0)
        assertEquals(3743693846L, crypto.r1)
        assertEquals(expectedSessionKey, crypto.sessionKey.toHexString())

        val chal = O4gCipher.buildAuthChallengePayload(authKey, crypto.sessionKey, random16)
        assertEquals(expectedChallenge, chal.toHexString())

        val pt = "030008023112".hexToByteArray()
        val ct = O4gCipher.encrypt(crypto, sessId = 3, plaintext = pt)
        assertEquals("11c7f408c8262d13f9dc1339d4e5226b", ct.toHexString())
        assertEquals("030008023112", O4gCipher.decrypt(crypto, 3, pt.size, ct).toHexString())

        val frames = ChannelV2Framer.buildPackets(
            moduleId = 10,
            sessId = 3,
            wirePayload = ct,
            origLen = pt.size,
            encrypted = true,
            reqAck = true,
            mtu = 244
        )
        assertEquals(1, frames.size)
        assertEquals("030f000300060000000a0011c7f408c8262d13f9dc1339d4e5226b", frames[0].toHexString())
        assertEquals("0400030100", ChannelV2Framer.buildAckFrame(3, 0).toHexString())
    }

    @Test
    fun `control module builders match golden fixtures`() {
        assertEquals("03000800", ZeppControlCodecs.buildSettingsQueryValues().toHexString())
        assertEquals("03010800", ZeppControlCodecs.buildSettingsQuerySchema().toHexString())
        assertEquals(
            "05080300020110fe310b01",
            ZeppControlCodecs.buildSettingsWrite(
                listOf(
                    ZeppSettingWriteItem(ZeppConstants.HEALTH_FID_HR_FREQ, ZeppConstants.SETTINGS_FTYPE_ENUM, 0xFE),
                    ZeppSettingWriteItem(ZeppConstants.HEALTH_FID_ALLDAY_SPO2, ZeppConstants.SETTINGS_FTYPE_BOOL, true)
                )
            ).toHexString()
        )
        assertEquals("01", ZeppControlCodecs.buildAlarmVersionQuery().toHexString())
        assertEquals("09", ZeppControlCodecs.buildAlarmListQuery().toHexString())
        assertEquals(
            "030157616b65000500071e7f0000000000",
            ZeppControlCodecs.buildAlarmAddPayload(
                listOf(
                    ZeppAlarmRecord(
                        alarmId = 0,
                        hour = 7,
                        minute = 30,
                        repeatMask = 0x7F,
                        enabled = true,
                        snooze = true,
                        title = "Wake"
                    )
                )
            ).toHexString()
        )
        assertEquals("050100", ZeppControlCodecs.buildAlarmDeletePayload(listOf(0)).toHexString())
        assertEquals("0b", ZeppControlCodecs.buildAlarmClearPayload().toHexString())
        assertEquals("03000101022c01c8002c01c800", ZeppControlCodecs.buildVibratePayload().toHexString())
        assertEquals(
            "0101ea07010f0000000000",
            GdspCodecs.encodeGdspHeaderRequest(0x01, 1768435200L, 0).toHexString()
        )
        assertEquals("0300", ZeppControlCodecs.buildGdspCloseNonDestructive().toHexString())
        assertEquals(
            "ea07010f081e0004000000",
            GdspCodecs.encodeCurrentTime0x2A2B(ZonedDateTime.of(2026, 1, 15, 8, 30, 0, 0, ZoneOffset.UTC)).toHexString()
        )
    }

    @Test
    fun `gdsp decoders match golden fixtures`() {
        val act = GdspCodecs.decodeActivity0x01(
            "500c004400000000402d5c6c00000000730000ff00000000".hexToByteArray(),
            1768435200L
        )
        assertEquals(3, act.size)
        assertEquals(92, act.sumOf { it.steps })
        assertEquals(listOf(68, 108), act.mapNotNull { it.hrBpm })

        val stress = GdspCodecs.decodeStress0x13("001c22ff".hexToByteArray(), 1768435200L)
        assertEquals(listOf(28, 34), stress.map { it.stressValue })

        val temp = GdspCodecs.decodeWristTemp0x2E("ff7f350c5a5a5a5aff7f440c5a5a5a5a".hexToByteArray(), 1768435200L)
        assertEquals(listOf(31.25, 31.4), temp.map { it.tempC })

        val rhr = GdspCodecs.decodeRhr0x3A("709068690036".hexToByteArray())
        assertEquals(54, rhr.single().rhrBpm)

        val hrv = GdspCodecs.decodeHrv0x49("204a68690030305868690034".hexToByteArray())
        assertEquals(listOf(48, 52), hrv.map { it.rmssdMs })

        val secHr = GdspCodecs.decodeSecHrV20x57("642e6869050048494a4bff".hexToByteArray())
        assertEquals(5, secHr.single().sampleCount)

        val resp = GdspCodecs.decodeRespRate0x38("204a6869000e50014c4b6869000f5201".hexToByteArray())
        assertEquals(listOf(14.0, 15.0), resp.map { it.breathsPerMin })

        val af = GdspCodecs.decodeAfResult0x11("4066686900".hexToByteArray())
        assertEquals(0, af.single().resultCode)

        val recHr = GdspCodecs.decodeRecoveryHr0x46("40ca686903000000877666".hexToByteArray())
        assertEquals(listOf(135, 118, 102), recHr.single().samples)

        val hrs = GdspCodecs.decodeBleHeartRate0x2A37(byteArrayOf(0x10, 72, 0x00, 0x04))
        assertNotNull(hrs)
        assertEquals(72, hrs!!.bpm)
        assertEquals(listOf(1000), hrs.rrIntervalsMs)
    }

    @Test
    fun `simulator end-to-end auth gdsp pull vibrate and alarms`() = runTest {
        val sim = FakeHelioStrapSimulator(authKey = authKey, strapPriv24 = strapPriv, random16 = random16)
        sim.gdspStreams[ZeppConstants.GDSP_STREAM_ACTIVITY] =
            "500c004400000000402d5c6c00000000730000ff00000000".hexToByteArray()

        sim.connect("AA:BB:CC:DD:EE:FF", "Amazfit Helio Strap")
        val client = ZeppHelioClient(sim, backgroundScope)
        client.start()
        try {
            val crypto = client.authenticate(authKey, clientPriv24 = clientPriv)
            assertEquals(expectedSessionKey, crypto.sessionKey.toHexString())

            val encMods = client.discoverEncryptedModules()
            assertTrue(ZeppConstants.MOD_SETTINGS in encMods)
            assertTrue(ZeppConstants.MOD_MOTOR_VIBRATE in encMods)

            val seg = client.fetchGdspSegment(ZeppConstants.GDSP_STREAM_ACTIVITY, 1768435200L)
            assertNotNull(seg)
            assertEquals(3, GdspCodecs.decodeActivity0x01(seg!!.rawBytes, 1768435200L).size)
            assertEquals(1, sim.gdspCloseCount)

            client.triggerVibrate()
            assertEquals(1, sim.vibrateCount)

            assertTrue(client.readHealthSettings().isNotEmpty())
            assertTrue(client.listAlarms().isEmpty())
            client.addAlarms(listOf(ZeppAlarmRecord(0, 7, 30, 0x7F, true, title = "Wake")))
            client.deleteAlarms(listOf(0))
        } finally {
            client.stop()
            sim.disconnect()
        }
    }
}
