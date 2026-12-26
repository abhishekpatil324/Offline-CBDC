package dev.offlinecbdc.relay

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import dev.offlinecbdc.protocol.PeerProof

// QR, BLE and the in-process test transport carry the identical signed text.
object Frame {
    fun validate(value:String):String {
        require(value.length in 10..1400 && value.matches(Regex("(?:[RPA]1|R2)\\.[a-zA-Z0-9_.-]+")))
        return value
    }
    // Discovery hints only. Never advertise a phone number or a hash derived from it.
    // Responses already contain the hash of the preceding frame in the signed exchange.
    const val MOBILE_REQUEST="R2"
    fun replyHint(previous:String)=PeerProof.hash(previous).take(5)
    fun hint(value:String,mobile:Boolean):String {
        validate(value)
        if(!mobile)return replyHint(value)
        if(value.startsWith("R2."))return MOBILE_REQUEST
        require(value.startsWith("P1.") || value.startsWith("A1."))
        return value.split('.')[1].also { require(it.length==43) }.take(5)
    }
    // A transport echo keeps the RFCOMM socket open until the complete frame was read.
    // It never advances wallet state or substitutes for the signed A1 receipt.
    fun writePaired(value:String,input:InputStream,output:OutputStream) {
        write(value,output)
        val digest=ByteArray(43)
        DataInputStream(input).readFully(digest)
        require(String(digest,Charsets.US_ASCII)==PeerProof.hash(value))
    }
    fun readPaired(input:InputStream,output:OutputStream,hint:String):String {
        val wire=read(input)
        require(Frame.hint(wire,true)==hint)
        output.write(PeerProof.hash(wire).toByteArray(Charsets.US_ASCII))
        output.flush()
        // Android may discard queued writes on close. Wait for the publishing end
        // to close first. Nearby also closes both sockets on timeout or cancellation.
        runCatching { input.read() }
        return wire
    }
    fun write(value:String,stream:OutputStream) {
        val bytes=validate(value).toByteArray(Charsets.US_ASCII)
        DataOutputStream(stream).apply { writeShort(bytes.size); write(bytes); flush() }
    }
    fun read(stream:InputStream):String {
        val input=DataInputStream(stream)
        val size=input.readUnsignedShort()
        require(size in 10..1400)
        val bytes=ByteArray(size)
        input.readFully(bytes)
        return validate(String(bytes,Charsets.US_ASCII))
    }
}
