@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,ExperimentalSharedTransitionApi::class,ExperimentalLayoutApi::class,androidx.compose.material3.ExperimentalMaterial3Api::class)
package my.foodify.app

import android.content.Intent
import android.os.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.*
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
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import my.foodify.core.*
import my.foodify.core.R

class MainActivity:ComponentActivity(){
    private val store by viewModels<Store>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The navigation bar and the buttons at the foot colour that strip themselves.
        if(Build.VERSION.SDK_INT>=29) window.isNavigationBarContrastEnforced=false
        if(savedInstanceState==null) follow(intent)
        setContent { FoodifyTheme {
            AnimatedContent(store.local.welcomed,label="start",transitionSpec={Motion.through()}){ if(it) Foodify(store) else Surface(color=palette.surface,contentColor=palette.ink){ Welcome(store) } }
        } }
    }
    override fun onNewIntent(intent:Intent){ super.onNewIntent(intent);follow(intent) }
    /** From the end of a payment page, or a notification about an order. */
    private fun follow(from:Intent){
        if(from.data?.scheme=="foodify") store.returned()
        else from.getStringExtra("order")?.let(store::open)
    }
}
@Composable internal fun Heart(m:Store,s:Shop){
    val saved=s.id in m.local.saved
    Tool(if(saved) R.drawable.ic_heart else R.drawable.ic_heart_line,if(saved) "Unsave restaurant" else "Save restaurant",floats=true,tint=if(saved) palette.danger else palette.ink){m.toggle(s.id)}
}
@Composable internal fun Details(s:Shop,modifier:Modifier=Modifier,large:Boolean=false){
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
@Composable internal fun DishRow(m:Store,s:Shop,i:Dish,line:Line?=null){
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
            if(out) Mark(if(i.sold) "Sold out" else "Closed now",false)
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
    val touch=LocalHapticFeedback.current
    fun tick()=touch.performHapticFeedback(HapticFeedbackType.SegmentTick)
    ModalBottomSheet({m.choosing=null},sheetState=sheet){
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
            Stepper(i.name,n,Modifier,{ if(n>1){ n--;tick() } },{ if(n<20){ n++;tick() } })
            Big(if(i.sold) "Sold out" else if(out) "Closed now" else if(unit==null) "Choose a size" else if(old==null) "Add" else "Update",unit!=null && !out,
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
        mark();Text(name,Modifier.weight(1f));Text(price,style=Type.body.copy(fontFeatureSettings="tnum"))
    }
}
/** Something the customer finished before, ready to go back in the bag. */
@Composable private fun Again(s:Shop,o:Order,size:Modifier,tall:Int,tap:()->Unit){
    Column(size.press(tap).padding(bottom=8.dp).semantics(mergeDescendants=true){role=Role.Button},verticalArrangement=Arrangement.spacedBy(2.dp)){
        Photo(s.art,Modifier.fillMaxWidth().height(tall.dp).clip(Round))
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

@Composable internal fun Cost(label:String,cost:Int,style:TextStyle=Type.body){
    Row { Text(label,Modifier.weight(1f).padding(end=12.dp),style=style);Money(cost,style=style) }
}
/** A search field, round so it doesn't look like a form. */
@Composable internal fun Search(query:String,hint:String,modifier:Modifier=Modifier,change:(String)->Unit){
    val touch=remember { MutableInteractionSource() }
    val here by touch.collectIsFocusedAsState()
    val none=Color.Transparent
    TextField(query,change,modifier.fillMaxWidth().border(2.dp,if(here) palette.ink else none,CircleShape),shape=CircleShape,interactionSource=touch,
        placeholder={Text(hint,maxLines=1,overflow=TextOverflow.Ellipsis)},singleLine=true,leadingIcon={Glyph(R.drawable.ic_search)},
        trailingIcon={if(query.isNotEmpty()) IconButton({change("")},Modifier.semantics { contentDescription="Clear" }){Glyph(R.drawable.ic_close)}},
        colors=TextFieldDefaults.colors(focusedContainerColor=palette.high,unfocusedContainerColor=palette.high,focusedIndicatorColor=none,unfocusedIndicatorColor=none,cursorColor=palette.ink))
}
@Composable private fun Checkout(m:Store){
    val s=m.shop
    val pending=m.local.pending
    LaunchedEffect(Unit){ if(m.fewer) m.methods() }
    Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
        if(pending!=null){
            if(m.offline) Notice(R.drawable.no_connection,"No connection","Your order isn’t confirmed yet. Reconnect and retry.")
            Text("Waiting for confirmation  ·  "+rm(pending.total))
            Problem(m.error)
            Big("Retry same order",busy=m.busy){m.send()}
        } else if(s!=null && m.count>0){
            Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)){
                listOf("Delivery","Pickup").forEachIndexed { n,t->
                    ToggleButton(m.bag.pickup==(n==1),{m.bag=m.bag.copy(pickup=n==1)},Modifier.weight(1f).heightIn(min=48.dp).semantics { role=Role.RadioButton },
                        shapes=if(n==0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                        colors=ToggleButtonDefaults.colors(containerColor=palette.fill,contentColor=palette.ink,checkedContainerColor=palette.ink,checkedContentColor=palette.surface)){ Text(t) }
                }
            }
            Column {
                Text(s.name,style=Type.head)
                (s.away?:if(s.tooFar && !m.bag.pickup) "Too far to deliver to this address" else null)?.let { Mark(it,false) }?:Text(if(m.bag.pickup) "Collect at "+s.area else "Arrives in about "+s.wait,color=palette.muted)
            }
            Column { m.lines.forEach { l-> DishRow(m,s,l.dish,l) } }
            Quiet("Add more",Modifier.fillMaxWidth(),R.drawable.ic_add){m.selected=s.id}
            if(!m.bag.pickup){ Section("Deliver to",Modifier.padding(top=8.dp));DoorCard(m) }
            Section("Your details",Modifier.padding(top=8.dp))
            Contact(m)
            Entry("Instructions for the kitchen",m.bag.note,lines=3){m.bag=m.bag.copy(note=it)}
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Entry("Promo code (FEAST5)",m.bag.promo){m.bag=m.bag.copy(promo=it.uppercase())}
                if(m.bag.promo=="FEAST5" && m.discount==0) Text("Add "+rm(m.feast-m.subtotal)+" of food to get RM 5 off.",color=palette.muted)
                else if(m.bag.promo!="" && m.discount==0) Mark("Use FEAST5, or clear the code.",false)
            }
            PayWith(m)
            HorizontalDivider()
            Cost("Food",m.subtotal);if(!m.bag.pickup && !s.tooFar) Cost("Delivery, "+(s.km?.let { "$it km" }?:"first ${s.rate.free} km"),m.fee)
            if(m.discount>0) Cost("Discount",-m.discount)
            Cost("Total",m.total,Type.head)
        } else if(m.page==2){ // Not while this page fades out after ordering.
            Notice(R.drawable.empty_bag,"Your bag is empty","Add a dish to get started.")
            Big("Find food"){m.go(0)}
        }
    }
}
/** One order in the list. It opens to everything else. One still going sits in a card with its steps. */
@Composable private fun OrderRow(m:Store,o:Order,reorder:()->Unit){
    val shop=m.shops.find { it.id==o.shop }
    val card=if(o.active) Modifier.clip(Round).background(palette.fill).clickable { m.tracking=o.id }.padding(16.dp) else Modifier.clip(Soft).clickable { m.tracking=o.id }
    Column(Modifier.fillMaxWidth().then(card),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(16.dp)){
            Photo(shop?.art?:o.shop,Modifier.size(64.dp).clip(Soft))
            Column(Modifier.weight(1f)){
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){ Text(shop?.name?:o.shop,Modifier.weight(1f),style=Type.strong);Money(o.total,style=Type.strong) }
                Text(o.summary,color=palette.muted,style=Type.label.copy(fontWeight=FontWeight.Normal),maxLines=1,overflow=TextOverflow.Ellipsis)
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically){
                    if(o.status=="Cancelled") Column { Mark("Cancelled",false,style=Type.small);Text(o.placed,color=palette.muted,style=Type.small) }
                    else Text(o.state+"  ·  "+o.placed,color=palette.muted,style=Type.small)
                    if(!o.active) Quiet("Order again",enabled=!m.busy,tap=reorder)
                }
            }
        }
        if(o.active && o.status!="Unpaid") Steps(o.stages.size,o.stages.indexOf(o.status))
    }
}
/** Keeps the clock, or the buttons at the foot, readable over whatever scrolls under them. */
@Composable internal fun Shade(tall:Dp,modifier:Modifier=Modifier,foot:Boolean=false,s:Color=palette.surface){
    val fade=listOf(s,s.copy(alpha=.8f),s.copy(alpha=0f))
    Spacer(modifier.fillMaxWidth().height(tall*1.2f).background(Brush.verticalGradient(if(foot) fade.reversed() else fade)))
}
/** A list under its own title bar. */
@Composable private fun Listed(title:String,list:LazyListState,back:(()->Unit)?=null,gap:Int=0,actions:@Composable RowScope.()->Unit={},rows:LazyListScope.()->Unit){
    Column(Modifier.widthIn(max=650.dp).fillMaxSize()){
        Bar(title,back,list.canScrollBackward,actions)
        LazyColumn(Modifier.weight(1f),list,PaddingValues(16.dp,8.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(gap.dp),content=rows)
    }
}
@Composable private fun ShopCard(m:Store,s:Shop,photo:Modifier,modifier:Modifier){
    Box(modifier.padding(vertical=8.dp).press { m.selected=s.id }){
        Column(Modifier.padding(bottom=8.dp)){
            Photo(s.art,photo.fillMaxWidth().height(180.dp).clip(Round).alpha(if(s.away!=null) .6f else 1f))
            Details(s,Modifier.padding(top=12.dp))
        }
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)){Heart(m,s)}
    }
}

@Composable private fun Foodify(m:Store){
    val tabs=listOf("Explore","Orders","Profile")
    val destinations=listOf(0,3,4)
    val icons=listOf(R.drawable.ic_home,R.drawable.ic_orders,R.drawable.ic_person)
    val lines=listOf(R.drawable.ic_home_outline,R.drawable.ic_orders_outline,R.drawable.ic_person_outline)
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
    LaunchedEffect(owner){ owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){ m.front=true;try { awaitCancellation() } finally { m.front=false } } }
    val context=LocalContext.current
    val bar=palette.surface.toArgb()
    LaunchedEffect(m.opening){ m.opening?.let { url-> m.opening=null;if(!page(context,url,bar)) m.error="This phone has no browser for the payment page. Pay another way." } }
    val order=m.local.orders.find { it.id==m.tracking }
    // A page that slid in shrinks under the finger before it goes back.
    val pull=remember { Animatable(0f) }
    val slid=selected==null && (m.placing!=null || order!=null || m.page>=PLACES)
    PredictiveBackHandler(selected!=null || m.page!=0 || m.placing!=null){ moves->
        try { moves.collect { if(slid) pull.snapTo(it.progress) };m.back();scope.launch { pull.animateTo(0f,Motion.move()) } }
        catch(e:CancellationException){ scope.launch { pull.animateTo(0f,Motion.move()) };throw e }
    }
    val home=rememberLazyListState()
    val orders=rememberLazyListState()
    val profile=rememberLazyListState()
    val saved=rememberLazyListState()
    // Back from the map to the same spot in the bag, but a new visit starts at the top.
    val checkout=rememberLazyListState()
    LaunchedEffect(m.page){ if(m.page==2) checkout.scrollToItem(0) }
    val touch=LocalHapticFeedback.current
    var had by remember { mutableIntStateOf(m.count) }
    LaunchedEffect(m.count){ if(m.count!=had && m.count>0) touch.performHapticFeedback(HapticFeedbackType.SegmentTick);had=m.count }
    // Most problems show next to their button. What has none, such as a changed menu, passes by at the bottom.
    val beside=selected==null && (m.page==2 || order!=null || m.page==4 && m.local.phone!="") || m.asking!=null
    val snack=remember { SnackbarHostState() }
    LaunchedEffect(m.error,beside){
        m.error?.let { if(beside) touch.performHapticFeedback(HapticFeedbackType.Reject) else { snack.showSnackbar(it,withDismissAction=true,duration=SnackbarDuration.Long);m.error=null } }
    }
    if(confirm) Confirm(if(reorder==null) "Clear bag?" else "Replace current bag?",null,if(reorder==null) "Clear bag" else "Replace","Keep bag",close={confirm=false}){ m.replace(reorder) }
    m.other?.let { start-> Confirm("Start a new bag?","Your bag has dishes from ${m.shop?.name?:"another restaurant"}. Adding this one clears them.","Start new bag","Keep bag",close={m.other=null}){ start() } }
    m.choosing?.let { c-> key(c){
        val s=m.shops.find { it.id==c.shop }
        val i=s?.items?.find { it.id==c.dish }
        if(s!=null && i!=null) DishSheet(m,c,s,i)
    } }
    m.asking?.let { key(it){ AddressSheet(m,it) } }
    val top0=selected==null && order==null && m.placing==null && m.page in destinations
    val bag=m.count>0 && m.placing==null && m.page<PLACES && (m.page!=2 || selected!=null) && (selected!=null || order==null)
    val place=m.shop?.takeIf { m.page==2 && m.placing==null && selected==null && m.count>0 && m.local.pending==null }
    Scaffold(Modifier.imePadding(),contentWindowInsets=WindowInsets(0),snackbarHost={ SnackbarHost(snack,if(top0 || bag || place!=null) Modifier else Modifier.navigationBarsPadding()) },bottomBar={
        // Typing needs the room.
        if(!WindowInsets.isImeVisible) Column(if(!top0 && (bag || place!=null)) Modifier.navigationBarsPadding() else Modifier){
            AnimatedVisibility(bag,enter=slideInVertically(Motion.move()){it}+expandVertically(Motion.move()),exit=slideOutVertically(Motion.move()){it}+shrinkVertically(Motion.move())){
                Button({m.go(2)},shapes=ButtonShapes(Round,Soft),modifier=Modifier.fillMaxWidth().padding(16.dp,8.dp).heightIn(min=56.dp),contentPadding=PaddingValues(16.dp,8.dp)){
                    Box(Modifier.defaultMinSize(28.dp,28.dp).background(OnMango,CircleShape),Alignment.Center){ Rolling("${m.count}",style=Type.label.copy(Mango)) }
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)){
                        Text("View bag")
                        if(!m.bag.pickup) m.shop?.let { Text(if(it.km==null || it.tooFar) it.delivery else "Includes "+it.delivery,style=Type.small) }
                    }
                    Rolling(rm(m.total))
                }
            }
            // The total and the button stay in sight for the whole page, and the button says what happens next.
            if(place!=null) Dock(true){
                Problem(m.error)
                val far=!m.bag.pickup && place.tooFar
                val sold=m.lines.any { it.dish.sold }
                Big(if(place.away!=null) "Closed now" else if(far) "Too far to deliver" else if(sold) "Remove what’s sold out" else if(!m.bag.pickup && m.home==null) (if(m.bag.address=="") "Add your address" else "Set your door")
                    else if(m.way?.id=="cash") "Place order" else "Place order and pay",place.away==null && !far && !sold && m.way!=null,m.busy,rm(m.total)){m.send()}
            }
            AnimatedVisibility(top0,enter=expandVertically(Motion.move()),exit=shrinkVertically(Motion.move())){
                ShortNavigationBar(containerColor=palette.fill){
                    tabs.forEachIndexed { n,t->
                        val on=m.page==destinations[n]
                        ShortNavigationBarItem(on,{ if(on) scope.launch { listOf(home,orders,profile)[n].animateScrollToItem(0) } else m.go(destinations[n]) },{Glyph(if(on) icons[n] else lines[n])},{Text(t,maxLines=1)},
                            colors=ShortNavigationBarItemDefaults.colors(palette.ink,palette.ink,palette.ink,palette.top,palette.muted,palette.muted))
                    }
                }
            }
        }
    }) { insets->
        Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) Box(Modifier.background(palette.surface).statusBarsPadding()){ Offline("Offline. Showing saved data. Tap to retry."){scope.launch { m.refresh() }} }
            val here=Place(m.page,selected?.id,order?.id,m.placing!=null)
            // Below the offline line there is no status bar left to avoid.
            val clear=if(m.offline) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier
            val roof=if(m.offline) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            SharedTransitionLayout(clear.graphicsLayer { val s=1-pull.value*.1f;scaleX=s;scaleY=s;clip=pull.value>0;shape=RoundedCornerShape(24.dp) }){ AnimatedContent(here,label="screen",transitionSpec={
                if(targetState.door!=initialState.door && targetState.page==initialState.page) Motion.drill(targetState.door)
                else if(targetState.page!=initialState.page && maxOf(targetState.page,initialState.page)>=PLACES) Motion.drill(targetState.page>=PLACES)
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
                else when(place.page){
                    PLACES -> Box(Modifier.widthIn(max=650.dp).navigationBarsPadding()){ Places(m) }
                    SIGNIN -> PhoneSignIn(m.api,"Sign in","Your orders follow you to any phone.",R.drawable.welcome,skip={ m.back() }){ m.signed(it);m.go(4) }
                    HELP -> HelpPage(m.api,"customer"){ m.back() }
                    2 -> Listed("Your bag",checkout,{ m.back() },actions={ if(m.local.pending==null && m.count>0) Plain("Clear",danger=true){reorder=null;confirm=true} }){ item { Checkout(m) } }
                    3 -> Listed("Orders",orders,gap=24){
                        if(m.local.orders.isEmpty()) item {
                            if(m.offline) Notice(R.drawable.no_connection,"No connection","Reconnect to see your orders.")
                            else if(!m.loaded) Loading(photo=true)
                            else Column { Notice(R.drawable.orders_empty,"No orders yet","Your orders will appear here.");Quiet("Find food",Modifier.fillMaxWidth()){m.go(0)} }
                        }
                        items(m.local.orders,key={o->o.id}) { o-> Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){ OrderRow(m,o){again(o)} } }
                        item("older"){ Older(m.older,m::more) }
                    }
                    4 -> Listed("Your profile",profile){ item { Account(m) } }
                    1 -> Listed("Saved restaurants",saved,{ m.go(4) }){
                        val kept=m.shops.filter { it.id in m.local.saved }
                        if(kept.isEmpty()) item { Notice(R.drawable.saved_empty,"No saved restaurants yet","Tap a heart to save one.");Quiet("Find food",Modifier.fillMaxWidth()){m.go(0)} }
                        items(kept,key={it.id}){ s-> ShopCard(m,s,flying(s.id),Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())) }
                    }
                    else -> Box(Modifier.widthIn(max=650.dp)){
                        val side=Modifier.padding(horizontal=16.dp)
                        LazyColumn(Modifier.fillMaxSize(),home,PaddingValues(top=roof+8.dp,bottom=24.dp)){
                            item {
                                Row(side,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    val spot=m.local.places.find { it.address==m.bag.address }
                                    Row(Modifier.weight(1f).clip(Soft).clickable(onClickLabel="Change"){ m.asking=Draft() }.heightIn(min=48.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                        Glyph(spot?.icon?:R.drawable.ic_pin)
                                        Column(Modifier.weight(1f)){
                                            Text(if(spot==null) "Deliver to" else "Deliver to ${spot.label}",style=Type.small,color=palette.muted)
                                            Row(verticalAlignment=Alignment.CenterVertically){
                                                Text(m.bag.address.ifBlank { "Set your address" },Modifier.weight(1f,false),style=Type.strong,maxLines=1,overflow=TextOverflow.Ellipsis)
                                                Glyph(R.drawable.ic_down,size=20.dp)
                                            }
                                        }
                                    }
                                    Tool(R.drawable.ic_heart_line,"Saved restaurants"){m.go(1)}
                                }
                            }
                            item { Search(query,"Search dishes or restaurants",side.padding(top=12.dp)){query=it} }
                            item {
                                LazyRow(Modifier.padding(top=16.dp),contentPadding=PaddingValues(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                    item { Kind("All","rice",category=="All"){category="All"} }
                                    items(m.shops){ k-> Kind(k.category,k.id,category==k.category){category=k.category} }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp,12.dp,16.dp,0.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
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
                                    Section("Order again",side.padding(top=24.dp))
                                    LazyRow(Modifier.padding(top=12.dp),contentPadding=PaddingValues(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                        items(finished){ (s,o)-> if(finished.size==1) Again(s,o,Modifier.fillParentMaxWidth(),180){again(o)} else Again(s,o,Modifier.width(220.dp),120){again(o)} }
                                    }
                                }
                                item {
                                    Row(side.padding(top=24.dp).fillMaxWidth().background(palette.fill,Round).padding(16.dp,12.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
                                        Glyph(R.drawable.ic_promo)
                                        Column(Modifier.weight(1f)){
                                            Text("RM 5 off your food",style=Type.strong)
                                            Text("From RM 50, with FEAST5",style=Type.label.copy(fontWeight=null),color=palette.muted)
                                        }
                                        if(m.bag.promo=="FEAST5") Mark("In your bag",true) else Quiet("Use"){ m.bag=m.bag.copy(promo="FEAST5") }
                                    }
                                }
                            }
                            item { Section("Around you",side.padding(top=24.dp)) }
                            val results=m.shops.filter { s->
                                (!halal || s.halal!=null) && (!veg || s.items.any { it.veg && !it.sold }) && (category=="All" || category==s.category) &&
                                    (listOf(s.name,s.area,s.category)+s.items.map { it.name }).any { it.contains(query.trim(),true) }
                            }.sortedBy { if(fast) it.mins.toDouble() else if(top) -it.rating.toDouble() else 0.0 }
                                .sortedBy { it.away!=null } // Closed ones last.
                            if(m.shops.isEmpty()) item { Column(side){
                                Notice(R.drawable.something_wrong,"Something went wrong","We couldn’t load any restaurants.")
                                Big("Try again"){scope.launch { m.refresh() }}
                            } } else if(results.isEmpty()) item { Column(side){
                                Notice(R.drawable.search_empty,"Nothing found",if(halal) "We only show halal restaurants whose certificate we’ve checked." else "Try another search or filter.")
                                Quiet("Show all restaurants",Modifier.fillMaxWidth()){ query="";category="All";halal=false;veg=false;fast=false;top=false }
                            } }
                            items(results,key={it.id}) { s-> ShopCard(m,s,flying(s.id),Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade()).then(side)) }
                        }
                        Shade(roof)
                    }
                }
                }
            } }
        }
    }
}
