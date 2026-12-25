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
    private val guard=context.getSharedPreferences("peer-revision",Context.MODE_PRIVATE)
    private fun advance(version:Long) {
        check(guard.edit().putLong("floor",version).remove("initializing").commit()) { "Could not checkpoint wallet" }
    }

    private fun initialize() {
        if (!keys.containsAlias(storage)) {
            KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(storage,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).setUnlockedDeviceRequired(true).build())
                generateKey()
            }
        }
    }

    fun prepare(signer:String,challenge:String?) {
        if (!keys.containsAlias(signer)) {
            KeyPairGenerator.getInstance("EC","AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(signer,KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256)
                    .apply { if(challenge!=null) setAttestationChallenge(challenge.toByteArray(Charsets.US_ASCII)) }
                    .setUserAuthenticationRequired(true).setUserAuthenticationParameters(0,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL).build())
                generateKeyPair()
            }
        }
    }
    fun chain(signer:String)=org.json.JSONArray().apply {
        keys.getCertificateChain(signer).forEach { put(java.util.Base64.getEncoder().encodeToString(it.encoded)) }
    }
    fun signingOperation(signer:String):Signature = Signature.getInstance(PeerProof.ALGORITHM).apply {
        initSign(keys.getKey(signer,null) as PrivateKey)
    }
    fun publicKey(signer:String):String=PeerProof.encode(keys.getCertificate(signer).publicKey.encoded)
    private fun encrypt(state:PhoneState)=SnapshotCipher.encrypt(keys.getKey(storage,null),state)
    fun load():PhoneState {
        val row=store.records().read()
        if (row==null || !guard.contains("floor")) {
            val signed=keys.aliases().asSequence().any { it.startsWith("relay.peer.") && it!=storage }
            SnapshotGuard.checkBootstrap(guard.contains("floor"),keys.containsAlias(storage),signed,
                guard.getBoolean("initializing",false))
        }
        if (row==null) {
            check(guard.edit().putBoolean("initializing",true).commit())
            initialize()
            val first=PhoneState()
            store.records().initialize(PhoneStore.Snapshot(1,first.version,encrypt(first)))
            advance(first.version)
            return first
        }
        // Never silently replace an unreadable balance or key.
        SnapshotGuard.verify(row.version,guard.getLong("floor",-1))
        val restored=SnapshotCipher.decrypt(keys.getKey(storage,null),row.version,row.ciphertext)
        check(restored.cert.isEmpty() || keys.containsAlias(restored.keyName))
        advance(row.version)
        return restored
    }
    fun persist(next:PhoneState):PhoneState {
        val updated=next.copy(version=next.version+1)
        check(store.records().replace(next.version,encrypt(updated))==1) { "Wallet changed. Reopen it." }
        advance(updated.version)
        return updated
    }
    fun close()=store.close()
}
