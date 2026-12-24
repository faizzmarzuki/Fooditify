package my.foodify.rider

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.*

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
        val note=note("shift","You’re online","Sharing your location. Tap to open Foodify.").setOngoing(true).build()
        try {
            if(Build.VERSION.SDK_INT>=29) startForeground(1,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(1,note)
        } catch(e:SecurityException){ // Location was turned off a moment ago.
            stopSelf()
            return START_NOT_STICKY
        }
        awake.acquire()
        scope.coroutineContext.cancelChildren()
        val m=(application as RiderApp).store
        scope.launch { snapshotFlow { m.working }.collect { if(!it) stopSelf() } }
        for((id,alert) in listOf(2 to { m.newOrder },3 to { m.news })) scope.launch {
            snapshotFlow { alert() }.collect { a->
                if(a==null) notes.cancel(id)
                else notes.notify(id,note("orders",a.title,a.detail).setAutoCancel(true).setCategory(Notification.CATEGORY_CALL).build())
            }
        }
        // Android does not let a location service restart itself from the background.
        return START_NOT_STICKY
    }
    private fun note(channel:String,title:String,detail:String)=Notification.Builder(this,channel)
        .setSmallIcon(R.drawable.ic_note).setColor(0xFFD7371B.toInt()).setContentTitle(title).setContentText(detail)
        .setContentIntent(PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE))
    override fun onDestroy(){
        scope.cancel()
        if(awake.isHeld) awake.release()
        notes.cancel(2)
        notes.cancel(3)
    }
}
