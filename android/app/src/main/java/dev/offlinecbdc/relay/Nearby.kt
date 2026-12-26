package dev.offlinecbdc.relay

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.*
import androidx.annotation.RequiresApi
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.*

/** One foreground, user-selected BLE transfer per session. No names or amounts in advertisements. */
@RequiresApi(31)
@SuppressLint("MissingPermission") // Permission request and grant checks are in PeerActivity.
class Nearby(private val context:Context):Closeable {
    companion object {
        val permissions=arrayOf(Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE)
        val service=ParcelUuid.fromString("19edfa00-630f-4a7e-bb58-59c90b891606")
    }
    private val adapter=context.getSystemService(BluetoothManager::class.java).adapter
    private val main=Handler(Looper.getMainLooper())
    private val io=Executors.newSingleThreadExecutor()
    @Volatile private var current=0L
    private var gatt:BondedGatt?=null
    private var server:BluetoothServerSocket?=null
    @Volatile private var channel:BluetoothSocket?=null
    private var discovery:ScanCallback?=null
    private var beacon:AdvertiseCallback?=null
    private var onError:(String)->Unit={}
    private val timeout=Runnable { fail(current,"Nearby timed out. The original transfer is saved. Retry or scan the QR.") }

    @Synchronized fun stop() {
        current++
        gatt?.close();gatt=null
        main.removeCallbacks(timeout)
        runCatching { discovery?.let { adapter?.bluetoothLeScanner?.stopScan(it) } }
        runCatching { beacon?.let { adapter?.bluetoothLeAdvertiser?.stopAdvertising(it) } }
        runCatching { server?.close() }; runCatching { channel?.close() }
        discovery=null; beacon=null; server=null; channel=null
    }
    override fun close() { stop(); io.shutdownNow() }

    private fun fail(id:Long,reason:String) {
        main.post { if (id==current) { stop(); onError(reason) } }
    }
    private fun begin(error:(String)->Unit):Long {
        stop()
        onError=error
        check(adapter?.isEnabled==true)
        main.postDelayed(timeout,60000)
        return current
    }
    private fun work(id:Long,op:()->Unit) {
        io.execute {
            if(id!=current) return@execute
            try { op() }
            catch(_:Exception) { fail(id,"Bluetooth disconnected. Try again or use the same QR.") }
        }
    }
    fun paired():List<BluetoothDevice> = adapter?.bondedDevices.orEmpty()
        .filter { it.type!=BluetoothDevice.DEVICE_TYPE_LE }.sortedBy { it.address }

    fun label(device:BluetoothDevice):String {
        val name=device.name.orEmpty().filter { it.isLetterOrDigit() || it in " -_" }.take(32)
        return name.ifBlank { "Phone" }+" · "+device.address.takeLast(5)
    }

    fun lowEnergy(peer:BluetoothDevice,frame:String?,hint:String,error:(String)->Unit,done:(String?)->Unit) {
        val id=begin(error)
        val session=BondedGatt(context,peer,{fail(id,"Paired LE unavailable. Use Bluetooth Classic or the same QR.")}){
            if(id==current){stop();done(it)}
        }
        gatt=session
        if(frame==null)session.read(hint) else session.publish(frame)
    }

    // Secure RFCOMM for an explicitly chosen bond. Neither discovery nor a successful
    // socket connection authorizes a payment. Frame verification is common to all paths.
    fun pairedExchange(peer:BluetoothDevice,frame:String?,hint:String,error:(String)->Unit,done:(String?)->Unit) {
        val id=begin(error)
        require(peer in paired())
        if(frame!=null) {
            val listener=adapter.listenUsingRfcommWithServiceRecord("RELAY",service.uuid)
            server=listener
            work(id) {
                listener.accept(60000).use { socket ->
                    if(id!=current)return@use
                    require(socket.remoteDevice==peer && peer.bondState==BluetoothDevice.BOND_BONDED)
                    synchronized(this@Nearby) {
                        if(id!=current)return@use
                        channel=socket
                    }
                    Frame.writePaired(frame,socket.inputStream,socket.outputStream)
                    main.post { if(id==current){stop();done(null)} }
                }
            }
        } else {
            val socket=peer.createRfcommSocketToServiceRecord(service.uuid)
            channel=socket
            work(id) {
                socket.connect()
                require(peer.bondState==BluetoothDevice.BOND_BONDED)
                val wire=Frame.readPaired(socket.inputStream,socket.outputStream,hint)
                main.post { if(id==current){stop();done(wire)} }
            }
        }
    }

    fun share(frame:String,mobile:Boolean,error:(String)->Unit,done:()->Unit) {
        val id=begin(error)
        val advertiser=checkNotNull(adapter.bluetoothLeAdvertiser)
        val listener=adapter.listenUsingL2capChannel()
        server=listener
        val code=Frame.hint(frame,mobile).toByteArray(Charsets.US_ASCII)
        val info=ByteBuffer.allocate(2+code.size).putShort(listener.psm.toShort()).put(code).array()
        val callback=object:AdvertiseCallback(){
            override fun onStartFailure(errorCode:Int) { fail(id,"Advertising unavailable. Show the saved QR.") }
        }
        beacon=callback
        advertiser.startAdvertising(AdvertiseSettings.Builder().setConnectable(true)
            .setTimeout(60000).setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).build(),
            AdvertiseData.Builder().addServiceData(service,info).build(),callback)
        work(id) {
            listener.accept(60000).use { socket ->
                if(id!=current)return@use
                Frame.write(frame,socket.outputStream)
                main.post { if(id==current){stop();done()} }
            }
        }
    }

    fun read(code:String,mobile:Boolean,error:(String)->Unit,received:(String)->Unit) {
        require(code.length==5 || (mobile && code==Frame.MOBILE_REQUEST))
        val id=begin(error)
        val scanner=checkNotNull(adapter.bluetoothLeScanner)
        val callback=object:ScanCallback(){
            override fun onScanFailed(errorCode:Int) { fail(id,"Bluetooth scan failed. Try the QR.") }
            override fun onScanResult(type:Int,result:ScanResult) {
                if(id!=current || discovery!==this) return
                val bytes=result.scanRecord?.getServiceData(service)?:return
                if(bytes.size!=2+code.length || String(bytes,2,code.length,Charsets.US_ASCII)!=code)return
                discovery=null
                runCatching {
                    scanner.stopScan(this)
                    val socket=result.device.createL2capChannel(ByteBuffer.wrap(bytes).short.toInt() and 65535)
                    channel=socket
                    work(id) {
                        socket.connect()
                        val wire=Frame.read(socket.inputStream)
                        require(Frame.hint(wire,mobile)==code)
                        main.post { if (id==current) { stop();received(wire) } }
                    }
                }.onFailure { fail(id,"Secure Bluetooth unavailable. Use QR.") }
            }
        }
        discovery=callback
        scanner.startScan(callback)
    }
}
