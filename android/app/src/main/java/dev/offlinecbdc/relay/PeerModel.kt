package dev.offlinecbdc.relay

import android.app.Application
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.offlinecbdc.protocol.PeerProof as Proof
import kotlinx.coroutines.*
import org.json.JSONObject
import java.security.Signature
import java.time.Instant
import java.util.UUID

private fun now()=Instant.now().epochSecond

@RequiresApi(30)
class PeerModel(app:Application):AndroidViewModel(app) {
    private val vault=Vault(app)
    var state by mutableStateOf<PhoneState?>(null)
        private set
    var connected by mutableStateOf(false)
        private set
    var balance by mutableStateOf<Long?>(null)
    var busy by mutableStateOf(false)
    var notice by mutableStateOf("")
    var candidate by mutableStateOf("")
        private set
    var review by mutableStateOf("")
        private set
    private val client=PeerClient()
    private val schedule=SyncSchedule()
    val retryDelay get()=schedule.delayMs
    private var session by client::session
    private var publicRoot=""
    val fingerprint get()=Proof.hash(publicRoot)

    init { run { state=withContext(Dispatchers.IO){vault.load()} } }
    override fun onCleared() { session=""; vault.close() }

    fun prepareSignature():Signature=vault.signingOperation()
    fun dismissReview() { candidate="";review="" }

    private fun run(quiet:Boolean=false,op:suspend ()->Unit) {
        if (busy) return
        busy=true
        if(!quiet)notice=""
        viewModelScope.launch {
            try { op() }
            catch(e:CancellationException) { throw e }
            catch(e:Rejected) {
                if(e.code=="SIGN_IN"||e.code=="BAD_LOGIN"){ session="";connected=false }
                if(!quiet || e.code!="NOT_SETTLED")notice=when(e.code){
                    "NOT_SETTLED" -> "No server receipt yet. Keep this payment and ask the receiver to sync."
                    "GRANT_ALREADY_SPENT","CONFLICTING_EVIDENCE","DEVICE_DENIED","EXPIRED_GRANT" ->
                        "Held for review · "+e.code+". Keep the original evidence."
                    else -> "Server declined · "+e.code
                }
            }
            catch(_:java.io.IOException){ if(!quiet)notice="Connection unavailable. Keep this transfer and check the USB link." }
            catch(_:IllegalArgumentException){ notice="Invalid, expired or mismatched evidence. No new payment confirmed." }
            catch(_:Exception){ notice="Could not confirm this action. Unlock your phone and reopen the lab. Keep app data." }
            finally { busy=false }
        }
    }
    private suspend fun save(next:PhoneState) {
        state=withContext(Dispatchers.IO){vault.persist(next)}
        schedule.reset()
    }
    private suspend fun api(path:String,body:JSONObject?=null):JSONObject=withContext(Dispatchers.IO) {
        client.call(path,body)
    }
    fun login(alias:String,password:String,register:Boolean)=run {
        val w=state!!
        require(w.username.isEmpty()||alias==w.username)
        check(api("mode").getString("mode")=="SIMULATION")
        session=api(if(register)"register" else "login",
            JSONObject().put("username",alias).put("password",password)).getString("token")
        publicRoot=api("peer/issuer").getString("issuer")
        Proof.key(publicRoot)
        require(w.issuer.isEmpty()||w.issuer==publicRoot)
        if(w.username.isEmpty())save(w.copy(username=alias))
        schedule.reset()
        connected=true
        loadBalance()
    }
    private suspend fun loadBalance() {
        balance=api("peer/state").getLong("available")
    }
    fun refresh()=run { loadBalance() }
    fun logout()=run {
        try { api("logout",JSONObject()) }
        finally { session="";connected=false;balance=null }
    }
    fun enroll(signer:Signature)=run {
        val w=state!!
        require(connected && w.cert.isEmpty())
        val proof=Proof.sign(Proof.enrollment(w.device,w.username,vault.publicKey(),publicRoot),signer)
        val cert=api("peer/devices",JSONObject().put("proof",proof)).getString("certificate")
        val d=Proof.certificate(cert,Proof.key(publicRoot),now())
        require(d.id()==w.device && d.alias()==w.username && Proof.encode(d.key().encoded)==vault.publicKey())
        save(w.copy(cert=cert,issuer=publicRoot))
    }
    fun hold(signer:Signature?)=run {
        var w=state!!
        require(connected && w.cert.isNotEmpty() && w.grant.isEmpty() && !w.pending)
        if(w.hold.isEmpty()){
            val proof=Proof.sign(Proof.reserveBody(UUID.randomUUID(),w.device,Proof.CAP),requireNotNull(signer))
            save(w.copy(hold=proof))
            w=state!!
        }
        val id=w.hold.split('.')[1]
        balance=null
        val token=api("peer/holds",JSONObject().put("id",id).put("paise",Proof.CAP)
            .put("device",w.device.toString()).put("proof",w.hold)).getString("grant")
        val authorization=Proof.grant(token,w.root,now())
        require(authorization.device()==w.device && authorization.id().toString()==id && authorization.limit()==Proof.CAP)
        save(w.copy(grant=token))
        loadBalance()
    }
    fun request(amount:Long,signer:Signature)=run { save(state!!.receive(amount,now(),signer)) }
    fun read(value:String)=run {
        val w=state!!
        dismissReview()
        val wire=Frame.validate(value)
        when {
            wire==w.request&&w.payment.isNotEmpty() || wire==w.payment&&w.ack.isNotEmpty() ->
                notice="Already recorded. Use the original response below."
            !w.pending -> {
                val invoice=w.reviewRequest(wire,now())
                review="Pay "+invoice.receiver().alias()+" · "+rupees(invoice.paise())
                candidate=wire
            }
            w.receiver -> {
                val p=w.reviewPayment(wire,now())
                review="Accept from "+p.sender().alias()+" · "+rupees(p.request().paise())
                candidate=wire
            }
            else -> save(w.acknowledge(wire,now()))
        }
    }
    fun authorize(signer:Signature)=run {
        val w=state!!
        val signed=if(w.receiver) w.accept(candidate,now(),signer) else w.pay(candidate,now(),signer)
        save(signed)
        dismissReview()
    }
    fun sync()=reconcile(false)
    fun retryIfIdle() {
        if(connected && !busy && review.isEmpty() && retryDelay!=null && !state?.payment.isNullOrEmpty())
            reconcile(true)
    }
    private fun reconcile(automatic:Boolean)=run(quiet=automatic) {
        val w=state!!
        require(w.payment.isNotEmpty() && connected)
        try {
            val next=withContext(Dispatchers.IO) { client.reconcile(w) }
            save(next)
        } catch(e:Exception) {
            schedule.failed(e)
            throw e
        }
        notice=""
        balance=null
        loadBalance()
    }
}

fun rupees(paise:Long)="₹"+(paise/100)+"."+(paise%100).toString().padStart(2,'0')
