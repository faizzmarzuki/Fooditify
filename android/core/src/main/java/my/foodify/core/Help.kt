package my.foodify.core

import android.content.*
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable

@Serializable private data class Answer(val title:String,val text:String)
@Serializable private data class Reach(val phone:String="",val email:String="")
@Serializable private data class Help(val contact:Reach=Reach(),val customer:List<Answer> = emptyList(),val shop:List<Answer> = emptyList(),
    val rider:List<Answer> = emptyList(),val privacy:List<Answer> = emptyList(),val terms:List<Answer> = emptyList())

/** Common questions for a customer, shop or rider, how to reach us, and the rules. The last answer is kept, so it opens without a signal. */
@Composable fun HelpPage(api:Api,who:String,back:()->Unit){
    val context=LocalContext.current
    val kept=remember { context.getSharedPreferences("help",Context.MODE_PRIVATE) }
    fun read(text:String?)=text?.let { runCatching { api.json.decodeFromString<Help>(it) }.getOrNull() }
    var help by remember { mutableStateOf(read(kept.getString("help",null))) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit){
        while(true){
            try {
                val text=api.send("help").text
                help=read(text)?:error("Not the help we know")
                kept.edit().putString("help",text).apply()
                break
            } catch(e:CancellationException){ throw e } catch(_:Exception){ failed=true;delay(5000) }
        }
    }
    var page by rememberSaveable { mutableStateOf("") }
    fun leave(){ if(page=="") back() else page="" }
    BackHandler(onBack=::leave)
    Whole { AnimatedContent(page,label="help",transitionSpec={Motion.drill(targetState!="")}){ now-> Page(back=::leave,title=when(now){ "terms"->"Terms";"privacy"->"Privacy";else->"Help" }){
        val h=help
        if(now!=""){
            (if(now=="terms") h?.terms else h?.privacy)?.forEach { Column(verticalArrangement=Arrangement.spacedBy(4.dp)){ Section(it.title);Text(it.text) } }
            return@Page
        }
        if(h==null){
            if(failed) Notice(R.drawable.no_connection,"No connection","Help will show when you’re back online.") else Loading(6)
            return@Page
        }
        Group { (when(who){ "shop"->h.shop;"rider"->h.rider;else->h.customer }).forEach { Question(it) } }
        var problem by remember { mutableStateOf<String?>(null) }
        fun open(what:String,to:String,or:String){ problem=if(runCatching { context.startActivity(Intent(what,Uri.parse(to))) }.isSuccess) null else or }
        if(h.contact.phone!="" || h.contact.email!=""){
            Section("Talk to us",Modifier.padding(top=8.dp))
            Group {
                if(h.contact.phone!="") Item(R.drawable.ic_call,"Call Foodify",h.contact.phone){ open(Intent.ACTION_DIAL,"tel:"+h.contact.phone,"This device can’t make calls.") }
                if(h.contact.email!="") Item(R.drawable.ic_mail,"Email Foodify",h.contact.email){ open(Intent.ACTION_SENDTO,"mailto:"+h.contact.email,"There is no email app on this device.") }
            }
            Problem(problem)
        }
        Section("Your rights and ours",Modifier.padding(top=8.dp))
        Group {
            Item(R.drawable.ic_verified,"Privacy"){ page="privacy" }
            Item(R.drawable.ic_paper,"Terms"){ page="terms" }
        }
    } } }
}
@Composable private fun Question(a:Answer){
    var open by rememberSaveable(a.title){ mutableStateOf(false) }
    val turn by animateFloatAsState(if(open) 180f else 0f,Motion.move(),label="turn")
    Column(Modifier.grouped().clickable(role=Role.Button,onClickLabel=if(open) "Hide the answer" else "Show the answer"){ open=!open }
        .semantics { stateDescription=if(open) "Open" else "Closed" }.heightIn(min=60.dp).padding(16.dp),verticalArrangement=Arrangement.Center){
        Row(horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
            Text(a.title,Modifier.weight(1f),style=Type.strong)
            Box(Modifier.rotate(turn)){ Glyph(R.drawable.ic_down,palette.muted) }
        }
        AnimatedVisibility(open,enter=expandVertically(Motion.move())+fadeIn(Motion.fade()),exit=shrinkVertically(Motion.move())+fadeOut(Motion.fade())){
            Text(a.text,Modifier.padding(top=8.dp,end=40.dp),color=palette.muted)
        }
    }
}
