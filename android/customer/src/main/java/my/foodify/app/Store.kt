package my.foodify.app

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import my.foodify.core.*
import java.util.UUID

@Serializable data class Bag(val id:String=UUID.randomUUID().toString(),val shop:String="",val name:String="",
    val phone:String="",val address:String="",val note:String="",val promo:String="",val total:Int=0,
    /** How many of each line. A line is a dish, or a customised one described in picks. */
    val qty:Map<String,Int> = emptyMap(),val picks:Map<String,Pick> = emptyMap(),val pickup:Boolean=false,
    /** Where the customer put the pin, and the address it was for. */
    val to:List<Double>?=null,val pinned:String="",
    /** A [Method] id, and whether the rider leaves it at the door. */
    val method:String="cash",val leave:Boolean=false)
/** An address and the pin on its door, saved as Home, Work or a name of their own. */
@Serializable data class Spot(val label:String,val address:String,val to:List<Double>)
/** An address on its way to a pin, for the bag, or for a saved place when it has a label. */
data class Draft(val label:String?=null,val address:String="",val to:List<Double>?=null,
    /** Read the address off the map, because it started from the phone's location. */
    val follow:Boolean=false,
    /** The phone only shares roughly where it is, so the pin has to be moved. */
    val rough:Boolean=false,
    /** The name it is saved under now. */
    val was:String?=null)
class Line(val key:String,val pick:Pick,val dish:Dish,val n:Int,val unit:Int)
/** The dish open on the sheet, and the bag line being changed, if any. */
data class Choosing(val shop:String,val dish:String,val line:String?=null)
@Serializable data class Local(val token:String=UUID.randomUUID().toString(),val bag:Bag=Bag(),val pending:Bag?=null,
    val saved:Set<String> = emptySet(),val orders:List<Order> = emptyList(),
    /** Only a new phone starts without these, so an update doesn't welcome anyone again. */
    val welcomed:Boolean=true,
    /** The number they signed in with. Empty for a guest. */
    val phone:String="",val places:List<Spot> = emptyList(),
    /** Whether they want notifications, and whether we have offered them. */
    val notify:Boolean=true,val asked:Boolean=false)

class Store(app:Application):AndroidViewModel(app) {
    val api:Api=Api { local.token }
    private val json:Json get()=api.json
    private val prefs=app.getSharedPreferences("foodify",0)
    var local by mutableStateOf(prefs.getString("local",null)?.let { json.decodeFromString<Local>(it) } ?: Local(welcomed=false))
        private set
    private var menu by mutableStateOf(json.decodeFromString<List<Shop>>(prefs.getString("menu",null)
        ?: app.assets.open("menu.json").bufferedReader().use { it.readText() }))
    /** With each fee worked out for the customer's door, once they have set it. */
    val shops by derivedStateOf { home?.let { door-> menu.map { it.to(door) } }?:menu }
    var page by mutableIntStateOf(0)
    var selected by mutableStateOf<String?>(null)
    /** The order open on the tracking screen. */
    var tracking by mutableStateOf<String?>(null)
    /** The address being chosen, on the sheet and then on the map where the pin goes. */
    var asking by mutableStateOf<Draft?>(null)
    var placing by mutableStateOf<Draft?>(null)
        private set
    /** Whether the phone is working out where it is. */
    var finding by mutableStateOf(false)
        private set
    /** Whether the app is on screen. */
    var front by mutableStateOf(false)
    /** Whether past orders have arrived, so an empty list means there are none. */
    var loaded by mutableStateOf(false)
        private set
    /** The ways to pay now, with cash alone when they can't load. Null until the first answer. */
    var ways by mutableStateOf<List<Method>?>(null)
        private set
    /** Whether that list is only cash because the real one didn't arrive. */
    var fewer by mutableStateOf(false)
        private set
    val way get()=ways?.let { w-> w.find { it.id==bag.method }?:w.last() }
    /** A payment page, until the screen has opened it. */
    var opening by mutableStateOf<String?>(null)
    /** What each unpaid order was last being paid with, and those the customer came back from without paying. */
    private var tried by mutableStateOf(emptyMap<String,String>())
    var unpaid by mutableStateOf(emptySet<String>())
        private set
    var offline by mutableStateOf(false)
    private var missed=false
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private val notes=Notes(app)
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
    /** Cash needs someone at the door. */
    val leaving get()=bag.leave && !bag.pickup && way?.let { it.id!="cash" }==true
    /** The customer's door. A new address needs a new look at the pin. */
    val home get()=bag.to?.takeIf { bag.pinned==bag.address.trim() }
    private fun save(l:Local){
        if(l.notify) notes.tell(local.orders,l.orders,front){ id-> shops.find { it.id==id }?.name?:id }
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
        placing=null
        error=null
        page=n
    }
    /** One step back towards Explore. */
    fun back(){
        error=null
        if(placing!=null) placing=null else if(selected!=null) selected=null else if(tracking!=null) tracking=null
        else go(if(page>=PLACES) 4 else 0)
    }
    fun open(order:String){ go(3);tracking=order }
    fun change(s:Shop,p:Pick,d:Int){
        if(local.pending!=null) return go(2)
        if(count>0 && bag.shop!=s.id){ other={ bag=emptied();change(s,p,d) };return }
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
    /** Starts a new bag instead of the one from another shop, once they agree. */
    var other by mutableStateOf<(()->Unit)?>(null)
    /** A new bag that still knows who it is for, where it goes and how they pay. */
    private fun emptied()=Bag(pickup=bag.pickup,name=bag.name,phone=bag.phone,address=bag.address,to=bag.to,pinned=bag.pinned,method=bag.method)
    fun replace(o:Order?=null){
        if(local.pending==null) bag=if(o==null) emptied() else emptied().copy(shop=o.shop,qty=o.qty,picks=o.picks,promo=bag.promo)
        go(2)
        prune()
    }
    /** Takes out dishes and choices the shop no longer sells, which the bag could not show or remove. */
    private fun prune(){
        if(local.pending!=null) return
        val left=lines.map { it.key }.toSet()
        if(left.size==bag.qty.size) return
        bag=bag.copy(qty=bag.qty.filterKeys { it in left },picks=bag.picks.filterKeys { it in left })
        error="The menu changed, so something is no longer in your bag."
    }
    /** Keeps orders live while the app is on screen, and behind other apps while there is something to follow. */
    private suspend fun watch(shown:Boolean):Unit=coroutineScope {
        if(shown){ notes.seen();launch { methods() };launch { check() } }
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
            offline=false;missed=false
            seen=reply.tag
            given=room
            loaded=true
            save(local.copy(orders=orders))
            if(!busy && orders.any { it.id==local.pending?.id }) finish()
        } catch(e:CancellationException){ throw e }
        catch(e:Exception){
            currentCoroutineContext().ensureActive()
            // One lost request is normal on the way back from another app. The next try comes at once.
            if(start==revision && front){ offline=missed;missed=true }
        }
    }
    private fun finish(){
        val placed=local.pending?.id
        save(local.copy(pending=null))
        replace()
        go(3)
        tracking=placed
    }
    /** Opens the map for the bag's door, or asks for the address first. */
    fun place(){ if(bag.address.trim().length<5) asking=Draft() else placing=Draft(address=bag.address.trim(),to=home) }
    fun place(d:Draft){ asking=null;placing=d }
    /** Leaves the map with the pin on their door. */
    fun placed(d:Draft,at:List<Double>){
        val address=d.address.trim()
        if(d.label!=null) save(local.copy(places=local.places.filter { it.label!=d.was && it.label!=d.label }+Spot(d.label,address,at)))
        // One added while choosing where this order goes is also where it goes.
        if(d.label==null || page!=PLACES) use(Spot("",address,at))
        placing=null
    }
    fun use(s:Spot){ bag=bag.copy(address=s.address,to=s.to,pinned=s.address);asking=null }
    fun drop(s:Spot)=save(local.copy(places=local.places-s))
    fun welcomed()=save(local.copy(welcomed=true))
    /** Puts the pin where the phone is. The welcome ends here, since this is the first thing to do in the app. */
    fun find(d:Draft){
        if(finding) return
        finding=true;error=null
        viewModelScope.launch {
            val at=here(getApplication())
            finding=false
            if(at==null) error="We couldn’t find you. Check that location is on, or type your address."
            else { welcomed();place(d.copy(to=listOf(at.latitude,at.longitude),follow=true,rough=at.accuracy>200)) }
        }
    }
    suspend fun methods(){
        try { ways=api.request<List<Method>>("methods");fewer=false }
        catch(e:CancellationException){ throw e }
        catch(_:Exception){ if(ways==null){ ways=listOf(Method("cash","Cash","Pay when you get your food"));fewer=true } }
    }
    /** What a way to pay is called, also for one that is no longer offered. */
    fun named(method:String)=ways?.find { it.id==method }?.name?:mapOf("card" to "Card","fpx" to "Online banking (FPX)","wallet" to "E-wallet","duitnow" to "DuitNow QR","cash" to "Cash")[method]?:"Online payment"
    /** Runs one request. What went wrong shows next to the button that asked. */
    private fun ask(act:suspend ()->Unit){
        if(busy) return
        busy=true;error=null
        viewModelScope.launch {
            try { act();offline=false }
            catch(e:Rejected){ error=e.message }
            catch(e:CancellationException){ throw e }
            catch(_:Exception){ error=lost }
            finally { busy=false }
        }
    }
    /** Puts a newer copy of an order in the list, where it already was. */
    private fun keep(o:Order){
        revision++
        save(local.copy(orders=if(local.orders.any { it.id==o.id }) local.orders.map { if(it.id==o.id) o else it } else listOf(o)+local.orders))
    }
    private fun about(o:Order,more:JsonObjectBuilder.()->Unit={})=buildJsonObject { put("id",o.id);more() }.toString()
    fun trying(o:Order)=tried[o.id]?:o.method
    /** Opens the page to pay an order, or makes it a cash order. */
    fun pay(o:Order,method:String=trying(o))=ask { start(o,method) }
    private suspend fun start(o:Order,method:String){
        val body=about(o){ put("method",method) }
        if(method=="cash") return keep(api.request("pay",body))
        val url=api.request<JsonObject>("pay",body).getValue("url").jsonPrimitive.content
        tried=tried+(o.id to method);unpaid=unpaid-o.id
        opening=if(url.startsWith("/")) BASE.trimEnd('/')+url else url
    }
    /** Asks how each unpaid order stands. The payment page can't be believed, only the server can. */
    private suspend fun check(){
        local.orders.filter { it.status=="Unpaid" }.forEach { o->
            try {
                val now=api.request<Order>("paid",about(o))
                keep(now)
                if(now.status=="Unpaid" && o.id in tried) unpaid=unpaid+o.id
            } catch(e:CancellationException){ throw e } catch(_:Exception){} // The live updates bring it too.
        }
    }
    /** The app was opened by the end of a payment page. */
    fun returned(){
        local.orders.firstOrNull { it.status=="Unpaid" || it.id in tried && it.active }?.let { if(tracking!=it.id) open(it.id) }
        viewModelScope.launch { check() }
    }
    /** Signed in: orders from the account join the ones on this phone. */
    fun signed(reply:String){
        val phone=json.parseToJsonElement(reply).jsonObject.getValue("phone").jsonPrimitive.content
        save(local.copy(phone=phone,bag=if(bag.phone=="") bag.copy(phone=phone) else bag))
        seen="";loaded=false
        viewModelScope.launch { refresh() }
    }
    /** The account can be gone, for example deleted from another phone. */
    suspend fun me(){
        if(local.phone=="") return
        try { api.request<JsonObject>("me").getValue("phone").jsonPrimitive.content.let { if(it!=local.phone) save(local.copy(phone=it)) } }
        catch(e:CancellationException){ throw e } catch(_:Exception){} // Asked again next time.
    }
    fun signOut()=ask {
        // Without a signal the key is still gone from this phone, and nobody else has it.
        try { api.send("logout","{}") } catch(e:CancellationException){ throw e } catch(_:Exception){}
        clear()
    }
    fun erase()=ask { api.send("erase","{}");clear() }
    /** A new key, and nothing left of whoever used this phone. */
    private fun clear(){
        revision++
        seen="";asked=20;given=20;loaded=false
        tried=emptyMap();unpaid=emptySet()
        save(Local(notify=local.notify,asked=local.asked))
    }
    fun notify(on:Boolean){
        save(local.copy(notify=on))
        notes.clear() // Those for orders still going come back with the next update.
    }
    fun asked()=save(local.copy(asked=true))
    /** The photo the rider took at the door. */
    suspend fun proof(o:Order)=withContext(Dispatchers.IO){
        val photo=android.util.Base64.decode(api.request<JsonObject>("proof/${o.id}").getValue("photo").jsonPrimitive.content,0)
        android.graphics.BitmapFactory.decodeByteArray(photo,0,photo.size)
    }
    fun send(o:Order?=null,rating:Int?=null){
        if(busy) return
        if(o==null && local.pending==null && !bag.pickup && home==null) return place()
        busy=true;error=null
        viewModelScope.launch {
            try {
                val result=if(o!=null){
                    val body=buildJsonObject {
                        put("id",o.id)
                        if(rating==null) put("status","Cancelled") else put("rating",rating)
                    }
                    api.request<Order>("update",body.toString())
                } else {
                    if(local.pending==null) save(local.copy(pending=bag.copy(total=total,to=if(bag.pickup) null else home,method=way?.id?:"cash",leave=leaving,
                        // Too little food for FEAST5 is no reason to refuse the order.
                        promo=if(bag.promo=="FEAST5" && discount==0) "" else bag.promo)))
                    api.request<Order>("orders",json.encodeToString(local.pending)).also { finish() }
                }
                revision++
                save(local.copy(orders=listOf(result)+local.orders.filter { it.id!=result.id }))
                offline=false
                if(o==null && result.status=="Unpaid") start(result,result.method)
            } catch(e:Rejected){
                if(o==null) save(local.copy(pending=null))
                error=e.message
                methods()
                refresh()
            } catch(e:CancellationException){ throw e }
            catch(e:Exception){
                offline=true
                error=if(o==null && local.pending==null) "Couldn’t open the payment page. Check your signal and try again." else "Couldn’t confirm with Foodify. Reconnect and retry."
            } finally { busy=false }
        }
    }
    init {
        // shortcut: Android 15 and newer cut the network seconds after the app leaves the screen, send these as push once there is a Firebase account
        viewModelScope.launch {
            snapshotFlow { if(front) 2 else if(local.notify && local.orders.any { it.active || it.refund?.done==false }) 1 else 0 }
                .collectLatest { if(it>0) watch(it==2) }
        }
    }
}
/** Pages opened from the profile: 5, 6 and 7. */
const val PLACES=5
const val SIGNIN=6
const val HELP=7
const val lost="Couldn’t reach Foodify. Check your signal and try again."
