package dev.offlinecbdc.relay

import dev.offlinecbdc.protocol.PeerProof as Proof
import org.json.JSONObject
import java.security.Signature
import java.util.UUID

/** One pending transaction. Its signed frames survive rotation, app death and transport changes. */
data class PhoneState(
    val version:Long=0, val device:UUID=UUID.randomUUID(), val username:String="", val issuer:String="",
    val cert:String="", val hold:String="", val grant:String="", val receiver:Boolean=false,
    val request:String="", val payment:String="", val ack:String="", val spent:Set<String> = emptySet(),
    val last:String=""
) {
    val root get()=Proof.key(issuer)
    val purchase get()=request.split('.')[1]
    val outgoing get()=if (receiver) ack.ifEmpty { request } else payment
    val pending get()=request.isNotEmpty()

    fun serialize():String=JSONObject().apply {
        put("device",device.toString());put("username",username);put("issuer",issuer);put("cert",cert)
        put("hold",hold);put("grant",grant);put("receiver",receiver);put("request",request)
        put("payment",payment);put("ack",ack);put("spent",spent.joinToString(","));put("last",last)
    }.toString()
    companion object {
        fun parse(version:Long,text:String):PhoneState=with(JSONObject(text)) {
            PhoneState(version,UUID.fromString(getString("device")),getString("username"),getString("issuer"),
                getString("cert"),getString("hold"),getString("grant"),getBoolean("receiver"),
                getString("request"),getString("payment"),getString("ack"),
                getString("spent").split(',').filter { it.isNotEmpty() }.toSet(),getString("last"))
        }
    }

    fun receive(amount:Long,now:Long,signer:Signature):PhoneState {
        require(!pending && amount in 1..Proof.CAP)
        val frame=Proof.sign(Proof.requestBody(UUID.randomUUID(),amount,now,cert),signer)
        require(Proof.request(frame,root,now).receiver().id()==device)
        return copy(receiver=true,request=frame)
    }
    fun reviewRequest(frame:String,now:Long):Proof.Request {
        require(!pending && grant.isNotEmpty())
        val invoice=Proof.request(frame,root,now)
        val authorization=Proof.grant(grant,root,now)
        require(invoice.purchase().toString() !in spent && invoice.receiver().id()!=device &&
            invoice.receiver().alias()!=username && authorization.device()==device && invoice.paise()<=authorization.limit())
        return invoice
    }
    fun pay(frame:String,now:Long,signer:Signature):PhoneState {
        reviewRequest(frame,now)
        val signed=Proof.sign(Proof.paymentBody(frame,now,cert,grant),signer)
        require(Proof.payment(frame,signed,root,now).sender().id()==device)
        // Consume the authorization in the same encrypted write as the outgoing payment.
        return copy(grant="",hold="",receiver=false,request=frame,payment=signed)
    }
    fun reviewPayment(frame:String,now:Long):Proof.Payment {
        require(receiver && pending && payment.isEmpty() && purchase !in spent)
        require(Proof.request(request,root,now).receiver().id()==device)
        return Proof.payment(request,frame,root,now)
    }
    fun accept(frame:String,now:Long,signer:Signature):PhoneState {
        reviewPayment(frame,now)
        val receipt=Proof.sign(Proof.receiptBody(frame,now),signer)
        Proof.receipt(request,frame,receipt,root,now)
        return copy(payment=frame,ack=receipt)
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
        // Historical receipt verification at its signed time supports recovery after certificate expiry.
        val p=Proof.receipt(request,payment,received,root,received.split('.')[2].toLong())
        require(p.request().paise()==result.getLong("paise"))
        val record=UUID.fromString(result.getString("id"))
        Proof.confirmPosted(result.getString("proof"),Proof.postedBody(record,UUID.fromString(purchase),
            p.request().paise(),Proof.hash(payment),received),root)
        return copy(request="",payment="",ack="",receiver=false,spent=spent+purchase,last="Settled · $purchase\nJournal $record")
    }
}
