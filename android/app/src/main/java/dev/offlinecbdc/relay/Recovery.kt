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
    fun verify(revision:Long,floor:Long) {
        check(revision>=floor && (floor<0 || revision-floor<=1)) { "Local wallet revision mismatch" }
    }
}

data class Checkpoint(val time:Long,val status:String) {
    companion object {
        fun parse(reply:JSONObject,device:UUID,nonce:UUID,grant:UUID?,root:java.security.PublicKey):Checkpoint {
            val t=reply.getLong("time")
            val state=reply.getString("status")
            Proof.verifyCheckpoint(reply.getString("proof"),Proof.checkpoint(device,nonce,t,grant,state),root)
            return Checkpoint(t,state)
        }
    }
}
