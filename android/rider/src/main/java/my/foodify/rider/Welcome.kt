@file:OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
package my.foodify.rider

import android.net.Uri
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import my.foodify.core.*
import my.foodify.core.R
import java.time.*

@Composable fun Welcome(m:Store){
    var old by rememberSaveable { mutableStateOf(false) }
    if(old) return KeySignIn(m){ m.error=null;old=false }
    Column(Modifier.fillMaxSize()){
        m.left?.let { Text(it,Modifier.statusBarsPadding().fillMaxWidth().padding(16.dp,8.dp).background(palette.fill,Soft).padding(16.dp,12.dp).semantics { liveRegion=LiveRegionMode.Polite },style=Type.label) }
        Box((if(m.left!=null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier).weight(1f)){ PhoneSignIn(m.api,"Deliver with Foodify","Work when you want, and see what you earn before you accept.",R.drawable.rider_welcome,rider=true){ m.signedIn(it) } }
        if(!WindowInsets.isImeVisible) Plain("I have a rider key",Modifier.fillMaxWidth()){ old=true }
    }
}
/** For riders whose key came from an admin. */
@Composable private fun KeySignIn(m:Store,back:()->Unit){
    BackHandler(onBack=back)
    var key by rememberSaveable { mutableStateOf("") }
    Page({
        Problem(m.error)
        Big("Sign in",key.isNotBlank(),m.busy){ m.signIn(key) }
    },back,"Use your rider key"){
        Text("Paste the key your Foodify admin gave you.",color=palette.muted)
        Entry("Rider key",key,keys=KeyboardOptions(keyboardType=KeyboardType.Password)){ key=it }
    }
}

private class Doc(val name:String,val dated:Boolean,val hint:String)
private val docs=mapOf(
    "ic" to Doc("MyKad",false,"The front, with all four corners in the photo."),
    "selfie" to Doc("Photo of your face",false,"Look straight at the camera, without a helmet or sunglasses."),
    "licence" to Doc("Driving licence",true,"The side with the expiry date, with all four corners in the photo."),
    "roadtax" to Doc("Road tax",true,"The whole page, so we can read the expiry date."),
    "insurance" to Doc("Insurance cover note",true,"The page with your number plate and the expiry date."))
private fun Shift.needed()=if(walks) listOf("ic","selfie") else docs.keys.toList()
/** How the documents stand, in a few words. */
fun Shift.papersNow():String{
    val again=needed().count { papers[it]?.let { p-> p.state=="refused" || p.state=="ok" && p.over }==true }
    val left=needed().count { it !in papers }
    val soon=papers.filter { it.value.soon }.minByOrNull { it.value.until!! }
    return when {
        again>0 -> if(again==1) "1 needs a new photo" else "$again need a new photo"
        left>0 -> "$left still to send"
        missing.isNotEmpty() -> "Being checked"
        soon!=null -> "${docs.getValue(soon.key).name} expires ${soon.value.day}"
        else -> "All approved"
    }
}

/** Leads through everything a rider or walker must send, one thing at a time, and shows how each stands. */
@Composable fun Papers(m:Store,back:(()->Unit)?=null,account:(()->Unit)?=null){
    val me=m.shift?:return
    var phone by rememberSaveable(me.phone){ mutableStateOf(me.phone) }
    var doc by rememberSaveable { mutableStateOf("") }
    var asking by rememberSaveable { mutableStateOf(false) }
    // A document that runs out needs its date before it is sent.
    var dated by rememberSaveable { mutableStateOf<Uri?>(null) }
    fun got(photo:Uri){ if(docs.getValue(doc).dated) dated=photo else m.paper(doc,photo,null) }
    val choose=rememberLauncherForActivityResult(PickVisualMedia()){ if(it!=null) got(it) }
    val snap=camera(m,::got)
    fun ask(d:String){ if(!m.busy){ m.error=null;doc=d;asking=true } }
    val needed=me.needed()
    val next=needed.find { it in me.missing && me.papers[it]?.state!="waiting" }
    val waiting=needed.count { it in me.missing && me.papers[it]?.state=="waiting" }
    Page(if(me.cleared) null else {{
        Problem(m.error)
        if(me.phone=="") Big("Save number",phone.isNotBlank(),m.busy){ m.phone(phone) }
        else if(next!=null) Big((if(me.papers[next]==null) "Add " else "Send again: ")+docs.getValue(next).name,busy=m.busy){ ask(next) }
        else Mark("We’re checking. You can go online once everything is approved.",null)
    }},back,when { me.cleared -> "Documents";next==null && me.phone!="" -> "Nothing more to do";else -> "Get ready to deliver" },
        { if(account!=null) Tool(R.drawable.ic_person,"Account",Modifier.padding(end=12.dp),tap=account) }){
        Text(when {
            me.cleared -> "Everything you need to deliver as a ${me.kind}."
            next==null && me.phone!="" -> "We’re checking what you sent."
            else -> "Send these once. We check them before your first delivery as a ${me.kind}."
        },color=palette.muted)
        if(!me.cleared) Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            val ok=needed.size-me.missing.size
            Steps(needed.size,ok-1)
            Text("$ok of ${needed.size} approved"+if(waiting>0) "  ·  $waiting being checked" else "",color=palette.muted,style=Type.label)
        }
        if(me.phone=="") Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Section("Phone number")
            Text("Customers and shops can call it during a delivery.",color=palette.muted)
            Entry("Phone number",phone,keys=KeyboardOptions(keyboardType=KeyboardType.Phone)){ phone=it }
        }
        Group { needed.forEach { d-> Sent(docs.getValue(d).name,me.papers[d],m.busy && doc==d){ ask(d) } } }
        if(me.cleared) Problem(m.error)
    }
    if(asking) docs[doc]?.let { d->
        val p=me.papers[doc]
        ModalBottomSheet({asking=false}){ Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp,0.dp,16.dp,16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Title(d.name,d.hint)
            if(p?.state=="ok" && !p.over) Mark("You can’t go online while we check the new one.",false)
            Big("Take a photo"){ asking=false;snap() }
            Quiet("Choose a photo",Modifier.fillMaxWidth()){ asking=false;choose.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
        } }
    }
    dated?.let { photo->
        val today=LocalDate.now()
        val day=rememberDatePickerState(yearRange=today.year..today.year+15,selectableDates=object:SelectableDates{
            override fun isSelectableDate(utcTimeMillis:Long)=!on(utcTimeMillis).isBefore(today)
        })
        DatePickerDialog({dated=null},confirmButton={
            Plain("Send",enabled=day.selectedDateMillis!=null){ m.paper(doc,photo,on(day.selectedDateMillis!!).toString());dated=null }
        },dismissButton={ Plain("Cancel"){dated=null} }){
            DatePicker(day,title={Text("When does it expire?",Modifier.padding(24.dp,16.dp,24.dp,0.dp))})
        }
    }
}
private fun on(utc:Long)=Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate()

/** One document and how it stands. A tap sends a new photo when one is wanted. */
@Composable private fun Sent(name:String,p:Paper?,sending:Boolean,tap:()->Unit){
    val act=when {
        sending || p?.state=="waiting" -> null
        p==null -> "Add"
        p.state=="refused" || p.over -> "Send again"
        p.soon -> "Renew"
        else -> null
    }
    // The button drops below when the text is large.
    FlowRow(Modifier.grouped().heightIn(min=60.dp).padding(16.dp,10.dp),Arrangement.SpaceBetween,Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically){
        Column(Modifier.padding(end=8.dp).semantics(mergeDescendants=true){},verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(name,style=Type.strong)
            when {
                sending -> Mark("Sending…",null)
                p==null -> Text("To do",color=palette.muted,style=Type.label)
                p.state=="waiting" -> Mark("Being checked",null)
                p.state=="refused" -> Mark("Not accepted. Send a clearer photo.",false)
                p.over -> Mark("Expired ${p.day}",false)
                p.soon -> Mark("Expires soon, on ${p.day}",false)
                else -> Mark("Approved"+(p.day?.let { " until $it" }?:""),true)
            }
        }
        if(act!=null) Plain(act,tap=tap)
    }
}
