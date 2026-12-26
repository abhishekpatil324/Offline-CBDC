package dev.offlinecbdc.relay

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.annotation.RequiresApi
import java.io.Closeable
import java.util.UUID

/** One selected, paired device. No number, amount or identity in the advertisement. */
@RequiresApi(31)
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION") // API 31 compatibility for characteristic reads and writes
class BondedGatt(private val context:Context,private val peer:BluetoothDevice,
    private val failed:()->Unit,private val delivered:(String?)->Unit):Closeable {
    private val serviceId=UUID.fromString("32b39c71-4a12-45d2-9bd1-72bb7c9c8611")
    private val dataId=UUID.fromString("32b39c72-4a12-45d2-9bd1-72bb7c9c8611")
    private val manager=context.getSystemService(BluetoothManager::class.java)
    private val main=Handler(Looper.getMainLooper())
    private var publisher:BluetoothGattServer?=null
    private var client:BluetoothGatt?=null
    private var stopped=false
    private val beacon=object:AdvertiseCallback(){
        override fun onStartFailure(errorCode:Int)=dispatch { failed() }
    }
    private fun dispatch(block:()->Unit){
        main.post { if(!stopped)try { block() } catch(_:Exception){ failed() } }
    }
    private fun authorized(device:BluetoothDevice)=device==peer && device.bondState==BluetoothDevice.BOND_BONDED
    override fun close(){
        stopped=true
        if(publisher!=null)runCatching{manager.adapter.bluetoothLeAdvertiser?.stopAdvertising(beacon)}
        runCatching{publisher?.close()}
        runCatching{client?.disconnect()}
        runCatching{client?.close()}
    }
    fun publish(wire:String){
        require(authorized(peer))
        val packets=GattFrames.blocks(wire)
        var next=0
        val callback=object:BluetoothGattServerCallback(){
            override fun onServiceAdded(status:Int,service:BluetoothGattService)=dispatch {
                check(status==BluetoothGatt.GATT_SUCCESS && service.uuid==serviceId)
                checkNotNull(manager.adapter.bluetoothLeAdvertiser).startAdvertising(
                    AdvertiseSettings.Builder().setConnectable(true).setTimeout(60000)
                        .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).build(),
                    AdvertiseData.Builder().addServiceUuid(ParcelUuid(serviceId)).build(),beacon)
            }
            override fun onCharacteristicReadRequest(device:BluetoothDevice,id:Int,offset:Int,
                    c:BluetoothGattCharacteristic)=dispatch {
                val server=checkNotNull(publisher)
                if(!authorized(device) || offset!=0 || c.uuid!=dataId || next>=packets.size){
                    server.sendResponse(device,id,BluetoothGatt.GATT_FAILURE,0,null)
                } else check(server.sendResponse(device,id,BluetoothGatt.GATT_SUCCESS,0,packets[next++]))
            }
            override fun onCharacteristicWriteRequest(device:BluetoothDevice,id:Int,c:BluetoothGattCharacteristic,
                    prepared:Boolean,respond:Boolean,offset:Int,value:ByteArray)=dispatch {
                val valid=authorized(device) && !prepared && respond && offset==0 && c.uuid==dataId &&
                    next==packets.size && value.contentEquals(GattFrames.echo(wire))
                if(respond)check(checkNotNull(publisher).sendResponse(device,id,
                    if(valid)BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE,0,null))
                if(valid)main.postDelayed({if(!stopped)delivered(null)},400)
            }
        }
        publisher=checkNotNull(manager.openGattServer(context,callback))
        val service=BluetoothGattService(serviceId,BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val c=BluetoothGattCharacteristic(dataId,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED_MITM or
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED_MITM)
        check(service.addCharacteristic(c) && publisher!!.addService(service))
    }
    fun read(hint:String){
        require(authorized(peer))
        val reader=GattFrames.Reader()
        var received:String?=null
        val callback=object:BluetoothGattCallback(){
            override fun onConnectionStateChange(g:BluetoothGatt,status:Int,newState:Int)=dispatch {
                check(status==BluetoothGatt.GATT_SUCCESS && newState==BluetoothProfile.STATE_CONNECTED &&
                    authorized(g.device) && g.discoverServices())
            }
            override fun onServicesDiscovered(g:BluetoothGatt,status:Int)=dispatch {
                check(status==BluetoothGatt.GATT_SUCCESS && authorized(g.device))
                check(g.readCharacteristic(checkNotNull(g.getService(serviceId)?.getCharacteristic(dataId))))
            }
            @Deprecated("Compat callback for API 31")
            override fun onCharacteristicRead(g:BluetoothGatt,c:BluetoothGattCharacteristic,status:Int){
                val bytes=c.value?.clone()
                dispatch {
                    check(status==BluetoothGatt.GATT_SUCCESS && authorized(g.device) && c.uuid==dataId)
                    val wire=reader.append(checkNotNull(bytes))
                    if(wire==null)check(g.readCharacteristic(c))
                    else {
                        require(Frame.hint(wire,true)==hint)
                        received=wire
                        c.writeType=BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        c.value=GattFrames.echo(wire)
                        check(g.writeCharacteristic(c))
                    }
                }
            }
            override fun onCharacteristicWrite(g:BluetoothGatt,c:BluetoothGattCharacteristic,status:Int)=dispatch {
                check(status==BluetoothGatt.GATT_SUCCESS && authorized(g.device) && c.uuid==dataId)
                delivered(checkNotNull(received))
            }
        }
        client=checkNotNull(peer.connectGatt(context,false,callback,BluetoothDevice.TRANSPORT_LE))
    }
}
