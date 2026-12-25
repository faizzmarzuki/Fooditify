package my.foodify.app

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import my.foodify.core.*
import java.util.UUID

@Serializable data class Bag(val id:String=UUID.randomUUID().toString(),val shop:String="",val name:String="",
    val phone:String="",val address:String="",val note:String="",val promo:String="",val total:Int=0,
    /** How many of each line. A line is a dish, or a customised one described in picks. */
    val qty:Map<String,Int> = emptyMap(),val picks:Map<String,Pick> = emptyMap(),val pickup:Boolean=false,
    /** Where the customer put the pin, and the address it was for. */
    val to:List<Double>?=null,val pinned:String="")
class Line(val key:String,val pick:Pick,val dish:Dish,val n:Int,val unit:Int)
/** The dish open on the sheet, and the bag line being changed, if any. */
data class Choosing(val shop:String,val dish:String,val line:String?=null)
@Serializable data class Local(val token:String=UUID.randomUUID().toString(),val bag:Bag=Bag(),val pending:Bag?=null,
    val saved:Set<String> = emptySet(),val orders:List<Order> = emptyList())

class Store(app:Application):AndroidViewModel(app) {
    val api:Api=Api { local.token }
    private val json:Json get()=api.json
    private val prefs=app.getSharedPreferences("foodify",0)
    var local by mutableStateOf(prefs.getString("local",null)?.let { json.decodeFromString<Local>(it) } ?: Local())
        private set
    private var menu by mutableStateOf(json.decodeFromString<List<Shop>>(prefs.getString("menu",null)
        ?: app.assets.open("menu.json").bufferedReader().use { it.readText() }))
    /** With each fee worked out for the customer's door, once they have set it. */
    val shops by derivedStateOf { home?.let { door-> menu.map { it.to(door) } }?:menu }
    var page by mutableIntStateOf(0)
    var selected by mutableStateOf<String?>(null)
    /** The order open on the tracking screen. */
    var tracking by mutableStateOf<String?>(null)
    /** Whether the map for placing the pin is open. */
    var placing by mutableStateOf(false)
        private set
    var offline by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var revision=0
    private var seen=""
    var bag:Bag
        get()=local.bag
        set(value)=save(local.copy(bag=value))
    val shop get()=shops.find { it.id==bag.shop }
    val lines get()=shop?.items.orEmpty().flatMap { d->
        bag.qty.keys.map { it to (bag.picks[it]?:Pick(it)) }.filter { it.second.dish==d.id }.sortedBy { it.first }
            .mapNotNull { (key,p)-> d.unit(p)?.let { Line(key,p,d,bag.qty.getValue(key),it) } }
    }
    var choosing by mutableStateOf<Choosing?>(null)
    val count get()=bag.qty.values.sum()
    val subtotal get()=lines.sumOf { it.unit*it.n }
    val fee get()=shop?.takeIf { !bag.pickup && !it.tooFar }?.fee?:0
    /** Food FEAST5 needs, in sen. The server checks the same amount. */
    val feast=5000
    val discount get()=if(bag.promo=="FEAST5" && subtotal>=feast) 500 else 0
    val total get()=subtotal+fee-discount
    /** The customer's door. A new address needs a new look at the pin. */
    val home get()=bag.to?.takeIf { bag.pinned==bag.address.trim() }
    private fun save(l:Local){
        local=l
        prefs.edit().putString("local",json.encodeToString(l)).apply()
    }
    fun toggle(id:String){
        save(local.copy(saved=if(id in local.saved) local.saved-id else local.saved+id))
    }
    fun go(n:Int){
        choosing=null
        selected=null
        tracking=null
        placing=false
        page=n
    }
    fun change(s:Shop,p:Pick,d:Int){
        if(local.pending!=null) return go(2)
        if(count>0 && bag.shop!=s.id){
            error="Your bag is from another restaurant. Clear it first or finish checkout."
            return
        }
        val n=((bag.qty[p.key]?:0)+d).coerceAtMost(20)
        bag=if(n<=0) bag.copy(qty=bag.qty-p.key,picks=bag.picks-p.key)
            else bag.copy(shop=s.id,qty=bag.qty+(p.key to n),picks=if(p.key==p.dish) bag.picks else bag.picks+(p.key to p))
    }
    /** Changes a line's choices. It joins a line that already has the same ones. */
    fun edit(s:Shop,line:String,p:Pick,n:Int){
        if(local.pending!=null) return go(2)
        bag=bag.copy(qty=bag.qty-line,picks=bag.picks-line)
        change(s,p,n)
    }
    fun replace(o:Order?=null){
        if(local.pending==null) bag=Bag(shop=o?.shop?:"",qty=o?.qty.orEmpty(),picks=o?.picks.orEmpty(),pickup=bag.pickup,
            name=bag.name,phone=bag.phone,address=bag.address,to=bag.to,pinned=bag.pinned,promo=if(o==null) "" else bag.promo)
        prune()
        go(2)
    }
    /** Takes out dishes and choices the shop no longer sells, which the bag could not show or remove. */
    private fun prune(){
        if(local.pending!=null) return
        val left=lines.map { it.key }.toSet()
        if(left.size==bag.qty.size) return
        bag=bag.copy(qty=bag.qty.filterKeys { it in left },picks=bag.picks.filterKeys { it in left })
        error="The menu changed, so something is no longer in your bag."
    }
    /** Keeps orders live while the app is on screen. */
    suspend fun watch(){
        while(true){
            refresh(seen)
            delay(if(offline) 5000 else 300)
        }
    }
    /** How many past orders to get, and how many the last answer had room for. */
    private var asked by mutableIntStateOf(20)
    private var given by mutableIntStateOf(20)
    val older get()=if(asked>given) null else local.orders.count { !it.active }>=given
    fun more(){ asked=given+20;seen="";viewModelScope.launch { refresh() } }
    suspend fun refresh(known:String=""){
        val start=++revision
        try {
            val fresh=api.request<List<Shop>>("menu")
            if(start!=revision) return
            menu=fresh
            prune()
            prefs.edit().putString("menu",json.encodeToString(fresh)).apply()
            offline=false
            val room=asked
            val reply=api.send("orders/$room",seen=known)
            val orders=json.decodeFromString<List<Order>>(reply.text)
            if(start!=revision) return
            offline=false
            seen=reply.tag
            given=room
            save(local.copy(orders=orders))
            if(!busy && orders.any { it.id==local.pending?.id }) finish()
        } catch(e:CancellationException){ throw e }
        catch(e:Exception){
            currentCoroutineContext().ensureActive()
            if(start==revision) offline=true
        }
    }
    private fun finish(){
        val placed=local.pending?.id
        save(local.copy(pending=null))
        replace()
        go(3)
        tracking=placed
    }
    fun place(){ if(bag.address.trim().length<5) error="Enter your street, unit and city first." else placing=true }
    /** Closes the map, with the pin on the customer's door unless they went back. */
    fun placed(at:List<Double>?=null){
        if(at!=null) bag=bag.copy(to=at,pinned=bag.address.trim())
        placing=false
    }
    /** Finds the address with the phone's own lookup. Null when it can't. */
    @Suppress("DEPRECATION") suspend fun locate()=withContext(Dispatchers.IO){
        runCatching { android.location.Geocoder(getApplication()).getFromLocationName("${bag.address}, Malaysia",1)?.firstOrNull() }.getOrNull()
            // For an address it doesn't know, it can offer another country, or the middle of a whole city.
            ?.takeIf { it.countryCode=="MY" && it.featureName !in listOf(it.countryName,it.adminArea,it.locality) }
    }?.let { listOf(it.latitude,it.longitude) }
    fun send(o:Order?=null,rating:Int?=null){
        if(busy) return
        if(o==null && local.pending==null && !bag.pickup && home==null) return place()
        busy=true
        viewModelScope.launch {
            try {
                val result=if(o!=null){
                    val body=buildJsonObject {
                        put("id",o.id)
                        if(rating==null) put("status","Cancelled") else put("rating",rating)
                    }
                    api.request<Order>("update",body.toString())
                } else {
                    if(local.pending==null) save(local.copy(pending=bag.copy(total=total,to=if(bag.pickup) null else home,
                        // Too little food for FEAST5 is no reason to refuse the order.
                        promo=if(bag.promo=="FEAST5" && discount==0) "" else bag.promo)))
                    api.request<Order>("orders",json.encodeToString(local.pending)).also { finish() }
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
