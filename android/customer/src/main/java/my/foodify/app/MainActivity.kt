@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,ExperimentalSharedTransitionApi::class,ExperimentalLayoutApi::class,androidx.compose.material3.ExperimentalMaterial3Api::class)
package my.foodify.app

import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import kotlin.math.abs
import my.foodify.core.*
import my.foodify.core.R

class MainActivity:ComponentActivity(){
    private val store by viewModels<Store>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FoodifyTheme { Foodify(store) }
        }
    }
}
@Composable private fun Contact(m:Store){
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Entry("Full name",m.bag.name){m.bag=m.bag.copy(name=it)}
        Entry("Phone number",m.bag.phone,keys=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Phone)){m.bag=m.bag.copy(phone=it)}
        Entry("Street, unit and city",m.bag.address){m.bag=m.bag.copy(address=it)}
        val home=m.home
        if(m.bag.pickup) return@Column
        if(home==null) Quiet("Set your door on the map",Modifier.fillMaxWidth(),R.drawable.ic_pin){m.place()}
        else Column(Modifier.fillMaxWidth().border(1.dp,palette.line,Soft).clip(Soft)){
            LiveMap(null,home,Modifier.fillMaxWidth().height(140.dp),still=true)
            Box(Modifier.padding(horizontal=16.dp)){ Item(R.drawable.ic_pin,"Your door","Riders go to this pin. Tap to move it."){m.place()} }
        }
    }
}
/** Where the food goes, to the door. The address finds the street and the pin does the rest. */
@Composable private fun Door(m:Store){
    val old=remember { m.home }
    var at by remember { mutableStateOf(old) }
    var spot by remember { mutableStateOf(old) }
    var looking by remember { mutableStateOf(old==null) }
    var kept by remember { mutableStateOf(false) }
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit){
        if(old!=null) return@LaunchedEffect
        val found=m.locate()
        val last=m.bag.to
        // Adding a unit number should not lose the spot they already chose. .003 degrees is about 300 metres.
        kept=last!=null && (found==null || abs(found[0]-last[0])<.003 && abs(found[1]-last[1])<.003)
        at=if(kept) last else found
        // Somewhere they moved to while waiting wins.
        if(!moved) spot=at
        looking=false
    }
    var tall by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize()){
        // Runs on under the sheet's round corners.
        PinMap(at,Modifier.fillMaxSize().padding(bottom=(with(LocalDensity.current){ tall.toDp() }-24.dp).coerceAtLeast(0.dp)),PaddingValues(bottom=24.dp)){ moved=true;spot=it }
        Tool(R.drawable.ic_back,"Back",Modifier.statusBarsPadding().padding(16.dp,8.dp),floats=true){m.placed()}
        Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { tall=it.height },RoundedCornerShape(24.dp,24.dp),palette.surface,palette.ink,shadowElevation=12.dp){
            Column(Modifier.navigationBarsPadding().padding(16.dp,20.dp,16.dp,12.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                if(spot!=null && kept && !moved) Title("Is this still your door?","Your address changed. Move the map if the pin is no longer on it.")
                else if(spot!=null && old==null && !moved) Title("Is the pin on your door?","This is our best guess from your address. Move the map until the pin is on your door.")
                else if(spot!=null) Title("Is the pin on your door?","Move the map to place it exactly. Riders go where the pin is.")
                else if(looking) Title("Finding your address",m.bag.address)
                else Title("Where is your door?",(if(at==null) "We couldn’t find this address. " else "")+"Zoom in and move the map until the pin is on your door.")
                Big("Use this spot",spot!=null || looking,spot==null && looking){ m.placed(spot) }
            }
        }
    }
}
@Composable private fun Heart(m:Store,s:Shop){
    val saved=s.id in m.local.saved
    Tool(if(saved) R.drawable.ic_heart else R.drawable.ic_heart_line,if(saved) "Unsave restaurant" else "Save restaurant",floats=true,tint=if(saved) palette.danger else palette.ink){m.toggle(s.id)}
}
@Composable private fun Details(s:Shop,modifier:Modifier=Modifier,large:Boolean=false){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(2.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
            Text(s.name,Modifier.weight(1f),style=if(large) Type.title else Type.head)
            Glyph(R.drawable.ic_star,size=18.dp)
            Text(s.rating,Modifier.semantics { contentDescription="Rated ${s.rating}" },style=Type.strong)
        }
        // The fee is on every card, so it is never a surprise at checkout.
        Text(s.away?.let { AnnotatedString(it) }?: buildAnnotatedString {
            withStyle(SpanStyle(fontWeight=FontWeight.SemiBold)){ append(s.delivery) }
            append("  ·  ${s.wait}")
        })
        Text(s.category+"  ·  "+s.area,color=palette.muted)
        if(s.halal!=null) Badge(R.drawable.ic_verified,"Halal certified")
    }
}
@Composable private fun Badge(icon:Int,text:String){
    Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){ Glyph(icon,palette.good,18.dp);Text(text,color=palette.good,style=Type.label) }
}
private val Shop.delivery get()=when {
    km==null -> "Delivery from "+rm(fee)
    tooFar -> "Too far to deliver"
    else -> rm(fee)+" delivery"
}
private val Shop.wait get()="$mins–${mins+10} min"
@Composable private fun Veg()=Badge(R.drawable.ic_leaf,"Vegetarian")
/** A dish on the menu, or one line of the bag. */
@Composable private fun DishRow(m:Store,s:Shop,i:Dish,line:Line?=null){
    val out=s.away!=null || i.sold
    Row(Modifier.fillMaxWidth().clickable(onClickLabel=if(line==null) "Choose" else "Change"){ m.choosing=Choosing(s.id,i.id,line?.key) }
        .padding(vertical=16.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)){
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(i.name,style=Type.strong)
            Text(if(line!=null) rm(line.unit) else if(i.sizes.isEmpty()) rm(i.price) else "From "+rm(i.from))
            if(line==null){
                Text(i.detail,style=Type.label.copy(fontWeight=FontWeight.Normal),color=palette.muted,maxLines=3,overflow=TextOverflow.Ellipsis)
                if(i.veg) Veg()
            } else {
                line.pick.chosen.forEach { Text(it,style=Type.small,color=palette.muted) }
                if(line.pick.note!="") Text("“${line.pick.note}”",style=Type.small,color=palette.muted)
                if(!out) Text("Change",style=Type.label,textDecoration=TextDecoration.Underline)
            }
            if(out) Mark("Unavailable",false)
        }
        Box(Modifier.size(112.dp)){
            Photo(i.art,Modifier.fillMaxSize().clip(Round).alpha(if(out) .45f else 1f))
            // On the menu one dish can be several lines, which only the bag can tell apart.
            val mine=if(line!=null) listOf(line) else if(m.bag.shop==s.id) m.lines.filter { it.dish.id==i.id } else emptyList()
            val pick=line?.pick?:Pick(i.id)
            Stepper(i.name,mine.sumOf { it.n },Modifier.align(Alignment.BottomEnd).padding(4.dp),
                less=if(mine.singleOrNull()?.key==pick.key) {{ m.change(s,pick,-1) }} else null,
                more=if(out) null else if(line==null && i.custom) {{ m.choosing=Choosing(s.id,i.id) }} else {{ m.change(s,pick,1) }})
        }
    }
}
/** A round + on the photo, which opens into − 1 + once the dish is in the bag. */
@Composable private fun Stepper(name:String,n:Int,modifier:Modifier,less:(()->Unit)?,more:(()->Unit)?){
    if(more==null && n==0) return
    Surface(modifier,CircleShape,palette.surface,palette.ink,shadowElevation=3.dp){
        Row(Modifier.animateContentSize(Motion.quick()),verticalAlignment=Alignment.CenterVertically){
            if(n>0){
                if(less!=null) IconButton(less,Modifier.size(44.dp).semantics { contentDescription="Remove one $name" }){Glyph(R.drawable.ic_less)}
                // Sized to its space, which large text would overflow.
                Rolling("$n",Modifier.padding(start=if(less==null) 14.dp else 0.dp).widthIn(min=22.dp).wrapContentWidth(),Type.strong.copy(fontSize=with(LocalDensity.current){16.dp.toSp()}))
            }
            if(more!=null) IconButton(more,Modifier.size(44.dp).semantics { contentDescription="Add one $name" },enabled=n<20){Glyph(R.drawable.ic_add)}
        }
    }
}
/** Size, extras, a note and how many, all on one sheet with the price in sight. */
@Composable private fun DishSheet(m:Store,c:Choosing,s:Shop,i:Dish){
    val old=m.lines.find { it.key==c.line }
    var size by rememberSaveable { mutableStateOf(old?.pick?.size.orEmpty()) }
    var extras by rememberSaveable { mutableStateOf(old?.pick?.extras.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(old?.pick?.note.orEmpty()) }
    var n by rememberSaveable { mutableIntStateOf(old?.n?:1) }
    // The menu can change while the sheet is open.
    val pick=Pick(i.id,size,i.extras.map { it.name }.filter { it in extras },note.trim())
    val unit=i.unit(pick)
    val out=s.away!=null || i.sold
    val sheet=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded))
    val scope=rememberCoroutineScope()
    ModalBottomSheet({m.choosing=null},sheetState=sheet,containerColor=palette.surface,contentColor=palette.ink){
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Photo(i.art,Modifier.fillMaxWidth().height(200.dp).clip(Round))
            Heading(i.name,Modifier.padding(top=8.dp))
            if(i.detail!="") Text(i.detail,color=palette.muted)
            if(i.veg) Veg()
            if(i.sizes.isNotEmpty()){
                Group("Size","Required")
                i.sizes.forEach { o-> Option(o.name,rm(i.price+o.price),Modifier.selectable(size==o.name,role=Role.RadioButton){size=o.name}){ RadioButton(size==o.name,null,colors=RadioButtonDefaults.colors(palette.ink)) } }
            }
            if(i.extras.isNotEmpty()){
                Group("Extras","Optional")
                i.extras.forEach { o->
                    val on=o.name in extras
                    Option(o.name,if(o.price==0) "Free" else "+"+rm(o.price),Modifier.toggleable(on,role=Role.Checkbox){ extras=if(it) extras+o.name else extras-o.name }){
                        Checkbox(on,null,colors=CheckboxDefaults.colors(palette.ink,checkmarkColor=palette.surface))
                    }
                }
            }
            Group("Note for the kitchen","Optional")
            Entry("For example, no onions",note,lines=3){note=it.take(140)}
        }
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Stepper(i.name,n,Modifier,{ if(n>1) n-- },{ if(n<20) n++ })
            Big(if(out) "Unavailable" else if(unit==null) "Choose a size" else if(old==null) "Add" else "Update",unit!=null && !out,
                amount=unit?.takeIf { !out }?.let { rm(it*n) },modifier=Modifier.weight(1f)){
                if(old!=null) m.edit(s,old.key,pick,n) else m.change(s,pick,n)
                scope.launch { sheet.hide() }.invokeOnCompletion { m.choosing=null }
            }
        }
    }
}
@Composable private fun Group(name:String,need:String){
    Row(Modifier.fillMaxWidth().padding(top=16.dp).semantics(mergeDescendants=true){heading()},verticalAlignment=Alignment.CenterVertically){
        Text(name,Modifier.weight(1f),style=Type.head)
        Text(need,style=Type.small,color=palette.muted)
    }
}
@Composable private fun Option(name:String,price:String,tap:Modifier,mark:@Composable ()->Unit){
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        mark();Text(name,Modifier.weight(1f));Text(price)
    }
}
/** Something the customer finished before, ready to go back in the bag. */
@Composable private fun Again(s:Shop,o:Order,tap:()->Unit){
    Column(Modifier.width(220.dp).press(tap).semantics(mergeDescendants=true){role=Role.Button},verticalArrangement=Arrangement.spacedBy(2.dp)){
        Photo(s.art,Modifier.fillMaxWidth().height(120.dp).clip(Round))
        Text(s.name,Modifier.padding(top=8.dp),style=Type.strong,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(o.summary,style=Type.small,color=palette.muted,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(s.delivery+"  ·  "+s.wait,style=Type.small,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
/** A category, shown by one of its dishes. */
@Composable private fun Kind(name:String,photo:String,on:Boolean,tap:()->Unit){
    val ring by animateFloatAsState(if(on) 1f else 0f,Motion.fade(),label="ring")
    Column(Modifier.press(tap).semantics(mergeDescendants=true){this.selected=on;role=Role.Tab},
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
        Photo(photo,Modifier.border(2.dp,palette.ink.copy(alpha=ring),CircleShape).padding(4.dp).size(60.dp).clip(CircleShape))
        Text(name,style=Type.small,fontWeight=if(on) FontWeight.SemiBold else null)
    }
}
/** What is on screen. Changing any of it moves to the new screen. */
private data class Place(val page:Int,val shop:String?,val order:String?,val door:Boolean)

/** A shop's page. The tapped photo grows into the header, which shrinks to a title bar on scroll. */
@Composable private fun ShopPage(m:Store,s:Shop,veg:Boolean,only:(Boolean)->Unit,photo:Modifier,above:Modifier){
    val some=s.items.any { it.veg }
    val dishes=if(veg && some) s.items.filter { it.veg } else s.items
    val list=rememberLazyListState()
    val bar=WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val tall=240.dp+bar
    val start=with(LocalDensity.current){ (tall-bar-130.dp).toPx() }
    val span=with(LocalDensity.current){ 60.dp.toPx() }
    // 0 with the photo open, 1 once the title bar has replaced it.
    val folded by remember { derivedStateOf {
        if(list.firstVisibleItemIndex>0) 1f else ((list.firstVisibleItemScrollOffset-start)/span).coerceIn(0f,1f)
    } }
    Box(Modifier.widthIn(max=650.dp).fillMaxSize()){
        LazyColumn(state=list,contentPadding=PaddingValues(bottom=24.dp+WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())){
            item {
                Box {
                    Photo(s.art,Modifier.graphicsLayer { if(list.firstVisibleItemIndex==0) translationY=list.firstVisibleItemScrollOffset/2f }
                        .then(photo).fillMaxWidth().height(tall))
                    Column(Modifier.padding(top=tall-24.dp).then(above).fillMaxWidth()
                        .background(palette.surface,RoundedCornerShape(topStart=24.dp,topEnd=24.dp)).padding(16.dp,20.dp,16.dp,0.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Details(s,large=true)
                        s.halal?.let { Text("Certificate ${it.number}, valid until ${it.day}",style=Type.small,color=palette.muted) }
                        if(s.closed) Notice(R.drawable.shop_closed,"Paused for now","This restaurant isn’t taking orders. Check back soon.")
                        else s.shut?.let { Notice(R.drawable.shop_closed,"Closed now","$it. You can still look at the menu.") }
                        if(some && !s.items.all { it.veg }) Chip("Vegetarian only",veg){only(!veg)}
                        Heading("Menu",Modifier.padding(top=12.dp))
                    }
                }
            }
            if(s.items.isEmpty()) item { Notice(R.drawable.menu_empty,"No dishes yet","This restaurant is still setting up its menu.") }
            itemsIndexed(dishes,key={_,i->i.id}){ n,i-> Column(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade()).padding(horizontal=16.dp)){
                if(n>0) HorizontalDivider()
                DishRow(m,s,i)
            } }
            s.hours?.let { h-> item { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Section("Opening hours")
                Daily(h)
            } } }
        }
        val ground=palette.surface
        // Keeps the clock readable over a dark or busy photo.
        Box(above.fillMaxWidth().height(bar+24.dp).background(Brush.verticalGradient(listOf(ground.copy(alpha=.75f),Color.Transparent))))
        Row(above.fillMaxWidth().drawBehind { drawRect(ground,alpha=folded) }.statusBarsPadding().padding(horizontal=16.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically){
            Tool(R.drawable.ic_back,"Back",floats=true){m.selected=null}
            Text(s.name,Modifier.weight(1f).padding(horizontal=8.dp).graphicsLayer { alpha=folded }.clearAndSetSemantics {},style=Type.head,textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
            Heart(m,s)
        }
    }
}
@Composable private fun Cost(label:String,cost:Int,total:Boolean=false){
    Row { Text(label,Modifier.weight(1f),style=if(total) Type.head else Type.body);Text(rm(cost),style=if(total) Type.head else Type.body) }
}
@Composable private fun Checkout(m:Store,clear:()->Unit){
    val s=m.shop
    val pending=m.local.pending
    Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Tool(R.drawable.ic_back,"Explore"){m.go(0)}
            Spacer(Modifier.weight(1f))
            if(pending==null && s!=null && m.count>0) Plain("Clear",danger=true,tap=clear)
        }
        Heading("Your bag")
        if(pending!=null){
            if(m.offline) Notice(R.drawable.no_connection,"No connection","Your order isn’t confirmed yet. Reconnect and retry.")
            Text("Waiting for confirmation  ·  "+rm(pending.total))
            Big("Retry same order",busy=m.busy){m.send()}
        } else if(s!=null && m.count>0){
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()){
                listOf("Delivery","Pickup").forEachIndexed { n,t->
                    SegmentedButton(m.bag.pickup==(n==1),{m.bag=m.bag.copy(pickup=n==1)},SegmentedButtonDefaults.itemShape(n,2),icon={},
                        colors=SegmentedButtonDefaults.colors(palette.ink,palette.surface,palette.ink,inactiveBorderColor=palette.line)){Text(t)}
                }
            }
            Column {
                Text(s.name,style=Type.head)
                (s.away?:if(s.tooFar && !m.bag.pickup) "Too far to deliver to this address" else null)?.let { Mark(it,false) }?:Text(if(m.bag.pickup) "Collect at "+s.area else "Arrives in about "+s.wait,color=palette.muted)
            }
            Column {
                m.lines.forEachIndexed { n,l-> if(n>0) HorizontalDivider(); DishRow(m,s,l.dish,l) }
            }
            Quiet("Add more",Modifier.fillMaxWidth(),R.drawable.ic_add){m.selected=s.id}
            Section(if(m.bag.pickup) "Your details" else "Deliver to",Modifier.padding(top=8.dp))
            Contact(m)
            Entry("Instructions for the kitchen",m.bag.note,lines=3){m.bag=m.bag.copy(note=it)}
            Entry("Promo code (FEAST5)",m.bag.promo){m.bag=m.bag.copy(promo=it.uppercase())}
            if(m.bag.promo=="FEAST5" && m.discount==0) Text("Add "+rm(m.feast-m.subtotal)+" of food to get RM 5 off.",color=palette.muted)
            else if(m.bag.promo!="" && m.discount==0) Mark("Use FEAST5, or clear the code.",false)
            HorizontalDivider()
            Cost("Food",m.subtotal);if(!m.bag.pickup && !s.tooFar) Cost("Delivery, "+(s.km?.let { "$it km" }?:"first ${s.rate.free} km"),m.fee)
            if(m.discount>0) Cost("Savings",-m.discount)
            Cost("Cash at handoff",m.total,true)
        } else if(m.page==2){ // Not while this page fades out after ordering.
            Notice(R.drawable.empty_bag,"Your bag is empty","Add a dish to get started.")
            Big("Find food"){m.go(0)}
        }
    }
}
/** One order in the list. It opens to everything else. */
@Composable private fun OrderRow(m:Store,o:Order,reorder:()->Unit){
    val shop=m.shops.find { it.id==o.shop }
    Column(Modifier.fillMaxWidth().clickable { m.tracking=o.id }.padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(Modifier.semantics(mergeDescendants=true){role=Role.Button},horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
            Photo(shop?.art?:o.shop,Modifier.size(64.dp).clip(Soft))
            Column(Modifier.weight(1f)){
                Text(shop?.name?:o.shop,style=Type.strong)
                Text(o.summary,color=palette.muted,style=Type.label.copy(fontWeight=FontWeight.Normal),maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(o.status+"  ·  "+rm(o.total),style=Type.label)
                Text(o.placed,color=palette.muted,style=Type.small)
            }
            Glyph(R.drawable.ic_more,palette.muted,20.dp)
        }
        if(o.active) Steps(o.stages.size,o.stages.indexOf(o.status))
        else Quiet("Order again",enabled=!m.busy,tap=reorder)
    }
}

@Composable private fun Foodify(m:Store){
    val tabs=listOf("Explore","Orders","Profile")
    val destinations=listOf(0,3,4)
    val icons=listOf(R.drawable.ic_home,R.drawable.ic_orders,R.drawable.ic_person)
    val selected=m.shops.find { it.id==m.selected }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("All") }
    var halal by rememberSaveable { mutableStateOf(false) }
    var veg by rememberSaveable { mutableStateOf(false) }
    var fast by rememberSaveable { mutableStateOf(false) }
    var top by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var reorder by remember { mutableStateOf<Order?>(null) }
    fun again(o:Order){ if(m.count>0){reorder=o;confirm=true}else m.replace(o) }
    val owner=LocalLifecycleOwner.current
    val scope=rememberCoroutineScope()
    LaunchedEffect(owner){ owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){ m.watch() } }
    val order=m.local.orders.find { it.id==m.tracking }
    BackHandler(selected!=null || m.page!=0){
        if(m.placing) m.placed() else if(selected!=null) m.selected=null else if(m.tracking!=null) m.tracking=null else m.go(0)
    }
    val home=rememberLazyListState()
    // Back from the map to the same spot in the bag, but a new visit starts at the top.
    val checkout=rememberLazyListState()
    LaunchedEffect(m.page){ if(m.page==2) checkout.scrollToItem(0) }
    val touch=LocalHapticFeedback.current
    var had by remember { mutableIntStateOf(m.count) }
    LaunchedEffect(m.count){ if(m.count>had) touch.performHapticFeedback(HapticFeedbackType.TextHandleMove);had=m.count }
    m.error?.let { msg->
        AlertDialog({m.error=null},title={Text("Foodify")},text={Text(msg)},confirmButton={ Plain("OK"){m.error=null} })
    }
    if(confirm) Confirm(if(reorder==null) "Clear bag?" else "Replace current bag?",null,if(reorder==null) "Clear bag" else "Replace","Keep bag",close={confirm=false}){ m.replace(reorder) }
    m.choosing?.let { c-> key(c){
        val s=m.shops.find { it.id==c.shop }
        val i=s?.items?.find { it.id==c.dish }
        if(s!=null && i!=null) DishSheet(m,c,s,i)
    } }
    val top0=selected==null && order==null && !m.placing && m.page in destinations
    val bag=m.count>0 && !m.placing && (m.page!=2 || selected!=null) && (selected!=null || order==null)
    val place=m.shop?.takeIf { m.page==2 && !m.placing && selected==null && m.count>0 && m.local.pending==null }
    Scaffold(Modifier.imePadding(),contentWindowInsets=WindowInsets(0),bottomBar={
        // Typing needs the room.
        if(!WindowInsets.isImeVisible) Column(if(!top0 && (bag || place!=null)) Modifier.navigationBarsPadding() else Modifier){
            AnimatedVisibility(bag,enter=slideInVertically(Motion.move()){it}+expandVertically(Motion.move()),exit=slideOutVertically(Motion.move()){it}+shrinkVertically(Motion.move())){
                Button({m.go(2)},Modifier.fillMaxWidth().padding(16.dp,8.dp).heightIn(min=60.dp),shape=Round,contentPadding=PaddingValues(16.dp,8.dp)){
                    Box(Modifier.defaultMinSize(28.dp,28.dp).background(OnMango,CircleShape),Alignment.Center){ Rolling("${m.count}",style=Type.label.copy(Mango)) }
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)){
                        Text("View bag")
                        if(!m.bag.pickup) m.shop?.let { Text(if(it.km==null || it.tooFar) it.delivery else "Includes "+it.delivery,style=Type.small) }
                    }
                    Rolling(rm(m.total))
                }
            }
            // The total and the button stay in sight for the whole page.
            if(place!=null) Dock(true){ Big("Place order",place.away==null && (m.bag.pickup || !place.tooFar) && m.lines.none { it.dish.sold },m.busy,rm(m.total)){m.send()} }
            AnimatedVisibility(top0,enter=expandVertically(Motion.move()),exit=shrinkVertically(Motion.move())){ Column {
                HorizontalDivider()
                ShortNavigationBar(containerColor=palette.surface){
                    tabs.forEachIndexed { n,t->
                        ShortNavigationBarItem(m.page==destinations[n],{m.go(destinations[n])},{Glyph(icons[n])},{Text(t,maxLines=1)},
                            colors=ShortNavigationBarItemDefaults.colors(palette.ink,palette.ink,palette.ink,palette.fill,palette.muted,palette.muted))
                    }
                }
            } }
        }
    }) { insets->
        Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) Box(Modifier.background(palette.surface).statusBarsPadding()){ Offline("Offline. Showing saved data. Tap to retry."){scope.launch { m.refresh() }} }
            val here=Place(m.page,selected?.id,order?.id,m.placing)
            // Below the offline line there is no status bar left to avoid.
            val clear=if(m.offline) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier
            SharedTransitionLayout(clear){ AnimatedContent(here,label="screen",transitionSpec={
                if(targetState.door!=initialState.door && targetState.page==initialState.page) Motion.drill(targetState.door)
                else if(targetState.shop==initialState.shop && targetState.order!=initialState.order) Motion.drill(targetState.order!=null) else Motion.through()
            }){ place->
                val screen=this
                // Only between a shop's card and its page, so the photo flies from one to the other.
                @Composable fun flying(id:String)=Modifier.sharedElement(rememberSharedContentState(id),screen,
                    boundsTransform={_,_->Motion.move()},clipInOverlayDuringTransition=OverlayClip(Round))
                val shop=m.shops.find { it.id==place.shop }
                val shown=m.local.orders.find { it.id==place.order }
                // The door's map has no bar below it, and must not jump when the bag's bar returns.
                Box(Modifier.fillMaxSize().background(palette.surface).then(if(place.door) Modifier else Modifier.padding(insets)),contentAlignment=Alignment.TopCenter){
                if(place.door) Door(m)
                else if(shop!=null) ShopPage(m,shop,veg,{veg=it},flying(shop.id),
                    // Keeps the name and buttons over the flying photo, which is drawn above the page.
                    Modifier.renderInSharedTransitionScopeOverlay(zIndexInOverlay=1f).animateEnterExit(fadeIn(Motion.fade()),fadeOut(Motion.fade())))
                else if(shown!=null) Tracking(m,shown){again(shown)}
                else LazyColumn(Modifier.widthIn(max=650.dp).fillMaxSize().statusBarsPadding(),when(place.page){ 0->home;2->checkout;else->rememberLazyListState() },
                    contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp)){
                    when {
                        place.page==2 -> item { Checkout(m){reorder=null;confirm=true} }
                        place.page==3 -> {
                            item { Heading("Orders",Modifier.padding(vertical=8.dp)) }
                            if(m.local.orders.isEmpty()) item {
                                if(m.offline) Notice(R.drawable.no_connection,"No connection","Reconnect to see your orders.")
                                else Notice(R.drawable.orders_empty,"No orders yet","Your orders will appear here.")
                            }
                            itemsIndexed(m.local.orders,key={_,o->o.id}) { n,o-> Column(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){
                                if(n>0) HorizontalDivider()
                                OrderRow(m,o){again(o)}
                            } }
                            item("older"){ Older(m.older,m::more) }
                        }
                        place.page==4 -> item {
                            Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
                                Heading("Your profile",Modifier.padding(top=8.dp))
                                Item(R.drawable.ic_heart_line,"Saved places",end="${m.local.saved.size}"){m.go(1)}
                                HorizontalDivider()
                                Section("Contact and delivery")
                                Contact(m)
                                Mark("Saved on this phone",true)
                                Wordmark(Modifier.padding(top=24.dp).size(110.dp,42.dp).align(Alignment.CenterHorizontally))
                            }
                        }
                        else -> {
                            if(place.page==0){
                                item {
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        Glyph(R.drawable.ic_pin)
                                        Column(Modifier.weight(1f).clickable(onClickLabel="Change"){ m.go(4) }){
                                            Text("Deliver to",style=Type.small,color=palette.muted)
                                            Row(verticalAlignment=Alignment.CenterVertically){
                                                Text(m.bag.address.ifBlank { "Kuala Lumpur" },Modifier.weight(1f,false),style=Type.strong,maxLines=1,overflow=TextOverflow.Ellipsis)
                                                Glyph(R.drawable.ic_down,size=20.dp)
                                            }
                                        }
                                        Tool(R.drawable.ic_heart_line,"Saved places"){m.go(1)}
                                    }
                                }
                                item {
                                    TextField(query,{query=it},Modifier.fillMaxWidth().padding(top=12.dp),shape=Soft,
                                        placeholder={Text("Search dishes or restaurants")},singleLine=true,
                                        leadingIcon={Glyph(R.drawable.ic_search)},
                                        trailingIcon={if(query.isNotEmpty()) IconButton({query=""},Modifier.semantics { contentDescription="Clear" }){Glyph(R.drawable.ic_close)}},
                                        colors=TextFieldDefaults.colors(focusedContainerColor=palette.fill,unfocusedContainerColor=palette.fill,
                                            focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,cursorColor=palette.ink))
                                }
                                item {
                                    LazyRow(Modifier.padding(top=16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                        item { Kind("All","rice",category=="All"){category="All"} }
                                        items(m.shops){ k-> Kind(k.category,k.id,category==k.category){category=k.category} }
                                    }
                                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        Chip("Halal certified",halal){halal=!halal}
                                        Chip("Vegetarian",veg){veg=!veg}
                                        Chip("Fastest",fast){fast=!fast;top=false}
                                        Chip("Top rated",top){top=!top;fast=false}
                                    }
                                }
                                // Browsing only: a search or filter goes straight to its results.
                                if(query.isEmpty() && category=="All" && !halal && !veg && !fast && !top){
                                    val finished=m.local.orders.filter { it.status=="Completed" }.distinctBy { it.shop }
                                        .mapNotNull { o-> m.shops.find { it.id==o.shop && it.away==null }?.let { it to o } }
                                    if(finished.isNotEmpty()) item {
                                        Section("Order again",Modifier.padding(top=24.dp))
                                        LazyRow(Modifier.padding(top=12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                            items(finished){ (s,o)-> Again(s,o){again(o)} }
                                        }
                                    }
                                    item {
                                        val on=m.bag.promo=="FEAST5"
                                        Box(Modifier.padding(top=24.dp).fillMaxWidth().clip(Round).background(Mango).clickable(!on){ m.bag=m.bag.copy(promo="FEAST5") }){
                                            Box(Modifier.matchParentSize(),contentAlignment=Alignment.CenterEnd){ Photo("sushi",Modifier.width(110.dp).fillMaxHeight()) }
                                            Column(Modifier.padding(16.dp).padding(end=110.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                                Text("RM 5 off food from RM 50",style=Type.strong,color=OnMango)
                                                Text(if(on) "FEAST5 is in your bag" else "Tap to use FEAST5",style=Type.label,color=OnMango)
                                            }
                                        }
                                    }
                                }
                                item { Section("Around you",Modifier.padding(top=24.dp)) }
                            } else item { Tool(R.drawable.ic_back,"Explore"){m.go(0)};Heading("Saved places",Modifier.padding(top=16.dp)) }
                            val results=m.shops.filter { s->
                                if(place.page==1) s.id in m.local.saved else
                                    (!halal || s.halal!=null) && (!veg || s.items.any { it.veg && !it.sold }) && (category=="All" || category==s.category) &&
                                    (listOf(s.name,s.area,s.category)+s.items.map { it.name }).any { it.contains(query,true) }
                            }.sortedBy { if(place.page!=0) 0.0 else if(fast) it.mins.toDouble() else if(top) -it.rating.toDouble() else 0.0 }
                                .sortedBy { place.page==0 && it.away!=null } // Closed ones last.
                            if(m.shops.isEmpty()) item {
                                Notice(R.drawable.something_wrong,"Something went wrong","We couldn’t load any restaurants.")
                                Big("Try again"){scope.launch { m.refresh() }}
                            } else if(results.isEmpty()) item {
                                if(place.page==1) Notice(R.drawable.saved_empty,"No saved places yet","Tap a heart to save a place.")
                                else Notice(R.drawable.empty_bag,"No matches",if(halal) "We only show halal restaurants whose certificate we’ve checked." else "Try another search or filter.")
                            }
                            items(results,key={it.id}) { s->
                                Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade()).padding(top=12.dp,bottom=12.dp).press { m.selected=s.id }){
                                    Column {
                                        Photo(s.art,flying(s.id).fillMaxWidth().height(180.dp).clip(Round))
                                        Details(s,Modifier.padding(top=12.dp))
                                    }
                                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)){Heart(m,s)}
                                }
                            }
                        }
                    }
                }
                }
            } }
        }
    }
}
