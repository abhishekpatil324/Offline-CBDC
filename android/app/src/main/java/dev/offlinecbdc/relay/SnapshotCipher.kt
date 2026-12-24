package dev.offlinecbdc.relay

import java.security.Key
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** AES keys come only from Android Keystore on the device. A fresh IV is generated on every write. */
object SnapshotCipher {
    private fun aad(version:Long)="RELAY/phone/v1/$version".toByteArray()
    fun encrypt(key:Key,state:PhoneState):ByteArray {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        check(cipher.iv.size==12)
        cipher.updateAAD(aad(state.version))
        return cipher.iv+cipher.doFinal(state.serialize().toByteArray())
    }
    fun decrypt(key:Key,version:Long,data:ByteArray):PhoneState {
        require(data.size>28)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,data,0,12))
        cipher.updateAAD(aad(version))
        return PhoneState.parse(version,String(cipher.doFinal(data,12,data.size-12),Charsets.UTF_8))
    }
}
