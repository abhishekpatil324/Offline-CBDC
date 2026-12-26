package dev.offlinecbdc.relay

import android.Manifest
import android.graphics.Bitmap
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.*
import android.view.WindowManager
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.offlinecbdc.protocol.PeerProof as Proof
import java.security.Signature
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive

@RequiresApi(30)
class PeerActivity:ComponentActivity() {
    private val vm:PeerModel by viewModels()
    private var radio:Nearby?=null
    private var radioStatus by mutableStateOf("")
    private var retryRadio:(()->Unit)?=null
    private var prompt:CancellationSignal?=null
    private var prompting by mutableStateOf(false)
    private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        val retry=retryRadio;retryRadio=null
        if(it.values.all { allowed -> allowed })retry?.invoke() else vm.notice="Bluetooth permission denied. Use the QR instead."
    }
    private val scanner=registerForActivityResult(ScanContract()){ result ->
        result.contents?.let { vm.read(it) }
    }

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xff135651),background=Color(0xfff6f6f2))) {
            Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) { Screen() }
        }}
    }
    private fun stopRadio(){ if(Build.VERSION.SDK_INT>=31) radio?.stop();radioStatus="" }
    override fun onStart(){super.onStart();vm.foreground()}
    override fun onStop(){
        stopRadio()
        if(!prompting && !isFinishing && !isChangingConfigurations)vm.background()
        super.onStop()
    }
    internal fun cancelSigning(){prompt?.cancel()}
    override fun onDestroy(){cancelSigning();if(Build.VERSION.SDK_INT>=31) radio?.close();super.onDestroy()}

    internal fun authorize(label:String,action:(Signature)->Unit) {
        if(vm.busy||prompting)return
        stopRadio()
        try {
            val approval=Approval(vm.reviewState(),SystemClock.elapsedRealtime())
            val operation=BiometricPrompt.CryptoObject(vm.prepareSignature())
            val dialog=BiometricPrompt.Builder(this).setTitle(label).setSubtitle("RELAY · Simulation only")
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL).build()
            val signal=CancellationSignal()
            prompt=signal;prompting=true
            dialog.authenticate(operation,signal,mainExecutor,object:BiometricPrompt.AuthenticationCallback(){
                override fun onAuthenticationError(code:Int,message:CharSequence) {
                    if(prompt!==signal)return
                    prompt=null
                    prompting=false
                    vm.notice="Not signed. $message"
                }
                override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult) {
                    if(prompt!==signal)return
                    prompt=null
                    prompting=false
                    if(isDestroyed || isFinishing)return
                    if(signal.isCanceled || vm.busy || result.cryptoObject?.signature!==operation.signature ||
                        !approval.consume(vm.reviewState(),SystemClock.elapsedRealtime())) {
                        vm.notice="Not signed. Review the transaction again."
                        return
                    }
                    action(requireNotNull(operation.signature))
                }
            })
        }catch(_:Exception){ prompting=false;vm.notice="Secure signing unavailable. Check the screen lock and device credentials." }
    }

    @RequiresApi(31)
    private fun nearby(frame:String?,code:String,choose:Boolean=true,peer:android.bluetooth.BluetoothDevice?=null,
                       lowEnergy:Boolean=false) {
        if(Nearby.permissions.any { checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }) {
            retryRadio={nearby(frame,code)}
            permission.launch(Nearby.permissions)
            return
        }
        try {
            val link=radio?:Nearby(this).also {radio=it}
            val failed:(String)->Unit={radioStatus="";vm.notice=it}
            val w=checkNotNull(vm.state)
            val mobile=if(w.pending) w.request.startsWith("R2.") else w.mobileAccount
            if(frame!=null)require(w.outgoing==frame)
            if(mobile && choose) {
                val devices=link.paired()
                if(devices.isNotEmpty()){
                    val options=devices.map { link.label(it)+" · Classic" }+
                        devices.map { link.label(it)+" · LE" }+"Search nearby with Bluetooth LE"
                    android.app.AlertDialog.Builder(this).setTitle("Choose the other phone")
                        .setItems(options.toTypedArray()){ _,i ->
                            if(vm.state?.version==w.version && !vm.busy && !prompting)
                                nearby(frame,code,false,(devices+devices).getOrNull(i),i>=devices.size)
                        }.setNegativeButton("Cancel",null).show()
                    return
                }
            }
            if(peer!=null) {
                require(mobile)
                radioStatus=if(frame==null)"Connecting to paired phone…" else "Waiting for paired phone…"
                val finish:(String?)->Unit={ wire ->
                    radioStatus=""
                    if(wire==null)vm.notice="Frame sent. Check the other phone for confirmation." else vm.read(wire)
                }
                if(lowEnergy) link.lowEnergy(peer,frame,code,failed,finish)
                else link.pairedExchange(peer,frame,code,failed,finish)
            } else if(frame!=null) {
                radioStatus=if(mobile)"Sharing nearby" else "Sharing · "+Proof.hash(frame).take(5)
                link.share(frame,mobile,failed) {radioStatus="";vm.notice="Frame sent. Check the other phone for confirmation."}
            }else{
                radioStatus=if(mobile)"Looking for a nearby wallet…" else "Listening for $code"
                link.read(code,mobile,failed){ radioStatus="";vm.read(it) }
            }
        } catch(_:Exception){ stopRadio();vm.notice="Turn on Bluetooth or use QR on this phone." }
    }

    @Composable private fun Screen(){
        val w=vm.state
        val scroll=rememberScrollState()
        val enabled=!vm.busy && !prompting && radioStatus.isEmpty()
        LaunchedEffect(w?.version,vm.review,vm.notice) { scroll.scrollTo(0) }
        if(vm.connected && !w?.work.isNullOrEmpty() && radioStatus.isEmpty() && !prompting) {
            LaunchedEffect(w?.version) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while(isActive) {
                        val wait=vm.retryDelay ?: break
                        delay(wait)
                        vm.retryIfIdle()
                        snapshotFlow { vm.busy }.first { !it }
                    }
                }
            }
        }
        Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(scroll).padding(20.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("RELAY    /    OFFLINE LAB",color=MaterialTheme.colorScheme.primary)
            Text("Two-phone transfer",style=MaterialTheme.typography.headlineMedium)
            Text("Simulation · Separate accounts. No real money.")
            if(vm.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(vm.notice.isNotEmpty())Text(vm.notice,color=MaterialTheme.colorScheme.error)
            if(w==null)return@Column
            if(radioStatus.isNotEmpty()) {
                Text(radioStatus)
                OutlinedButton({stopRadio()}){Text("Stop Bluetooth")}
            }
            if(w.username.isNotEmpty())Text(w.username+"   ·   "+(vm.balance?.let{"Last available "+rupees(it)}?:"Offline"))
            if(w.cert.isNotEmpty()){
                if(vm.review.isNotEmpty()) {
                    Text(vm.review,style=MaterialTheme.typography.titleLarge)
                    Text("Issuer signature verified. Offline acceptance remains provisional until sync.")
                    Button({authorize(vm.review,vm::authorize)},enabled=enabled){Text("Confirm and sign")}
                    TextButton(vm::dismissReview,enabled=enabled){Text("Cancel")}
                } else if(w.pending) {
                    val title=when {
                        w.receiver&&w.ack.isNotEmpty() -> "Receipt saved · Show sender"
                        w.receiver -> "Request · Show sender"
                        w.ack.isEmpty() -> "Signed payment · Show receiver"
                        else -> "Receipt verified · Sync pending"
                    }
                    Text(title,style=MaterialTheme.typography.titleMedium)
                    Text(rupees(w.request.split('.')[2].toLong())+" · "+w.purchase)
                    if(w.receiver||w.ack.isEmpty()){
                        QR(w.outgoing)
                        if(Build.VERSION.SDK_INT>=31) OutlinedButton({nearby(w.outgoing,"")},enabled=enabled){
                            Text(if(w.request.startsWith("R2."))"Share via Bluetooth" else "Share nearby · "+Proof.hash(w.outgoing).take(5))
                        }
                    }
                    if(w.ack.isEmpty()) Input(if(w.receiver)"payment" else "receipt",enabled)
                    if(w.receiver && w.payment.isEmpty()) {
                        val expires=w.request.split('.')[3].toLong()+Proof.WINDOW
                        Text("Request expires "+java.time.Instant.ofEpochSecond(expires))
                        TextButton(vm::archive,enabled=enabled){Text("Archive after expiry")}
                    }
                    if(w.payment.isNotEmpty()) {
                        OutlinedButton(vm::park,enabled=enabled){Text("Save pending and continue")}
                        Text("Pending until server confirmation. Keep this screen open and signed in for automatic sync over USB.")
                        if(vm.connected) Button(vm::sync,enabled=enabled){
                            Text(if(w.ack.isEmpty())"Check server for receipt" else "Sync this purchase")
                        }
                    }
                } else {
                    if(w.last.isNotEmpty())Text(w.last)
                    if(w.revoked) {
                        Text("Revoked. Sync pending evidence before enrolling a replacement.")
                        if(vm.connected && w.work.isEmpty()) Button(vm::replaceRevoked,enabled=enabled){
                            Text("Prepare replacement key")
                        }
                    }
                    for(item in w.queued) {
                        OutlinedButton({vm.resume(item.id)},enabled=enabled) {
                            Text((if(item.receiver)"Incoming " else "Outgoing ")+rupees(item.paise)+" · Resume "+item.id.take(8))
                        }
                    }
                    if(w.queued.size>=8)Text("Pending limit reached. Sync a payment to continue.")
                    if(w.grant.isNotEmpty() && w.availableSlot){
                        w.grants.forEach { token ->
                            val g=token.split('.')
                            val age=java.time.Instant.now().epochSecond-g[4].toLong()
                            val cap=if(age>=72000)10000L else if(age>=43200)25000L else Proof.CAP
                            Text("Up to "+rupees(minOf(g[3].toLong(),cap))+" · expires "+java.time.Instant.ofEpochSecond(g[5].toLong()))
                        }
                        if(w.mobileAccount) {
                            OutlinedTextField(vm.recipient,vm::enterRecipient,enabled=enabled,singleLine=true,
                                label={Text("Recipient mobile number")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),
                                isError=vm.recipient.isNotBlank() && !vm.validMobile)
                        }
                        Input("request",enabled && (!w.mobileAccount || vm.validMobile))
                    }
                    if(vm.connected && !w.revoked) {
                        if(w.hold.isNotEmpty()) Button({vm.hold(null)},enabled=enabled){Text("Retry original reservation")}
                        else if(vm.limit>0 && w.availableSlot) {
                            val label="Reserve "+rupees(vm.limit)+" offline"
                            Button({authorize(label){vm.hold(it)}},enabled=enabled){Text(label)}
                        } else Text("Reservations paused · "+vm.policy.replace('_',' ').lowercase())
                        TextButton({authorize("Renew this device certificate",vm::renew)},enabled=enabled){Text("Renew certificate")}
                    }
                    if(w.availableSlot) {
                        var amount by remember {mutableStateOf("150")}
                        val paise=runCatching {
                            if(amount.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,2})?"))) amount.toBigDecimal().movePointRight(2).longValueExact() else 0L
                        }.getOrDefault(0L)
                        OutlinedTextField(amount,{amount=it.take(6)},label={Text("Request ₹1 to ₹500")},
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
                        OutlinedButton({authorize("Request "+rupees(paise)){vm.request(paise,it)}},
                            enabled=enabled && paise in 100..Proof.CAP){Text("Receive · Create signed request")}
                    }
                }
            }
            if(vm.connected && w.cert.isEmpty()){
                Text("Compare the full issuer fingerprint with the computer before enrolling.")
                Text(vm.fingerprint,style=MaterialTheme.typography.titleMedium)
                if(vm.codeRequired) {
                    Text("Enter the six digits from the local test inbox. Code expires in five minutes.")
                    OutlinedTextField(vm.enrollmentCode,vm::enterCode,enabled=enabled,singleLine=true,
                        label={Text("Enrollment code")},visualTransformation=PasswordVisualTransformation(),
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword))
                }
                Button({authorize("Enroll this phone",vm::enroll)},enabled=enabled &&
                    (!vm.codeRequired || vm.enrollmentCode.length==6)){Text("Fingerprints match · Enroll")}
            }
            if(w.history.isNotEmpty()) {
                var show by remember {mutableStateOf(false)}
                TextButton({show=!show}){Text(if(show)"Hide history" else "Payment history")}
                if(show)w.history.forEach{ Text(it,style=MaterialTheme.typography.bodySmall) }
            }
            HorizontalDivider()
            if(!vm.connected){
                Text("Connect by USB for setup or sync. Use a disposable lab account.")
                val mobileAccount=w.mobileAccount
                var name by remember(w.username){mutableStateOf(if(mobileAccount)"" else w.username)}
                var password by remember {mutableStateOf("")}
                OutlinedTextField(name,{name=it.take(40)},enabled=w.username.isEmpty()||mobileAccount,
                    label={Text(if(mobileAccount)"Mobile number" else "Mobile number or lab username")},singleLine=true)
                val mobile=name.matches(Regex("[6-9][0-9]{9}"))
                if(mobile || mobileAccount) Text("Register and fund your offline wallet on the RELAY website.")
                OutlinedTextField(password,{password=it.take(64)},label={Text("Password · 12+ characters")},
                    singleLine=true,visualTransformation=PasswordVisualTransformation())
                val ready=enabled && (if(mobileAccount)mobile else name.matches(Regex("[a-z0-9_]{3,40}"))) && password.length>=12
                Row {
                    Button({vm.login(name,password,false);password=""},enabled=ready){Text("Sign in")}
                    if(w.username.isEmpty() && !mobile)TextButton({vm.login(name,password,true);password=""},enabled=ready){Text("Create account")}
                }
            }else Row {
                TextButton(vm::refresh,enabled=enabled){Text("Refresh balance")}
                TextButton(vm::logout,enabled=enabled){Text("End server session")}
            }
            Text("Device · "+w.device,style=MaterialTheme.typography.bodySmall)
        }
    }
    @Composable private fun Input(kind:String,enabled:Boolean){
        val w=checkNotNull(vm.state)
        val mobile=if(w.pending) w.request.startsWith("R2.") else w.mobileAccount
        if(Build.VERSION.SDK_INT>=31 && mobile){
            val hint=if(w.pending)Frame.replyHint(w.outgoing) else Frame.MOBILE_REQUEST
            Button({nearby(null,hint)},enabled=enabled){Text(if(w.pending)"Read $kind via Bluetooth" else "Find via Bluetooth")}
        }
        Button({scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
            .setOrientationLocked(false).setPrompt("Scan signed $kind"))},enabled=enabled){Text("Scan $kind QR")}
        if(Build.VERSION.SDK_INT>=31 && !mobile){
            var code by remember(kind){mutableStateOf("")}
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedTextField(code,{code=it.trim().take(5)},Modifier.weight(1f),singleLine=true,
                    label={Text("Nearby code")},keyboardOptions=KeyboardOptions(autoCorrectEnabled=false))
                TextButton({nearby(null,code)},enabled=enabled&&code.length==5){Text("Read nearby")}
            }
        }
    }
    @Composable private fun QR(value:String){
        val bitmap=remember(value) {
            val grid=QRCodeWriter().encode(value,BarcodeFormat.QR_CODE,900,900)
            val colors=IntArray(900*900){ if(grid[it%900,it/900]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
            Bitmap.createBitmap(colors,900,900,Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        Image(bitmap,"Signed transfer code",Modifier.fillMaxWidth().aspectRatio(1f),filterQuality=FilterQuality.None)
    }
}
