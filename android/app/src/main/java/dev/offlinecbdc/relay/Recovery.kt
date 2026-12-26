package dev.offlinecbdc.relay

import dev.offlinecbdc.protocol.PeerProof as Proof
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

data class Exchange(val request:String,val payment:String,val ack:String,val receiver:Boolean) {
    val id get()=request.split('.')[1]
    val paise get()=request.split('.')[2].toLong()
    val grantId get()=payment.split('.')[10]
    fun json()=JSONObject().put("request",request).put("payment",payment).put("ack",ack).put("receiver",receiver)
    companion object {
        fun parse(o:JSONObject)=Exchange(o.getString("request"),o.getString("payment"),o.getString("ack"),o.getBoolean("receiver"))
    }
}

class RecipientMismatch:IllegalArgumentException()
class ClockRejected:IllegalStateException()
data class ClockAnchor(val epoch:Long=0,val elapsed:Long=0,val boot:Int=-1) {
    fun checked(wall:Long,ticks:Long,currentBoot:Int):Long {
        val t=epoch+(ticks-elapsed)
        if(boot<0 || currentBoot!=boot || ticks<elapsed || ticks-elapsed>=Proof.DAY || abs(t-wall)>60)
            throw ClockRejected()
        return t
    }
}
object SnapshotGuard {
    fun checkBootstrap(hasFloor:Boolean,hasStorage:Boolean,hasSigner:Boolean,initializing:Boolean) {
        // Only resume an interrupted first creation before any signing identity existed.
        check(!hasFloor && !hasSigner && (!hasStorage || initializing)) { "Missing wallet snapshot" }
    }
    fun verify(revision:Long,floor:Long) {
        check(revision>=0 && (if(floor<0) revision==0L else revision>=floor && revision-floor<=1)) {
            "Local wallet revision mismatch"
        }
    }
}

/** The Android credential result is valid for exactly one unchanged review. */
internal data class ReviewState(val revision:Long,val wire:String,val review:String,val limit:Long,val issuer:String,val recipient:String="")
internal class Approval(private val original:ReviewState,private val started:Long) {
    private var active=true
    fun consume(current:ReviewState,now:Long):Boolean {
        val allowed=active && current==original && now>=started && now-started<90_000
        active=false
        return allowed
    }
}

data class Checkpoint(val time:Long,val status:String,val mobileProof:String="") {
    companion object {
        fun parse(reply:JSONObject,device:UUID,nonce:UUID,grant:UUID?,root:java.security.PublicKey):Checkpoint {
            val t=reply.getLong("time")
            val state=reply.getString("status")
            Proof.verifyCheckpoint(reply.getString("proof"),Proof.checkpoint(device,nonce,t,grant,state),root)
            return Checkpoint(t,state,reply.optString("mobileProof",""))
        }
    }
}
