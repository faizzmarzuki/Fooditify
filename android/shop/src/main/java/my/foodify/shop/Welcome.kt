package my.foodify.shop

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import my.foodify.core.*
import my.foodify.core.R

/** Everything before there is a key: what the app is, signing in, and asking to join. */
@Composable internal fun Welcome(m:Store){
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    fun open(to:String?){ m.error=null;page=to }
    LaunchedEffect(m.applied){ if(m.applied!=null) page="sent" }
    Leave(page!=null){ open(null) }
    AnimatedContent(page,Modifier.slips(),label="welcome",transitionSpec={ if(targetState=="sent") Motion.through() else Motion.drill(targetState!=null) }){
        when(it){
            "key" -> SignIn(m){ open(null) }
            "apply" -> Apply(m){ open(null) }
            "help" -> HelpPage(m.api,"shop"){ open(null) }
            "sent" -> Sent(m.applied?:remember { m.applied }.orEmpty()){ open(null);m.applied=null }
            else -> Page({
                Big("Sign in with a shop key"){ open("key") }
                Quiet("Bring my shop to Foodify",Modifier.fillMaxWidth()){ open("apply") }
                Plain("Help",Modifier.fillMaxWidth()){ open("help") }
            }){
                Wordmark(Modifier.size(120.dp,46.dp))
                if(m.replaced) Panel {
                    Mark("This device was signed out",false,style=Type.strong)
                    Text("Foodify gave your shop a new key, so the old one stopped working. New orders can’t ring here until you sign in with the new key.")
                }
                Art(R.drawable.shop_welcome,Modifier.fillMaxWidth().height(220.dp))
                Title("Your shop on Foodify","Take orders, cook, and hand them to a rider, all from this screen.")
            }
        }
    }
}
@Composable private fun SignIn(m:Store,back:()->Unit){
    var key by rememberSaveable { mutableStateOf("") }
    Page({
        Problem(m.error)
        Big("Sign in",key.isNotBlank(),m.busy){ m.signIn(key) }
    },back,"Sign in"){
        Text(if(m.replaced) "Your old key was replaced. Paste the new one here." else "Paste the shop key your Foodify admin gave you.",color=palette.muted)
        Entry("Shop key",key,keys=KeyboardOptions(keyboardType=KeyboardType.Password)){ key=it }
    }
}
@Composable private fun Apply(m:Store,back:()->Unit){
    var shop by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var area by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    fun words(type:KeyboardType=KeyboardType.Text,next:ImeAction=ImeAction.Next)=KeyboardOptions(KeyboardCapitalization.Words,keyboardType=type,imeAction=next)
    Page({
        Problem(m.error)
        Big("Ask to join",listOf(shop,name,area,phone).all(String::isNotBlank),m.busy){ m.apply(shop,name,area,phone) }
    },back,"Bring your shop to Foodify"){
        Text("Tell us about your shop. We’ll call you to set it up.",color=palette.muted)
        Entry("Shop name",shop,keys=words()){ shop=it.take(80) }
        Entry("Your name",name,keys=words()){ name=it.take(80) }
        Entry("Area, for example Bangsar",area,keys=words()){ area=it.take(80) }
        Entry("Mobile number",phone,keys=words(KeyboardType.Phone,ImeAction.Done)){ phone=it.take(20) }
    }
}
@Composable private fun Sent(phone:String,back:()->Unit){
    Page({ Big("Done",tap=back) }){
        Spacer(Modifier.height(24.dp))
        Tick()
        Title("We’ll call you","Foodify will call $phone. After the call you get a shop key. Come back here and sign in with it.")
    }
}
