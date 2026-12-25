package my.foodify.rider

import android.Manifest.permission.*
import android.app.Activity
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import my.foodify.core.*
import my.foodify.core.R

private fun Context.settings()=startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",packageName,null)))
/** Asks for a permission, or opens Settings once Android no longer lets us ask. */
@Composable private fun fixer(m:Store):(Array<String>)->Unit{
    val context=LocalContext.current
    val ask=rememberLauncherForActivityResult(RequestMultiplePermissions()){ got->
        m.check()
        if(got.isNotEmpty() && got.values.none { it } && got.keys.none((context as Activity)::shouldShowRequestPermissionRationale)) context.settings()
    }
    return ask::launch
}
val PLACE=arrayOf(ACCESS_FINE_LOCATION,ACCESS_COARSE_LOCATION)
val NEWS=if(Build.VERSION.SDK_INT>=33) arrayOf(POST_NOTIFICATIONS) else emptyArray()

/** What stops orders or the customer's map from working, with a button that fixes it. Only [wrong] leaves out what is fine. */
@Composable fun Senses(m:Store,wrong:Boolean=false){
    val context=LocalContext.current
    val fix=fixer(m)
    if(!wrong || m.lost!=null) Sense(R.drawable.ic_pin,"Location",when(m.lost){
        "app" -> "Off. Orders stop when you leave Foodify, and customers can’t follow their food."
        "phone" -> "Turned off for the whole phone."
        "rough" -> "Only roughly. Customers may see you in the wrong street."
        else -> "On while you’re online"
    },m.lost==null){
        if(m.lost=="phone") context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) else fix(PLACE)
    }
    if(!wrong || !m.notified) Sense(my.foodify.rider.R.drawable.ic_bell,"Notifications",if(m.notified) "On" else "Off. You won’t hear new orders in other apps.",m.notified){
        if(NEWS.isEmpty()) context.settings() else fix(NEWS)
    }
}
@Composable private fun Sense(@DrawableRes icon:Int,name:String,now:String,good:Boolean,fix:()->Unit){
    FlowRow(Modifier.grouped().heightIn(min=60.dp).padding(16.dp,10.dp),Arrangement.SpaceBetween,Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically){
        Row(Modifier.padding(end=8.dp).semantics(mergeDescendants=true){},Arrangement.spacedBy(16.dp),Alignment.CenterVertically){
            Glyph(icon)
            Column(Modifier.widthIn(max=230.dp)){ Text(name,style=Type.strong);Mark(now,good) }
        }
        if(!good) Quiet("Turn on",tap=fix)
    }
}

@Composable fun Account(m:Store,back:()->Unit,open:(String)->Unit){
    val me=m.shift?:return
    val context=LocalContext.current
    var ask by rememberSaveable { mutableStateOf("") }
    fun start(what:String){ m.error=null;ask=what }
    Page(back=back,title=me.name){
        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                Glyph(if(me.walks) R.drawable.ic_walker else R.drawable.ic_rider,palette.muted,20.dp)
                Text(if(me.walks) "Delivers on foot" else "Delivers by motorcycle",color=palette.muted)
            }
            me.rating?.let { Row(Modifier.clearAndSetSemantics { contentDescription="$it out of 5 stars" },Arrangement.spacedBy(6.dp),Alignment.CenterVertically){
                Glyph(R.drawable.ic_star,size=20.dp);Text("%.1f".format(it),style=Type.strong)
            } }
        }
        Group {
            Item(R.drawable.ic_call,"Phone number",me.phone.ifBlank { "Not added yet" }){ start("phone") }
            Item(R.drawable.ic_paper,"Documents",me.papersNow()){ open("me/papers") }
        }
        Section("This phone",Modifier.padding(top=8.dp))
        Group {
            Senses(m)
            Item(my.foodify.rider.R.drawable.ic_battery,"Keep Foodify running","For phones that close apps to save battery"){ open("me/battery") }
        }
        Item(my.foodify.rider.R.drawable.ic_help,"Help","Questions, contact, privacy and terms"){ open("me/help") }
        Group(Modifier.padding(top=8.dp)){
            Item(R.drawable.ic_out,"Sign out"){ start("out") }
            Item(R.drawable.ic_delete,"Delete my account",danger=true){ start("erase") }
        }
        if(ask=="") Problem(m.error)
        Text("Foodify Rider "+remember { context.packageManager.getPackageInfo(context.packageName,0).versionName },color=palette.muted,style=Type.small)
    }
    when(ask){
        "phone" -> Number(m){ start("") }
        "out" -> Confirm("Sign out?","You go offline and stop getting orders. "+if(me.login!="") "Sign in again with a code to ${me.login}." else "To come back you need a new key from your Foodify admin.","Sign out","Stay",close={ask=""}){ m.leave() }
        "erase" -> Confirm("Delete your account?","Your name, number and documents are removed for good. If Foodify still owes you pay, wait until you have it.","Delete account","Keep it",close={ask=""}){ m.erase() }
    }
}
/** Closes once the server has the new number. */
@Composable private fun Number(m:Store,close:()->Unit){
    val old=remember { m.shift?.phone.orEmpty() }
    var phone by rememberSaveable { mutableStateOf(old) }
    LaunchedEffect(m.shift?.phone){ if(m.shift?.phone!=old) close() }
    AlertDialog(close,title={Text("Phone number")},text={ Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("Customers and shops call this number during a delivery. You still sign in with the number you joined with.",color=palette.muted)
        Entry("Phone number",phone,keys=KeyboardOptions(keyboardType=KeyboardType.Phone)){ phone=it }
        Problem(m.error)
    } },confirmButton={ Plain("Save",enabled=!m.busy && phone.isNotBlank() && phone.trim()!=old){ m.phone(phone) } },dismissButton={ Plain("Cancel",tap=close) })
}

/** Phones from some makers close apps behind the screen. Android has one page of settings that covers it. */
@Composable fun Battery(m:Store,back:()->Unit){
    val context=LocalContext.current
    // Read again when the rider comes back from Settings.
    val free=remember(m.visible){ context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }
    Page({ Big("Open settings for this app"){ context.settings() } },back,"Keep Foodify running"){
        Text("Some phones close apps to save battery. Then new orders don’t reach you, and customers can’t follow their food.")
        Mark(if(free) "This phone leaves Foodify running" else "This phone may close Foodify",free)
        listOf("Open the settings for this app with the button below.","Tap Battery, then choose Unrestricted. Some phones call it No restrictions or Don’t optimise.",
            "If you see Auto-start or Background activity, turn it on.").forEachIndexed { n,s->
            Row(horizontalArrangement=Arrangement.spacedBy(16.dp)){ Text("${n+1}",style=Type.head);Text(s) }
        }
    }
}
