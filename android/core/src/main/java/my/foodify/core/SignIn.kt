package my.foodify.core

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.text.*
import androidx.compose.foundation.text.selection.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

/** Only what follows +60, however the number was typed, pasted or filled in. */
private fun local(typed:String)=typed.filter { it in '0'..'9' }.removePrefix("60").removePrefix("0").take(10)
/** 123456789 as people read it: +60 12-345 6789. */
private fun spaced(phone:String)="+60 "+phone.take(2)+"-"+phone.drop(2).dropLast(4)+" "+phone.takeLast(4)

/** Sign in with a phone number and the code we text to it. A new rider then says who they are. [done] gets the server's reply. */
@Composable fun PhoneSignIn(api:Api,title:String,detail:String,@DrawableRes art:Int,rider:Boolean=false,skip:(()->Unit)?=null,done:(String)->Unit){
    val scope=rememberCoroutineScope()
    val touch=LocalHapticFeedback.current
    var step by rememberSaveable { mutableIntStateOf(0) } // Number, code, who you are.
    var phone by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf("") }
    var again by rememberSaveable { mutableLongStateOf(0L) } // When we may text another code.
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun go(act:suspend ()->Unit){
        if(busy) return
        busy=true;problem=null
        scope.launch {
            try { act() }
            catch(e:Rejected){ problem=e.message;touch.performHapticFeedback(HapticFeedbackType.Reject) }
            catch(e:CancellationException){ throw e }
            catch(_:Exception){ problem="Couldn’t reach Foodify. Check your signal and try again." }
            busy=false
        }
    }
    fun text()=go {
        val reply=api.send("code",buildJsonObject { put("phone","+60$phone") }.toString())
        again=System.currentTimeMillis()+(api.json.parseToJsonElement(reply.text).jsonObject["wait"]?.jsonPrimitive?.intOrNull?:60)*1000L
        sent=phone;code="";step=1
    }
    fun login()=go {
        val reply=try { api.send("login",buildJsonObject {
            put("phone","+60$sent");put("code",code)
            if(rider) put("role","rider")
            if(step==2){ put("name",name.trim());put("kind",kind) }
        }.toString()).text } catch(e:Rejected){
            // It ran out while they told us who they are, so they need a new one.
            if("code" in e.message.orEmpty()) step=1
            if(step==1) code=""
            throw e
        }
        if(rider && api.json.parseToJsonElement(reply).jsonObject["new"]?.jsonPrimitive?.booleanOrNull==true) step=2
        else { touch.performHapticFeedback(HapticFeedbackType.Confirm);done(reply) }
    }
    fun back(){ if(!busy){ problem=null;step-- } }
    BackHandler(step>0,::back)
    Whole { AnimatedContent(step,label="step",transitionSpec={Motion.drill(targetState>initialState)}){ now-> when(now){
        0 -> {
            val ready=phone.length>=9 && phone[0]=='1'
            // Back to the same number: its code is still good.
            fun next(){ if(phone==sent && System.currentTimeMillis()<again){ problem=null;step=1 } else text() }
            Page({
                Big("Send code",ready,busy,tap=::next)
                if(skip!=null) Plain("Not now",Modifier.fillMaxWidth(),tap=skip)
            }){
                // Typing needs the room.
                @OptIn(ExperimentalLayoutApi::class) val typing=WindowInsets.isImeVisible
                AnimatedVisibility(!typing,enter=expandVertically(Motion.move())+fadeIn(Motion.fade()),exit=shrinkVertically(Motion.move())+fadeOut(Motion.fade())){
                    Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
                        Wordmark(36.dp)
                        Art(art,Modifier.fillMaxWidth().height(220.dp))
                    }
                }
                Title(title,detail)
                Entry("Mobile number",phone,keys=KeyboardOptions(keyboardType=KeyboardType.Phone,imeAction=ImeAction.Done),lead="+60",fills=ContentType.PhoneNumber,
                    problem=problem,act=KeyboardActions { if(ready) next() }){ if(!busy){ phone=local(it);problem=null } }
            }
        }
        1 -> Page({ Big("Continue",code.length==6,busy,tap=::login) },::back){
            Title("Enter the 6-digit code","We sent it in a text to ${spaced(sent)}.")
            Column {
                Digits(code,problem!=null){ if(!busy && it!=code){ code=it;problem=null;if(it.length==6) login() } }
                Problem(problem)
            }
            Column {
                Resend(again){ text() }
                Plain("Change number"){ back() }
            }
        }
        else -> Page({ Big("Start delivering",name.isNotBlank() && kind!="",busy,tap=::login) },::back){
            Title("Who’s delivering?","Shops and customers see your name while you bring their order.")
            Entry("Your name",name,keys=KeyboardOptions(capitalization=KeyboardCapitalization.Words),fills=ContentType.PersonFullName){ name=it.take(60) }
            Section("How will you deliver?",Modifier.padding(top=8.dp))
            Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Way(R.drawable.ic_rider,"Motorcycle","Longer trips. You need a licence, road tax and insurance.",kind=="rider"){ kind="rider" }
                Way(R.drawable.ic_walker,"On foot","Short trips close to you. You need your MyKad and a selfie.",kind=="walker"){ kind="walker" }
            }
            Problem(problem)
        }
    } } }
}

/** One box for each digit, but a single field, so the phone can fill in the whole code from the text message. */
@Composable private fun Digits(code:String,wrong:Boolean,change:(String)->Unit){
    val focus=remember { FocusRequester() }
    LaunchedEffect(Unit){ focus.requestFocus() }
    var here by remember { mutableStateOf(false) }
    val clear=Color.Transparent
    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(clear,clear)){
        BasicTextField(TextFieldValue(code,TextRange(code.length)),{ change(it.text.filter { c-> c in '0'..'9' }.take(6)) },
            Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { here=it.isFocused }.semantics { contentType=ContentType.SmsOtpCode;contentDescription="6-digit code" },
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword,imeAction=ImeAction.Done),singleLine=true,cursorBrush=SolidColor(clear)){ field->
            Box {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){ repeat(6){ n->
                    val next=here && n==code.length
                    val edge by animateColorAsState(if(wrong) palette.danger else if(next) palette.ink else palette.muted,Motion.fade(),label="digit")
                    Box(Modifier.weight(1f).heightIn(min=60.dp).border(if(wrong || next) 2.dp else 1.dp,edge,Soft),Alignment.Center){
                        Text(code.getOrNull(n)?.toString().orEmpty(),style=Type.title,maxLines=1)
                    }
                } }
                // Not seen, but it is where a long press offers to paste.
                Box(Modifier.matchParentSize().alpha(0f)){ field() }
            }
        }
    }
}
@Composable private fun Resend(again:Long,tap:()->Unit){
    fun left()=((again-System.currentTimeMillis()+999)/1000).coerceIn(0,60).toInt()
    var wait by remember(again){ mutableIntStateOf(left()) }
    LaunchedEffect(again){ while(wait>0){ delay(250);wait=left() } }
    Plain(if(wait>0) "Send a new code in $wait s" else "Send a new code",enabled=wait==0,tap=tap)
}
@Composable private fun Way(@DrawableRes icon:Int,title:String,detail:String,on:Boolean,tap:()->Unit){
    val edge by animateColorAsState(if(on) palette.ink else palette.line,Motion.fade(),label="way")
    Row(Modifier.fillMaxWidth().clip(Round).selectable(on,role=Role.RadioButton,onClick=tap).border(if(on) 2.dp else 1.dp,edge,Round).padding(16.dp),
        horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
        Glyph(icon,size=32.dp)
        Column(Modifier.weight(1f)){ Text(title,style=Type.strong);Text(detail,color=palette.muted,style=Type.label.copy(fontWeight=null)) }
        RadioButton(on,null,colors=RadioButtonDefaults.colors(palette.ink))
    }
}
