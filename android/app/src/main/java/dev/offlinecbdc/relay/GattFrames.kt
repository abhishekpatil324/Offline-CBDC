package dev.offlinecbdc.relay

import dev.offlinecbdc.protocol.PeerProof
import java.io.ByteArrayOutputStream

/** Stay within the default ATT payload even if MTU negotiation isn't available.
 * 1 byte sequence + 2 byte total + up to 17 bytes. One session per frame. */
object GattFrames {
    fun blocks(wire:String):List<ByteArray> {
        val data=Frame.validate(wire).toByteArray(Charsets.US_ASCII)
        return data.indices.step(17).map { offset ->
            byteArrayOf((offset/17).toByte(),(data.size ushr 8).toByte(),data.size.toByte())+
                data.copyOfRange(offset,minOf(offset+17,data.size))
        }
    }
    // Transport confirmation only. The wallet still needs all signatures.
    fun echo(wire:String)=PeerProof.hash(wire).take(20).toByteArray(Charsets.US_ASCII)

    class Reader {
        private val buffer=ByteArrayOutputStream()
        private var total=0
        private var sequence=0
        fun append(packet:ByteArray):String? {
            require(packet.size in 4..20 && packet[0].toInt()==sequence)
            val length=((packet[1].toInt() and 255) shl 8) or (packet[2].toInt() and 255)
            require(length in 10..1400 && (sequence==0 || total==length))
            val remaining=length-buffer.size()
            require(remaining>0 && packet.size==minOf(remaining,17)+3)
            total=length
            sequence++
            buffer.write(packet,3,packet.size-3)
            return if(buffer.size()==total)Frame.validate(buffer.toString("US-ASCII")) else null
        }
    }
}
