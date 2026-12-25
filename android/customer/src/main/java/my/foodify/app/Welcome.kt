package my.foodify.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import my.foodify.core.*
import my.foodify.core.R

/** The first launch: what Foodify is, then where the food goes. Every step can be skipped. */
@Composable internal fun Welcome(m:Store){
    var page by rememberSaveable { mutableStateOf("") }
    BackHandler(page=="door"){ m.error=null;page="" }
    AnimatedContent(page,label="welcome",transitionSpec={ Motion.drill(targetState!="") }){ now-> when(now){
        "account" -> PhoneSignIn(m.api,"Welcome back","Sign in with your phone number to see your orders.",R.drawable.welcome,skip={ page="door" }){ m.signed(it);page="door" }
        "door" -> Column(Modifier.fillMaxSize().navigationBarsPadding(),horizontalAlignment=Alignment.CenterHorizontally){
            val locate=locating(m)
            Box(Modifier.widthIn(max=650.dp)){ Page({
                Problem(m.error)
                Big("Use my location",busy=m.finding,tap=locate)
                Quiet("Type my address",Modifier.fillMaxWidth()){ m.error=null;m.welcomed();m.asking=Draft() }
                Plain("Not now",Modifier.fillMaxWidth()){ m.error=null;m.welcomed() }
            }){
                Art(R.drawable.location_permission,Modifier.fillMaxWidth().height(260.dp))
                Title("Where should we deliver?","Your location puts the pin near your door and shows what delivery costs. We only look when you tap the button, and you can move the pin.")
            } }
        }
        else -> Column(Modifier.fillMaxSize().systemBarsPadding(),horizontalAlignment=Alignment.CenterHorizontally){
            Wordmark(Modifier.padding(top=16.dp).size(130.dp,50.dp))
            // The picture gets whatever the words and buttons leave.
            Art(R.drawable.welcome,Modifier.widthIn(max=650.dp).weight(1f).padding(16.dp))
            Column(Modifier.widthIn(max=650.dp).padding(16.dp,0.dp,16.dp,12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Heading("Good food from close by")
                    Text("Order from restaurants around you and follow your rider to the door.",color=palette.muted)
                }
                Big("Get started"){ page="door" }
                Plain("I have an account",Modifier.fillMaxWidth()){ page="account" }
            }
        }
    } }
}
