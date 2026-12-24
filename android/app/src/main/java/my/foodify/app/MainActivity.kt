@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package my.foodify.app

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.animation.animateContentSize

import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The two wordmark inks anchor the light theme.
private val Cocoa = Color(0xFF523700)
private val Cream = Color(0xFFFFEFC7)
private val Ivory = Color(0xFFFFFCF5)
private val Caramel = Color(0xFF864711)
private val Muted = Color(0xFF705639)
private val Toast = Color(0xFFEAD6AC)
private val FoodifyColors = lightColorScheme(
    primary = Cocoa, onPrimary = Cream, primaryContainer = Cream, onPrimaryContainer = Cocoa,
    secondary = Cocoa, onSecondary = Cream, secondaryContainer = Cream, onSecondaryContainer = Cocoa,
    tertiary = Caramel, onTertiary = Ivory, tertiaryContainer = Toast, onTertiaryContainer = Cocoa,
    background = Cream, onBackground = Cocoa, surface = Ivory, onSurface = Cocoa,
    surfaceVariant = Cream, onSurfaceVariant = Muted, surfaceTint = Cocoa,
    surfaceBright = Ivory, surfaceDim = Toast, surfaceContainerLowest = Ivory,
    surfaceContainerLow = Ivory, surfaceContainer = Ivory, surfaceContainerHigh = Cream,
    surfaceContainerHighest = Toast, outline = Color(0xFF93744A), outlineVariant = Toast,
    inverseSurface = Cocoa, inverseOnSurface = Cream, inversePrimary = Cream
)
private val Round=RoundedCornerShape(20.dp)
private val photos=mapOf("burger" to R.drawable.burger,"pizza" to R.drawable.pizza,
    "sushi" to R.drawable.sushi,"curry" to R.drawable.curry,"bowl" to R.drawable.bowl,
    "cake" to R.drawable.cake,"coffee" to R.drawable.coffee,"fries" to R.drawable.fries,
    "salad" to R.drawable.salad,"rice" to R.drawable.rice,"pasta" to R.drawable.pasta,"ramen" to R.drawable.ramen)

class MainActivity:ComponentActivity(){
    private val store by viewModels<Store>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialExpressiveTheme(motionScheme=MotionScheme.expressive(),colorScheme=FoodifyColors) { Foodify(store) }
        }
    }
}
@Composable private fun Photo(id:String,modifier:Modifier){
    Image(painterResource(photos.getValue(id)),null,modifier,contentScale=ContentScale.Crop)
}
@Composable private fun Heading(s:String){
    Text(s,fontSize=28.sp,fontWeight=FontWeight.ExtraBold,color=Cocoa,lineHeight=34.sp)
}
@Composable private fun Panel(content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().animateContentSize().background(Ivory,Round).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}
@Composable private fun Field(label:String,value:String,change:(String)->Unit){
    OutlinedTextField(value,change,label={Text(label)},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),singleLine=true)
}
@Composable private fun Contact(m:Store){
    Panel {
        Field("Full name",m.bag.name){m.bag=m.bag.copy(name=it)}
        Field("Phone number",m.bag.phone){m.bag=m.bag.copy(phone=it)}
        Field("Street, unit and city",m.bag.address){m.bag=m.bag.copy(address=it)}
    }
}
@Composable private fun Heart(m:Store,s:Shop){
    val saved=s.id in m.local.saved
    FilledIconButton({m.toggle(s.id)},colors=IconButtonDefaults.filledIconButtonColors(containerColor=Ivory)){
        Icon(if(saved) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            if(saved) "Unsave restaurant" else "Save restaurant", tint=Caramel)
    }
}
@Composable private fun Details(s:Shop){
    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row {
            Text(s.name,Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold)
            Text("★ "+s.rating,color=Caramel,fontWeight=FontWeight.Bold)
        }
        Text(s.category+" · "+s.area,color=Muted)
        Text(if(s.closed) "Paused" else "${s.mins}–${s.mins+10} min  ·  "+
            if(s.fee==0) "Free delivery" else rm(s.fee)+" delivery",color=Cocoa,fontWeight=FontWeight.SemiBold)
    }
}
@Composable private fun DishRow(m:Store,s:Shop,i:Dish){
    val n=m.bag.qty[i.id]?:0
    Panel {
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.weight(1f)){
                Text(i.name,fontWeight=FontWeight.Bold)
                Text(i.detail,fontSize=14.sp,lineHeight=19.sp,color=Muted)
            }
            Photo(i.id,Modifier.size(96.dp).clip(Round))
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(rm(i.price),Modifier.weight(1f),fontWeight=FontWeight.Bold)
            if(n>0){
                OutlinedIconButton({m.change(s,i,-1)}){Text("−",fontSize=22.sp)}
                Text("$n",Modifier.padding(horizontal=10.dp))
            }
            if(s.closed || i.sold) Text("Unavailable",color=Caramel)
            else FilledIconButton({m.change(s,i,1)},enabled=n<20){Icon(Icons.Default.Add,"Add one")}
        }
    }
}
@Composable private fun Cost(label:String,cost:Int){
    Row { Text(label,Modifier.weight(1f));Text(rm(cost),fontWeight=FontWeight.Bold) }
}
@Composable private fun Checkout(m:Store,clear:()->Unit){
    val s=m.shop
    val pending=m.local.pending
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)){
        TextButton({m.go(0)}){Text("‹ Explore")}
        Heading("Your bag")
        if(pending!=null){
            Text("Waiting for confirmation · "+rm(pending.total))
            Button({m.send()},enabled=!m.busy){Text("Retry same order")}
        } else if(s!=null && m.count>0){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(s.name,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                TextButton(clear){Text("Clear",color=Caramel)}
            }
            m.lines.forEach { DishRow(m,s,it) }
            TextButton({m.selected=s.id}){Text("＋ Add more")}
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                listOf("Delivery","Pickup").forEachIndexed { n,t->
                    FilterChip(m.bag.pickup==(n==1),{m.bag=m.bag.copy(pickup=n==1)},{Text(t)})
                }
            }
            if(m.bag.pickup) Text("Collect at "+s.area)
            Contact(m)
            Field("Instructions for the kitchen",m.bag.note){m.bag=m.bag.copy(note=it)}
            Field("Promo code (FEAST5)",m.bag.promo){m.bag=m.bag.copy(promo=it.uppercase())}
            if(m.bag.promo!="" && m.discount==0) Text("Use FEAST5 with RM 25 or more, or clear the code.",color=Caramel)
            Panel {
                Cost("Food",m.subtotal);Cost("Delivery",m.fee);Cost("Savings",-m.discount)
                HorizontalDivider();Cost("Cash at handoff",m.total)
            }
            Button({m.send()},Modifier.fillMaxWidth().heightIn(min=54.dp),
                enabled=!m.busy && !s.closed && m.lines.none { it.sold }){
                Text("Place order · "+rm(m.total))
            }
        } else {
            Text("Your bag is empty.")
            Button({m.go(0)}){Text("Find food")}
        }
    }
}
@Composable private fun OrderCard(m:Store,o:Order,reorder:()->Unit){
    Panel {
        Text(m.shops.find { it.id==o.shop }?.name?:o.shop,fontWeight=FontWeight.Bold)
        Text("#"+o.id.take(8)+" · "+o.created.take(10),fontSize=13.sp)
        Text(o.status,color=Cocoa,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        if(o.status!="Cancelled"){
            val stages=listOf("Received","Preparing","Ready","On the way","Completed").filterNot { o.pickup && it=="On the way" }
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                stages.indices.forEach { k->
                    Box(Modifier.weight(1f).height(7.dp).background(if(k<=stages.indexOf(o.status)) Cocoa else Toast,CircleShape))
                }
            }
        }
        Text(o.summary)
        Text((if(o.pickup) "Pickup" else "Delivery")+" · "+rm(o.total))
        if(o.status=="Received") TextButton({m.send(o)},enabled=!m.busy){Text("Cancel order",color=Caramel)}
        if(o.status=="Completed") Row {
            (1..5).forEach { n->
                IconButton({m.send(o,n)},enabled=!m.busy){Text(if(n<=o.rating) "★" else "☆",color=Caramel,fontSize=26.sp)}
            }
        }
        OutlinedButton(reorder,enabled=!m.busy){Text("Order again")}
    }
}

@Composable private fun Foodify(m:Store){
    val tabs=listOf("Explore","Orders","Profile")
    val destinations=listOf(0,3,4)
    val icons=listOf(Icons.Default.Home,Icons.AutoMirrored.Filled.List,Icons.Default.Person)
    val selected=m.shops.find { it.id==m.selected }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("All") }
    var free by rememberSaveable { mutableStateOf(false) }
    var fast by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var reorder by remember { mutableStateOf<Order?>(null) }
    val owner=LocalLifecycleOwner.current
    val scope=rememberCoroutineScope()
    LaunchedEffect(owner,m.page){
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            m.refresh()
            while(true){
                delay(8000)
                if(m.page==3 || m.local.pending!=null) m.refresh()
            }
        }
    }
    BackHandler(selected!=null || m.page!=0){ if(selected!=null) m.selected=null else m.go(0) }
    m.error?.let { msg->
        AlertDialog({m.error=null},title={Text("Foodify")},text={Text(msg)},
            confirmButton={TextButton({m.error=null}){Text("OK")}})
    }
    if(confirm) AlertDialog({confirm=false},title={Text(if(reorder==null) "Clear bag?" else "Replace current bag?")},
        confirmButton={TextButton({m.replace(reorder);confirm=false}){Text("Confirm")}},
        dismissButton={TextButton({confirm=false}){Text("Keep bag")}})
    Scaffold(Modifier.imePadding(),bottomBar={
        Column {
            if(m.count>0 && (m.page!=2 || selected!=null)){
                ExtendedFloatingActionButton(
                    onClick={m.go(2)},containerColor=Cocoa,contentColor=Cream,
                    modifier=Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=8.dp)
                ){
                    Icon(Icons.Default.ShoppingCart,null)
                    Text("  View bag  ·  ${m.count}",Modifier.weight(1f))
                    Text(rm(m.total),fontWeight=FontWeight.Bold)
                }
            }
            ShortNavigationBar(containerColor=Ivory){
                tabs.forEachIndexed { n,t->
                    ShortNavigationBarItem(
                        selected = (if (m.page < 3) 0 else m.page) == destinations[n],
                        onClick = { m.go(destinations[n]) },
                        icon = { Icon(icons[n], null) },
                        label = { Text(t, maxLines = 1) },
                        colors = ShortNavigationBarItemDefaults.colors(
                            selectedIndicatorColor = Cocoa, selectedIconColor = Cream,
                            selectedTextColorTopIconPosition = Cocoa,
                            selectedTextColorStartIconPosition = Cream, unselectedIconColor = Muted,
                            unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    }) { insets->
        Column(Modifier.fillMaxSize().padding(insets),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) TextButton({scope.launch { m.refresh() }}){Text("Offline · Showing saved data · Retry",color=Caramel)}
            key(m.page,m.selected){
                LazyColumn(Modifier.widthIn(max=650.dp).fillMaxSize(),contentPadding=PaddingValues(18.dp),
                    verticalArrangement=Arrangement.spacedBy(14.dp)){
                    when {
                        selected!=null -> {
                            item {
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    TextButton({m.selected=null}){Text("← Back")}
                                    Spacer(Modifier.weight(1f));Heart(m,selected)
                                }
                                Photo(selected.id,Modifier.fillMaxWidth().height(206.dp).clip(Round))
                                Details(selected)
                                Heading("Menu")
                            }
                            items(selected.items){DishRow(m,selected,it)}
                        }
                        m.page==2 -> item { Checkout(m){reorder=null;confirm=true} }
                        m.page==3 -> {
                            item { Heading("Orders") }
                            if(m.local.orders.isEmpty()) item { Text("Your orders will appear here.") }
                            items(m.local.orders,key={it.id}) { o->
                                OrderCard(m,o){if(m.count>0){reorder=o;confirm=true}else m.replace(o)}
                            }
                        }
                        m.page==4 -> item {
                            Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
                                Heading("Your profile")
                                Text("Contact & delivery",fontWeight=FontWeight.Bold)
                                Contact(m)
                                Text("Saved on this device",color=Cocoa)
                                FilledTonalButton({m.go(1)},Modifier.fillMaxWidth().heightIn(min=54.dp)){
                                    Icon(Icons.Default.Favorite,null)
                                    Text("  Saved places",Modifier.weight(1f))
                                    Text("${m.local.saved.size}   ›")
                                }
                                Column(Modifier.fillMaxWidth().background(Ivory,RoundedCornerShape(30.dp)).padding(22.dp),
                                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                                    Image(painterResource(R.drawable.foodify),"Foodify",Modifier.size(190.dp,74.dp))
                                }
                            }
                        }
                        else -> {
                            if(m.page==0){
                                item {
                                    Row(verticalAlignment=Alignment.CenterVertically){
                                        Column(Modifier.weight(1f).clickable { m.go(4) }){
                                            Text("DELIVER TO",fontSize=12.sp,color=Caramel,fontWeight=FontWeight.Bold)
                                            Text(m.bag.address.ifBlank { "Kuala Lumpur" }+" ▾",fontWeight=FontWeight.Bold,maxLines=1)
                                        }
                                        Image(painterResource(R.drawable.foodify),"Foodify",Modifier.size(116.dp,45.dp))
                                    }
                                }
                                item {
                                    TextField(query,{query=it},Modifier.fillMaxWidth().clip(Round),
                                        placeholder={Text("Search dishes or restaurants")},singleLine=true,
                                        leadingIcon={Icon(Icons.Default.Search,null)},
                                        trailingIcon={if(query.isNotEmpty()) IconButton({query=""}){Icon(Icons.Default.Close,"Clear")}},
                                        colors=TextFieldDefaults.colors(focusedContainerColor=Ivory,unfocusedContainerColor=Ivory,
                                            focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent))
                                }
                                if(query.isEmpty()) item {
                                    Box(Modifier.fillMaxWidth().heightIn(min=156.dp).clip(Round).clickable {
                                        m.bag=m.bag.copy(promo="FEAST5")
                                        m.error="FEAST5 applied. Spend RM 25 on food to save RM 5."
                                    }){
                                        Photo("sushi",Modifier.matchParentSize())
                                        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Cocoa,Cocoa.copy(alpha=.92f),Color.Transparent))))
                                        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                            Image(painterResource(R.drawable.foodify_light),"Foodify",Modifier.size(85.dp,32.dp))
                                            Text("RM 5 off",fontSize=32.sp,fontWeight=FontWeight.Black,color=Cream)
                                            Text("On food from RM 25",color=Cream)
                                            Text("Use FEAST5  →",Modifier.background(Cream,CircleShape).padding(10.dp),color=Cocoa,fontWeight=FontWeight.Bold,fontSize=13.sp)
                                        }
                                    }
                                }
                                item {
                                    LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        items(listOf("All")+m.shops.map { it.category }){ c->
                                            FilterChip(category==c,{category=c},{Text(c)},shape=CircleShape)
                                        }
                                    }
                                    Row(verticalAlignment=Alignment.CenterVertically){
                                        Heading("Around you")
                                        Spacer(Modifier.weight(1f))
                                        FilledTonalButton({m.go(1)}){
                                            Icon(Icons.Default.Favorite,null,Modifier.size(18.dp))
                                            Text(" Saved")
                                        }
                                    }
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        FilterChip(free,{free=!free},{Text("Free delivery")},shape=CircleShape)
                                        FilterChip(fast,{fast=!fast},{Text("Fastest")},shape=CircleShape)
                                    }
                                }
                            } else item { TextButton({m.go(0)}){Text("‹ Explore")}; Heading("Saved places") }
                            val results=m.shops.filter { s->
                                if(m.page==1) s.id in m.local.saved else
                                    (!free || s.fee==0) && (category=="All" || category==s.category) &&
                                    (listOf(s.name,s.area,s.category)+s.items.map { it.name }).any { it.contains(query,true) }
                            }.sortedBy { if(fast && m.page==0) it.mins else 0 }
                            if(results.isEmpty()) item { Text(if(m.page==1) "Tap a heart to save a place." else "No matches. Try another search or filter.") }
                            items(results,key={it.id}) { s->
                                Box(Modifier.clip(Round).background(Ivory).clickable { m.selected=s.id }){
                                    Column {
                                        Photo(s.id,Modifier.fillMaxWidth().height(180.dp))
                                        Details(s)
                                    }
                                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)){Heart(m,s)}
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
