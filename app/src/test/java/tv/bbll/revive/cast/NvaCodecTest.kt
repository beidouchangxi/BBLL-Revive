package tv.bbll.revive.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream

class NvaCodecTest {

    @Test
    fun encodeAndReadResponse_roundTripsShortPayload() {
        val payload = """{"code":0,"message":"ok"}"""
        val encoded = NvaCodec.encodeResponse(seqId = 42, jsonBody = payload)

        val frame = NvaCodec.readFrame(DataInputStream(ByteArrayInputStream(encoded)))
        assertNotNull(frame)
        assertEquals(NvaCodec.OP_SERVER_RESP, frame!!.opcode)
        assertEquals(42, frame.seqId)
        assertEquals(listOf(payload), frame.args)
    }

    @Test
    fun encodeAndReadResponse_roundTripsLongPayload() {
        val payload = """{"data":"${"x".repeat(300)}"}"""
        val encoded = NvaCodec.encodeResponse(seqId = 99, jsonBody = payload)

        val frame = NvaCodec.readFrame(DataInputStream(ByteArrayInputStream(encoded)))
        assertNotNull(frame)
        assertEquals(99, frame!!.seqId)
        assertEquals(payload, frame.args.first())
    }

    @Test
    fun encodeHeartbeatPong_decodesOpcode() {
        val pong = NvaCodec.encodeHeartbeatPong()
        val frame = NvaCodec.readFrame(DataInputStream(ByteArrayInputStream(pong)))
        assertNotNull(frame)
        assertEquals(NvaCodec.OP_HEARTBEAT_RESP, frame!!.opcode)
    }
}
