package dev.offlinecbdc.relay

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

class Rejected(val code:String):Exception()

/** One foreground retry sequence per saved payment. A conflict needs review. */
class SyncSchedule {
    var delayMs:Long?=8_000L
        private set
    fun reset() { delayMs=8_000L }
    private var retryAt=0L
    fun due(tick:Long)=delayMs!=null && tick>=retryAt
    fun failed(error:Exception,tick:Long=0) {
        delayMs=when {
            error is java.io.IOException || (error is Rejected && error.code=="NOT_SETTLED") ->
                ((delayMs ?: 8_000L)*2).coerceAtMost(120_000L)
            else -> null
        }
        retryAt=tick+(delayMs?:0)/1000
    }
}

/** Only the USB loopback service. Never send a bearer token to a redirected URL. */
class PeerClient {
    var session=""
    fun reconcile(saved:PhoneState):PhoneState {
        require(session.isNotEmpty() && saved.pending && saved.payment.isNotEmpty())
        // A missing receipt permits a read only. Never create a new payment during recovery.
        val result=if(saved.ack.isEmpty()) call("peer/purchases/"+saved.purchase) else call("peer/sync",
            JSONObject().put("purchase",saved.purchase).put("request",saved.request)
                .put("payment",saved.payment).put("receipt",saved.ack))
        return saved.posted(result)
    }

    fun checkpoint(w:PhoneState,id:String?=null):Checkpoint {
        val nonce=java.util.UUID.randomUUID()
        val body=JSONObject().put("nonce",nonce.toString()).put("grant",id)
        val result=call("peer/devices/"+w.device+"/checkpoint",body)
        return Checkpoint.parse(result,w.device,nonce,id?.let { java.util.UUID.fromString(it) },w.root)
    }

    fun reconcileStored(w:PhoneState,item:Exchange):PhoneState {
        require(item in w.work)
        val done=try {
            reconcile(w.focus(item))
        } catch(e:Rejected) {
            if(!item.receiver && e.code in setOf("NOT_SETTLED","INVALID_PROOF","EXPIRED_GRANT","GRANT_CLOSED") &&
                checkpoint(w,item.grantId).status=="CLOSED") {
                val line="Closed by issuer · "+item.id
                val removed=if(w.pending && w.purchase==item.id)w.copy(request="",payment="",ack="",receiver=false)
                    else w.copy(queued=w.queued-item)
                return removed.copy(spent=w.spent+item.id,last=line,history=(listOf(line)+w.history).take(50),
                    archived=(listOf(item.json().toString())+w.archived).take(50))
            }
            throw e
        }
        return w.applied(item,done)
    }

    fun call(path:String,body:JSONObject?=null):JSONObject {
        val c=URL("http://127.0.0.1:8080/api/$path").openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=4000;c.readTimeout=10000
            if(session.isNotEmpty()) c.setRequestProperty("Authorization","Bearer $session")
            if(body!=null) {
                val data=body.toString().toByteArray()
                c.requestMethod="POST";c.doOutput=true
                c.setFixedLengthStreamingMode(data.size)
                c.setRequestProperty("Content-Type","application/json")
                c.outputStream.use { it.write(data) }
            }
            if(c.responseCode in 500..599) throw java.io.IOException("Service unavailable")
            if(c.responseCode!=200) {
                val code=c.errorStream?.bufferedReader()?.use { runCatching { JSONObject(it.readText()).getString("error") }.getOrNull() }
                throw Rejected(code?.takeIf { it.matches(Regex("[A-Z_]{1,48}")) }?:"SERVICE_ERROR")
            }
            return JSONObject(c.inputStream.bufferedReader().use{it.readText()})
        } finally { c.disconnect() }
    }
}
