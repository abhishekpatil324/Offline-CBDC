package dev.offlinecbdc.relay

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import dev.offlinecbdc.protocol.PeerProof
import java.io.File
import java.security.Signature
import java.util.UUID
import org.json.JSONObject

/** Test APK only. Fresh process for each stage, with no exported command receiver in the wallet. */
class VirtualRun:Instrumentation() {
    private lateinit var args:Bundle
    private lateinit var activity:PeerActivity
    private lateinit var wallet:PeerModel
    private val current get()=checkNotNull(wallet.state)
    private val imageFile get()=File(targetContext.filesDir,"handoff.png")
    private var phase="launch"

    override fun onCreate(arguments:Bundle) { args=arguments; start() }
    private fun main(block:()->Unit)=runOnMainSync { block() }
    private fun until(label:String,condition:()->Boolean) {
        phase=label.substringBefore(" ").take(18)
        val deadline=SystemClock.elapsedRealtime()+45000
        while(SystemClock.elapsedRealtime()<deadline) {
            var ready=false
            var declined=false
            // A cancellation may arrive between two reads. Sample the condition and
            // notice together on the UI thread, then evaluate that single observation.
            main {
                ready= !wallet.busy && condition()
                declined= !wallet.busy && wallet.notice.isNotBlank()
            }
            if(ready)return
            if(declined)error("Action declined")
            SystemClock.sleep(160)
        }
        error("Timed out")
    }
    private fun confirm(label:String,op:(Signature)->Unit,done:()->Boolean) {
        phase=label
        main { activity.authorize(label,op) }
        until(label,done)
    }
    private fun emit() {
        val data=QRCodeWriter().encode(current.outgoing,BarcodeFormat.QR_CODE,900,900)
        val pixels=IntArray(900*900){ if(data[it%900,it/900]) -16777216 else -1 }
        val image=Bitmap.createBitmap(pixels,900,900,Bitmap.Config.ARGB_8888)
        imageFile.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        image.recycle()
    }
    private fun scan(alter:Boolean=false) {
        phase="decode"
        val image=checkNotNull(BitmapFactory.decodeFile(imageFile.absolutePath))
        check(image.width==900 && image.height==900)
        val pixels=IntArray(900*900)
        image.getPixels(pixels,0,900,0,0,900,900)
        image.recycle()
        val bitmap=BinaryBitmap(HybridBinarizer(RGBLuminanceSource(900,900,pixels)))
        val wire=QRCodeReader().decode(bitmap,mapOf(DecodeHintType.PURE_BARCODE to true)).text
        val candidate=if(alter)wire.replace(".15075.",".15076.") else wire
        if(alter)check(wire!=candidate)
        main { wallet.read(candidate) }
    }
    private fun login() {
        val fresh=current.username.isEmpty()
        val password=checkNotNull(args.getString("password"))
        val mobile=args.getString("mobile")=="true"
        val identity=if(mobile)(7000000000L+(current.device.mostSignificantBits ushr 1)%3000000000L).toString()
            else "avd_"+current.device.toString().replace("-","")
        val expected=if(mobile && fresh) {
            // Use the same API as the website, then end that session before Android signs in.
            val api=PeerClient()
            check(api.call("mode").getString("mode")=="SIMULATION")
            val sender=args.getString("step")=="sender"
            val profile=api.call("mobile/register",JSONObject().put("mobile",identity).put("password",password)
                .put("name",if(sender)"Sim Sender" else "Sim Receiver"))
            api.session=profile.getString("token")
            if(sender) {
                api.call("mobile/transfers",JSONObject().put("purchase",UUID.randomUUID().toString())
                    .put("action","LOAD").put("source","AVAILABLE").put("paise",75000))
                check(api.call("mobile/state").getLong("offline")==75000L)
            }
            api.call("logout",JSONObject())
            profile.getString("alias")
        } else if(mobile)current.username else identity
        check(fresh || current.username==expected)
        main { wallet.login(identity,password,fresh && !mobile) }
        until("login"){wallet.connected && current.username==expected}
    }
    override fun onStart() {
        val result=Bundle()
        try {
            check(Build.VERSION.SDK_INT>=31 && Build.HARDWARE in setOf("ranchu","goldfish"))
            val step=checkNotNull(args.getString("step"))
            activity=startActivitySync(Intent(targetContext,PeerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PeerActivity
            main { wallet=ViewModelProvider(activity)[PeerModel::class.java] }
            until("restore"){wallet.state!=null}
            check(imageFile.parentFile?.isDirectory==true)
            when(step) {
                "sender","receiver" -> {
                    login()
                    check(wallet.fingerprint==args.getString("issuer"))
                    if(current.cert.isEmpty())confirm("Enroll virtual wallet",wallet::enroll){current.cert.isNotEmpty()}
                    if(step=="sender" && current.grants.isEmpty())confirm("Reserve 500 test rupees",{wallet.hold(it)}){current.grants.size==1}
                    if(step=="sender" && current.grants.size==1)confirm("Reserve 250 test rupees",{wallet.hold(it)}){current.grants.size==2}
                    check(wallet.balance==if(step=="sender")425000L else 500000L)
                    main { wallet.logout() }
                    until("logout"){!wallet.connected}
                }
                "park" -> {
                    check(current.ack.isNotEmpty())
                    main { wallet.park() }
                    until("parked"){!current.pending && current.queued.size==1}
                }
                "request","nextRequest" -> {
                    val amount=if(step=="request")15075L else 31025L
                    check(!current.pending)
                    confirm("Request "+rupees(amount),{wallet.request(amount,it)}){current.pending}
                    check(current.receiver && current.payment.isEmpty())
                    emit()
                }
                "altered" -> {
                    val before=current
                    scan(alter=true)
                    until("reject changed amount"){wallet.notice.startsWith("Invalid")}
                    check(current==before && wallet.review.isEmpty() && current.grants.size==2)
                }
                "cancel" -> {
                    val before=current
                    scan()
                    until("review original"){wallet.review.isNotEmpty()}
                    main { activity.authorize(wallet.review,wallet::authorize) }
                    until("prompt"){!activity.hasWindowFocus()}
                    main { activity.cancelSigning() }
                    until("cancelled"){wallet.notice.startsWith("Not signed")}
                    check(current==before && current.payment.isEmpty() && current.grants.size==2)
                }
                "pay","accept","nextPay","nextAccept" -> {
                    val second=step.startsWith("next")
                    val amount=if(second)31025L else 15075L
                    check(current.payment.isEmpty() && current.queued.size==if(second)1 else 0)
                    scan()
                    until("review"){wallet.review.isNotEmpty()}
                    check(wallet.review.endsWith(rupees(amount)))
                    confirm(wallet.review,wallet::authorize){current.payment.isNotEmpty()}
                    check(current.receiver==(step=="accept" || step=="nextAccept"))
                    check(current.active.paise==amount)
                    if(!current.receiver)check(current.grants.size==if(second)0 else 1)
                    if(second)check(current.work.map { it.grantId }.distinct().size==2)
                    emit()
                }
                "receipt" -> {
                    check(current.payment.isNotEmpty() && !current.receiver)
                    scan()
                    until("receipt"){current.ack.isNotEmpty()}
                }
                "resume" -> {
                    check(current.payment.isNotEmpty() && !current.receiver && current.ack.isEmpty())
                    emit()
                }
                "syncSender","syncReceiver" -> {
                    login()
                    check(current.work.size==2)
                    val latest=current.purchase
                    if(step=="syncSender")check(current.ack.isEmpty())
                    // Reconnect the receiver first. Settle the newest purchase first.
                    if(step=="syncReceiver"){
                        main { wallet.sync() }
                        until("first settlement"){current.work.size==1 && current.last.contains(latest)}
                    }
                    main { check(activity.moveTaskToBack(true)) }
                    until("background drain"){!activity.hasWindowFocus() && current.work.isEmpty()}
                    check(wallet.balance==if(step=="syncSender")453900L else 546100L)
                    val settled=current.history.filter { it.startsWith("Settled") }.distinct().sorted()
                    check(settled.size==2 && current.spent.size==2)
                    result.putString("journal",PeerProof.hash(settled.joinToString("|")))
                    main { wallet.logout() }
                    until("logout"){!wallet.connected}
                }
                else -> error("Unknown virtual test step")
            }
            if(current.pending)result.putString("purchase",PeerProof.hash(current.purchase))
            result.putString("passed",step)
            finish(Activity.RESULT_OK,result)
        }catch(e:Exception) {
            result.putString("phase",phase)
            result.putString("problem",e.javaClass.simpleName)
            if(::wallet.isInitialized)result.putString("notice",wallet.notice.take(100))
            finish(Activity.RESULT_CANCELED,result)
        }
    }
}
