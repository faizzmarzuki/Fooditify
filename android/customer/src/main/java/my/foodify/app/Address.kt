@file:OptIn(ExperimentalMaterial3Api::class,ExperimentalCoroutinesApi::class)
package my.foodify.app

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.*
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import my.foodify.core.*
import my.foodify.core.R
import my.foodify.app.R as Own
import kotlin.math.abs

private val Address.line get()=getAddressLine(0).orEmpty().removeSuffix(", Malaysia")
/** Places in Malaysia that match, from the phone's own lookup. None when it knows none or can't look. */
@Suppress("DEPRECATION") private suspend fun lookup(context:Context,text:String,most:Int)=withContext(Dispatchers.IO){
    runCatching { Geocoder(context).getFromLocationName("$text, Malaysia",most,.8,99.5,7.5,119.4) }.getOrNull().orEmpty()
        // For an address it doesn't know, it can offer another country, or the middle of a whole city.
        .filter { it.countryCode=="MY" && it.featureName !in listOf(it.countryName,it.adminArea,it.locality) }
        .map { Spot("",it.line,listOf(it.latitude,it.longitude)) }.distinctBy { it.address }
}
/** The address at a place on the map, or null when the phone can't say. */
@Suppress("DEPRECATION") private suspend fun street(context:Context,at:List<Double>)=withContext(Dispatchers.IO){
    runCatching { Geocoder(context).getFromLocation(at[0],at[1],1) }.getOrNull()?.firstOrNull()?.line?.takeIf { it!="" }
}
/** Where the phone is now, from whatever answers first. */
@SuppressLint("MissingPermission") internal suspend fun here(context:Context):Location?{
    val manager=context.getSystemService(LocationManager::class.java)
    // Only those this app may use, so nothing exact without that permission.
    val sources=manager.getProviders(true)-LocationManager.PASSIVE_PROVIDER
    fun ask(source:String)=flow { emit(suspendCancellableCoroutine<Location?> { c->
        val stop=CancellationSignal()
        c.invokeOnCancellation { stop.cancel() }
        LocationManagerCompat.getCurrentLocation(manager,source,stop,ContextCompat.getMainExecutor(context)){ if(c.isActive) c.resume(it){ _,_,_-> } }
    }) }
    return withTimeoutOrNull(12_000){ sources.map(::ask).merge().firstOrNull { it!=null } }
        ?:sources.mapNotNull(manager::getLastKnownLocation).maxByOrNull { it.time }?.takeIf { System.currentTimeMillis()-it.time<600_000 }
}
/** Asks for the location when it has to, then opens the map there. */
@Composable internal fun locating(m:Store,d:Draft=Draft()):()->Unit{
    val context=LocalContext.current
    val ask=rememberLauncherForActivityResult(RequestMultiplePermissions()){ given->
        if(given.any { it.value }) m.find(d) else m.error="Foodify can’t see where you are, and that’s fine. Type your address instead, or allow location in your phone’s settings."
    }
    return {
        if(listOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION).any { context.checkSelfPermission(it)==PERMISSION_GRANTED }) m.find(d)
        else { m.error=null;ask.launch(arrayOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION)) }
    }
}
internal val Spot.icon get()=when(label){ "Home"->R.drawable.ic_home;"Work"->Own.drawable.ic_work;else->R.drawable.ic_pin }
/** Home and Work first, whether they are saved yet or not. */
private val Store.usual get()=listOf("Home","Work").map { name-> local.places.find { it.label==name }?:Spot(name,"",emptyList()) }+local.places.filter { it.label!="Home" && it.label!="Work" }

/** Where to? The phone's location, a saved place, or an address with suggestions while they type. */
@Composable internal fun AddressSheet(m:Store,d:Draft){
    val context=LocalContext.current
    val locate=locating(m,d)
    var text by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<Spot>()) }
    val typed=text.trim()
    LaunchedEffect(typed){
        if(typed.length<3) found=emptyList()
        else { delay(300);found=lookup(context,typed,5) }
    }
    fun type(){ if(typed.length>=5) m.place(d.copy(address=typed)) }
    ModalBottomSheet({ m.asking=null;m.error=null },sheetState=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded))){
        // As tall for one suggestion as for five, so it doesn't jump while they type.
        Column(Modifier.fillMaxHeight(.92f).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Heading(when(d.label){ null->"Where should we deliver?";""->"Add a place";else->"Add ${d.label}" })
            Entry("Street, building or area",text,keys=KeyboardOptions(KeyboardCapitalization.Words,imeAction=ImeAction.Done),act=KeyboardActions { type() }){ text=it.take(200) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom=16.dp)){
                if(typed==""){
                    Item(R.drawable.ic_locate,if(m.finding) "Finding you…" else "Use my location","Puts the pin where you are now",tap=locate)
                    Problem(m.error)
                    if(d.label==null){
                        if(m.home!=null){ Spacer(Modifier.height(12.dp));Item(R.drawable.ic_edit,"Change the pin or unit",m.bag.address){ m.place() } }
                        Section("Saved places",Modifier.padding(top=16.dp,bottom=4.dp))
                        Group { m.usual.forEach { s->
                            if(s.address=="") Item(s.icon,"Add ${s.label}"){ text="";m.asking=Draft(label=s.label) }
                            else Item(s.icon,s.label,s.address){ m.use(s) }
                        } }
                    }
                } else Group {
                    found.forEach { s->
                        Item(R.drawable.ic_pin,s.address.substringBefore(", "),s.address.substringAfter(", ","").ifEmpty { null }){ m.place(d.copy(address=s.address,to=s.to)) }
                    }
                    if(typed.length>=5) Item(R.drawable.ic_edit,"Use “$typed”","You place the pin on the map next"){ type() }
                    else if(found.isEmpty()) Text("Keep typing your street or building.",Modifier.padding(vertical=12.dp),color=palette.muted)
                }
            }
        }
    }
}

/** Where the food goes, to the door. The address finds the street and the pin does the rest. */
@Composable internal fun Door(m:Store){
    val d=remember { m.placing }?:return
    val context=LocalContext.current
    /** A door they have already confirmed, which needs no second look. */
    val sure=d.to!=null && (d.was!=null || d.label==null && d.to==m.home)
    var address by rememberSaveable { mutableStateOf(d.address) }
    var name by rememberSaveable { mutableStateOf(d.label.orEmpty()) }
    var typed by rememberSaveable { mutableStateOf(false) }
    var at by remember { mutableStateOf(d.to) }
    var spot by remember { mutableStateOf(d.to.takeIf { !d.rough }) }
    var looking by remember { mutableStateOf(d.to==null) }
    var kept by remember { mutableStateOf(false) }
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit){
        if(d.to!=null) return@LaunchedEffect
        val found=lookup(context,d.address,1).firstOrNull()?.to
        val last=m.bag.to.takeIf { d.label==null }
        // Adding a unit number should not lose the spot they already chose. .003 degrees is about 300 metres.
        kept=last!=null && (found==null || abs(found[0]-last[0])<.003 && abs(found[1]-last[1])<.003)
        at=if(kept) last else found
        // Somewhere they moved to while waiting wins.
        if(!moved) spot=at
        looking=false
    }
    // Follows the pin until they write in it themselves.
    if(d.follow) LaunchedEffect(spot,typed){
        val here=spot?:return@LaunchedEffect
        if(typed) return@LaunchedEffect
        delay(300)
        street(context,here)?.let { address=it }
    }
    var tall by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()){
        val most=maxHeight*.7f
        // Runs on under the sheet's round corners.
        PinMap(at,Modifier.fillMaxSize().padding(bottom=(with(LocalDensity.current){ tall.toDp() }-24.dp).coerceAtLeast(0.dp)),PaddingValues(bottom=24.dp)){ moved=true;spot=it }
        Tool(R.drawable.ic_back,"Back",Modifier.statusBarsPadding().padding(16.dp,8.dp),floats=true){ m.back() }
        Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max=most).onSizeChanged { tall=it.height },RoundedCornerShape(24.dp,24.dp),palette.low,palette.ink,shadowElevation=12.dp){
            Column(Modifier.navigationBarsPadding().padding(16.dp,20.dp,16.dp,12.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
                    if(spot!=null && kept && !moved) Title("Is this still your door?","Your address changed. Move the map if the pin is no longer on it.")
                    else if(spot!=null) Title("Is the pin on your door?",if(address.isBlank()) "Move the map until it is, then write your address below." else if(moved || sure) "Move the map to place it exactly. Riders go where the pin is." else "This is our best guess. Move the map until the pin is on your door.")
                    else if(looking) Title("Finding your address",address)
                    else Title("Where is your door?",(if(d.rough) "Your phone only shares roughly where you are. " else if(at==null) "We couldn’t find this address. " else "")+"Zoom in and move the map until the pin is on your door.")
                    if(d.label!=null && d.label!="Home" && d.label!="Work") Entry("Name, for example Gym",name,keys=KeyboardOptions(KeyboardCapitalization.Sentences,imeAction=ImeAction.Next)){ name=it.take(30) }
                    Entry("Unit, street and city",address,keys=KeyboardOptions(KeyboardCapitalization.Words,imeAction=ImeAction.Done)){ address=it.take(200);typed=true }
                }
                val ready=address.trim().length>=5 && (d.label==null || name.isNotBlank())
                Big(if(d.label==null) "Use this spot" else "Save this place",looking || spot!=null && ready,spot==null && looking){
                    spot?.let { m.placed(d.copy(address=address,label=if(d.label==null) null else name.trim()),it) }
                }
            }
        }
    }
}
/** The address an order goes to, at checkout. */
@Composable internal fun DoorCard(m:Store){
    val home=m.home
    if(m.bag.address=="") return Quiet("Add your address",Modifier.fillMaxWidth(),R.drawable.ic_pin){ m.asking=Draft() }
    val saved=m.local.places.find { it.address==m.bag.address }
    Column(Modifier.fillMaxWidth().clip(Round).background(palette.fill)){
        if(home!=null) Box(Modifier.clickable(onClickLabel="Move the pin"){ m.place() }){ LiveMap(null,home,Modifier.fillMaxWidth().height(140.dp),still=true) }
        Item(saved?.icon?:R.drawable.ic_pin,saved?.label?:"Your door",m.bag.address,end="Change"){ m.asking=Draft() }
    }
    if(home==null) Quiet("Set your door on the map",Modifier.fillMaxWidth(),R.drawable.ic_pin){ m.place() }
}
/** Addresses kept for next time. */
@Composable internal fun Places(m:Store){
    var gone by remember { mutableStateOf<Spot?>(null) }
    gone?.let { s-> Confirm("Delete ${s.label}?",s.address,"Delete","Keep it",close={ gone=null }){ m.drop(s) } }
    Page(back={ m.back() },title="Saved places"){
        Text("Kept on this phone, ready when you order.",color=palette.muted)
        Group { m.usual.forEach { s->
            if(s.address=="") Item(s.icon,"Add ${s.label}"){ m.asking=Draft(label=s.label) }
            else Row(verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.weight(1f)){ Item(s.icon,s.label,s.address){ m.place(Draft(s.label,s.address,s.to,was=s.label)) } }
                IconButton({ gone=s },Modifier.size(48.dp).semantics { contentDescription="Delete ${s.label}" }){ Glyph(R.drawable.ic_delete,palette.muted) }
            }
        } }
        Quiet("Add another place",Modifier.fillMaxWidth(),R.drawable.ic_add){ m.asking=Draft(label="") }
    }
}
