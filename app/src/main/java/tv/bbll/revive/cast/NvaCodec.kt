package tv.bbll.revive.cast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Codec for Bilibili NVA/1.0 binary framing over persistent TCP connections.
 *
 * Known client -> receiver opcodes:
 * - 0xE0: Command frame: [0xE0][argCount:1][seqId:4][arg_0]...[arg_{n-1}]
 *         Each argument is type-length-value:
 *         - 0x01: short UTF-8 string -> [0x01][len:1][bytes]
 *         - 0x02: long UTF-8 string  -> [0x02][len:4][bytes]
 *         - 0x03/0x04: int/long/etc. (logged in raw hex for protocol discovery)
 * - 0xE4: Heartbeat ping
 *
 * Receiver -> client opcodes:
 * - 0xC0: Command response: [0xC0][argCount:1][seqId:4][args...]
 * - 0xC4: Heartbeat pong
 */
object NvaCodec {

    const val OP_CLIENT_CMD = 0xE0
    const val OP_SERVER_RESP = 0xC0
    const val OP_HEARTBEAT_REQ = 0xE4
    const val OP_HEARTBEAT_RESP = 0xC4
    const val OP_SERVER_NOTIFY = 0xE1

    data class NvaFrame(
        val opcode: Int,
        val seqId: Int,
        val args: List<String>,
        val rawHex: String
    ) {
        val action: String
            get() = when {
                args.size >= 2 && args[0].equals("Command", ignoreCase = true) -> args[1]
                args.isNotEmpty() -> args[0]
                else -> ""
            }

        val jsonPayload: String
            get() = when {
                args.size >= 3 && args[0].equals("Command", ignoreCase = true) -> args[2]
                args.size >= 2 -> args.last()
                else -> ""
            }
    }

    @Throws(IOException::class)
    fun readFrame(input: DataInputStream): NvaFrame? {
        val first = input.read()
        if (first < 0) return null
        val opcode = first and 0xFF
        val raw = ByteArrayOutputStream()
        raw.write(opcode)

        // Heartbeat or single-byte control frames
        if (opcode == OP_HEARTBEAT_REQ || opcode == OP_HEARTBEAT_RESP) {
            // Some versions send 0xE4 alone or with a 4-byte seq; peek non-blocking if available
            val avail = input.available()
            var seq = 0
            if (avail in 1..8) {
                val extra = ByteArray(avail)
                input.readFully(extra)
                raw.write(extra)
                if (avail >= 4) {
                    seq = ByteBuffer.wrap(extra, avail - 4, 4).order(ByteOrder.BIG_ENDIAN).int
                }
            }
            val bytes = raw.toByteArray()
            return NvaFrame(opcode, seq, emptyList(), CastDebugLog.toHex(bytes))
        }

        if (opcode == OP_CLIENT_CMD || opcode == OP_SERVER_RESP || opcode == OP_SERVER_NOTIFY) {
            val argCount = input.read()
            if (argCount < 0) throw EOFException("EOF reading argCount")
            raw.write(argCount)

            val seqBytes = ByteArray(4)
            input.readFully(seqBytes)
            raw.write(seqBytes)
            val seqId = ByteBuffer.wrap(seqBytes).order(ByteOrder.BIG_ENDIAN).int

            val args = ArrayList<String>(argCount.coerceAtMost(16))
            for (i in 0 until argCount) {
                val typeTag = input.read()
                if (typeTag < 0) throw EOFException("EOF reading arg[$i] type")
                raw.write(typeTag)

                val value = when (typeTag and 0xFF) {
                    0x01 -> {
                        val len = input.read()
                        if (len < 0) throw EOFException("EOF reading short str len")
                        raw.write(len)
                        val buf = ByteArray(len)
                        input.readFully(buf)
                        raw.write(buf)
                        String(buf, Charsets.UTF_8)
                    }
                    0x02 -> {
                        val lenBytes = ByteArray(4)
                        input.readFully(lenBytes)
                        raw.write(lenBytes)
                        val len = ByteBuffer.wrap(lenBytes).order(ByteOrder.BIG_ENDIAN).int
                        if (len < 0 || len > 1024 * 1024) {
                            throw IOException("Invalid NVA long string length: $len")
                        }
                        val buf = ByteArray(len)
                        input.readFully(buf)
                        raw.write(buf)
                        String(buf, Charsets.UTF_8)
                    }
                    else -> {
                        // Fallback: some variants omit 0x02 and directly put 4-byte length or small int.
                        // Capture whatever is immediately buffered for debugging.
                        val avail = input.available().coerceAtMost(512)
                        if (avail > 0) {
                            val rest = ByteArray(avail)
                            input.readFully(rest)
                            raw.write(rest)
                            "RAW_TAG(0x${typeTag.toString(16)}):${String(rest, Charsets.UTF_8)}"
                        } else {
                            "RAW_TAG(0x${typeTag.toString(16)})"
                        }
                    }
                }
                args.add(value)
            }
            val bytes = raw.toByteArray()
            return NvaFrame(opcode, seqId, args, CastDebugLog.toHex(bytes))
        }

        // Unknown opcode: drain currently available bytes so user can inspect exact hex in debug panel
        val avail = input.available().coerceAtMost(1024)
        if (avail > 0) {
            val rest = ByteArray(avail)
            input.readFully(rest)
            raw.write(rest)
        }
        val bytes = raw.toByteArray()
        return NvaFrame(opcode, 0, listOf(String(bytes, Charsets.UTF_8)), CastDebugLog.toHex(bytes))
    }

    fun encodeResponse(seqId: Int, jsonBody: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(OP_SERVER_RESP)
        out.write(1) // 1 argument: JSON response payload
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(seqId).array())
        val payloadBytes = jsonBody.toByteArray(Charsets.UTF_8)
        if (payloadBytes.size < 255) {
            out.write(0x01)
            out.write(payloadBytes.size)
        } else {
            out.write(0x02)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(payloadBytes.size).array())
        }
        out.write(payloadBytes)
        return out.toByteArray()
    }

    fun encodeHeartbeatPong(seqId: Int = 0): ByteArray {
        return byteArrayOf(OP_HEARTBEAT_RESP.toByte())
    }
}
