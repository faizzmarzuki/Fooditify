package my.foodify.rider

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop

class RiderApp:Application(){ val store by lazy { Store(this) } }

/** Keeps the shift running behind other apps and alerts the rider. Ends when they go offline. */
class ShiftService:Service(){
    private val scope=MainScope()
    private val notes get()=getSystemService(NotificationManager::class.java)
    // The phone would otherwise sleep between updates when the screen is off.
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"foodify:shift").apply { setReferenceCounted(false) } }
    override fun onBind(intent:Intent?):IBinder?=null

    @SuppressLint("WakelockTimeout") // Released when the shift ends.
    override fun onStartCommand(intent:Intent?,flags:Int,id:Int):Int {
        notes.createNotificationChannel(NotificationChannel("shift","Online",NotificationManager.IMPORTANCE_LOW))
        notes.createNotificationChannel(NotificationChannel("orders","New orders",NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
        val m=(application as RiderApp).store
        if(intent?.action=="off"){ m.online(false);return START_NOT_STICKY }
        val note=running(m)
        try {
            if(Build.VERSION.SDK_INT>=29) startForeground(1,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(1,note)
        } catch(e:SecurityException){ // Location was turned off a moment ago.
            stopSelf()
            return START_NOT_STICKY
        }
        awake.acquire()
        scope.coroutineContext.cancelChildren()
        scope.launch { snapshotFlow { m.working }.collect { if(!it) stopSelf() } }
        scope.launch { snapshotFlow { m.trip?.let { it.id+it.status } }.drop(1).collect { notes.notify(1,running(m)) } }
        for((id,alert) in listOf(2 to { m.newOrder },3 to { m.news })) scope.launch {
            snapshotFlow { alert() }.collect { a->
                if(a==null) notes.cancel(id)
                else notes.notify(id,note("orders",a.title,a.detail).setAutoCancel(true).setCategory(if(id==2) Notification.CATEGORY_CALL else Notification.CATEGORY_STATUS).build())
            }
        }
        // Android does not let a location service restart itself from the background.
        return START_NOT_STICKY
    }
    /** Stays for the whole shift, and says where to go during a delivery. */
    private fun running(m:Store):Notification {
        val t=m.trip
        val shop=t?.let { m.shop(it.shop).name }
        val b=when {
            t==null -> note("shift","You’re online","Sharing your location. Tap to open Foodify.").addAction(Notification.Action.Builder(null,"Go offline",
                PendingIntent.getService(this,1,Intent(this,ShiftService::class.java).setAction("off"),PendingIntent.FLAG_IMMUTABLE)).build())
            t.carrying -> note("shift","Deliver to ${t.name}","From $shop. Sharing your location until it’s delivered.")
            else -> note("shift","Collect from $shop",if(t.status=="Ready") "Packed and ready." else "Still cooking.")
        }.setOngoing(true)
        if(t!=null && Build.VERSION.SDK_INT>=36){
            // The way to the shop, then the way to the door. Android 16 can keep it in view at the top.
            b.setStyle(Notification.ProgressStyle().setProgressSegments(listOf(1,2).map { Notification.ProgressStyle.Segment(50) })
                .setProgress(if(t.carrying) 50 else 0).setProgressTrackerIcon(Icon.createWithResource(this,if(m.shift?.walks==true) my.foodify.core.R.drawable.ic_walker else my.foodify.core.R.drawable.ic_rider)))
            b.addExtras(Bundle().apply { putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING,true) }) // The method for it is missing on the first Android 16.
        }
        return b.build()
    }
    private fun note(channel:String,title:String,detail:String)=Notification.Builder(this,channel)
        .setSmallIcon(R.drawable.ic_note).setColor(getColor(my.foodify.core.R.color.mango)).setContentTitle(title).setContentText(detail)
        .setContentIntent(PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE))
    override fun onDestroy(){
        scope.cancel()
        if(awake.isHeld) awake.release()
        notes.cancel(2)
        notes.cancel(3)
    }
}
