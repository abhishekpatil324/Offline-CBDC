package dev.offlinecbdc.relay

import dev.offlinecbdc.protocol.PeerProof as Proof
import org.json.JSONObject
import org.json.JSONArray
import dev.offlinecbdc.protocol.PeerLimits
import java.security.Signature
import java.util.UUID

/** One visible exchange and a bounded queue in the same atomic encrypted snapshot. */
data class PhoneState(
    val version:Long=0, val device:UUID=UUID.randomUUID(), val username:String="", val issuer:String="",
    val cert:String="", val hold:String="", val grant:String="", val receiver:Boolean=false,
    val request:String="", val payment:String="", val ack:String="", val spent:Set<String> = emptySet(),
    val last:String="", val queued:List<Exchange> = emptyList(), val extra:List<String> = emptyList(),
    val history:List<String> = emptyList(), val clock:ClockAnchor=ClockAnchor(), val revoked:Boolean=false,
    val keyName:String="relay.peer.signing.v1", val archived:List<String> = emptyList(),
    val acceptedGrants:Map<String,Long> = emptyMap(), val mobileProof:String=""
) {
    val mobileAccount get()=username.matches(Regex("m_[0-9a-f]{32}"))
    val root get()=Proof.key(issuer)
    val purchase get()=request.split('.')[1]
    val outgoing get()=if (receiver) ack.ifEmpty { request } else payment
    val pending get()=request.isNotEmpty()

    val grants get()=listOf(grant).filter { it.isNotEmpty() }+extra
    val active get()=Exchange(request,payment,ack,receiver)
    val work get()=(if(payment.isNotEmpty()) listOf(active) else emptyList())+queued
    val availableSlot get()=queued.size<8 && !pending && !revoked && hold.isEmpty()
    // Invalidate the last clock before accepting a new one. A signed revocation is
    // binding even if the time sample is too late to establish a fresh anchor.
    fun beginRefresh(stamp:Checkpoint):PhoneState {
        if(!revoked && stamp.status!="REVOKED") return copy(clock=ClockAnchor())
        val retained=if(hold.isEmpty()) archived else (listOf(hold)+archived).take(50)
        return withGrants(emptyList()).copy(clock=ClockAnchor(),revoked=true,hold="",archived=retained,mobileProof="")
    }
    fun withGrants(values:List<String>):PhoneState {
        require(values.size<=PeerLimits.MAX_OPEN && values.distinctBy {it.split('.')[1]}.size==values.size)
        return copy(grant=values.firstOrNull().orEmpty(),extra=values.drop(1))
    }
    fun park():PhoneState {
        require(payment.isNotEmpty() && queued.size<8 && (!receiver || ack.isNotEmpty()))
        return copy(request="",payment="",ack="",receiver=false,queued=queued+active)
    }
    fun resume(id:String):PhoneState {
        require(!pending)
        val item=queued.single{it.id==id}
        return copy(request=item.request,payment=item.payment,ack=item.ack,receiver=item.receiver,queued=queued-item)
    }
    fun archive(now:Long):PhoneState {
        require(pending && receiver && payment.isEmpty() && ack.isEmpty())
        require(now>request.split('.')[3].toLong()+Proof.WINDOW)
        val line="Expired request · $purchase"
        return copy(request="",receiver=false,spent=spent+purchase,last=line,history=(listOf(line)+history).take(50),
            archived=(listOf(request)+archived).take(50))
    }
    fun focus(item:Exchange)=copy(request=item.request,payment=item.payment,ack=item.ack,receiver=item.receiver)
    fun applied(item:Exchange,done:PhoneState):PhoneState {
        require(item in work && !done.pending && item.id in done.spent)
        if(pending && purchase==item.id)return done
        return copy(queued=queued-item,spent=done.spent,last=done.last,history=done.history)
    }

    fun serialize():String=JSONObject().apply {
        put("mobileProof",mobileProof)
        put("acceptedGrants",JSONObject(acceptedGrants))
        put("queue",JSONArray().apply{queued.forEach{put(it.json())}})
        put("extra",JSONArray(extra));put("history",JSONArray(history));put("archived",JSONArray(archived))
        put("epoch",clock.epoch);put("elapsed",clock.elapsed);put("boot",clock.boot)
        put("revoked",revoked);put("keyName",keyName)
        put("device",device.toString());put("username",username);put("issuer",issuer);put("cert",cert)
        put("hold",hold);put("grant",grant);put("receiver",receiver);put("request",request)
        put("payment",payment);put("ack",ack);put("spent",spent.joinToString(","));put("last",last)
    }.toString()
    companion object {
        fun parse(version:Long,text:String):PhoneState=with(JSONObject(text)) {
            fun strings(name:String)=optJSONArray(name)?.let { a->List(a.length()){a.getString(it)} }.orEmpty()
            PhoneState(version,UUID.fromString(getString("device")),getString("username"),getString("issuer"),
                getString("cert"),getString("hold").takeUnless { proof ->
                    // An older snapshot kept the matching reservation after receiving its grant.
                    proof.isNotEmpty() && getString("grant").isNotEmpty() &&
                        proof.split('.')[1]==getString("grant").split('.')[1]
                }.orEmpty(),getString("grant"),getBoolean("receiver"),
                getString("request"),getString("payment"),getString("ack"),
                getString("spent").split(',').filter { it.isNotEmpty() }.toSet(),getString("last"),
                optJSONArray("queue")?.let { a->List(a.length()){Exchange.parse(a.getJSONObject(it))} }.orEmpty(),
                strings("extra"),strings("history"),ClockAnchor(optLong("epoch"),optLong("elapsed"),optInt("boot",-1)),
                optBoolean("revoked"),optString("keyName","relay.peer.signing.v1"),strings("archived"),
                optJSONObject("acceptedGrants")?.let { obj->obj.keys().asSequence().associateWith { obj.getLong(it) } }.orEmpty(),
                optString("mobileProof",""))
        }
    }

    fun receive(amount:Long,now:Long,signer:Signature):PhoneState {
        require(availableSlot && amount in 1..Proof.CAP)
        require(queued.filter{it.receiver}.sumOf{it.paise}+amount<=100000L)
        val body=if(mobileAccount) {
            Proof.verifyMobile(mobileProof,cert,root,now)
            Proof.mobileRequestBody(UUID.randomUUID(),amount,now,cert,mobileProof)
        } else Proof.requestBody(UUID.randomUUID(),amount,now,cert)
        val frame=Proof.sign(body,signer)
        require(Proof.request(frame,root,now).receiver().id()==device)
        return copy(receiver=true,request=frame)
    }
    fun reviewRequest(frame:String,now:Long,mobile:String=""):Proof.Request {
        require(availableSlot && grant.isNotEmpty())
        val invoice=Proof.request(frame,root,now)
        if(mobileAccount || mobile.isNotEmpty() || invoice.mobileProof().isNotEmpty()) {
            if(!invoice.matchesMobile(mobile)) throw RecipientMismatch()
        }
        val authorization=Proof.grant(selectGrant(invoice,now),root,now)
        require(invoice.purchase().toString() !in spent && queued.none { it.id==invoice.purchase().toString() } && invoice.receiver().id()!=device &&
            invoice.receiver().alias()!=username && authorization.device()==device && invoice.paise()<=authorization.limit())
        return invoice
    }
    private fun selectGrant(invoice:Proof.Request,now:Long):String {
        return requireNotNull(grants.mapNotNull { raw ->
            val g=runCatching{Proof.grant(raw,root,now)}.getOrNull() ?: return@mapNotNull null
            if(queued.any { !it.receiver && it.grantId==g.id().toString() }) return@mapNotNull null
            val limit=PeerLimits.spend(g,maxOf(now,invoice.issued()))
            if(limit>=invoice.paise() && g.device()==device) raw to limit else null
        }.minByOrNull{it.second}?.first)
    }
    fun pay(frame:String,now:Long,signer:Signature,mobile:String=""):PhoneState {
        val invoice=reviewRequest(frame,now,mobile)
        val selected=selectGrant(invoice,now)
        val signed=Proof.sign(Proof.paymentBody(frame,now,cert,selected),signer)
        require(Proof.payment(frame,signed,root,now).sender().id()==device)
        // Consume the authorization in the same encrypted write as the outgoing payment.
        return withGrants(grants-selected).copy(hold="",receiver=false,request=frame,payment=signed)
    }
    fun reviewPayment(frame:String,now:Long):Proof.Payment {
        require(!revoked && receiver && pending && payment.isEmpty() && purchase !in spent)
        require(Proof.request(request,root,now).receiver().id()==device)
        val payment=Proof.payment(request,frame,root,now)
        require(payment.request().paise()<=PeerLimits.spend(payment.grant(),now))
        val id=payment.grant().id().toString()
        require(id !in acceptedGrants && queued.none { it.grantId==id })
        return payment
    }
    fun accept(frame:String,now:Long,signer:Signature):PhoneState {
        val grant=reviewPayment(frame,now).grant()
        val seen=acceptedGrants.filterValues { it+120>now }
        require(seen.size<4096)
        val receipt=Proof.sign(Proof.receiptBody(frame,now),signer)
        Proof.receipt(request,frame,receipt,root,now)
        return copy(payment=frame,ack=receipt,acceptedGrants=seen+(grant.id().toString() to grant.expires()))
    }
    fun acknowledge(frame:String,now:Long):PhoneState {
        require(!receiver && pending && payment.isNotEmpty() && (ack.isEmpty()||ack==frame))
        require(Proof.receipt(request,payment,frame,root,now).sender().id()==device)
        return copy(ack=frame)
    }
    fun posted(result:JSONObject):PhoneState {
        require(pending && payment.isNotEmpty() && result.getString("purchase")==purchase &&
            result.getString("paymentHash")==Proof.hash(payment) && (ack.isEmpty()||ack==result.getString("receipt")))
        val received=result.getString("receipt")
        val record=UUID.fromString(result.getString("id"))
        Proof.recoverPosted(request,payment,received,root,record,UUID.fromString(purchase),
            result.getLong("paise"),result.getString("proof"))
        val line="Settled · $purchase\nJournal $record"
        return copy(request="",payment="",ack="",receiver=false,spent=spent+purchase,last=line,history=(listOf(line)+history).take(50))
    }
}
