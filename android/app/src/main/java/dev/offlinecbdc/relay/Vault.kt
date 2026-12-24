package dev.offlinecbdc.relay

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import androidx.room.Room
import dev.offlinecbdc.protocol.PeerProof
import java.security.*
import java.security.spec.ECGenParameterSpec
import javax.crypto.*

@RequiresApi(30)
class Vault(context: Context) {
    private val store=Room.databaseBuilder(context,PhoneStore::class.java,"peer-room").build()
    private val keys=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val storage="relay.peer.storage.v1"
    private val signer="relay.peer.signing.v1"

    private fun initialize() {
        if (!keys.containsAlias(storage)) {
            KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(storage,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).setUnlockedDeviceRequired(true).build())
                generateKey()
            }
        }
        if (!keys.containsAlias(signer)) {
            KeyPairGenerator.getInstance("EC","AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(signer,KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256)
                    .setUserAuthenticationRequired(true).setUserAuthenticationParameters(0,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL).build())
                generateKeyPair()
            }
        }
    }
    fun signingOperation():Signature = Signature.getInstance(PeerProof.ALGORITHM).apply {
        initSign(keys.getKey(signer,null) as PrivateKey)
    }
    fun publicKey():String=PeerProof.encode(keys.getCertificate(signer).publicKey.encoded)
    private fun encrypt(state:PhoneState)=SnapshotCipher.encrypt(keys.getKey(storage,null),state)
    fun load():PhoneState {
        val row=store.records().read()
        if (row==null) {
            initialize()
            val first=PhoneState()
            store.records().initialize(PhoneStore.Snapshot(1,first.version,encrypt(first)))
            return first
        }
        // Never silently replace an unreadable balance or key.
        check(keys.containsAlias(signer))
        return SnapshotCipher.decrypt(keys.getKey(storage,null),row.version,row.ciphertext)
    }
    fun persist(next:PhoneState):PhoneState {
        val updated=next.copy(version=next.version+1)
        check(store.records().replace(next.version,encrypt(updated))==1) { "Wallet changed. Reopen it." }
        return updated
    }
    fun close()=store.close()
}
