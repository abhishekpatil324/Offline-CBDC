package dev.offlinecbdc.relay

import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import dev.offlinecbdc.protocol.PeerProof as Proof
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.util.UUID

class TwoPhoneTest {
    private val now=1800000000L
    private fun keys()=KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val root=keys()
    private val sender=keys()
    private val receiver=keys()
    private fun signer(pair:KeyPair)=Signature.getInstance(Proof.ALGORITHM).apply { initSign(pair.private) }
    private fun issued(body:String)=Proof.sign(body,signer(root))
    private fun phone(alias:String,pair:KeyPair):PhoneState{
        val id=UUID.randomUUID()
        val cert=issued(Proof.certificateBody(Proof.Device(id,alias,pair.public,0),now+86400))
        return PhoneState(device=id,username=alias,cert=cert,issuer=Proof.encode(root.public.encoded))
    }
    private val payer=phone("sender",sender).let {
        it.copy(grant=issued(Proof.grantBody(UUID.randomUUID(),it.device,50000,now,now+86400)))
    }
    private val shop=phone("receiver",receiver)
    private val storage=javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun reboot(w:PhoneState)=SnapshotCipher.decrypt(storage,w.version,SnapshotCipher.encrypt(storage,w))

    @Test fun expiredUnansweredRequestCanBeArchivedButAcceptedEvidenceCannot() {
        val request=shop.receive(500,now,signer(receiver))
        assertThrows(IllegalArgumentException::class.java){request.archive(now+600)}
        val archived=reboot(request.archive(now+601))
        assertFalse(archived.pending)
        assertEquals(request.request,archived.archived.single())
        val paid=payer.pay(request.request,now,signer(sender))
        val accepted=request.accept(paid.payment,now,signer(receiver))
        assertThrows(IllegalArgumentException::class.java){accepted.archive(now+601)}
        assertThrows(IllegalArgumentException::class.java){paid.archive(now+601)}
    }

    @Test fun distinctOfflinePaymentsSurviveQueueReloadAndOutOfOrderRecovery() {
        val small=issued(Proof.grantBody(UUID.randomUUID(),payer.device,10000,now,now+86400))
        val ready=payer.withGrants(listOf(payer.grant,small))
        val a=shop.receive(8000,now,signer(receiver))
        val sentA=ready.pay(a.request,now,signer(sender))
        assertEquals(small.split('.')[1],sentA.active.grantId)
        val acceptedA=a.accept(sentA.payment,now,signer(receiver))
        val saved=reboot(sentA.park())
        assertThrows(IllegalArgumentException::class.java){saved.pay(a.request,now,signer(sender))}
        val restoredSmallOnly=reboot(saved.withGrants(listOf(small)))
        val another=acceptedA.park().receive(1000,now,signer(receiver))
        assertThrows(IllegalArgumentException::class.java){restoredSmallOnly.reviewRequest(another.request,now)}
        val b=acceptedA.park().receive(31000,now,signer(receiver))
        val sentB=saved.pay(b.request,now,signer(sender))
        val acceptedB=b.accept(sentB.payment,now,signer(receiver))
        val queue=reboot(sentB.park())
        assertTrue(queue.grants.isEmpty())
        assertEquals(2,queue.work.size)
        assertEquals(sentA.payment,queue.resume(a.purchase).payment)
        assertEquals(acceptedA.ack,acceptedB.park().resume(a.purchase).ack)
        assertEquals(acceptedB.ack,queue.resume(b.purchase).acknowledge(acceptedB.ack,now).ack)
        val item=queue.work.last()
        val done=queue.focus(item).copy(request="",payment="",spent=setOf(b.purchase))
        val restored=reboot(queue.applied(item,done))
        assertEquals(a.purchase,restored.work.single().id)
        assertTrue(b.purchase in restored.spent)
    }

    @Test fun reservationTimeoutKeepsOriginalProofWhileAnotherGrantIsReady() {
        val id=UUID.randomUUID()
        val proof=Proof.sign(Proof.reserveBody(id,payer.device,25000),signer(sender))
        val blocked=reboot(payer.copy(hold=proof))
        assertEquals(proof,blocked.hold)
        assertFalse(blocked.availableSlot)
        val request=shop.receive(1000,now,signer(receiver))
        assertThrows(IllegalArgumentException::class.java){blocked.pay(request.request,now,signer(sender))}
        val oldId=UUID.fromString(payer.grant.split('.')[1])
        val historical=Proof.sign(Proof.reserveBody(oldId,payer.device,50000),signer(sender))
        assertEquals(payer,reboot(payer.copy(hold=historical)))
    }

    @Test fun rejectClockAndStorageRollbackAndApplyAgingLimits() {
        val clock=ClockAnchor(now,120,2)
        assertEquals(now+1,clock.checked(now+1,121,2))
        assertThrows(ClockRejected::class.java){clock.checked(now+300,121,2)}
        assertThrows(ClockRejected::class.java){clock.checked(now,40,2)}
        assertThrows(ClockRejected::class.java){clock.checked(now,121,3)}
        assertThrows(ClockRejected::class.java){clock.checked(now+86400,86520,2)}
        assertThrows(IllegalStateException::class.java){SnapshotGuard.verify(2,3)}
        SnapshotGuard.verify(4,3)
        val invoice=shop.receive(30000,now+43200,signer(receiver))
        assertThrows(IllegalArgumentException::class.java){payer.pay(invoice.request,now+43200,signer(sender))}
        val one=shop.receive(10000,now+72000,signer(receiver))
        assertTrue(payer.pay(one.request,now+72000,signer(sender)).pending)
        assertThrows(IllegalArgumentException::class.java){payer.copy(revoked=true).pay(one.request,now+72000,signer(sender))}
    }

    @Test fun signedRevocationSurvivesInterruptedRefreshWithoutDestroyingPendingEvidence() {
        val request=shop.receive(500,now,signer(receiver))
        val pending=payer.pay(request.request,now,signer(sender)).park()
        val hold=Proof.sign(Proof.reserveBody(UUID.randomUUID(),payer.device,1000),signer(sender))
        val open=issued(Proof.grantBody(UUID.randomUUID(),payer.device,10000,now,now+86400))
        val ready=pending.copy(hold=hold,grant=open,clock=ClockAnchor(now,1,1))
        val blocked=reboot(ready.beginRefresh(Checkpoint(now-90,"REVOKED")))
        assertTrue(blocked.revoked)
        assertTrue(blocked.grants.isEmpty())
        assertEquals(listOf(hold),blocked.archived)
        assertEquals(pending.queued,blocked.queued)
        assertThrows(ClockRejected::class.java){blocked.clock.checked(now,1,1)}
        assertTrue(blocked.beginRefresh(Checkpoint(now,"CLOCK")).revoked)
        assertEquals(ClockAnchor(),ready.beginRefresh(Checkpoint(now,"UNKNOWN")).clock)
    }

    @Test fun missingSnapshotCannotResetAnExistingSigningIdentity() {
        SnapshotGuard.checkBootstrap(false,false,false,false)
        SnapshotGuard.checkBootstrap(false,true,false,true)
        for(initializing in listOf(true,false)) {
            assertThrows(IllegalStateException::class.java){SnapshotGuard.checkBootstrap(false,true,true,initializing)}
            assertThrows(IllegalStateException::class.java){SnapshotGuard.checkBootstrap(true,false,false,initializing)}
            assertThrows(IllegalStateException::class.java){SnapshotGuard.checkBootstrap(false,false,true,initializing)}
        }
        assertThrows(IllegalStateException::class.java){SnapshotGuard.checkBootstrap(false,true,false,false)}
    }

    @Test fun stricterLimitAppliesAcrossClockSkewButLateSyncKeepsSignedAcceptanceTime() {
        for((age,amount) in listOf(43200L to 25001L,72000L to 10001L)) {
            val edge=now+age
            val ahead=shop.receive(amount,edge,signer(receiver))
            assertThrows(IllegalArgumentException::class.java){ payer.reviewRequest(ahead.request,edge-1) }
            val skewed=Proof.sign(Proof.paymentBody(ahead.request,edge-1,payer.cert,payer.grant),signer(sender))
            assertThrows(IllegalArgumentException::class.java){ Proof.payment(ahead.request,skewed,shop.root,edge) }

            val invoice=shop.receive(amount,edge-2,signer(receiver))
            val sent=payer.pay(invoice.request,edge-1,signer(sender))
            assertThrows(IllegalArgumentException::class.java){invoice.reviewPayment(sent.payment,edge)}
            val late=Proof.sign(Proof.receiptBody(sent.payment,edge),signer(receiver))
            assertThrows(IllegalArgumentException::class.java){
                Proof.receipt(invoice.request,sent.payment,late,shop.root,edge+1)
            }
            val onTime=invoice.accept(sent.payment,edge-1,signer(receiver))
            assertEquals(amount,Proof.receipt(invoice.request,sent.payment,onTime.ack,shop.root,edge+900).request().paise())

            // A historical journal is recoverable only with its signed issuer confirmation.
            val purchase=UUID.fromString(sent.purchase)
            val journal=UUID.randomUUID()
            val confirmation=issued(Proof.postedBody(journal,purchase,amount,Proof.hash(sent.payment),late))
            Proof.recoverPosted(sent.request,sent.payment,late,shop.root,journal,purchase,amount,confirmation)
            assertThrows(IllegalArgumentException::class.java){
                Proof.recoverPosted(sent.request,sent.payment,late,shop.root,journal,purchase,amount+1,confirmation)
            }
        }
    }

    @Test fun credentialApprovalIsSingleUseAndBindsTheReview() {
        val original=ReviewState(10,"first","Pay seller · ₹11.00",25000,"issuer")
        for(changed in listOf(original.copy(revision=11),original.copy(wire="other"),
            original.copy(review="Pay other"),original.copy(limit=50000),original.copy(issuer="other"))) {
            val gate=Approval(original,10)
            assertFalse(gate.consume(changed,11))
            assertFalse(gate.consume(original,12))
        }
        val valid=Approval(original,10)
        assertTrue(valid.consume(original,11))
        assertFalse(valid.consume(original,12))
        assertFalse(Approval(original,10).consume(original,90010))
        assertFalse(Approval(original,10).consume(original,9))
        assertThrows(IllegalStateException::class.java){SnapshotGuard.verify(1,-1)}
        SnapshotGuard.verify(0,-1)
    }

    @Test fun sameReceiverBlocksCopiedAllowanceBeforeAndAfterReconciliation() {
        val first=shop.receive(500,now,signer(receiver))
        val payment=payer.pay(first.request,now,signer(sender))
        val accepted=reboot(first.accept(payment.payment,now,signer(receiver)))
        val id=UUID.randomUUID()
        val hash=Proof.hash(payment.payment)
        val posted=JSONObject().put("purchase",first.purchase).put("paise",500).put("paymentHash",hash)
            .put("id",id.toString()).put("receipt",accepted.ack)
            .put("proof",issued(Proof.postedBody(id,UUID.fromString(first.purchase),500,hash,accepted.ack)))
        for(saved in listOf(accepted.park(),accepted.posted(posted))) {
            val next=reboot(saved).receive(900,now+5,signer(receiver))
            val duplicate=payer.pay(next.request,now+6,signer(sender))
            assertThrows(IllegalArgumentException::class.java){next.reviewPayment(duplicate.payment,now+7)}
        }
    }

    @Test fun extendedDisconnectionUsesSignedClockAndAgingBoundaries() {
        val clock=ClockAnchor(now,100,7)
        for(age in listOf(0L,43199L,43200L,71999L,72000L,86399L)){
            val at=clock.checked(now+age,100+age,7)
            val max=when { age<43200 -> 50000L; age<72000 -> 25000L; else -> 10000L }
            val invoice=shop.receive(max,at,signer(receiver))
            val paid=reboot(payer).pay(invoice.request,at,signer(sender))
            assertEquals(max,invoice.accept(paid.payment,at,signer(receiver)).active.paise)
            if(max<50000) {
                val over=shop.receive(max+1,at,signer(receiver))
                assertThrows(IllegalArgumentException::class.java){payer.pay(over.request,at,signer(sender))}
            }
        }
        assertThrows(ClockRejected::class.java){clock.checked(now+86400,86500,7)}
    }

    @Test fun encryptedSnapshotRejectsModificationAndWrongRevision() {
        val data=SnapshotCipher.encrypt(storage,payer)
        assertFalse(data.contentEquals(SnapshotCipher.encrypt(storage,payer)))
        assertEquals(payer,SnapshotCipher.decrypt(storage,payer.version,data))
        assertThrows(GeneralSecurityException::class.java){ SnapshotCipher.decrypt(storage,payer.version+1,data) }
        data[14]=(data[14].toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java){ SnapshotCipher.decrypt(storage,payer.version,data) }
    }
    private fun nearby(frame:String):String {
        val out=ByteArrayOutputStream()
        Frame.write(frame,out)
        return Frame.read(ByteArrayInputStream(out.toByteArray()))
    }
    private fun qr(frame:String):String {
        val matrix=QRCodeWriter().encode(frame,BarcodeFormat.QR_CODE,900,900)
        val pixels=IntArray(900*900){if(matrix[it%900,it/900]) -16777216 else -1}
        val image=BinaryBitmap(HybridBinarizer(RGBLuminanceSource(900,900,pixels)))
        // This is an exact rendered square. Camera finder-pattern detection is a separate device check.
        return QRCodeReader().decode(image,mapOf(DecodeHintType.PURE_BARCODE to true)).text
    }

    @Test fun mobileNumberAndCertificateRequiredBeforeApprovalAndAtSigning(){
        val number="9876543210"
        val to=phone("m_"+"a".repeat(32),receiver)
        val proof=issued(Proof.mobileBody(to.cert,number,now))
        val invoice=reboot(to.copy(mobileProof=proof)).receive(15075,now,signer(receiver))
        val from=payer.copy(username="m_"+"b".repeat(32))
        assertThrows(IllegalArgumentException::class.java){to.receive(100,now,signer(receiver))}
        assertThrows(IllegalArgumentException::class.java){shop.copy(username=to.username,mobileProof=proof).receive(100,now,signer(receiver))}
        assertThrows(IllegalArgumentException::class.java){
            to.copy(mobileProof=Proof.sign(Proof.mobileBody(to.cert,number,now),signer(receiver))).receive(100,now,signer(receiver))
        }
        val stale=issued(Proof.mobileBody(to.cert,number,now-Proof.DAY+1))
        val expiring=to.copy(mobileProof=stale).receive(100,now,signer(receiver))
        assertThrows(IllegalArgumentException::class.java){from.reviewRequest(expiring.request,now+1,number)}
        val bare=Proof.sign(Proof.requestBody(UUID.fromString(invoice.purchase),15075,now,to.cert),signer(receiver))
        assertThrows(RecipientMismatch::class.java){from.reviewRequest(bare,now)}
        assertThrows(RecipientMismatch::class.java){from.reviewRequest(bare,now,number)}
        assertThrows(IllegalArgumentException::class.java){from.reviewRequest(invoice.request,now)}
        assertFalse(invoice.request.contains(number))
        assertTrue(from.reviewRequest(invoice.request,now,number).matchesMobile(number))
        assertThrows(RecipientMismatch::class.java){from.pay(invoice.request,now,signer(sender),"9876543211")}
        val review=ReviewState(1,invoice.request,"Pay",50000,from.issuer,number)
        assertFalse(Approval(review,10).consume(review.copy(recipient="9876543211"),11))
    }

    @Test fun mobileBluetoothToQrFallbackKeepsOnePurchaseAndOneGrant(){
        val number="9876543210"
        val to=phone("m_"+"a".repeat(32),receiver)
        val from=phone("m_"+"b".repeat(32),sender)
        val ready=from.withGrants(List(2){issued(Proof.grantBody(UUID.randomUUID(),from.device,25000,now,now+86400))})
        val invoice=to.copy(mobileProof=issued(Proof.mobileBody(to.cert,number,now))).receive(15075,now,signer(receiver))
        assertEquals(Frame.MOBILE_REQUEST,Frame.hint(invoice.request,true))
        val sent=reboot(ready.pay(nearby(invoice.request),now,signer(sender),number))
        assertEquals(Frame.replyHint(invoice.request),Frame.hint(sent.payment,true))
        assertEquals(nearby(sent.payment),qr(sent.payment))
        val accepted=reboot(invoice.accept(qr(sent.payment),now,signer(receiver)))
        assertEquals(Frame.replyHint(sent.payment),Frame.hint(accepted.ack,true))
        val parked=reboot(sent.park())
        assertEquals(1,parked.grants.size)
        assertThrows(IllegalArgumentException::class.java){parked.pay(qr(invoice.request),now,signer(sender),number)}
        assertThrows(IllegalArgumentException::class.java){accepted.accept(nearby(sent.payment),now,signer(receiver))}
        val restored=parked.resume(invoice.purchase).acknowledge(nearby(accepted.ack),now)
        assertEquals(restored,restored.acknowledge(qr(accepted.ack),now))
        assertEquals(invoice.purchase,restored.purchase)
    }

    @Test fun qrAndByteStreamSurviveRestartAndLostAcknowledgement(){
        val invoice=reboot(shop.receive(15075,now,signer(receiver)))
        val outgoing=reboot(payer.pay(qr(invoice.outgoing),now+10,signer(sender)))
        assertEquals("",outgoing.grant)
        assertThrows(IllegalArgumentException::class.java){ outgoing.pay(invoice.request,now+11,signer(sender)) }
        val accepted=reboot(invoice.accept(nearby(outgoing.outgoing),now+20,signer(receiver)))
        assertThrows(IllegalArgumentException::class.java){ accepted.accept(outgoing.payment,now+21,signer(receiver)) }
        assertEquals(outgoing.payment,qr(outgoing.outgoing))
        val recovered=outgoing.acknowledge(qr(accepted.outgoing),now+30)
        assertEquals(recovered,recovered.acknowledge(nearby(accepted.outgoing),now+35))
        assertEquals(invoice.purchase,recovered.purchase)
        val id=UUID.randomUUID()
        val hash=Proof.hash(outgoing.payment)
        val body=Proof.postedBody(id,UUID.fromString(invoice.purchase),15075,hash,accepted.ack)
        val reply=JSONObject().put("id",id.toString()).put("purchase",invoice.purchase).put("paise",15075)
            .put("paymentHash",hash).put("receipt",accepted.ack).put("proof",Proof.sign(body,signer(sender)))
        assertThrows(IllegalArgumentException::class.java){ outgoing.posted(reply) }
        reply.put("proof",issued(body))
        val done=reboot(outgoing.posted(reply))
        assertFalse(done.pending)
        assertEquals(done.last,recovered.posted(reply).last)
        assertEquals(done.last,accepted.posted(reply).last)
        val newGrant=issued(Proof.grantBody(UUID.randomUUID(),done.device,50000,now+40,now+86400))
        assertThrows(IllegalArgumentException::class.java){ done.copy(grant=newGrant).reviewRequest(invoice.request,now+45) }
    }

    @Test fun certificateAmountReceiptAndReceiverAreBound() {
        val request=shop.receive(50000,now,signer(receiver))
        val sent=payer.pay(request.request,now,signer(sender))
        val wrong=phone("wrong",keys())
        assertThrows(IllegalArgumentException::class.java){ wrong.copy(receiver=true,request=request.request).reviewPayment(sent.payment,now) }
        assertThrows(IllegalArgumentException::class.java){ payer.reviewRequest(request.request.replace(".50000.",".1."),now) }
        assertThrows(IllegalArgumentException::class.java){ payer.reviewRequest(request.request,now+601) }
        assertThrows(IllegalArgumentException::class.java){ sent.acknowledge(Proof.sign(Proof.receiptBody(sent.payment,now),signer(sender)),now) }
        assertThrows(IllegalArgumentException::class.java){ payer.copy(issuer=Proof.encode(keys().public.encoded)).reviewRequest(request.request,now) }
    }

    @Test fun lowEnergyFramingRejectsReorderingReplayAndLengthChanges(){
        val wire="R2."+"a".repeat(1397)
        val blocks=GattFrames.blocks(wire)
        assertTrue(blocks.all { it.size in 4..20 })
        val reader=GattFrames.Reader()
        assertEquals(wire,blocks.mapNotNull { reader.append(it) }.single())
        assertThrows(IllegalArgumentException::class.java){reader.append(blocks.first())}
        val other=GattFrames.Reader()
        assertThrows(IllegalArgumentException::class.java){other.append(blocks[1])}
        assertNull(other.append(blocks.first()))
        assertThrows(IllegalArgumentException::class.java){other.append(blocks.first())}
        assertThrows(IllegalArgumentException::class.java){other.append(blocks[1].clone().apply{this[2]=0})}
        assertThrows(IllegalArgumentException::class.java){other.append(blocks[1].copyOf(11))}
        assertEquals(20,GattFrames.echo(wire).size)
    }

    @Test fun pairedSocketWaitsForTheExactTransportEcho(){
        val wire=shop.receive(12000,now,signer(receiver)).let { payer.pay(it.request,now,signer(sender)).outgoing }
        val sent=ByteArrayOutputStream()
        val echo=ByteArrayOutputStream()
        Frame.write(wire,sent)
        assertEquals(wire,Frame.readPaired(ByteArrayInputStream(sent.toByteArray()),echo,Frame.hint(wire,true)))
        Frame.writePaired(wire,ByteArrayInputStream(echo.toByteArray()),ByteArrayOutputStream())
        assertThrows(EOFException::class.java){
            Frame.writePaired(wire,ByteArrayInputStream(ByteArray(42)),ByteArrayOutputStream())
        }
        assertThrows(IllegalArgumentException::class.java){
            Frame.writePaired(wire,ByteArrayInputStream(ByteArray(43)),ByteArrayOutputStream())
        }
    }

    @Test fun interruptedOrOversizedFramesAreRejected() {
        assertThrows(EOFException::class.java){Frame.read(ByteArrayInputStream(byteArrayOf(0,20,1)))}
        assertThrows(IllegalArgumentException::class.java){Frame.read(ByteArrayInputStream(byteArrayOf(7,1)))}
        assertThrows(IllegalArgumentException::class.java){Frame.validate("https://example.org")}
        assertEquals("sample@demo" to "23",upiQr("upi://pay?pa=sample%40demo&am=23.00"))
        assertEquals(1250L,addressPaise(upiQr("upi://pay?pa=sample%40demo&am=12.50")!!.second!!))
        assertNull(upiQr("upi://pay?pa=sample%40demo&pa=other@demo"))
        assertEquals("Mobile •••• 0001",maskedAddress("+91 9000000001",true))
    }

    @Test fun localTrustAndResponseBoundsFailClosed() {
        val client=PeerClient("")
        assertEquals("PHONE_TLS_NOT_PROVISIONED",assertThrows(Rejected::class.java){client.call("mode")}.code)
        assertThrows(IllegalArgumentException::class.java){client.call("//outside")}
        assertThrows(IllegalArgumentException::class.java){client.call("peer/../mode")}
        assertThrows(Rejected::class.java){client.boundedJson(ByteArrayInputStream(ByteArray(65537)))}
        val schedule=SyncSchedule()
        schedule.failed(javax.net.ssl.SSLHandshakeException("Untrusted certificate"))
        assertNull(schedule.delayMs)
    }

    @Test fun syncBacksOffOnTemporaryFailureAndStopsOnRejectedEvidence() {
        val retry=SyncSchedule()
        assertEquals(8000L,retry.delayMs)
        retry.failed(java.net.SocketTimeoutException())
        assertEquals(16000L,retry.delayMs)
        retry.failed(Rejected("NOT_SETTLED"))
        assertEquals(32000L,retry.delayMs)
        repeat(12){ retry.failed(IOException()) }
        assertEquals(120000L,retry.delayMs)
        for(e in listOf(Rejected("GRANT_ALREADY_SPENT"),Rejected("DEVICE_DENIED"),
            Rejected("SIGN_IN"),IllegalArgumentException("INVALID_PROOF"))) {
            retry.failed(e)
            assertNull(retry.delayMs)
            retry.reset()
            assertEquals(8000L,retry.delayMs)
        }
    }

    // Explicit opt-in. Requires the local signed simulation service and creates disposable test users.
    @Test fun loopbackTwoClientsEndToEnd() {
        org.junit.Assume.assumeTrue(java.lang.Boolean.getBoolean("relay.peerLab"))
        fun enroll(client:PeerClient,keys:KeyPair):PhoneState {
            assertEquals("SIMULATION",client.call("mode").getString("mode"))
            val alias=UUID.randomUUID().toString().replace("-","")
            client.session=client.call("register",JSONObject().put("username",alias)
                .put("password",UUID.randomUUID().toString())).getString("token")
            val issuer=client.call("peer/issuer").getString("issuer")
            val w=PhoneState(username=alias,issuer=issuer)
            val e=Proof.sign(Proof.enrollment(w.device,alias,Proof.encode(keys.public.encoded),issuer),signer(keys))
            val cert=client.call("peer/devices",JSONObject().put("proof",e)).getString("certificate")
            assertEquals(w.device,Proof.certificate(cert,w.root,java.time.Instant.now().epochSecond).id())
            return w.copy(cert=cert)
        }
        val a=PeerClient()
        val b=PeerClient()
        val one=enroll(a,sender)
        val two=enroll(b,receiver)
        assertEquals(one.issuer,two.issuer)
        assertEquals("CLOCK",a.checkpoint(one).status)
        val id=UUID.randomUUID()
        val proof=Proof.sign(Proof.reserveBody(id,one.device,50000),signer(sender))
        val grant=a.call("peer/holds",JSONObject().put("id",id.toString()).put("device",one.device.toString())
            .put("paise",50000).put("proof",proof)).getString("grant")
        val clock=java.time.Instant.now().epochSecond
        // No network calls between issuing a signed invoice and recovering its receipt.
        val request=two.receive(15075,clock,signer(receiver))
        val sent=reboot(one.copy(grant=grant).pay(qr(request.outgoing),clock,signer(sender)))
        val accepted=reboot(request.accept(nearby(sent.outgoing),clock,signer(receiver)))
        val recovered=sent.acknowledge(qr(accepted.outgoing),clock)
        assertEquals("NOT_SETTLED",assertThrows(Rejected::class.java){ a.reconcile(sent) }.code)
        assertEquals(50000L,a.call("peer/state").getLong("reserved"))
        assertEquals("OPEN",a.checkpoint(one,id.toString()).status)
        val restored=one.copy(grant=grant)
        val otherRequest=two.receive(7000,clock,signer(receiver))
        val competing=reboot(restored.pay(otherRequest.request,clock,signer(sender)).park())
        val unresolved=competing.queued.single()
        assertEquals("NOT_SETTLED",assertThrows(Rejected::class.java){a.reconcileStored(competing,unresolved)}.code)
        val first=b.reconcileStored(reboot(accepted.park()),accepted.active)
        assertEquals("SETTLED",a.checkpoint(one,id.toString()).status)
        val collision=assertThrows(Rejected::class.java){a.reconcileStored(competing,unresolved)}
        assertEquals("GRANT_ALREADY_SPENT",collision.code)
        val schedule=SyncSchedule()
        schedule.failed(collision)
        assertNull(schedule.delayMs)
        assertEquals(unresolved,reboot(competing).queued.single())
        assertFalse(unresolved.id in competing.spent)
        assertEquals("GRANT_INACTIVE",assertThrows(Rejected::class.java){
            a.call("peer/holds",JSONObject().put("id",id.toString()).put("device",one.device.toString())
                .put("paise",50000).put("proof",proof))
        }.code)
        // Retry a saved bundle after losing the first server response. No additional posting.
        assertEquals(first.last,b.reconcile(reboot(accepted)).last)
        assertEquals(first.last,a.reconcile(recovered).last)
        assertEquals(first.last,a.reconcile(sent).last)
        val senderBalance=a.call("peer/state")
        assertEquals(484925L,senderBalance.getLong("available"))
        assertEquals(0L,senderBalance.getLong("reserved"))
        val receiverBalance=b.call("peer/state")
        assertEquals(515075L,receiverBalance.getLong("available"))
        assertEquals(1,receiverBalance.getJSONArray("transfers").length())
        assertEquals(1,a.call("state").getJSONArray("peerDevices").length())
        a.call("logout",JSONObject());b.call("logout",JSONObject())
    }
}
