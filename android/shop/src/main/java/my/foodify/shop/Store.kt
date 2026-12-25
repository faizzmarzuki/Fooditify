package my.foodify.shop

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import my.foodify.core.*

@Serializable data class Desk(val admin:Boolean,val shop:String)
/** An order as the kitchen sees it. */
@Serializable data class Ticket(val id:String,val status:String,val summary:String,val created:String,val total:Int,val pickup:Boolean,
    val name:String,val phone:String="",val address:String="",val note:String="",val lines:List<Cook> = emptyList(),
    val riderName:String?=null,val riderPhone:String="",val code:String?=null,
    /** Where the rider is, from accepting until the order ends. */
    val lat:Double?=null,val lng:Double?=null,
    /** Where the shop and the customer's door are. */
    val from:List<Double>?=null,val to:List<Double>?=null,
    /** The line between them, whether it follows roads, and how far along it the food is. */
    val path:List<List<Double>> = emptyList(),val road:Boolean=false,val step:Double?=null,val riderKind:String?=null,
    val rated:Map<String,Int> = emptyMap(),val messages:Int=0,
    /** The time the shop gave itself, and when that runs out in seconds since 1970. */
    val mins:Int=0,val due:Long?=null,
    /** The customer's stars, 0 without any, and why the shop declined it. */
    val rating:Int=0,val reason:String?=null,
    /** Paid online or in cash, and the cash still to be handed over. Orders from before online payment have no cash amount. */
    val method:String="cash",val cash:Int?=null,val refund:Refund?=null,
    /** A new order cancels itself then, in seconds since 1970. */
    val until:Long?=null,
    /** Leave it at the door. */
    val leave:Boolean=false,
    /** The rider is about to arrive, nobody has taken it for five minutes, or the rider can't finish: unreachable, breakdown or accident. */
    val near:Boolean=false,val norider:Boolean=false,val problem:String?=null){
    val number get()="#"+id.take(8)
    val placed get()=java.time.OffsetDateTime.parse(created).toEpochSecond()
    val owed get()=if(method=="cash") cash?:total else 0
    val live get()=status!="Completed" && status!="Cancelled"
}

/** Why a shop turns an order down. The customer sees it. */
val reasons=listOf("Too busy right now","Something is sold out","Closing soon")
/** One line of a ticket. */
@Serializable data class Cook(val qty:Int,val name:String,val chosen:List<String> = emptyList(),val note:String="")
/** A dish's sizes and extras while they are being changed. */
data class Options(val dish:String,val sizes:List<Choice>,val extras:List<Choice>)

/** A dish being written, or one being changed when it has old. The id stays the same until it is saved, so trying again cannot add it twice. */
class Draft(val id:String,val name:String="",val detail:String="",val sen:Int=0,val photo:ByteArray?=null,val section:String="",val old:Dish?=null){
    constructor(d:Dish):this(d.id,d.name,d.detail,d.price,null,d.section,d)
    fun copy(name:String=this.name,detail:String=this.detail,sen:Int=this.sen,photo:ByteArray?=this.photo,section:String=this.section)=
        Draft(id,name,detail,sen,photo,section,old)
}

class Store(app:Application):AndroidViewModel(app) {
    private val prefs=app.getSharedPreferences("foodify",0)
    // shortcut: the key sits in private preferences, move it to Keystore with phone sign-in (milestone step 5)
    var key by mutableStateOf(prefs.getString("key",null).orEmpty())
        private set
    val api=Api { key }
    private val seed=api.json.decodeFromString<List<Shop>>(app.assets.open("menu.json").bufferedReader().use { it.readText() })
    var shop by mutableStateOf(seed.find { it.id==prefs.getString("shop",null) })
        private set
    var tickets by mutableStateOf(emptyList<Ticket>())
        private set
    /** This week from Monday to today, or null before the first answer. */
    var sales by mutableStateOf<List<DayTotal>?>(null)
        private set
    val fresh get()=tickets.filter { it.status=="Received" }.sortedBy { it.placed }
    val cooking get()=tickets.filter { it.status=="Preparing" }.sortedBy { it.due?:it.placed }
    /** Packed orders, and those the shop is delivering itself. A rider's order leaves once it is collected, and is back if the rider needs help. */
    val ready get()=tickets.filter { it.status=="Ready" || it.status=="On the way" && (it.riderName==null || it.problem!=null) }.sortedBy { it.placed }
    /** Finished, declined and cancelled orders, newest first. */
    val past get()=tickets.filter { !it.live }.sortedByDescending { it.placed }
    /** Orders that ended without the shop, until it has read why. */
    var gone by mutableStateOf(emptyList<Ticket>())
    /** New orders that were put back on the board. They come back once when time is nearly up. */
    var aside by mutableStateOf(emptySet<String>())
    /** Riders the shop has already heard are close. */
    val heard=mutableSetOf<String>()
    /** How many past orders to get, and how many the last answer had room for. */
    private var asked by mutableIntStateOf(20)
    private var given by mutableIntStateOf(20)
    val older get()=if(asked>given) null else past.size>=given
    fun more(){ asked=given+20;retry() }
    fun retry(){ seen="";viewModelScope.launch { refresh() } }
    /** Leaving past orders goes back to a short list, so the board stays quick. */
    fun fewer(){ asked=20 }
    /** False until the first answer, so the board never claims there are no orders before it knows. */
    var loaded by mutableStateOf(false)
        private set
    /** The prep time used last, offered first on the next order. */
    val usual get()=prefs.getInt("mins",15)
    var offline by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** Counts failures, so a repeated message starts its time again. */
    var fails by mutableIntStateOf(0)
        private set
    /** The key was replaced, so this device was signed out. */
    var replaced by mutableStateOf(prefs.getBoolean("replaced",false))
        private set
    /** Keeps the screen on, without which nothing rings. */
    var awake by mutableStateOf(prefs.getBoolean("awake",true))
        private set
    /** The number Foodify will call about joining. */
    var applied by mutableStateOf<String?>(null)
    /** An order just moved on, and the server confirmed it. */
    var moved by mutableStateOf(false)
    /** The dish whose change the server just confirmed. */
    var saved by mutableStateOf<String?>(null)
    /** Kept here so an order can be answered halfway through writing a dish. */
    var draft by mutableStateOf<Draft?>(null)
    var options by mutableStateOf<Options?>(null)
    /** A new shop photo that customers don't see yet. */
    var cover by mutableStateOf<ByteArray?>(null)
    /** Opening hours while they are being changed. */
    var hours by mutableStateOf<List<List<String>?>?>(null)
    private var revision=0
    private var seen=""

    private fun fail(msg:String?){ error=msg;fails++ }

    fun signIn(text:String){
        val entry=text.trim()
        if(!Regex("[A-Za-z0-9_-]{32,128}").matches(entry)) return fail("That isn’t a shop key. Copy the whole key.")
        act {
            val desk=try { Api { entry }.request<Desk>("staff") }
                catch(e:Rejected){ throw Rejected("This key doesn’t work. Ask for a new one.") }
            if(desk.admin) throw Rejected("That is the admin key. Use the key for your shop.")
            prefs.edit().putString("key",entry).putString("shop",desk.shop).remove("replaced").apply()
            replaced=false
            shop=seed.find { it.id==desk.shop }
            key=entry
        }
    }
    fun signOut(why:Boolean=false){
        revision++
        prefs.edit().remove("key").remove("shop").putBoolean("replaced",why).apply()
        key="";draft=null;options=null;hours=null;cover=null;sales=null;tickets=emptyList();gone=emptyList();aside=emptySet();loaded=false;seen="";offline=false
        error=null;replaced=why
    }
    /** Asks to join Foodify. The key is random and kept, so asking again corrects the first request. */
    fun apply(shop:String,name:String,area:String,phone:String)=act {
        val mine=prefs.getString("apply",null)?:java.util.UUID.randomUUID().toString().also { prefs.edit().putString("apply",it).apply() }
        Api { mine }.send("apply",buildJsonObject { put("shop",shop);put("name",name);put("area",area);put("phone",phone) }.toString())
        applied=phone.trim()
    }
    fun awake(on:Boolean){ awake=on;prefs.edit().putBoolean("awake",on).apply() }
    fun open(on:Boolean)=act { shop=api.request("menu",buildJsonObject { put("shop",shop!!.id);put("closed",!on) }.toString()) }
    fun price(d:Dish,sen:Int)=change(d.id){ put("item",d.id);put("price",sen) }
    fun sold(d:Dish,on:Boolean)=change(d.id){ put("item",d.id);put("sold",on) }
    fun veg(d:Dish,on:Boolean)=change(d.id){ put("item",d.id);put("veg",on) }
    /** Sends a certificate to be checked, or takes it away. */
    fun halal(c:Certificate?)=change("halal"){
        if(c==null) put("halal",JsonNull) else putJsonObject("halal"){ put("number",c.number);put("until",c.until) }
    }
    /** Without hours the shop is open whenever it isn't paused. */
    fun hours(h:List<List<String>?>?)=change("hours"){ put("hours",api.json.encodeToJsonElement(h)) }
    fun options(o:Options)=change(o.dish){
        put("item",o.dish)
        put("sizes",api.json.encodeToJsonElement(o.sizes));put("extras",api.json.encodeToJsonElement(o.extras))
    }
    fun remove(d:Dish)=change(null){ put("remove",d.id) }
    fun add(d:Draft)=change(d.id){
        putJsonObject("add"){
            put("id",d.id);put("name",d.name);put("detail",d.detail);put("price",d.sen);put("section",d.section.trim())
            put("photo",java.util.Base64.getEncoder().encodeToString(d.photo))
        }
    }
    /** Saves the words, and the photo only if a new one was chosen. */
    fun edit(d:Draft)=change(d.id){
        put("item",d.id);put("name",d.name);put("detail",d.detail);put("section",d.section.trim())
        d.photo?.let { put("photo",java.util.Base64.getEncoder().encodeToString(it)) }
    }
    fun phone(number:String)=change("phone"){ put("phone",number) }
    fun cover(photo:ByteArray)=change("cover"){ put("photo",java.util.Base64.getEncoder().encodeToString(photo)) }
    private fun change(done:String?,what:JsonObjectBuilder.()->Unit)=act {
        saved=null
        shop=api.request("menu",buildJsonObject { put("shop",shop!!.id);what() }.toString())
        saved=done
        if(draft?.id==done) draft=null
        if(options?.dish==done) options=null
        if(done=="hours") hours=null
        if(done=="cover") cover=null
    }
    fun choose(photo:Uri,use:(ByteArray)->Unit){
        viewModelScope.launch {
            try {
                use(withContext(Dispatchers.IO){ shrink(getApplication<Application>().contentResolver,photo) })
            } catch(e:CancellationException){ throw e }
            catch(_:Exception){ fail("That photo couldn’t be opened. Choose another one.") }
        }
    }
    fun accept(t:Ticket,mins:Int){
        prefs.edit().putInt("mins",mins).apply()
        update(t,"Preparing"){ put("mins",mins) }
    }
    fun decline(t:Ticket,why:String)=update(t,"Cancelled"){ put("reason",why) }
    fun advance(t:Ticket,status:String)=update(t,status){}
    private fun update(t:Ticket,status:String,more:JsonObjectBuilder.()->Unit)=act {
        val next=api.request<Ticket>("update",buildJsonObject { put("id",t.id);put("status",status);more() }.toString())
        tickets=tickets.map { if(it.id==next.id) next else it }
        moved=true
    }
    private fun act(what:suspend ()->Unit){
        if(busy) return
        busy=true
        error=null
        viewModelScope.launch {
            try {
                what()
                revision++
                offline=false
            } catch(e:CancellationException){ throw e }
            catch(e:Rejected){
                fail(e.message)
                if(key!="") refresh()
            } catch(_:Exception){ offline=true;fail("Couldn’t reach Foodify. Check the connection and try again.") }
            finally { busy=false }
        }
    }

    /** Keeps the last answer when this one fails. The board already says when there is no connection. */
    suspend fun count(){
        val mine=key
        try { api.request<List<DayTotal>>("sales").let { if(key==mine) sales=it } }
        catch(e:CancellationException){ throw e } catch(_:Exception){}
    }
    /** Keeps the board live while the app is on screen. */
    suspend fun watch(){
        while(true){
            refresh(wait=true)
            delay(if(offline) 5000 else 300)
        }
    }
    /** Whose key this is. Signs out and gives null when it no longer works. */
    private suspend fun staff(start:Int)=try { api.request<Desk>("staff") } catch(_:Rejected){ if(start==revision) signOut(true);null }
    private suspend fun refresh(wait:Boolean=false){
        val start=++revision
        try {
            // A replaced key is not refused by the other requests, so ask about it first.
            val desk=staff(start)?:return
            val menu=api.request<List<Shop>>("menu")
            if(start!=revision) return
            shop=menu.find { it.id==desk.shop }?:shop
            offline=false
            val room=asked
            val next=api.send("orders/$room",seen=if(wait) seen else "")
            if(start!=revision) return
            val now=api.json.decodeFromString<List<Ticket>>(next.text)
            // A key replaced while this waited gets an empty list too, which must not look like a quiet board.
            if(now.isEmpty() && staff(start)==null) return
            if(start!=revision) return
            val before=tickets.filter { it.live }.associateBy { it.id }
            tickets=now
            // One the shop declined itself can get here before its own answer does.
            gone=gone+tickets.filter { it.status=="Cancelled" && it.id in before && it.reason !in reasons }.map { it.copy(until=before[it.id]?.until) }
            seen=next.tag
            given=room
            loaded=true
        } catch(e:CancellationException){ throw e }
        catch(_:Exception){
            currentCoroutineContext().ensureActive()
            if(start==revision) offline=true
        }
    }
}
