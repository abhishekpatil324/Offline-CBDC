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
            main { ready= !wallet.busy && condition() }
            if(ready)return
            if(!wallet.busy && wallet.notice.isNotBlank())error("Action declined")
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
        val alias="avd_"+current.device.toString().replace("-","")
        val fresh=current.username.isEmpty()
        check(fresh || current.username==alias)
        val password=checkNotNull(args.getString("password"))
        main { wallet.login(alias,password,fresh) }
        until("login"){wallet.connected && current.username==alias}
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
                    check(wallet.balance==if(step=="sender")450000L else 500000L)
                    main { wallet.logout() }
                    until("logout"){!wallet.connected}
                }
                "request" -> {
                    if(!current.pending)confirm("Request 150.75 test rupees",{wallet.request(15075,it)}){current.pending}
                    check(current.receiver && current.payment.isEmpty())
                    emit()
                }
                "altered" -> {
                    val before=current
                    scan(alter=true)
                    until("reject changed amount"){wallet.notice.startsWith("Invalid")}
                    check(current==before && wallet.review.isEmpty() && current.grants.size==1)
                }
                "cancel" -> {
                    val before=current
                    scan()
                    until("review original"){wallet.review.isNotEmpty()}
                    main { activity.authorize(wallet.review,wallet::authorize) }
                    until("prompt"){!activity.hasWindowFocus()}
                    main { activity.cancelSigning() }
                    until("cancelled"){wallet.notice.startsWith("Not signed")}
                    check(current==before && current.payment.isEmpty() && current.grants.size==1)
                }
                "pay","accept" -> {
                    if(current.payment.isEmpty()){
                        scan()
                        until("review"){wallet.review.isNotEmpty()}
                        check(wallet.review.endsWith("150.75"))
                        confirm(wallet.review,wallet::authorize){current.payment.isNotEmpty()}
                    }
                    check(current.receiver==(step=="accept"))
                    check(current.active.paise==15075L)
                    if(step=="pay")check(current.grants.isEmpty())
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
                    if(current.pending)main{wallet.sync()}
                    until("settlement"){!current.pending && current.last.startsWith("Settled")}
                    check(wallet.balance==if(step=="syncSender")484925L else 515075L)
                    result.putString("journal",PeerProof.hash(current.last))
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
