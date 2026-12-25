@file:OptIn(ExperimentalMaterial3Api::class)
package my.foodify.app

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.*
import android.content.*
import android.graphics.drawable.Icon
import android.os.*
import android.provider.Settings
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.foodify.core.*
import my.foodify.core.R

/**
 * Tells the customer about their orders behind other apps: one notification that follows each order, and one for each thing worth knowing.
 * shortcut: it stops when Android ends the app, send the same words as push from the server once there is a Firebase account
 */
class Notes(private val app:Application){
    private val notes=app.getSystemService(NotificationManager::class.java)
    /** How each order stood when its notification was last sent, and when. */
    private val sent=mutableMapOf<String,Pair<String,Long>>()
    init {
        notes.createNotificationChannel(NotificationChannel("order","Order in progress",NotificationManager.IMPORTANCE_LOW))
        notes.createNotificationChannel(NotificationChannel("news","Order updates",NotificationManager.IMPORTANCE_HIGH))
    }
    /** Compares two copies of the list. On screen, the page itself tells the news. */
    fun tell(old:List<Order>,new:List<Order>,onScreen:Boolean,shop:(String)->String){
        if(old===new) return
        new.forEach { o->
            val was=old.find { it.id==o.id }
            if(was!=null && !onScreen) news(was,o,shop(o.shop))?.let { (title,detail)->
                notes.notify(o.id,2,note("news",o,title,detail).setStyle(Notification.BigTextStyle().bigText(detail)).setAutoCancel(true).setCategory(Notification.CATEGORY_STATUS).build())
            }
            if(o.active) follow(o,shop(o.shop))
        }
        val going=new.filter { it.active }.map { it.id }.toSet()
        (sent.keys-going).forEach { notes.cancel(it,1);sent-=it }
    }
    private fun follow(o:Order,shop:String){
        val now=SystemClock.elapsedRealtime()
        // Someone who swiped it away doesn't want it back until something changes.
        sent[o.id]?.let { (status,at)-> if(status==o.status && now-at in 2000..<STAY && notes.activeNotifications.none { it.tag==o.id && it.id==1 }) return }
        sent[o.id]=o.status to now
        val (title,detail)=headline(o,shop,"")
        val last=o.stages.lastIndex;val at=o.stages.indexOf(o.status)
        // Without news for a while it is out of date, so it leaves.
        val n=note("order",o,title,detail).setOngoing(true).setOnlyAlertOnce(true).setTimeoutAfter(STAY).setCategory(Notification.CATEGORY_PROGRESS)
        o.arrive?.let { n.setSubText("About "+clock(it)) }
        if(at>=0 && Build.VERSION.SDK_INT>=36){
            n.setStyle(Notification.ProgressStyle().setProgressSegments(List(last){ Notification.ProgressStyle.Segment(1) }).setProgress(at)
                .setProgressTrackerIcon(Icon.createWithResource(app,if(o.riderKind=="walker") R.drawable.ic_walker else R.drawable.ic_rider)))
            n.addExtras(Bundle().apply { putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING,true) })
            // Short enough to fit in the status bar.
            o.arrive?.let { n.setShortCriticalText("${((it-System.currentTimeMillis()/1000+59)/60).coerceAtLeast(1)} min") }
        } else if(at>=0) n.setProgress(last,at,false)
        notes.notify(o.id,1,n.build())
    }
    private fun note(channel:String,o:Order,title:String,detail:String)=Notification.Builder(app,channel)
        .setSmallIcon(R.drawable.ic_bag).setColor(app.getColor(R.color.mango)).setContentTitle(title).setContentText(detail)
        .setContentIntent(PendingIntent.getActivity(app,o.id.hashCode(),Intent(app,MainActivity::class.java).putExtra("order",o.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    /** The app is on screen, so its news has been seen. */
    fun seen()=notes.activeNotifications.filter { it.id==2 }.forEach { notes.cancel(it.tag,2) }
    fun clear(){ notes.cancelAll();sent.clear() }
}
private const val STAY=10*60_000L

/** How long a sent refund takes to show. */
internal val Order.wait get()=if(method=="fpx") "Your bank can take 14 days or longer to show it." else "Your bank or wallet can take a few working days to show it."
/** What is worth an alert between two copies of the same order. */
private fun news(was:Order,o:Order,shop:String):Pair<String,String>?{
    val rider=o.riderName?:"Your rider"
    return when {
        o.refund?.done==true && was.refund?.done!=true -> "Refund sent" to "${rm(o.refund!!.sen)} is on its way back to you. ${o.wait}"
        o.problem=="unreachable" && was.problem!=o.problem -> "Your rider can’t reach you" to "Pick up the phone. Your food is at the door."
        o.status==was.status -> if(o.near && !was.near && o.status=="On the way") headline(o,shop,"") else null
        o.status=="Preparing" -> "$shop accepted your order" to (o.due?.let { "It should be ready around ${clock(it)}." }?:"They’re making your food.")
        o.status=="Ready" && o.pickup -> "Ready to collect" to "Show order #${o.id.take(8)} at $shop."
        o.status=="On the way" -> "Your food is on the way" to "$rider has it"+(o.arrive?.let { " and should be there around ${clock(it)}." }?:".")
        o.status=="Completed" -> headline(o,shop,"")
        o.status=="Cancelled" -> headline(o,shop,"")
        else -> null
    }
}

/** Whether the phone lets us send notifications. */
internal fun allowed(context:Context)=context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** Turns notifications on: asks while Android still lets us, and opens its settings once it doesn't. */
@Composable internal fun turnOn(m:Store,done:()->Unit={}):()->Unit{
    val context=LocalActivity.current!!
    var again by remember { mutableStateOf(false) }
    fun settings(){
        m.notify(true)
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
    }
    val ask=rememberLauncherForActivityResult(RequestPermission()){ yes->
        // Android gives no reason to explain before the first no, and none after the last.
        if(yes || again || context.shouldShowRequestPermissionRationale(POST_NOTIFICATIONS)) m.notify(yes) else settings()
        done()
    }
    return {
        if(allowed(context)){ m.notify(true);done() }
        else if(Build.VERSION.SDK_INT>=33){
            again=context.shouldShowRequestPermissionRationale(POST_NOTIFICATIONS)
            m.asked();ask.launch(POST_NOTIFICATIONS)
        } else { settings();done() }
    }
}

/** Offered once, right after the first order, when it is clear what notifications are for. */
@Composable internal fun OfferNotes(m:Store,close:()->Unit){
    val yes=turnOn(m,close)
    fun no(){ m.asked();close() }
    ModalBottomSheet(::no,sheetState=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded))){
        Column(Modifier.padding(16.dp,0.dp,16.dp,16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Art(R.drawable.notifications_permission,Modifier.fillMaxWidth().height(180.dp))
            Title("Know when to come to the door","We’ll tell you when the shop accepts, when your rider is close, and if something changes. Nothing else.")
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Big("Turn on notifications",tap=yes)
                Plain("Not now",Modifier.fillMaxWidth(),tap=::no)
            }
        }
    }
}
