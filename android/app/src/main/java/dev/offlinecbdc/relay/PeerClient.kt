package dev.offlinecbdc.relay

import java.net.Proxy
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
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
            error is javax.net.ssl.SSLException -> null
            error is java.io.IOException || (error is Rejected && error.code=="NOT_SETTLED") ->
                ((delayMs ?: 8_000L)*2).coerceAtMost(120_000L)
            else -> null
        }
        retryAt=tick+(delayMs?:0)/1000
    }
}

/** Only the USB loopback service. Never send a bearer token to a redirected URL. */
class PeerClient(private val trustedCertificate:String=BuildConfig.PHONE_TLS_CERT) {
    private val socketFactory by lazy {
        if(trustedCertificate.isBlank())throw Rejected("PHONE_TLS_NOT_PROVISIONED")
        val certificate=CertificateFactory.getInstance("X.509")
            .generateCertificate(Base64.getDecoder().decode(trustedCertificate).inputStream()) as X509Certificate
        certificate.checkValidity()
        require(certificate.basicConstraints<0)
        val trust=KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null,null)
            setCertificateEntry("relay-phone",certificate)
        }
        val managers=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
        SSLContext.getInstance("TLS").apply { init(null,managers.trustManagers,null) }.socketFactory
    }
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
            if(item.receiver || e.code !in setOf("NOT_SETTLED","INVALID_PROOF","EXPIRED_GRANT","GRANT_CLOSED")) throw e
            val status=checkpoint(w,item.grantId).status
            if(status=="SETTLED") {
                // Settlement may have won between lookup and checkpoint. Only the original
                // purchase and matching issuer proof can resolve this item as paid.
                val reply=try { call("peer/purchases/"+item.id) } catch(missing:Rejected) {
                    if(missing.code=="NOT_SETTLED") throw Rejected("GRANT_ALREADY_SPENT")
                    throw missing
                }
                return w.applied(item,w.focus(item).posted(reply))
            }
            if(status=="CLOSED") {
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
        require(path.matches(Regex("[a-zA-Z0-9/-]{1,140}")) && !path.startsWith("/"))
        val c=URL("https://127.0.0.1:8443/api/$path").openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        c.sslSocketFactory=socketFactory
        c.useCaches=false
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
                val code=c.errorStream?.use { runCatching { boundedJson(it).getString("error") }.getOrNull() }
                throw Rejected(code?.takeIf { it.matches(Regex("[A-Z_]{1,48}")) }?:"SERVICE_ERROR")
            }
            return c.inputStream.use{boundedJson(it)}
        } finally { c.disconnect() }
    }

    internal fun boundedJson(stream:java.io.InputStream):JSONObject {
        val data=java.io.ByteArrayOutputStream()
        val block=ByteArray(4096)
        while(true) {
            val count=stream.read(block)
            if(count<0)break
            if(count==0 || count>65536-data.size())throw Rejected("INVALID_RESPONSE")
            data.write(block,0,count)
        }
        return JSONObject(data.toString("UTF-8"))
    }
}
