package dev.offlinecbdc.relay

import android.app.Application
import android.os.Bundle
import android.os.Build
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.platform.LocalContext
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.graphics.ColorFilter
import java.text.NumberFormat
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

private val ink = Color(0xff0c1b36)
private val slate = Color(0xff52627a)
private val blue = Color(0xff1a3e65)
private val red = Color(0xffce361c)
private val paper = Color(0xfff6f6f2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = red, background = paper, onBackground = ink, onSurface = ink)) {
                Surface(Modifier.fillMaxSize(), color = paper) { WalletScreen() }
            }
        }
    }
}

// Stores synthetic state only. No keys, user accounts or real payments.
class LabRepository(app: Application) {
    private val store = app.getSharedPreferences("simulation", 0)
    fun load() = Wallet(store.getLong("available",500_000), store.getLong("reserved",0),
        store.getLong("collected",0), Phase.valueOf(store.getString("phase","AVAILABLE")!!),
        store.getString("id","")!!, store.getLong("amount",0),
        Channel.valueOf(store.getString("channel","ONLINE")!!), store.getString("merchant","")!!)
    fun save(w: Wallet) = store.edit().putString("id",w.purchase).putString("phase",w.phase.name)
        .putLong("available",w.available).putLong("reserved",w.reserved).putLong("amount",w.amount)
        .putLong("collected",w.collected).putString("channel",w.channel.name).commit()
}

class LabModel(app: Application) : AndroidViewModel(app) {
    private val repo = LabRepository(app)
    val state = MutableStateFlow(repo.load())
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    fun change(next: Wallet) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { repo.save(next) }
            if (saved) {
                message = if (next == state.value) "Already settled. No additional debit." else ""
                state.value = next
            } else message = "Storage unavailable. Action not confirmed."
            busy = false
        }
    }
}


private fun money(n: Long): String {
    val rupees = NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN")).format(n / 100)
    return "₹" + rupees + "." + (n % 100).toString().padStart(2, '0')
}

@Composable
private fun WalletCard(w: Wallet, hidden: Boolean, onToggle: () -> Unit) {
    var tilt by remember { mutableFloatStateOf(0f) }
    val swivel by animateFloatAsState(tilt, label = "Wallet tilt")
    Box(Modifier.fillMaxWidth().aspectRatio(1000f / 560)
        .graphicsLayer { rotationY = swivel; cameraDistance = 14 * density }
        .pointerInput(Unit) {
            detectDragGestures(onDragEnd = { tilt = 0f }, onDragCancel = { tilt = 0f }) {
                _, distance -> tilt = (tilt + distance.x / 12).coerceIn(-12f,12f)
            }
        }.clip(RoundedCornerShape(18.dp))
        .clickable(onClickLabel = if (hidden) "Reveal balances" else "Hide balances", onClick = onToggle)) {
        Image(painterResource(R.drawable.mountain_pass), contentDescription = null,
            modifier = Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.relay_mark), contentDescription = null,
                    modifier = Modifier.size(24.dp).graphicsLayer { scaleX = 1.9f; scaleY = 1.9f },
                    colorFilter = ColorFilter.tint(Color.White))
                Text(" RELAY", color = Color.White, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Black)
            }
            Column {
                Text("Available balance", color = Color.White, fontSize = 13.sp)
                Text(if (hidden) "₹ ••••••" else money(w.available), color = Color.White,
                    fontSize = 29.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
            }
            Text(if (hidden) "Tap to reveal" else "Tap to hide", color = Color.White, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Action(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled,
        shape = RoundedCornerShape(12.dp)) { Text(text, fontWeight = FontWeight.Bold) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WalletScreen(vm: LabModel = viewModel()) {
    val w by vm.state.collectAsState()
    var hidden by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("150") }
    var address by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("") }
    val context=LocalContext.current
    val scan=rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { text ->
            val payee=upiQr(text)
            if(payee==null) vm.message="Choose a valid INR payment QR."
            else {
                method="Scan & Pay"; address=payee.first
                payee.second?.let { input=it }
                vm.message=""
            }
        }
    }
    var channel by rememberSaveable { mutableStateOf(Channel.ONLINE) }
    var interrupt by rememberSaveable { mutableStateOf(false) }
    var receiptClosed by rememberSaveable(w.purchase) { mutableStateOf(false) }
    val scroller = rememberScrollState()
    LaunchedEffect(w.purchase, w.phase) { scroller.scrollTo(0) }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(scroller)
        .padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.relay_mark),contentDescription = null,
                    modifier = Modifier.size(34.dp).graphicsLayer { scaleX = 1.9f; scaleY = 1.9f })
                Text(" RELAY", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Black,
                    fontStyle = FontStyle.Italic, letterSpacing = (-1).sp)
            }
            Text("Demo mode", Modifier.background(Color(0xfffbefcf),RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp), color = Color(0xff725220), fontSize = 13.sp)
        }
        WalletCard(w, hidden) { hidden = !hidden }
        if (Build.VERSION.SDK_INT >= 30) OutlinedButton(
            { context.startActivity(Intent(context,PeerActivity::class.java)) },Modifier.fillMaxWidth()
        ) { Text("Two-phone transfer · Offline lab") }
        if (!hidden) Text("Reserved  " + money(w.reserved) + "    ·    Collected  " + money(w.collected),
            color = slate, fontSize = 13.sp)
        Surface(color = Color.White, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (w.phase == Phase.AVAILABLE || (w.phase == Phase.SETTLED && receiptClosed)) {
                    Text("Send money", fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
                    Text("Send to", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Scan & Pay","Mobile Number","UPI ID").forEach { name ->
                            FilterChip(method == name, {
                                address=""; method=name
                                if(name=="Scan & Pay") scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    .setBeepEnabled(false).setOrientationLocked(false).setPrompt("Scan a UPI QR · Demo only"))
                            }, { Text(name) })
                        }
                    }
                    val mobile=method=="Mobile Number"
                    val merchant=maskedAddress(address,mobile)
                    if(method.isNotEmpty() && method!="Scan & Pay") OutlinedTextField(address,{address=it.take(97).trim()},
                        label={Text(method)},modifier=Modifier.fillMaxWidth(),singleLine=true,
                        keyboardOptions=KeyboardOptions(keyboardType=if(mobile) KeyboardType.Phone else KeyboardType.Email))
                    if(address.isNotEmpty()) Text(if(merchant==null) "Check the format." else
                        "Unverified · "+if(hidden)merchant else address,color=slate)
                    val paise = addressPaise(input)
                    val cap = if (channel == Channel.ONLINE) w.available else minOf(50_000L,w.available)
                    OutlinedTextField(input, { input = it.take(8) },
                        label = { Text("Amount in rupees") }, prefix = { Text("₹ ") },
                        singleLine = true, isError = paise > cap, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    if (paise > cap) Text("Maximum " + money(cap),color = red)
                    Text("Payment method", fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Channel.entries.forEach { via ->
                            FilterChip(channel == via, { channel = via }, { Text(via.label) })
                        }
                    }
                    if (channel != Channel.ONLINE) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(interrupt, { interrupt = it })
                            Text("Simulate a lost receipt")
                        }
                    }
                    Action("Send " + money(paise), !vm.busy && merchant!=null && paise in 1..cap) {
                        vm.change(w.send(paise, requireNotNull(merchant), channel, interrupt && channel != Channel.ONLINE))
                        address=""
                        interrupt = false
                    }
                } else {
                    val title = when (w.phase) {
                        Phase.UNCERTAIN -> "Receipt missing"
                        Phase.ACKNOWLEDGED -> "Settlement pending"
                        Phase.RESERVED -> "Funds reserved"
                        else -> "Payment settled"
                    }
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                    Text(w.recipient + " · " + if (hidden) "••••" else money(w.amount))
                    Text(w.channel.label + " · Purchase " + w.purchase.take(8), color = slate)
                    when (w.phase) {
                        Phase.RESERVED -> Action("Simulate lost receipt",!vm.busy) { vm.change(w.acceptWithoutAck()) }
                        Phase.UNCERTAIN -> {
                            Text("Funds are held. Recover this purchase without paying again.",color = blue)
                            Action("Recover via " + if(w.channel == Channel.BLE) "QR" else "Bluetooth",!vm.busy) {
                                vm.change(w.recover(w.purchase))
                            }
                        }
                        Phase.SETTLED -> {
                            Action("Done",!vm.busy) { receiptClosed = true; vm.message = "" }
                            if (w.channel != Channel.ONLINE)
                                TextButton({ vm.change(w.sync(w.purchase)) },enabled = !vm.busy) { Text("Retry sync") }
                        }
                        else -> Unit
                    }
                    if (w.phase == Phase.UNCERTAIN || w.phase == Phase.ACKNOWLEDGED)
                        OutlinedButton({ vm.change(w.sync(w.purchase)) },enabled = !vm.busy) { Text("Reconnect merchant and settle") }
                }
                if (vm.message.isNotEmpty()) Text(vm.message, color = blue)
            }
        }
        Text("Demo wallet only. For signed device exchange, open the offline lab. No live funds.", color = slate, fontSize = 13.sp)
    }
}
