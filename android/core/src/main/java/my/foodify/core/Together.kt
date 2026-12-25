package my.foodify.core

import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** Someone else on an order: buyer, staff or rider. The phone is empty once the order ends. */
data class Person(val who:String,val name:String,val phone:String,val walks:Boolean=false){
    val role get()=when(who){ "rider"->if(walks) "Delivers on foot" else "Rider";"staff"->"Restaurant";else->"Customer" }
    val icon get()=when(who){ "rider"->if(walks) R.drawable.ic_walker else R.drawable.ic_rider;"staff"->R.drawable.ic_shop;else->R.drawable.ic_person }
}
@Serializable data class Said(val id:String,val who:String,val text:String,val at:Long)

/** Runs one request and gives back what went wrong, or null. */
private suspend fun Api.attempt(path:String,body:JsonObjectBuilder.()->Unit):String?=
    try { send(path,buildJsonObject(body).toString());null }
    catch(e:Rejected){ e.message }
    catch(e:CancellationException){ throw e }
    catch(_:Exception){ "Couldn’t reach Foodify. Check your signal and try again." }

/** Everyone else on an order: call or chat while it is live, then stars. */
@Composable fun Together(api:Api,id:String,me:String,status:String,people:List<Person>,rated:Map<String,Int>,messages:Int,
    /** False when the page puts [Report] last itself. */
    report:Boolean=true){
    if(people.isEmpty()) return
    val live=status!="Completed" && status!="Cancelled"
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var chat by rememberSaveable(id){ mutableStateOf(false) }
    var read by rememberSaveable(id){ mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var given by remember(rated){ mutableStateOf(rated) }
    LaunchedEffect(chat,messages){ if(chat) read=messages }
    Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
        people.forEachIndexed { n,p->
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(48.dp).background(if(p.who=="rider") Mango else palette.fill,CircleShape),Alignment.Center){ Glyph(p.icon,if(p.who=="rider") OnMango else palette.ink) }
                    Column(Modifier.weight(1f).semantics(mergeDescendants=true){}){
                        Text(p.name,style=Type.strong)
                        Text(if(p.name==p.role) "Name removed" else p.role,color=palette.muted,style=Type.small) // The server clears old ones.
                    }
                    if(live && p.phone!="") Tool(R.drawable.ic_call,"Call ${p.name}"){
                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+p.phone))) }.onFailure { problem="This device can’t make calls." }
                    }
                    // One chat for everyone on the order.
                    if(live && n==0) Tool(R.drawable.ic_chat,(if(people.size>1) "Chat with everyone on this order" else "Chat with ${p.name}")+if(messages>read) ", ${messages-read} new" else "",
                        count=messages-read){ chat=true }
                }
                if(status=="Completed") Stars(given[p.who]?:0,{ "$it stars for ${p.name}" }){ stars->
                    val before=given
                    given=given+(p.who to stars)
                    scope.launch { problem=api.attempt("rate"){ put("id",id);put("who",p.who);put("stars",stars) }?.also { given=before } }
                }
            }
        }
        Problem(problem)
        if(report) Report(api,id,people)
    }
    if(chat && live) Chat(api,id,me,people){ chat=false }
}
/** Tells Foodify about someone on an order, at any time. It goes last on a page. */
@Composable fun Report(api:Api,id:String,people:List<Person>){
    var open by rememberSaveable(id){ mutableStateOf(false) }
    if(people.isEmpty()) return
    Plain("Report a problem"){ open=true }
    if(open) Reporting(api,id,people){ open=false }
}

/** Everyone on an order reads and writes here while it is live. */
@Composable fun Chat(api:Api,id:String,me:String,people:List<Person>,close:()->Unit){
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
        Column(Modifier.safeDrawingPadding()){
            Row(Modifier.padding(16.dp,8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.weight(1f)){
                    Heading("Chat")
                    Text("Everyone on this order can read this. It closes when the order ends.",color=palette.muted,style=Type.small)
                }
                Tool(R.drawable.ic_close,"Close",tap=close)
            }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(16.dp),reverseLayout=true,verticalArrangement=Arrangement.spacedBy(8.dp)){
                items(said.orEmpty().reversed(),{it.id}){ s-> Bubble(s,s.who==me,people.find { it.who==s.who }?.name,Modifier.animateItem(Motion.fade(),Motion.move(),null)) }
                if(said?.isEmpty()==true) item("empty"){ Text("No messages yet.",color=palette.muted) }
            }
            Column(Modifier.padding(16.dp,8.dp)){
                Problem(problem)
                Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Box(Modifier.weight(1f)){ Entry("Message",text,lines=4){ text=it.take(500) } }
                    val ready=text.isNotBlank() && !busy
                    FilledIconButton({
                        busy=true
                        scope.launch {
                            problem=api.attempt("chat"){ put("id",id);put("message",message);put("text",text) }
                            if(problem==null){ text="";message=java.util.UUID.randomUUID().toString() }
                            busy=false
                        }
                    },Modifier.size(56.dp).semantics { contentDescription="Send" },ready,colors=IconButtonDefaults.filledIconButtonColors(Mango,OnMango,palette.fill,palette.muted)){ Glyph(R.drawable.ic_forward) }
                }
            }
        }
    } }
}
@Composable private fun Bubble(s:Said,mine:Boolean,name:String?,modifier:Modifier){
    Column(modifier.fillMaxWidth().semantics(mergeDescendants=true){},horizontalAlignment=if(mine) Alignment.End else Alignment.Start,verticalArrangement=Arrangement.spacedBy(2.dp)){
        Text((if(mine) "You" else name?:"Earlier rider")+"  ·  "+clock(s.at),color=palette.muted,style=Type.small)
        Text(s.text,Modifier.widthIn(max=300.dp).background(if(mine) palette.ink else palette.fill,Round).padding(14.dp,10.dp),color=if(mine) palette.surface else palette.ink)
    }
}
@Composable private fun Reporting(api:Api,id:String,people:List<Person>,close:()->Unit){
    val scope=rememberCoroutineScope()
    var who by rememberSaveable { mutableStateOf(people.first().who) }
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    AlertDialog(close,title={Text(if(sent) "Report sent" else "Report a problem")},text={
        if(sent) Text("Foodify will look into it. In danger, call 999.")
        else Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Only Foodify sees this. In danger, call 999.",color=palette.muted)
            people.forEach { p-> Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(role=Role.RadioButton){ who=p.who }
                .semantics(mergeDescendants=true){ selected=who==p.who },verticalAlignment=Alignment.CenterVertically){
                RadioButton(who==p.who,null,colors=RadioButtonDefaults.colors(palette.ink));Text(p.name,Modifier.padding(start=12.dp))
            } }
            Entry("What happened?",text,lines=4){ text=it.take(500) }
            Problem(problem)
        }
    },confirmButton={
        if(sent) Plain("Done",tap=close)
        else Plain("Send report",danger=true,enabled=text.isNotBlank() && !busy){
            busy=true
            scope.launch { problem=api.attempt("report"){ put("id",id);put("who",who);put("text",text) };sent=problem==null;busy=false }
        }
    },dismissButton={ if(!sent) Plain("Cancel",tap=close) })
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
