package my.foodify.core

import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** Someone else on an order: buyer, staff or rider. The phone is empty once the order ends. */
data class Person(val who:String,val name:String,val phone:String)
@Serializable data class Said(val id:String,val who:String,val text:String,val at:Long)

/** Runs one request and gives back what went wrong, or null. */
private suspend fun Api.attempt(path:String,body:JsonObjectBuilder.()->Unit):String?=
    try { send(path,buildJsonObject(body).toString());null }
    catch(e:Rejected){ e.message }
    catch(e:CancellationException){ throw e }
    catch(_:Exception){ "Couldn’t reach Foodify. Check your signal and try again." }

/** Chat and calls while an order is live, then stars. Reports work at any time. */
@Composable fun Together(api:Api,id:String,me:String,status:String,people:List<Person>,rated:Map<String,Int>,messages:Int){
    if(people.isEmpty()) return
    val live=status!="Completed" && status!="Cancelled"
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var chat by rememberSaveable(id){ mutableStateOf(false) }
    var read by rememberSaveable(id){ mutableIntStateOf(0) }
    var report by rememberSaveable(id){ mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var given by remember(rated){ mutableStateOf(rated) }
    LaunchedEffect(chat,messages){ if(chat) read=messages }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(live) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Quiet(if(messages>read) "Chat · ${messages-read} new" else "Chat"){ chat=true }
            people.filter { it.phone!="" }.forEach { p-> Quiet("Call ${p.name}"){
                runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+p.phone))) }.onFailure { problem="This device can’t make calls." }
            } }
        }
        if(status=="Completed") people.forEach { p-> Column {
            Text("Rate ${p.name}",fontWeight=FontWeight.Bold)
            Row { (1..5).forEach { n->
                IconButton({
                    val before=given
                    given=given+(p.who to n)
                    scope.launch { problem=api.attempt("rate"){ put("id",id);put("who",p.who);put("stars",n) }?.also { given=before } }
                },Modifier.semantics { contentDescription="$n stars for ${p.name}";selected=n==given[p.who] }){
                    Text(if(n<=(given[p.who]?:0)) "★" else "☆",Modifier.clearAndSetSemantics {},color=palette.sambal,fontSize=26.sp)
                }
            } }
        } }
        problem?.let { Text(it,Modifier.semantics { liveRegion=LiveRegionMode.Assertive },color=palette.sambal,fontWeight=FontWeight.Bold) }
        TextButton({report=true},Modifier.heightIn(min=48.dp)){Text("Report a problem",color=palette.muted,fontSize=16.sp)}
    }
    if(chat && live) Chat(api,id,me,people){ chat=false }
    if(report) Report(api,id,people){ report=false }
}

@Composable private fun Chat(api:Api,id:String,me:String,people:List<Person>,close:()->Unit){
    val scope=rememberCoroutineScope()
    var said by remember { mutableStateOf<List<Said>?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    // Kept until it is sent, so trying again cannot send it twice.
    var message by rememberSaveable { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id){
        var seen=""
        while(true){
            try {
                val next=api.send("chat/$id",seen=seen)
                said=api.json.decodeFromString<List<Said>>(next.text);seen=next.tag
                delay(300)
            } catch(e:CancellationException){ throw e }
            catch(e:Exception){ if(said==null) problem=if(e is Rejected) e.message else "No connection. Trying again…";delay(4000) }
        }
    }
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){ Surface(Modifier.fillMaxSize()){
        Column(Modifier.safeDrawingPadding().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("Chat",Modifier.weight(1f).semantics { heading() },fontSize=28.sp,fontWeight=FontWeight.ExtraBold)
                TextButton(close,Modifier.heightIn(min=48.dp)){Text("Close",color=palette.ink,fontSize=16.sp)}
            }
            Text("Everyone on this order sees these messages. The chat closes when the order ends.",color=palette.muted)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),reverseLayout=true,verticalArrangement=Arrangement.spacedBy(8.dp)){
                items(said.orEmpty().reversed(),{it.id}){ s-> Bubble(s,s.who==me,people.find { it.who==s.who }?.name) }
                if(said?.isEmpty()==true) item("empty"){ Text("No messages yet.",color=palette.muted) }
            }
            problem?.let { Text(it,Modifier.semantics { liveRegion=LiveRegionMode.Assertive },color=palette.sambal,fontWeight=FontWeight.Bold) }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Box(Modifier.weight(1f)){ Entry("Message",text,LocalTextStyle.current,KeyboardOptions.Default){ text=it.take(500) } }
                Button({
                    busy=true
                    scope.launch {
                        problem=api.attempt("chat"){ put("id",id);put("message",message);put("text",text) }
                        if(problem==null){ text="";message=java.util.UUID.randomUUID().toString() }
                        busy=false
                    }
                },Modifier.heightIn(min=56.dp),text.isNotBlank() && !busy){Text("Send",fontWeight=FontWeight.Bold)}
            }
        }
    } }
}
@Composable private fun Bubble(s:Said,mine:Boolean,name:String?){
    Box(Modifier.fillMaxWidth(),contentAlignment=if(mine) Alignment.CenterEnd else Alignment.CenterStart){
        Column(Modifier.widthIn(max=300.dp).background(if(mine) Mango else palette.cream,RoundedCornerShape(18.dp)).padding(14.dp,10.dp)
            .semantics(mergeDescendants=true){}){
            val ink=if(mine) OnMango else palette.ink
            Text((if(mine) "You" else name?:"Earlier rider")+" · "+clock(s.at),color=ink,fontSize=13.sp,fontWeight=FontWeight.Bold)
            Text(s.text,color=ink)
        }
    }
}
@Composable private fun Report(api:Api,id:String,people:List<Person>,close:()->Unit){
    val scope=rememberCoroutineScope()
    var who by rememberSaveable { mutableStateOf(people.first().who) }
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    AlertDialog(close,title={Text(if(sent) "Report sent" else "Report a problem")},text={
        if(sent) Text("Foodify will look into it. In danger, call 999.")
        else Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Only Foodify sees this. In danger, call 999.")
            people.forEach { p-> Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(role=Role.RadioButton){ who=p.who }
                .semantics(mergeDescendants=true){ selected=who==p.who },verticalAlignment=Alignment.CenterVertically){
                RadioButton(who==p.who,null);Text(p.name,Modifier.padding(start=10.dp))
            } }
            Entry("What happened?",text,LocalTextStyle.current,KeyboardOptions.Default){ text=it.take(500) }
            problem?.let { Text(it,color=palette.sambal,fontWeight=FontWeight.Bold) }
        }
    },confirmButton={
        if(sent) TextButton(close){Text("Done",color=palette.ink)}
        else TextButton({
            busy=true
            scope.launch { problem=api.attempt("report"){ put("id",id);put("who",who);put("text",text) };sent=problem==null;busy=false }
        },enabled=text.isNotBlank() && !busy){Text("Send report",color=palette.sambal)}
    },dismissButton={ if(!sent) TextButton(close){Text("Cancel",color=palette.ink)} })
}

/** Small enough to load fast. Saving it again also drops the place the photo was taken. */
fun shrink(files:ContentResolver,photo:Uri):ByteArray{
    fun part(w:Int,h:Int)=minOf(1f,1000f/maxOf(w,h)).let { maxOf(1,(w*it).toInt()) to maxOf(1,(h*it).toInt()) }
    val image=if(Build.VERSION.SDK_INT>=28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(files,photo)){ d,info,_->
        d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        part(info.size.width,info.size.height).let { (w,h)-> d.setTargetSize(w,h) }
    } else {
        // shortcut: Android 8 can show a photo sideways, read its rotation if a shop still uses that version
        val whole=files.openInputStream(photo).use { BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply { inSampleSize=4 }) }!!
        part(whole.width,whole.height).let { (w,h)-> Bitmap.createScaledBitmap(whole,w,h,true) }
    }
    return java.io.ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG,80,it) }.toByteArray()
}
