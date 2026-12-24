package my.foodify.app

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

@Serializable data class Dish(val id:String,val name:String,val detail:String,val price:Int,val sold:Boolean=false)
@Serializable data class Shop(val id:String,val name:String,val category:String,val area:String,val rating:String,
    val mins:Int,val fee:Int,val items:List<Dish>,val closed:Boolean=false)
@Serializable data class Order(val id:String,val shop:String,val status:String,val summary:String,val created:String,
    val qty:Map<String,Int>,val total:Int,val rating:Int,val pickup:Boolean)
@Serializable data class Bag(val id:String=UUID.randomUUID().toString(),val shop:String="",val name:String="",
    val phone:String="",val address:String="",val note:String="",val promo:String="",val total:Int=0,
    val qty:Map<String,Int> = emptyMap(),val pickup:Boolean=false)
@Serializable data class Local(val token:String=UUID.randomUUID().toString(),val bag:Bag=Bag(),val pending:Bag?=null,
    val saved:Set<String> = emptySet(),val orders:List<Order> = emptyList())

fun rm(n:Int)="RM %.2f".format(java.util.Locale.US,n/100.0)
private class Rejected(msg:String):Exception(msg)
class Store(app:Application):AndroidViewModel(app) {
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    private val prefs=app.getSharedPreferences("foodify",0)
    var local by mutableStateOf(prefs.getString("local",null)?.let { json.decodeFromString<Local>(it) } ?: Local())
        private set
    var shops by mutableStateOf(json.decodeFromString<List<Shop>>(prefs.getString("menu",null)
        ?: app.assets.open("menu.json").bufferedReader().use { it.readText() }))
    var page by mutableIntStateOf(0)
    var selected by mutableStateOf<String?>(null)
    var offline by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var revision=0
    var bag:Bag
        get()=local.bag
        set(value)=save(local.copy(bag=value))
    val shop get()=shops.find { it.id==bag.shop }
    val lines get()=shop?.items.orEmpty().filter { it.id in bag.qty }
    val count get()=bag.qty.values.sum()
    val subtotal get()=lines.sumOf { it.price*(bag.qty[it.id]?:0) }
    val fee get()=if(bag.pickup) 0 else shop?.fee?:0
    val discount get()=if(bag.promo=="FEAST5" && subtotal>=2500) 500 else 0
    val total get()=subtotal+fee-discount
    private fun save(l:Local){
        local=l
        prefs.edit().putString("local",json.encodeToString(l)).apply()
    }
    fun toggle(id:String){
        save(local.copy(saved=if(id in local.saved) local.saved-id else local.saved+id))
    }
    fun go(n:Int){
        selected=null
        page=n
    }
    fun change(s:Shop,i:Dish,d:Int){
        if(local.pending!=null) return go(2)
        if(count>0 && bag.shop!=s.id){
            error="Your bag is from another restaurant. Clear it first or finish checkout."
            return
        }
        val n=((bag.qty[i.id]?:0)+d).coerceAtMost(20)
        bag=bag.copy(shop=s.id,qty=if(n<=0) bag.qty-i.id else bag.qty+(i.id to n))
    }
    fun replace(o:Order?=null){
        if(local.pending==null) bag=Bag(shop=o?.shop?:"",qty=o?.qty.orEmpty(),pickup=bag.pickup,
            name=bag.name,phone=bag.phone,address=bag.address)
        go(2)
    }
    private suspend inline fun <reified T> request(path:String,body:String?=null):T=withContext(Dispatchers.IO){
        val c=URL("http://10.0.2.2:8787/$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout=4000
            c.readTimeout=8000
            c.setRequestProperty("Authorization","Bearer "+local.token)
            if(body!=null){
                c.doOutput=true
                c.setRequestProperty("Content-Type","application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            if(c.responseCode==400){
                val msg=c.errorStream.bufferedReader().use { it.readText() }
                throw Rejected(json.parseToJsonElement(msg).jsonObject.getValue("error").jsonPrimitive.content)
            }
            json.decodeFromString<T>(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }
    suspend fun refresh(){
        val start=++revision
        try {
            val menu=request<List<Shop>>("menu")
            if(start!=revision) return
            shops=menu
            prefs.edit().putString("menu",json.encodeToString(menu)).apply()
            val orders=request<List<Order>>("orders")
            if(start!=revision) return
            offline=false
            save(local.copy(orders=orders))
            if(!busy && orders.any { it.id==local.pending?.id }) finish()
        } catch(e:CancellationException){ throw e }
        catch(e:Exception){ if(start==revision) offline=true }
    }
    private fun finish(){
        save(local.copy(pending=null))
        replace()
        go(3)
    }
    fun send(o:Order?=null,rating:Int?=null){
        if(busy) return
        busy=true
        viewModelScope.launch {
            try {
                val result=if(o!=null){
                    val body=buildJsonObject {
                        put("id",o.id)
                        if(rating==null) put("status","Cancelled") else put("rating",rating)
                    }
                    request<Order>("update",body.toString())
                } else {
                    if(local.pending==null) save(local.copy(pending=bag.copy(total=total)))
                    request<Order>("orders",json.encodeToString(local.pending)).also { finish() }
                }
                revision++
                save(local.copy(orders=listOf(result)+local.orders.filter { it.id!=result.id }))
                offline=false
            } catch(e:Rejected){
                if(o==null) save(local.copy(pending=null))
                error=e.message
                refresh()
            } catch(e:CancellationException){ throw e }
            catch(e:Exception){
                offline=true
                error="Couldn’t confirm with Foodify. Reconnect and retry."
            } finally { busy=false }
        }
    }
}
