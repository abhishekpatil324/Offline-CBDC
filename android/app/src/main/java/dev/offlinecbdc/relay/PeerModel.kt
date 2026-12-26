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
    var recipient by mutableStateOf("")
        private set
    fun enterRecipient(value:String) {
        if(busy || value.length>18) return
        dismissReview()
        notice=""
        recipient=value
    }
    val mobile get()=recipient.trim().replace(" ","").replace("-","").removePrefix("+91")
    val validMobile get()=mobile.matches(Regex("[6-9][0-9]{9}"))
    private val client=PeerClient()
    var limit by mutableLongStateOf(0L)
        private set
    var policy by mutableStateOf("")
        private set
    internal var challenge=""
        private set
    var codeRequired by mutableStateOf(false)
        private set
    var enrollmentCode by mutableStateOf("")
        private set
    fun enterCode(value:String) {
        if(!busy && value.matches(Regex("[0-9]{0,6}")))enrollmentCode=value
    }
    private var strict=false
    private val attempts=mutableMapOf<String,SyncSchedule>()
    private var cursor=0
    private fun schedule(id:String)=attempts.getOrPut(id) { SyncSchedule() }
    val retryDelay get()=state?.work?.mapNotNull{schedule(it.id).delayMs}?.minOrNull()
    private fun ticks()=android.os.SystemClock.elapsedRealtime()/1000
    private fun boot()=android.provider.Settings.Global.getInt(getApplication<Application>().contentResolver,
        android.provider.Settings.Global.BOOT_COUNT,-1)
    private fun trusted()=state!!.clock.checked(now(),ticks(),boot())
    private var session by client::session
    private var publicRoot=""
    val fingerprint get()=Proof.hash(publicRoot)

    init { run { state=withContext(Dispatchers.IO){vault.load()} } }
    override fun onCleared() { session=""; vault.close() }

    internal fun reviewState()=ReviewState(state!!.version,candidate,review,limit,publicRoot,recipient)
    fun prepareSignature():Signature=vault.signingOperation(state!!.keyName)

    // A short, best-effort drain of existing signatures. No persistent bearer or signing in background.
    private var drain:Job?=null
    internal fun foreground(){ drain?.cancel(); drain=null }
    internal fun background(){
        foreground()
        if(!connected || review.isNotEmpty() || state?.work.isNullOrEmpty())return
        val lock=getApplication<Application>().getSystemService(android.app.KeyguardManager::class.java)
        drain=viewModelScope.launch {
            val deadline=ticks()+120
            while(isActive && connected && ticks()<deadline && review.isEmpty()){
                delay(retryDelay ?: break)
                if(ticks()>=deadline || lock.isDeviceLocked)break
                retryIfIdle()
            }
        }
    }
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
                    "PHONE_TLS_NOT_PROVISIONED" -> "This build has no lab certificate. Install the wallet built for this computer."
                    "INVALID_CODE" -> "Check the enrollment code in the local test inbox."
                    "CODE_EXPIRED" -> "Enrollment code expired. Refresh to request another."
                    "NOT_SETTLED" -> "No server receipt yet. Keep this payment and ask the receiver to sync."
                    "GRANT_ALREADY_SPENT","CONFLICTING_EVIDENCE","DEVICE_DENIED","EXPIRED_GRANT" ->
                        "Held for review · "+e.code+". Keep the original evidence."
                    else -> "Server declined · "+e.code
                }
            }
            catch(_:ClockRejected) { notice="Clock check required. Set automatic time and refresh over USB before signing." }
            catch(_:javax.net.ssl.SSLException){ notice="Could not verify the lab connection. Check the wallet build and computer certificate." }
            catch(_:java.io.IOException){ if(!quiet)notice="Connection unavailable. Keep this transfer and check the USB link." }
            catch(_:RecipientMismatch){ notice="Recipient does not match. Check the mobile number and scan their QR." }
            catch(_:IllegalArgumentException){ notice="Invalid, expired or mismatched evidence. No new payment confirmed." }
            catch(_:Exception){ notice="Could not confirm this action. Unlock your phone and reopen the lab. Keep app data." }
            finally { busy=false }
        }
    }
    private suspend fun save(next:PhoneState) {
        state=withContext(Dispatchers.IO){vault.persist(next)}
        attempts.keys.retainAll(next.work.map { it.id }.toSet())
    }
    private suspend fun api(path:String,body:JSONObject?=null):JSONObject=withContext(Dispatchers.IO) {
        client.call(path,body)
    }
    fun login(alias:String,password:String,register:Boolean)=run {
        val w=state!!
        val mobile=alias.matches(Regex("[6-9][0-9]{9}"))
        require(w.username.isEmpty() || alias==w.username || mobile)
        require(!mobile || !register)
        check(api("mode").getString("mode")=="SIMULATION")
        session=""
        val reply=api(if(mobile)"mobile/login" else if(register)"register" else "login",
            JSONObject().put(if(mobile)"mobile" else "username",alias).put("password",password))
        session=reply.getString("token")
        val identity=if(mobile)reply.getString("alias") else alias
        try {
            if(w.username.isNotEmpty() && identity!=w.username) {
                api("logout",JSONObject())
                throw Rejected("ACCOUNT_MISMATCH")
            }
            publicRoot=api("peer/issuer").getString("issuer")
            Proof.key(publicRoot)
            require(w.issuer.isEmpty()||w.issuer==publicRoot)
        } catch(e:Exception) {
            session=""
            connected=false
            throw e
        }
        if(w.username.isEmpty())save(w.copy(username=identity))
        attempts.clear()
        connected=true
        refreshTrust()
    }
    private suspend fun loadBalance():JSONObject {
        val result=api("peer/state")
        balance=result.getLong("available")
        limit=result.getJSONObject("policy").getLong("limit")
        policy=result.getJSONObject("policy").getString("reason")
        return result
    }
    private suspend fun refreshTrust() {
        var w=state!!
        val summary=loadBalance()
        if(w.cert.isEmpty()){
            val registered=summary.getJSONArray("devices").let { rows ->
                (0 until rows.length()).any { rows.getJSONObject(it).getString("id")==w.device.toString() }
            }
            val c=api("peer/devices/"+w.device+"/challenge",JSONObject())
            challenge=c.getString("nonce")
            codeRequired=c.optBoolean("codeRequired")
            enrollmentCode=""
            strict=c.getBoolean("strict")
            val name=if(strict && !registered)"relay.peer."+challenge else w.keyName
            withContext(Dispatchers.IO) { vault.prepare(name,if(strict)challenge else null) }
            if(name!=w.keyName) save(w.copy(keyName=name))
            return
        }
        val start=ticks()
        val stamp=try {
            withContext(Dispatchers.IO){client.checkpoint(w)}
        } catch(e:Rejected) {
            if(e.code=="ATTESTATION_REJECTED") save(w.copy(clock=ClockAnchor()))
            throw e
        }
        val received=ticks()
        save(w.beginRefresh(stamp))
        w=state!!
        if(received-start>15 || kotlin.math.abs(stamp.time-now())>60)throw ClockRejected()
        require(stamp.status=="CLOCK" || stamp.status=="REVOKED")
        val anchor=ClockAnchor(stamp.time,received,boot())
        val valid=mutableListOf<String>()
        for(token in w.grants) {
            val response=withContext(Dispatchers.IO){client.checkpoint(w,token.split('.')[1])}
            when(response.status) {
                "OPEN" -> valid.add(token)
                "REVOKED" -> {
                    save(w.beginRefresh(response))
                    return
                }
                "EXPIRED","SETTLED","CLOSED" -> Unit
                else -> throw IllegalArgumentException()
            }
        }
        if(w.mobileAccount && !w.revoked) Proof.verifyMobile(stamp.mobileProof,w.cert,w.root,stamp.time)
        save(w.withGrants(valid).copy(clock=anchor,mobileProof=if(w.revoked) "" else stamp.mobileProof))
    }
    fun refresh()=run { refreshTrust() }
    fun park()=run { save(state!!.park()) }
    fun resume(id:String)=run { save(state!!.resume(id)) }
    fun archive()=run { save(state!!.archive(trusted())) }
    fun replaceRevoked()=run {
        val w=state!!
        require(connected && w.revoked && w.work.isEmpty() && !w.pending && w.hold.isEmpty())
        val device=UUID.randomUUID()
        save(w.copy(device=device,keyName="relay.peer."+device,cert="",revoked=false,clock=ClockAnchor(),grant="",extra=emptyList()))
        refreshTrust()
    }
    fun renew(signer:Signature)=run {
        val w=state!!
        require(connected && !w.revoked && w.cert.isNotEmpty())
        val base="peer/devices/"+w.device
        val nonce=UUID.fromString(api(base+"/challenge",JSONObject()).getString("nonce"))
        val proof=Proof.sign(Proof.renewal(w.device,nonce,w.cert),signer)
        val reply=api(base+"/renew",JSONObject().put("nonce",nonce.toString()).put("proof",proof))
        val renewed=reply.getString("certificate")
        val d=Proof.certificate(renewed,w.root,now())
        require(d.id()==w.device && d.alias()==w.username && Proof.encode(d.key().encoded)==vault.publicKey(w.keyName))
        save(w.copy(cert=renewed,mobileProof="",clock=ClockAnchor()))
        refreshTrust()
    }
    fun logout()=run {
        try { api("logout",JSONObject()) }
        finally { session="";connected=false;balance=null;enrollmentCode="";codeRequired=false }
    }
    fun enroll(signer:Signature)=run {
        val w=state!!
        require(connected && w.cert.isEmpty())
        val proof=Proof.sign(Proof.enrollment(w.device,w.username,vault.publicKey(w.keyName),publicRoot),signer)
        val body=JSONObject().put("proof",proof)
        if(strict) body.put("nonce",challenge).put("chain",vault.chain(w.keyName))
        if(codeRequired){
            require(enrollmentCode.length==6)
            body.put("nonce",challenge).put("code",enrollmentCode)
            enrollmentCode=""
        }
        val cert=api("peer/devices",body).getString("certificate")
        val d=Proof.certificate(cert,Proof.key(publicRoot),now())
        require(d.id()==w.device && d.alias()==w.username && Proof.encode(d.key().encoded)==vault.publicKey(w.keyName))
        save(w.copy(cert=cert,issuer=publicRoot))
        codeRequired=false
        refreshTrust()
    }
    fun hold(signer:Signature?)=run {
        var w=state!!
        require(connected && w.cert.isNotEmpty() && !w.revoked && !w.pending)
        if(w.hold.isEmpty()){
            trusted()
            require(w.availableSlot && limit in 1..Proof.CAP)
            val proof=Proof.sign(Proof.reserveBody(UUID.randomUUID(),w.device,limit),requireNotNull(signer))
            save(w.copy(hold=proof))
            w=state!!
        }
        val id=w.hold.split('.')[1]
        balance=null
        val size=w.hold.split('.')[3].toLong()
        val token=try {
            api("peer/holds",JSONObject().put("id",id).put("paise",size)
                .put("device",w.device.toString()).put("proof",w.hold)).getString("grant")
        } catch(e:Rejected) {
            if(e.code!="GRANT_INACTIVE") {
                when(e.code) {
                    "KEY_QUARANTINED","DEVICE_DENIED","ATTESTATION_REJECTED" -> {
                        save(w.copy(clock=ClockAnchor()))
                        refreshTrust()
                    }
                    "VELOCITY_LIMIT","RISK_HOLD","REDUCED_LIMIT","OUTSTANDING_GRANT","RESERVE_CAP","INSUFFICIENT_FUNDS" ->
                        if(withContext(Dispatchers.IO){client.checkpoint(w,id)}.status=="UNKNOWN") save(w.copy(hold=""))
                }
                throw e
            }
            null
        }
        val response=withContext(Dispatchers.IO){client.checkpoint(w,id)}
        if(response.status=="REVOKED") {
            save(w.beginRefresh(response))
            return@run
        }
        if(response.status in setOf("EXPIRED","CLOSED","SETTLED")) {
            save(w.copy(hold=""))
            refreshTrust()
            return@run
        }
        require(response.status=="OPEN" && token!=null)
        val authorization=Proof.grant(token,w.root,trusted())
        require(authorization.device()==w.device && authorization.id().toString()==id && authorization.limit()==size)
        save(w.withGrants(w.grants+token).copy(hold=""))
        loadBalance()
    }
    fun request(amount:Long,signer:Signature)=run { save(state!!.receive(amount,trusted(),signer)) }
    fun read(value:String)=run {
        val w=state!!
        dismissReview()
        val wire=Frame.validate(value)
        when {
            wire==w.request&&w.payment.isNotEmpty() || wire==w.payment&&w.ack.isNotEmpty() ->
                notice="Already recorded. Use the original response below."
            !w.pending -> {
                val invoice=w.reviewRequest(wire,trusted(),mobile)
                val destination=if(invoice.mobileProof().isEmpty()) invoice.receiver().alias() else mobile
                review="Pay "+destination+" · "+rupees(invoice.paise())
                candidate=wire
            }
            w.receiver -> {
                val p=w.reviewPayment(wire,trusted())
                review="Accept from "+p.sender().alias()+" · "+rupees(p.request().paise())
                candidate=wire
            }
            else -> save(w.acknowledge(wire,trusted()))
        }
    }
    fun authorize(signer:Signature)=run {
        val w=state!!
        val signed=if(w.receiver) w.accept(candidate,trusted(),signer) else w.pay(candidate,trusted(),signer,mobile)
        save(signed)
        recipient=""
        dismissReview()
    }
    fun sync()=reconcile(false,state!!.active)
    fun retryIfIdle() {
        if(!connected || busy || review.isNotEmpty())return
        val ready=state?.work?.filter{schedule(it.id).due(ticks())}.orEmpty()
        if(ready.isNotEmpty())reconcile(true,ready[(cursor++ % ready.size)])
    }
    private fun reconcile(automatic:Boolean,item:Exchange)=run(quiet=automatic) {
        val w=state!!
        require(item in w.work && connected)
        try {
            val next=withContext(Dispatchers.IO) { client.reconcileStored(w,item) }
            save(next)
        } catch(e:Exception) {
            schedule(item.id).failed(e,ticks())
            throw e
        }
        notice=""
        balance=null
        loadBalance()
    }
}

fun rupees(paise:Long)="₹"+(paise/100)+"."+(paise%100).toString().padStart(2,'0')
