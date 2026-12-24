package dev.offlinecbdc.relay

import java.net.URI
import java.net.URLDecoder

fun maskedAddress(address:String,mobile:Boolean):String? {
    if (mobile) {
        val digits=address.replace(" ","").replace("-","").removePrefix("+91")
        return if (digits.matches(Regex("[6-9][0-9]{9}"))) "Mobile •••• "+digits.takeLast(4) else null
    }
    return if (address.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{1,63}@[a-zA-Z0-9][a-zA-Z0-9.-]{1,31}")))
        address.take(2)+"•••@"+address.substringAfter('@') else null
}

fun upiQr(text:String):Pair<String,String?>? = runCatching {
    require(text.length<=2048 && text.startsWith("upi://pay?",true) && !text.contains('#'))
    val values=URI(text).rawQuery.split('&').map { entry ->
        entry.split("=",limit=2).map { URLDecoder.decode(it,"UTF-8") }
    }.groupBy({it[0]},{it.getOrElse(1){""}})
    require(listOf("am","cu","pa").all{ (values[it]?.size ?: 0)<=1 })
    require((values["cu"]?.first()?:"INR")=="INR")
    val address=values.getValue("pa").single()
    require(maskedAddress(address,false)!=null)
    val amount=values["am"]?.single()?.let {
        require(addressPaise(it)>0)
        it.toBigDecimal().stripTrailingZeros().toPlainString()
    }
    address to amount
}.getOrNull()

fun addressPaise(raw:String):Long =
    if (raw.matches(Regex("[0-9]{1,5}(\\.[0-9]{1,2})?"))) raw.toBigDecimal().movePointRight(2).longValueExact()
    else 0L
