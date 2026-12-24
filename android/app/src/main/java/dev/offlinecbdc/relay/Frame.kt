package dev.offlinecbdc.relay

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

// QR, BLE and the in-process test transport carry the identical signed text.
object Frame {
    fun validate(value:String):String {
        require(value.length in 10..1400 && value.matches(Regex("[RPA]1\\.[a-zA-Z0-9_.-]+")))
        return value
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
