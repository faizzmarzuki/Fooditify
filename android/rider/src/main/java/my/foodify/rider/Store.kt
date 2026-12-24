package my.foodify.rider

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.Application
import android.app.NotificationManager
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.*
import android.os.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import my.foodify.core.*

@Serializable data class Shift(val name:String,val online:Boolean,val kind:String="rider",val phone:String="",
    /** Documents sent so far, and those that still stop this rider from working. */
    val papers:Map<String,Paper> = emptyMap(),val missing:List<String> = emptyList()){
    val cleared get()=phone!="" && missing.isEmpty()
}
/** A document is waiting, ok or refused. */
@Serializable data class Paper(val state:String,val until:String?=null)
@Serializable data class Offer(val id:String,val shop:String,val status:String,val summary:String,val photo:String?=null,
    /** Road distance from the shop, when the address could be placed, and what this rider earns. */
    val km:Double?=null,val pay:Int=0,val from:List<Double>?=null)
/** A delivery this rider accepted. Customer details are gone once it is completed. */
@Serializable data class Trip(val id:String,val shop:String,val status:String,val summary:String,val total:Int,
    val name:String="",val phone:String="",val address:String="",val note:String="",val photo:String?=null,
    val km:Double?=null,val pay:Int=0,val shopPhone:String="",val rated:Map<String,Int> = emptyMap(),val messages:Int=0,
    /** Where the shop and the customer's door are. */
    val from:List<Double>?=null,val to:List<Double>?=null,
    /** The line between them, and whether it follows roads. */
    val path:List<List<Double>> = emptyList(),val road:Boolean=false){
    val carrying get()=status=="On the way"
}

/** Something the rider should hear about while another app is in front. */
data class Alert(val order:String,val title:String,val detail:String)

/** Belongs to the app, not a screen, so a shift carries on while the rider uses a map. */
class Store(private val app:Application) {
    private val scope=MainScope()
    private val prefs=app.getSharedPreferences("foodify",0)
    // shortcut: the key sits in private preferences, move it to Keystore with phone sign-in (milestone step 5)
    var key by mutableStateOf(prefs.getString("key",null).orEmpty())
        private set
    val api=Api { key }
    private val shops=api.json.decodeFromString<List<Shop>>(app.assets.open("menu.json").bufferedReader().use { it.readText() })
    var shift by mutableStateOf(saved<Shift>("shift"))
        private set
    /** Kept on the phone so the address survives a lost signal or a restart. */
    var trip by mutableStateOf(saved<Trip>("trip"))
        private set
    var delivered by mutableStateOf<Trip?>(null)
    /** This week from Monday to today, or null before the first answer. */
    var week by mutableStateOf<List<DayTotal>?>(null)
        private set
    private var offers by mutableStateOf(emptyList<Offer>())
    private var passed by mutableStateOf(emptySet<String>())
    val open get()=offers.filter { it.id !in passed }
    val skipped get()=offers.size-open.size
    var offline by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** Where the rider is now, for their own map. */
    var here by mutableStateOf<List<Double>?>(null)
        private set
    /** Whether Foodify is on screen. */
    var visible by mutableStateOf(false)
        private set
    var located by mutableStateOf(false)
        private set
    var notified by mutableStateOf(false)
        private set
    /** Kept apart so a new order never hides news about the delivery in hand. */
    var newOrder by mutableStateOf<Alert?>(null)
        private set
    var news by mutableStateOf<Alert?>(null)
        private set
    val online get()=shift?.online==true
    /** Online with a location to share, which is what lets the shift run behind other apps. */
    val working get()=online && located
    private var revision=0
    private var seen=""

    init {
        scope.launch { snapshotFlow { key!="" && (visible || working) }.collectLatest { if(it) watch() } }
        scope.launch { snapshotFlow { working }.collectLatest { if(it) share() else here=null } }
    }
    fun show(on:Boolean){
        visible=on
        if(on) hush()
        check()
    }
    /** The rider can change these in Settings at any time. */
    fun check(){
        located=app.checkSelfPermission(ACCESS_COARSE_LOCATION)==PERMISSION_GRANTED
        notified=app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }
    private fun hush(){ newOrder=null;news=null }

    fun shop(id:String)=shops.first { it.id==id }
    private inline fun <reified T> saved(name:String)=prefs.getString(name,null)?.let { runCatching { api.json.decodeFromString<T>(it) }.getOrNull() }
    private inline fun <reified T> keep(name:String,value:T?){
        prefs.edit().putString(name,value?.let { api.json.encodeToString(it) }).apply()
    }
    private fun work(s:Shift){ shift=s;keep("shift",s) }
    private fun carry(t:Trip?){
        if(t?.status=="Ready" && trip?.status=="Preparing") if(!visible) news=Alert(t.id,"Order packed",shop(t.shop).name+" is ready for you.")
        trip=t;keep("trip",t);if(t!=null){ offers=emptyList();seen="" }
    }
    private fun fail(msg:String?){ error=msg }

    fun signIn(text:String){
        val entry=text.trim()
        if(!Regex("[A-Za-z0-9_-]{32,128}").matches(entry)) return fail("That isn’t a rider key. Copy the whole key.")
        act {
            val me=try { Api { entry }.request<Shift>("shift") }
                catch(e:Rejected){ throw Rejected("This key doesn’t work. Ask for a new one.") }
            prefs.edit().putString("key",entry).apply()
            key=entry
            work(me)
        }
    }
    fun signOut(why:String?=null){
        revision++
        prefs.edit().clear().apply()
        key="";shift=null;trip=null;delivered=null;week=null;offers=emptyList();passed=emptySet();seen="";offline=false;hush()
        error=why
    }
    fun online(on:Boolean)=act {
        work(api.request("shift",buildJsonObject { put("online",on) }.toString()))
        if(!on){ offers=emptyList();passed=emptySet();seen="" }
    }
    fun phone(number:String)=act { work(api.request("papers",buildJsonObject { put("phone",number.trim()) }.toString())) }
    fun paper(doc:String,photo:android.net.Uri,until:String?)=act {
        val small=try { withContext(Dispatchers.IO){ shrink(app.contentResolver,photo) } }
            catch(e:CancellationException){ throw e } catch(_:Exception){ throw Rejected("That photo couldn’t be opened. Choose another one.") }
        work(api.request("papers",buildJsonObject {
            put("doc",doc);put("until",until);put("photo",java.util.Base64.getEncoder().encodeToString(small))
        }.toString()))
    }
    fun pass(o:Offer){ passed=passed+o.id }
    fun review(){ passed=emptySet() }
    fun accept(o:Offer)=act { carry(api.request("accept",buildJsonObject { put("id",o.id) }.toString())) }
    fun collect(t:Trip,code:String)=update(t,"On the way",code)
    fun deliver(t:Trip)=update(t,"Completed")
    private fun update(t:Trip,status:String,code:String="")=act {
        settle(api.request("update",buildJsonObject { put("id",t.id);put("status",status);put("code",code) }.toString()))
    }
    fun handBack(t:Trip)=act {
        api.send("release",buildJsonObject { put("id",t.id) }.toString())
        passed=passed+t.id
        carry(null)
    }
    private fun settle(t:Trip){
        if(t.status=="Completed"){ delivered=t;carry(null) } else carry(t)
    }
    private fun act(what:suspend ()->Unit){
        if(busy) return
        busy=true
        error=null
        scope.launch {
            try {
                what()
                revision++
                offline=false
            } catch(e:Rejected){
                fail(e.message)
                if(key!="") refresh()
            } catch(e:CancellationException){ throw e }
            catch(e:Exception){ offline=true;fail("Couldn’t reach Foodify. Check your signal and try again.") }
            finally { busy=false }
        }
    }

    /** Keeps the last answer when this one fails. The screen already says when there is no connection. */
    suspend fun count(){
        val mine=key
        try { api.request<List<DayTotal>>("trips").let { if(key==mine) week=it } }
        catch(e:CancellationException){ throw e } catch(_:Exception){}
    }
    /** Keeps the shift, trip and offers live. */
    private suspend fun watch(){
        while(true){
            refresh(wait=true)
            delay(if(offline) 5000 else 300)
        }
    }
    private suspend fun refresh(wait:Boolean=false){
        val start=++revision
        try {
            val me=try { api.request<Shift>("shift") } catch(e:Rejected){
                if(start==revision) signOut("Your rider key was replaced. Sign in with the new one.")
                return
            }
            val reply=api.send("orders")
            if(start!=revision) return
            offline=false
            if(me!=shift) work(me)
            take(reply.text)
            if(trip!=null){
                if(!wait) return
                val next=api.send("orders",seen=reply.tag)
                if(start==revision) take(next.text)
            } else {
                val next=api.send("offers",seen=if(wait) seen else "")
                if(start!=revision) return
                val old=offers
                offers=api.json.decodeFromString(next.text)
                open.find { o->old.none { it.id==o.id } }?.let { o->
                    val s=shop(o.shop)
                    if(!visible) newOrder=Alert(o.id,"New order",s.name+", "+s.area)
                }
                if(open.none { it.id==newOrder?.order }) newOrder=null
                seen=next.tag
            }
        } catch(e:CancellationException){ throw e }
        catch(e:Exception){
            currentCoroutineContext().ensureActive()
            if(start==revision) offline=true
        }
    }
    private fun take(text:String){
        val all=api.json.decodeFromString<List<Trip>>(text)
        val old=trip
        val now=all.find { it.status!="Completed" }
        if(old!=null && now?.id!=old.id){
            val done=all.find { it.id==old.id }
            if(done!=null) return settle(done)
            if(!busy){ // Not when the rider just handed it back.
                fail("This delivery is no longer yours.")
                if(!visible) news=Alert(old.id,"Delivery removed","It is no longer yours.")
            }
        }
        if(now!=old) carry(now)
    }

    /** Sends the rider's position every few seconds. */
    private suspend fun share()=places().conflate().collect { p->
        here=listOf(p.latitude,p.longitude)
        try { api.send("shift",buildJsonObject { put("lat",p.latitude);put("lng",p.longitude) }.toString()) }
        catch(e:CancellationException){ throw e }
        catch(_:Exception){ currentCoroutineContext().ensureActive() } // The next position replaces this one.
        delay(5000)
    }
    @SuppressLint("MissingPermission") private fun places()=callbackFlow<Location> {
        val service=app.getSystemService(LocationManager::class.java)
        val exact=app.checkSelfPermission(ACCESS_FINE_LOCATION)==PERMISSION_GRANTED
        val source=if(exact) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
        val listener=object:LocationListener {
            override fun onLocationChanged(place:Location){ trySend(place) }
            // Needed before Android 11, where turning location off calls these.
            override fun onProviderDisabled(provider:String){}
            override fun onProviderEnabled(provider:String){}
            @Deprecated("Deprecated in Java") override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?){}
        }
        if(located && source in service.allProviders){
            service.getLastKnownLocation(source)?.let { trySend(it) }
            service.requestLocationUpdates(source,5000,10f,listener,Looper.getMainLooper())
        }
        awaitClose { service.removeUpdates(listener) }
    }
}
