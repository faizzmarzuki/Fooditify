package my.foodify.rider

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.Application
import android.app.NotificationManager
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.*
import android.net.Uri
import android.os.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import my.foodify.core.*
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID

@Serializable data class Shift(val name:String,val online:Boolean,val kind:String="rider",val phone:String="",
    /** Documents sent so far, and those that still stop this rider from working. */
    val papers:Map<String,Paper> = emptyMap(),val missing:List<String> = emptyList(),
    /** Stars from customers and shops, once the server works them out. */
    val rating:Double?=null,
    /** The number they sign in with. Empty when their key came from an admin. */
    val login:String=""){
    val cleared get()=phone!="" && missing.isEmpty()
    val walks get()=kind=="walker"
}
/** A document is waiting, ok or refused. */
@Serializable data class Paper(val state:String,val until:String?=null){
    private val ends get()=until?.let(LocalDate::parse)
    val day get()=ends?.format(DateTimeFormatter.ofPattern("d MMM yyyy",Locale.ENGLISH))
    val over get()=ends?.isBefore(LocalDate.now())==true
    /** A month is enough to renew it and have it checked. */
    val soon get()=state=="ok" && !over && ends?.isBefore(LocalDate.now().plusDays(30))==true
}
@Serializable data class Offer(val id:String,val shop:String,val status:String,val summary:String,val photo:String?=null,
    /** Road distance from the shop, when the address could be placed, and what this rider earns. */
    val km:Double?=null,val pay:Int=0,val from:List<Double>?=null,
    /** What to collect at the door, 0 when it is paid. */
    val cash:Int=0,
    /** Roughly where the door is, and how far the rider is from the shop. */
    val area:List<Double>?=null,val away:Double?=null)
/** A delivery this rider accepted. Customer details are gone once it is completed. */
@Serializable data class Trip(val id:String,val shop:String,val status:String,val summary:String,val total:Int,
    val name:String="",val phone:String="",val address:String="",val note:String="",val photo:String?=null,
    val km:Double?=null,val pay:Int=0,val shopPhone:String="",val rated:Map<String,Int> = emptyMap(),val messages:Int=0,
    /** Where the shop and the customer's door are. */
    val from:List<Double>?=null,val to:List<Double>?=null,
    /** The line between them, and whether it follows roads. */
    val path:List<List<Double>> = emptyList(),val road:Boolean=false,
    val created:String="",
    /** What to collect at the door, 0 when it is paid. */
    val cash:Int=0,
    /** Put it down at the door, which a photo then proves. */
    val leave:Boolean=false,
    /** What the rider told us is wrong: unreachable, breakdown or accident. */
    val problem:String?=null){
    val carrying get()=status=="On the way"
    val live get()=status!="Completed" && status!="Cancelled"
    val placed get()=java.time.OffsetDateTime.parse(created).toInstant().atZone(java.time.ZoneId.systemDefault())!!
}

/** Something the rider should hear about. */
data class Alert(val order:String,val title:String,val detail:String)

/** Belongs to the app, not a screen, so a shift carries on while the rider uses a map. */
class Store(private val app:Application) {
    private val scope=MainScope()
    private val prefs=app.getSharedPreferences("foodify",0)
    // shortcut: the key sits in private preferences, move it to Keystore with phone sign-in (milestone step 5)
    var key by mutableStateOf(prefs.getString("key",null).orEmpty())
        private set
    /** This phone's own key. It counts once a code has proven whose phone this is. */
    private var fresh=UUID.randomUUID().toString()
    val api=Api { key.ifEmpty { fresh } }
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
    /** Deliveries that ended, newest first, or null before the first answer. */
    var past by mutableStateOf<List<Trip>?>(null)
        private set
    /** How many of them to get, and how many the last answer had room for. */
    var asked by mutableIntStateOf(20)
        private set
    private var given by mutableIntStateOf(20)
    val older get()=if(asked>given) null else past.orEmpty().size>=given
    /** The last try to get them failed. */
    var missed by mutableStateOf(false)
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
    /** Why the rider is back at the first page, when it wasn't their choice. */
    var left by mutableStateOf<String?>(null)
        private set
    /** What just happened to an order that is no longer here. */
    var brief by mutableStateOf<Alert?>(null)
    /** The photo at the door, kept on the phone until the server has it. */
    var proof by mutableStateOf<ByteArray?>(null)
        private set
    private val kept=File(app.filesDir,"proof.jpg")
    /** The rider finished this delivery without a connection. It is sent as soon as there is one. */
    var unsent by mutableStateOf(prefs.getBoolean("unsent",false))
        private set
    /** When the rider started waiting at the door, in milliseconds since 1970, or 0. */
    var since by mutableLongStateOf(prefs.getLong("since",0))
        private set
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
    /** What keeps the exact place from Foodify: the app's permission ("app"), the phone's own switch ("phone") or only a rough place ("rough"). */
    var lost by mutableStateOf<String?>(null)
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
        if(trip!=null && kept.exists()) proof=kept.readBytes()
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
        val places=app.getSystemService(LocationManager::class.java)
        lost=when {
            !located -> "app"
            if(Build.VERSION.SDK_INT>=28) !places.isLocationEnabled else places.getProviders(true).none { it!=LocationManager.PASSIVE_PROVIDER } -> "phone"
            app.checkSelfPermission(ACCESS_FINE_LOCATION)!=PERMISSION_GRANTED -> "rough"
            else -> null
        }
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
        if(t?.id!=trip?.id){ // The photo and the wait belonged to the last one.
            proof=null;kept.delete();unsent=false;since=0
            prefs.edit().remove("unsent").remove("since").apply()
        }
        trip=t;keep("trip",t);if(t!=null){ offers=emptyList();seen="";brief=null }
    }
    private fun fail(msg:String?){ error=msg }

    /** Shows for a moment, in place of what it is about. */
    private fun tell(title:String,detail:String){
        val now=Alert("",title,detail)
        brief=now
        scope.launch { delay(6000);if(brief===now) brief=null }
    }

    /** A code proved the number, so the phone's own key now belongs to this rider. */
    fun signedIn(reply:String){
        val me=api.json.decodeFromString<Shift>(reply)
        prefs.edit().putString("key",fresh).apply()
        key=fresh;left=null;error=null
        work(me)
    }
    fun signIn(text:String){
        val entry=text.trim()
        if(!Regex("[A-Za-z0-9_-]{32,128}").matches(entry)) return fail("That isn’t a rider key. Copy the whole key.")
        act {
            val me=try { Api { entry }.request<Shift>("shift") }
                catch(e:Rejected){ throw Rejected("This key doesn’t work. Ask for a new one.") }
            prefs.edit().putString("key",entry).apply()
            key=entry;left=null
            work(me)
        }
    }
    fun signOut(why:String?=null){
        revision++
        carry(null)
        prefs.edit().clear().apply()
        // A new one, so whoever signs in here next is never taken for this rider.
        key="";fresh=UUID.randomUUID().toString()
        shift=null;delivered=null;week=null;past=null;fewer();offers=emptyList();passed=emptySet();seen="";offline=false;brief=null;hush()
        error=null;left=why
    }
    /** The rider's own choice, so the server hears first that they are offline. */
    fun leave()=act {
        if(trip!=null) throw Rejected("Finish your delivery before you sign out.")
        if(online) api.send("shift",buildJsonObject { put("online",false) }.toString())
        api.send("logout","{}")
        signOut()
    }
    fun erase()=act {
        api.send("erase","{}")
        signOut("Your account is deleted.")
    }
    fun online(on:Boolean)=act {
        work(api.request("shift",buildJsonObject { put("online",on) }.toString()))
        if(!on){ offers=emptyList();passed=emptySet();seen="" }
    }
    fun phone(number:String)=act { work(api.request("papers",buildJsonObject { put("phone",number.trim()) }.toString())) }
    fun paper(doc:String,photo:Uri,until:String?)=act {
        val small=small(photo)
        work(api.request("papers",buildJsonObject {
            put("doc",doc);put("until",until);put("photo",Base64.getEncoder().encodeToString(small))
        }.toString()))
    }
    private suspend fun small(photo:Uri)=try { withContext(Dispatchers.IO){ try { shrink(app.contentResolver,photo) } finally { app.discard(photo) } } }
        catch(e:CancellationException){ throw e } catch(_:Exception){ throw Rejected("That photo couldn’t be opened. Try another one.") }
    /** Keeps the photo at the door. It goes with the finished delivery. */
    fun snap(photo:Uri){
        if(busy) return
        busy=true
        error=null
        scope.launch {
            try {
                val small=small(photo)
                withContext(Dispatchers.IO){ kept.writeBytes(small) }
                proof=small
            } catch(e:CancellationException){ throw e }
            catch(e:Exception){ fail(if(e is Rejected) e.message else "That photo couldn’t be saved. Take it again.") }
            finally { busy=false }
        }
    }
    fun pass(o:Offer){ passed=passed+o.id }
    fun review(){ passed=emptySet() }
    fun accept(o:Offer)=act { carry(api.request("accept",buildJsonObject { put("id",o.id) }.toString())) }
    fun collect(t:Trip,code:String)=update(t,"On the way",code)
    fun deliver(t:Trip)=update(t,"Completed")
    private fun update(t:Trip,status:String,code:String="")=act {
        val done=status=="Completed"
        try {
            settle(api.request("update",buildJsonObject {
                put("id",t.id);put("status",status);put("code",code)
                if(done) proof?.let { put("photo",Base64.getEncoder().encodeToString(it)) }
            }.toString()))
        } catch(e:Rejected){ if(done) late(false);throw e }
        catch(e:CancellationException){ throw e }
        catch(e:Exception){ if(done) late(true) else throw e }
    }
    private fun late(on:Boolean){ unsent=on;prefs.edit().putBoolean("unsent",on).apply() }
    /** Starts the ten minutes at the door. They go on while the app is closed. */
    fun arrive(ago:Long=0){ since=System.currentTimeMillis()-ago;prefs.edit().putLong("since",since).apply() }
    /** Before pickup the delivery goes to someone else. After it the food is with the rider, so the delivery stays. */
    fun trouble(t:Trip,kind:String,text:String,done:()->Unit)=act {
        val now=api.request<Trip>("problem",buildJsonObject { put("id",t.id);put("kind",kind);put("text",text.trim()) }.toString())
        if(now.carrying) carry(now) else {
            passed=passed+t.id
            carry(null)
            tell("Thanks for telling us","Someone else will take this delivery.")
        }
        done()
    }
    fun handBack(t:Trip)=act {
        api.send("release",buildJsonObject { put("id",t.id) }.toString())
        passed=passed+t.id
        carry(null)
    }
    private fun settle(t:Trip){
        if(t.status=="Completed"){ delivered=t;carry(null) } else carry(t)
    }
    private fun act(what:suspend ()->Unit):Job?{
        if(busy) return null
        busy=true
        error=null
        return scope.launch {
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
        val room=asked
        try {
            val days=api.request<List<DayTotal>>("trips")
            val ended=api.request<List<Trip>>("orders/$room").filterNot { it.live }
            if(key!=mine) return
            week=days;past=ended;given=room;missed=false
        } catch(e:CancellationException){ throw e } catch(_:Exception){ if(key==mine) missed=true }
    }
    fun more(){ asked=given+20 }
    /** Leaving the page goes back to a short list. */
    fun fewer(){ asked=20;given=minOf(given,20);past=past?.take(20) }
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
                if(start==revision) signOut("Your account was opened on another phone or got a new key, so you’re signed out here.")
                return
            }
            val reply=api.send("orders")
            if(start!=revision) return
            offline=false
            if(me!=shift) work(me)
            take(reply.text)
            if(trip!=null){
                if(!wait) return
                // A delivery finished without a signal goes first.
                trip?.let { if(unsent && it.carrying && !busy){ deliver(it)?.join();offline=unsent;return } }
                val next=api.send("orders",seen=reply.tag)
                if(start==revision) take(next.text)
            } else {
                val next=api.send("offers",seen=if(wait) seen else "")
                if(start!=revision) return
                val old=offers
                val shown=open.firstOrNull()
                offers=api.json.decodeFromString(next.text)
                if(me.online && shown!=null && offers.none { it.id==shown.id }){
                    error=null // Often the tap itself found out.
                    tell("That order is gone","Another rider took it first, or it was cancelled.")
                }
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
        val now=all.find { it.live }
        if(old!=null && now?.id!=old.id){
            val done=all.find { it.id==old.id }
            if(done?.status=="Completed") return settle(done)
            if(!busy){ // Not when the rider just handed it back.
                val why=if(done!=null) "It was cancelled, so there’s nothing left to deliver." else "It is no longer yours."
                tell("Delivery removed",why)
                if(!visible) news=Alert(old.id,"Delivery removed",why)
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
