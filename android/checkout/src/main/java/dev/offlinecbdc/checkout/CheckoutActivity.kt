package dev.offlinecbdc.checkout

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.razorpay.Checkout
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.util.*

class CheckoutActivity : ComponentActivity(), PaymentResultWithDataListener {
    private val model: TestModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF135651), background = Color(0xFFF7F8F4),
                surface = Color.White, onSurface = Color(0xFF122D33)
            )) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    TestScreen(model) { item -> model.prepare(item, ::open) }
                }
            }
        }
    }

    private fun open(item: Purchase) {
        if (isFinishing || isDestroyed || !item.canOpen(model.publicKey)) return
        model.active = item
        try {
            val checkout = Checkout()
            checkout.setKeyID(model.publicKey)
            checkout.open(this, JSONObject().apply {
                put("name", "RELAY Test")
                put("description", "Test purchase · No real funds")
                put("currency", "INR")
                put("amount", item.paise)
                put("order_id", item.order)
                put("retry", JSONObject().put("enabled", false))
                put("theme", JSONObject().put("color", "#135651"))
            })
        } catch (_: Exception) {
            model.active = null
            model.message = "Unable to open checkout. Check the original order."
        }
    }

    override fun onPaymentSuccess(id: String?, data: PaymentData?) {
        model.complete(data?.orderId, id, data?.signature)
    }

    override fun onPaymentError(code: Int, description: String?, data: PaymentData?) {
        model.closed()
    }
}

class TestModel : ViewModel() {
    private var token = ""
    var publicKey by mutableStateOf("")
        private set
    var orders by mutableStateOf(emptyList<Purchase>())
        private set
    var message by mutableStateOf("")
    var active by mutableStateOf<Purchase?>(null)
    private var loading by mutableStateOf(false)
    val busy get() = loading || active != null

    private suspend fun api(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL("http://127.0.0.1:8080/api/$path").openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 4000
            connection.readTimeout = 24000
            if (token.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if (connection.responseCode == 401) throw Expired()
            check(connection.responseCode == 200)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    private class Expired : Exception()

    private fun runRequest(action: suspend () -> Unit) {
        if (busy) return
        loading = true
        message = ""
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Expired) {
                logout()
                message = "Check your test account and sign in again."
            }
            catch (_: Exception) {
                message = "Could not confirm status. Check the USB connection and refresh the original order."
            }
            finally { loading = false }
        }
    }

    private suspend fun load() {
        val result = api("checkout")
        val items = result.getJSONArray("orders")
        val key = result.getString("keyId")
        check(key.matches(Regex("rzp_test_[a-zA-Z0-9]+")))
        orders = List(items.length()) {
            val item = items.getJSONObject(it)
            Purchase(UUID.fromString(item.getString("purchase")), item.optString("orderId", ""),
                item.getLong("paise"), item.getString("state"))
        }
        publicKey = key
    }

    fun login(name: String, password: String) = runRequest {
        if (api("mode").getString("mode") != "RAZORPAY_TEST") {
            message = "Start RELAY in Razorpay Test Mode first."
            return@runRequest
        }
        token = api("login", JSONObject().put("username", name).put("password", password)).getString("token")
        load()
    }

    fun logout() {
        publicKey = ""
        orders = emptyList()
        token = ""
        message = ""
    }

    fun refresh(item: Purchase? = null) = runRequest {
        if (item != null) api("checkout/${item.purchase}/refresh", JSONObject())
        load()
    }

    // A different device may already have paid this order.
    fun prepare(item: Purchase, open: (Purchase) -> Unit) = runRequest {
        api("checkout/${item.purchase}/refresh", JSONObject())
        load()
        val fresh = orders.singleOrNull { it.purchase == item.purchase }
        if (fresh == item && fresh.canOpen(publicKey)) open(fresh)
        else message = "The order changed. Review the latest status."
    }

    fun closed() {
        val item = active
        active = null
        refresh(item)
    }

    fun complete(order: String?, id: String?, signature: String?) {
        val item = active
        active = null
        if (item == null || !item.accepts(order, id, signature)) {
            message = "Unconfirmed response. Refresh the original order."
            return
        }
        runRequest {
            api("checkout/${item.purchase}/verify", JSONObject().put("paymentId", id).put("signature", signature))
            load()
        }
    }
}

@Composable
private fun TestScreen(model: TestModel, open: (Purchase) -> Unit) {
    val money = remember { NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-IN")) }
    Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("RELAY   /   RAZORPAY TEST", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Text("Merchant checkout", style = MaterialTheme.typography.headlineLarge)
        Text("Test orders only. Use fictional details. No money moves.")
        if (model.message.isNotBlank()) Text(model.message, color = MaterialTheme.colorScheme.error)
        if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (model.publicKey.isEmpty()) {
            var name by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Test username") })
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Password") }, visualTransformation = PasswordVisualTransformation())
            Button({ model.login(name, password); password = "" }, Modifier.fillMaxWidth(),
                enabled = !model.busy && name.isNotBlank() && password.isNotEmpty()) { Text("Sign in") }
        } else {
            Row {
                OutlinedButton({ model.refresh() }, enabled = !model.busy) { Text("Load orders") }
                TextButton(model::logout, enabled = !model.busy) { Text("Sign out") }
            }
            if (model.orders.isEmpty()) Text("Create an order in RELAY Operations, then load orders.")
            model.orders.forEach { item ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(money.format(item.paise.toBigDecimal().movePointLeft(2)), style = MaterialTheme.typography.headlineMedium)
                        Text(item.state.replace('_', ' '), color = MaterialTheme.colorScheme.primary)
                        Text(item.purchase.toString(), style = MaterialTheme.typography.labelMedium)
                        if (item.canOpen(model.publicKey)) Button({ open(item) }, enabled = !model.busy) {
                            Text("Pay in Test Mode")
                        }
                        TextButton({ model.refresh(item) }, enabled = !model.busy) { Text("Check status") }
                    }
                }
            }
        }
    }
}
