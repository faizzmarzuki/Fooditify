package my.foodify.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import my.foodify.core.*
import my.foodify.core.R
import my.foodify.app.R as Own

/** Who the order is for. The shop and the rider see these. */
@Composable internal fun Contact(m:Store){
    Column(verticalArrangement=Arrangement.spacedBy(20.dp)){
        Entry("Full name",m.bag.name,keys=KeyboardOptions(KeyboardCapitalization.Words,imeAction=ImeAction.Next),fills=ContentType.PersonFullName){m.bag=m.bag.copy(name=it)}
        Entry("Phone number",m.bag.phone,keys=KeyboardOptions(keyboardType=KeyboardType.Phone,imeAction=ImeAction.Done),fills=ContentType.PhoneNumber){m.bag=m.bag.copy(phone=it)}
    }
}
/** The Profile tab. */
@Composable internal fun Account(m:Store){
    val context=LocalContext.current
    val version=remember { context.packageManager.getPackageInfo(context.packageName,0).versionName }
    var out by remember { mutableStateOf(false) }
    var erase by remember { mutableStateOf(false) }
    // They may come back from the phone's settings with a different answer.
    var can by remember { mutableStateOf(allowed(context)) }
    LifecycleResumeEffect(Unit){ can=allowed(context);onPauseOrDispose {} }
    val on=turnOn(m){ can=allowed(context) }
    val phone=m.local.phone
    LaunchedEffect(Unit){ m.me() }
    Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
        if(phone=="") Panel {
            Title("Keep your orders","Sign in with your phone number to see your orders on any phone. You can also order without an account.")
            Big("Sign in"){ m.go(SIGNIN) }
        } else Row(horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.size(56.dp).background(palette.fill,CircleShape),Alignment.Center){ Glyph(R.drawable.ic_person,size=28.dp) }
            Column(Modifier.weight(1f).semantics(mergeDescendants=true){}){
                Text(m.bag.name.ifBlank { "Signed in" },style=Type.head)
                Text(phone,color=palette.muted)
            }
        }
        Group {
            Item(R.drawable.ic_pin,"Saved places",if(m.local.places.isEmpty()) "Home, work and anywhere else" else m.local.places.joinToString { it.label }){ m.go(PLACES) }
            Item(R.drawable.ic_heart_line,"Saved restaurants",end="${m.local.saved.size}"){ m.go(1) }
            Toggle(Own.drawable.ic_bell,"Notifications",if(m.local.notify && can) "When your order moves on" else if(can) "Off" else "Off in your phone’s settings",m.local.notify && can){ if(it) on() else m.notify(false) }
            Item(Own.drawable.ic_help,"Help","Answers, privacy and terms"){ m.go(HELP) }
        }
        Section("Your details",Modifier.padding(top=8.dp))
        Contact(m)
        if(phone!="") Column(Modifier.padding(top=8.dp)){
            Group {
                Item(R.drawable.ic_out,"Sign out",danger=true){ if(!m.busy) out=true }
                Item(R.drawable.ic_delete,"Delete my account",danger=true){ if(!m.busy) erase=true }
            }
            Problem(m.error)
        }
        Column(Modifier.fillMaxWidth().padding(top=16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
            Wordmark(Modifier.size(110.dp,42.dp))
            Text("Version $version",color=palette.muted,style=Type.small)
        }
    }
    if(out) Confirm("Sign out?","Your orders stay in your account. Your bag, saved places and details are removed from this phone.","Sign out","Stay signed in",close={ out=false }){ m.signOut() }
    if(erase) Confirm("Delete your account?","This deletes your phone number, name, addresses and chats from Foodify, and everything saved on this phone. Past orders stay in our records without your details. You can’t undo this.",
        "Delete account","Keep account",close={ erase=false }){ m.erase() }
}
