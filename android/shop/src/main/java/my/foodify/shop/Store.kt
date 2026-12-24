package my.foodify.shop

import android.app.Application
import android.graphics.*
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import my.foodify.core.*
import java.io.ByteArrayOutputStream

@Serializable data class Desk(val admin:Boolean,val shop:String)
/** An order as the kitchen sees it. */
@Serializable data class Ticket(val id:String,val status:String,val summary:String,val created:String,val total:Int,val pickup:Boolean,
    val name:String,val phone:String,val address:String,val note:String,val lines:List<Cook> = emptyList(),
    val riderName:String?=null,val code:String?=null,
    /** The time the shop gave itself, and when that runs out in seconds since 1970. */
    val mins:Int=0,val due:Long?=null,
    /** The customer's stars, 0 without any, and why the shop declined it. */
    val rating:Int=0,val reason:String?=null){
    val number get()="#"+id.take(8)
    val placed get()=java.time.OffsetDateTime.parse(created).toEpochSecond()
}

/** What one day sold: completed orders, and what customers paid for them. */
@Serializable data class Day(val orders:Int,val total:Int)

/** One line of a ticket. */
@Serializable data class Cook(val qty:Int,val name:String,val chosen:List<String> = emptyList(),val note:String="")
/** A dish's sizes and extras while they are being changed. */
data class Options(val dish:String,val sizes:List<Choice>,val extras:List<Choice>)

/** A dish being written, or one being changed when it has old. The id stays the same until it is saved, so trying again cannot add it twice. */
class Draft(val id:String,val name:String="",val detail:String="",val sen:Int=0,val photo:ByteArray?=null,val old:Dish?=null){
    constructor(d:Dish):this(d.id,d.name,d.detail,d.price,null,d)
    fun copy(name:String=this.name,detail:String=this.detail,sen:Int=this.sen,photo:ByteArray?=this.photo)=Draft(id,name,detail,sen,photo,old)
}

class Store(app:Application):AndroidViewModel(app) {
    private val prefs=app.getSharedPreferences("foodify",0)
    // shortcut: the key sits in private preferences, move it to Keystore with phone sign-in (milestone step 5)
    var key by mutableStateOf(prefs.getString("key",null).orEmpty())
        private set
    private val api=Api { key }
    private val seed=api.json.decodeFromString<List<Shop>>(app.assets.open("menu.json").bufferedReader().use { it.readText() })
    var shop by mutableStateOf(seed.find { it.id==prefs.getString("shop",null) })
        private set
    var tickets by mutableStateOf(emptyList<Ticket>())
        private set
    /** This week from Monday to today, or null before the first answer. */
    var sales by mutableStateOf<List<Day>?>(null)
        private set
    val fresh get()=tickets.filter { it.status=="Received" }.sortedBy { it.placed }
    val cooking get()=tickets.filter { it.status=="Preparing" }.sortedBy { it.due?:it.placed }
    /** Packed orders, and those the shop is delivering itself. A rider's order leaves once it is collected. */
    val ready get()=tickets.filter { it.status=="Ready" || it.status=="On the way" && it.riderName==null }.sortedBy { it.placed }
    /** Finished, declined and cancelled orders, newest first. */
    // shortcut: every order comes with each update, send past ones in pages once a shop has thousands
    val past get()=tickets.filter { it.status=="Completed" || it.status=="Cancelled" }.sortedByDescending { it.placed }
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
    /** Counts failures, so the same message can shake again. */
    var fails by mutableIntStateOf(0)
        private set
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
            prefs.edit().putString("key",entry).putString("shop",desk.shop).apply()
            shop=seed.find { it.id==desk.shop }
            key=entry
        }
    }
    fun signOut(why:String?=null){
        revision++
        prefs.edit().remove("key").remove("shop").apply()
        key="";draft=null;options=null;hours=null;cover=null;sales=null;tickets=emptyList();loaded=false;seen="";offline=false
        error=why
    }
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
            put("id",d.id);put("name",d.name);put("detail",d.detail);put("price",d.sen)
            put("photo",java.util.Base64.getEncoder().encodeToString(d.photo))
        }
    }
    /** Saves the words, and the photo only if a new one was chosen. */
    fun edit(d:Draft)=change(d.id){
        put("item",d.id);put("name",d.name);put("detail",d.detail)
        d.photo?.let { put("photo",java.util.Base64.getEncoder().encodeToString(it)) }
    }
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
                use(withContext(Dispatchers.IO){ shrink(photo) })
            } catch(e:CancellationException){ throw e }
            catch(_:Exception){ fail("That photo couldn’t be opened. Choose another one.") }
        }
    }
    /** Small enough to load fast. Saving it again also drops the place the photo was taken. */
    private fun shrink(photo:Uri):ByteArray{
        val files=getApplication<Application>().contentResolver
        fun part(w:Int,h:Int)=minOf(1f,1000f/maxOf(w,h)).let { maxOf(1,(w*it).toInt()) to maxOf(1,(h*it).toInt()) }
        val image=if(Build.VERSION.SDK_INT>=28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(files,photo)){ d,info,_->
            d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            part(info.size.width,info.size.height).let { (w,h)-> d.setTargetSize(w,h) }
        } else {
            // shortcut: Android 8 can show a photo sideways, read its rotation if a shop still uses that version
            val whole=files.openInputStream(photo).use { BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply { inSampleSize=4 }) }!!
            part(whole.width,whole.height).let { (w,h)-> Bitmap.createScaledBitmap(whole,w,h,true) }
        }
        return ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG,80,it) }.toByteArray()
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
        try { api.request<List<Day>>("sales").let { if(key==mine) sales=it } }
        catch(e:CancellationException){ throw e } catch(_:Exception){}
    }
    /** Keeps the board live while the app is on screen. */
    suspend fun watch(){
        while(true){
            refresh(wait=true)
            delay(if(offline) 5000 else 300)
        }
    }
    private suspend fun refresh(wait:Boolean=false){
        val start=++revision
        try {
            // A replaced key is not refused by the other requests, so ask about it first.
            val desk=try { api.request<Desk>("staff") } catch(_:Rejected){
                if(start==revision) signOut("Your shop key was replaced. Sign in with the new one.")
                return
            }
            val menu=api.request<List<Shop>>("menu")
            if(start!=revision) return
            shop=menu.find { it.id==desk.shop }?:shop
            offline=false
            val next=api.send("orders",seen=if(wait) seen else "")
            if(start!=revision) return
            tickets=api.json.decodeFromString<List<Ticket>>(next.text)
            seen=next.tag
            loaded=true
        } catch(e:CancellationException){ throw e }
        catch(_:Exception){
            currentCoroutineContext().ensureActive()
            if(start==revision) offline=true
        }
    }
}
