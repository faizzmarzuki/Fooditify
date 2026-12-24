@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,ExperimentalSharedTransitionApi::class,ExperimentalLayoutApi::class,androidx.compose.material3.ExperimentalMaterial3Api::class)
package my.foodify.app

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List

import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.foodify.core.*
import my.foodify.core.R

// The promotion stays dark over its photo in both themes.
private val Cocoa = Color(0xFF523700)
private val Cream = Color(0xFFFFEFC7)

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
@Composable private fun Field(label:String,value:String,change:(String)->Unit){
    OutlinedTextField(value,change,label={Text(label)},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),singleLine=true,
        // Mango is too pale for thin lines and small text.
        colors=OutlinedTextFieldDefaults.colors(focusedLabelColor=palette.ink,focusedBorderColor=palette.ink,cursorColor=palette.ink))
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
    FilledIconButton({m.toggle(s.id)},colors=IconButtonDefaults.filledIconButtonColors(containerColor=palette.surface)){
        Icon(if(saved) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            if(saved) "Unsave restaurant" else "Save restaurant", tint=palette.sambal)
    }
}
@Composable private fun Details(s:Shop,modifier:Modifier=Modifier){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp)){
        Row {
            Text(s.name,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
            Text("★ "+s.rating,fontWeight=FontWeight.Bold)
        }
        // The fee is on every card, so it is never a surprise at checkout.
        Text(s.away?.let { AnnotatedString(it) }?: buildAnnotatedString {
            withStyle(SpanStyle(if(s.fee==0) palette.pandan else palette.ink,fontWeight=FontWeight.Bold)){ append(delivery(s.fee)) }
            append("  ·  ${s.wait}")
        })
        Text(s.category+" · "+s.area,color=palette.muted)
        if(s.halal!=null) Text("✓ Halal certified",color=palette.pandan,fontWeight=FontWeight.Bold)
    }
}
private fun delivery(fee:Int)=if(fee==0) "Free delivery" else rm(fee)+" delivery"
private val Shop.wait get()="$mins–${mins+10} min"
@Composable private fun Veg()=Text("Vegetarian",fontSize=14.sp,color=palette.pandan,fontWeight=FontWeight.Bold)
/** A dish on the menu, or one line of the bag. */
@Composable private fun DishRow(m:Store,s:Shop,i:Dish,line:Line?=null){
    val out=s.away!=null || i.sold
    Row(Modifier.fillMaxWidth().clickable(onClickLabel=if(line==null) "Choose" else "Change"){ m.choosing=Choosing(s.id,i.id,line?.key) }
        .padding(vertical=14.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)){
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(i.name,fontSize=17.sp,fontWeight=FontWeight.Bold)
            Text(if(line!=null) rm(line.unit) else if(i.sizes.isEmpty()) rm(i.price) else "From "+rm(i.from))
            if(line==null){
                Text(i.detail,fontSize=14.sp,lineHeight=19.sp,color=palette.muted)
                if(i.veg) Veg()
            } else {
                line.pick.chosen.forEach { Text(it,fontSize=14.sp,color=palette.muted) }
                if(line.pick.note!="") Text("“${line.pick.note}”",fontSize=14.sp,color=palette.muted)
                if(!out) Text("Change",fontSize=14.sp,fontWeight=FontWeight.Bold,textDecoration=TextDecoration.Underline)
            }
            if(out) Text("Unavailable",color=palette.sambal,fontWeight=FontWeight.Bold)
        }
        Box(Modifier.size(120.dp)){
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
        Row(Modifier.animateContentSize(Motion.snap()),verticalAlignment=Alignment.CenterVertically){
            if(n>0){
                if(less!=null) IconButton(less,Modifier.size(44.dp)){Text("−",Modifier.semantics { contentDescription="Remove one $name" },fontSize=22.sp)}
                // Sized to its space, which large text would overflow.
                Rolling("$n",Modifier.padding(start=if(less==null) 14.dp else 0.dp).widthIn(min=22.dp).wrapContentWidth(),FontWeight.Bold,with(LocalDensity.current){16.dp.toSp()})
            }
            if(more!=null) IconButton(more,Modifier.size(44.dp),enabled=n<20){Icon(Icons.Default.Add,"Add one $name")}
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
        Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Photo(i.art,Modifier.fillMaxWidth().height(180.dp).clip(Round))
            Heading(i.name)
            if(i.detail!="") Text(i.detail,color=palette.muted)
            if(i.veg) Veg()
            if(i.sizes.isNotEmpty()){
                Group("Size","Required")
                i.sizes.forEach { o-> Option(o.name,rm(i.price+o.price),Modifier.selectable(size==o.name,role=Role.RadioButton){size=o.name}){ RadioButton(size==o.name,null) } }
            }
            if(i.extras.isNotEmpty()){
                Group("Extras","Optional")
                i.extras.forEach { o->
                    val on=o.name in extras
                    Option(o.name,if(o.price==0) "Free" else "+"+rm(o.price),Modifier.toggleable(on,role=Role.Checkbox){ extras=if(it) extras+o.name else extras-o.name }){
                        Checkbox(on,null,colors=CheckboxDefaults.colors(checkmarkColor=OnMango))
                    }
                }
            }
            Group("Note for the kitchen","Optional")
            Field("For example, no onions",note){note=it.take(140)}
        }
        Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Stepper(i.name,n,Modifier,{ if(n>1) n-- },{ if(n<20) n++ })
            Button({
                if(old!=null) m.edit(s,old.key,pick,n) else m.change(s,pick,n)
                scope.launch { sheet.hide() }.invokeOnCompletion { m.choosing=null }
            },Modifier.weight(1f).heightIn(min=56.dp),enabled=unit!=null && !out){
                Text(if(out) "Unavailable" else if(unit==null) "Choose a size" else (if(old==null) "Add" else "Update")+" · "+rm(unit*n),fontWeight=FontWeight.Bold)
            }
        }
    }
}
@Composable private fun Group(name:String,need:String){
    Row(Modifier.fillMaxWidth().padding(top=10.dp).semantics(mergeDescendants=true){heading()},verticalAlignment=Alignment.CenterVertically){
        Text(name,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
        Text(need,fontSize=13.sp,color=palette.muted)
    }
}
@Composable private fun Option(name:String,price:String,tap:Modifier,mark:@Composable ()->Unit){
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        mark();Text(name,Modifier.weight(1f));Text(price)
    }
}
/** Something the customer finished before, ready to go back in the bag. */
@Composable private fun Again(s:Shop,o:Order,tap:()->Unit){
    Column(Modifier.width(230.dp).press(tap).semantics(mergeDescendants=true){role=Role.Button},verticalArrangement=Arrangement.spacedBy(2.dp)){
        Photo(s.art,Modifier.fillMaxWidth().height(112.dp).clip(Round))
        Text(s.name,Modifier.padding(top=6.dp),fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(o.summary,fontSize=14.sp,color=palette.muted,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(s.wait+"  ·  "+delivery(s.fee),fontSize=14.sp)
    }
}
/** Text that rolls to its new value. */
@Composable private fun Rolling(text:String,modifier:Modifier=Modifier,weight:FontWeight?=null,size:TextUnit=TextUnit.Unspecified){
    AnimatedContent(text,modifier,label="roll",
        transitionSpec={(slideInVertically(Motion.snap()){it}+fadeIn()) togetherWith (slideOutVertically(Motion.snap()){-it}+fadeOut())}){
        Text(it,fontWeight=weight,fontSize=size)
    }
}
/** A category, shown by one of its dishes. */
@Composable private fun Kind(name:String,photo:String,on:Boolean,tap:()->Unit){
    val ring by animateFloatAsState(if(on) 1f else 0f,Motion.snap(),label="ring")
    Column(Modifier.press(tap).semantics(mergeDescendants=true){this.selected=on;role=Role.Tab},
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
        Photo(photo,Modifier.border(4.dp,Mango.copy(alpha=ring.coerceIn(0f,1f)),CircleShape).padding(6.dp).size(62.dp).clip(CircleShape))
        Text(name,fontSize=13.sp,fontWeight=if(on) FontWeight.ExtraBold else FontWeight.Medium)
    }
}
@Composable private fun Section(s:String)=Text(s,Modifier.semantics { heading() },fontSize=22.sp,fontWeight=FontWeight.ExtraBold)
/** What is on screen. Changing any of it moves to the new screen. */
private data class Place(val page:Int,val shop:String?,val order:String?)

/** A shop's page. The tapped photo grows into the header, which shrinks to a title bar on scroll. */
@Composable private fun ShopPage(m:Store,s:Shop,veg:Boolean,only:(Boolean)->Unit,photo:Modifier,above:Modifier){
    val some=s.items.any { it.veg }
    val dishes=if(veg && some) s.items.filter { it.veg } else s.items
    val list=rememberLazyListState()
    val tall=260.dp
    val start=with(LocalDensity.current){ (tall-130.dp).toPx() }
    val span=with(LocalDensity.current){ 60.dp.toPx() }
    // 0 with the photo open, 1 once the title bar has replaced it.
    val folded by remember { derivedStateOf {
        if(list.firstVisibleItemIndex>0) 1f else ((list.firstVisibleItemScrollOffset-start)/span).coerceIn(0f,1f)
    } }
    Box(Modifier.widthIn(max=650.dp).fillMaxSize()){
        LazyColumn(state=list,contentPadding=PaddingValues(bottom=18.dp)){
            item {
                Box {
                    Photo(s.art,Modifier.graphicsLayer { if(list.firstVisibleItemIndex==0) translationY=list.firstVisibleItemScrollOffset/2f }
                        .then(photo).fillMaxWidth().height(tall))
                    Column(Modifier.padding(top=tall-26.dp).then(above).fillMaxWidth()
                        .background(palette.surface,RoundedCornerShape(topStart=26.dp,topEnd=26.dp)).padding(18.dp,18.dp,18.dp,0.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Details(s)
                        s.halal?.let { Text("Certificate ${it.number} · valid until ${it.day}",fontSize=14.sp,color=palette.muted) }
                        if(s.closed) Notice(R.drawable.shop_closed,"Paused for now","This restaurant isn’t taking orders. Check back soon.")
                        else s.shut?.let { Notice(R.drawable.shop_closed,"Closed now","$it. You can still look at the menu.") }
                        Heading("Menu")
                        if(some && !s.items.all { it.veg }) FilterChip(veg,{only(!veg)},{Text("Vegetarian only")},shape=CircleShape)
                    }
                }
            }
            if(s.items.isEmpty()) item { Notice(R.drawable.menu_empty,"No dishes yet","This restaurant is still setting up its menu.") }
            itemsIndexed(dishes,key={_,i->i.id}){ n,i-> Column(Modifier.animateItem().padding(horizontal=18.dp)){
                if(n>0) HorizontalDivider()
                DishRow(m,s,i)
            } }
            s.hours?.let { h-> item { Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Section("Opening hours")
                Daily(h)
            } } }
        }
        val ground=palette.surface
        Row(above.fillMaxWidth().drawBehind { drawRect(ground,alpha=folded) }.padding(horizontal=14.dp,vertical=6.dp),
            verticalAlignment=Alignment.CenterVertically){
            FilledIconButton({m.selected=null},colors=IconButtonDefaults.filledIconButtonColors(containerColor=ground,contentColor=palette.ink)){
                Icon(Icons.AutoMirrored.Filled.ArrowBack,"Back")
            }
            Text(s.name,Modifier.weight(1f).graphicsLayer { alpha=folded }.clearAndSetSemantics {},
                fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,maxLines=1)
            Heart(m,s)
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
        TextButton({m.go(0)}){Text("‹ Explore",color=palette.ink)}
        Heading("Your bag")
        if(pending!=null){
            if(m.offline) Notice(R.drawable.no_connection,"No connection","Your order isn’t confirmed yet. Reconnect and retry.")
            Text("Waiting for confirmation · "+rm(pending.total))
            Button({m.send()},enabled=!m.busy){Text("Retry same order")}
        } else if(s!=null && m.count>0){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(s.name,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                TextButton(clear){Text("Clear",color=palette.sambal)}
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()){
                listOf("Delivery","Pickup").forEachIndexed { n,t->
                    SegmentedButton(m.bag.pickup==(n==1),{m.bag=m.bag.copy(pickup=n==1)},SegmentedButtonDefaults.itemShape(n,2)){Text(t)}
                }
            }
            s.away?.let { Text(it,color=palette.sambal,fontWeight=FontWeight.Bold) }?:
            Text(if(m.bag.pickup) "Collect at "+s.area else "Arrives in about "+s.wait,fontWeight=FontWeight.Bold)
            Column {
                m.lines.forEachIndexed { n,l-> if(n>0) HorizontalDivider(); DishRow(m,s,l.dish,l) }
            }
            TextButton({m.selected=s.id}){Text("＋ Add more",color=palette.ink)}
            Contact(m)
            Field("Instructions for the kitchen",m.bag.note){m.bag=m.bag.copy(note=it)}
            Field("Promo code (FEAST5)",m.bag.promo){m.bag=m.bag.copy(promo=it.uppercase())}
            if(m.bag.promo!="" && m.discount==0) Text("Use FEAST5 with RM 25 or more, or clear the code.",color=palette.sambal)
            Panel {
                Cost("Food",m.subtotal);Cost("Delivery",m.fee)
                if(m.discount>0) Cost("Savings",-m.discount)
                HorizontalDivider();Cost("Cash at handoff",m.total)
            }
        } else if(m.page==2){ // Not while this page fades out after ordering.
            Notice(R.drawable.empty_bag,"Your bag is empty","Add a dish to get started.")
            Button({m.go(0)},Modifier.fillMaxWidth().heightIn(min=54.dp)){Text("Find food")}
        }
    }
}
@Composable private fun OrderCard(m:Store,o:Order,reorder:()->Unit){
    Panel {
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
            Photo(m.shops.find { it.id==o.shop }?.art?:o.shop,Modifier.size(68.dp,60.dp).clip(RoundedCornerShape(15.dp)))
            Column {
                Text(m.shops.find { it.id==o.shop }?.name?:o.shop,fontWeight=FontWeight.Bold)
                Text("#"+o.id.take(8)+" · "+o.created.take(10),fontSize=13.sp)
            }
        }
        Text(o.status,color=palette.ink,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        if(o.status=="Cancelled") Image(painterResource(R.drawable.order_cancelled),null,Modifier.fillMaxWidth().height(130.dp))
        o.reason?.let { Text("The shop declined it: $it.") }
        Text(o.summary)
        Text((if(o.pickup) "Pickup" else "Delivery")+" · "+rm(o.total))
        if(o.active) Button({m.tracking=o.id},Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Track order")}
        Actions(m,o,reorder)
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
    var halal by rememberSaveable { mutableStateOf(false) }
    var veg by rememberSaveable { mutableStateOf(false) }
    var fast by rememberSaveable { mutableStateOf(false) }
    var top by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var reorder by remember { mutableStateOf<Order?>(null) }
    val owner=LocalLifecycleOwner.current
    val scope=rememberCoroutineScope()
    LaunchedEffect(owner){ owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){ m.watch() } }
    BackHandler(selected!=null || m.page!=0){
        if(selected!=null) m.selected=null else if(m.tracking!=null) m.tracking=null else m.go(0)
    }
    val home=rememberLazyListState()
    // Rows arrive once per launch, not on every visit.
    var settled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit){ delay(1000);settled=true }
    val bounce=remember { Animatable(1f) }
    val touch=LocalHapticFeedback.current
    var had by remember { mutableIntStateOf(m.count) }
    LaunchedEffect(m.count){
        val more=m.count>had
        had=m.count
        if(more){
            touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            bounce.animateTo(1.05f,Motion.snap())
        }
        bounce.animateTo(1f,Motion.pop())
    }
    m.error?.let { msg->
        AlertDialog({m.error=null},title={Text("Foodify")},text={Text(msg)},
            confirmButton={TextButton({m.error=null}){Text("OK",color=palette.ink)}})
    }
    if(confirm) AlertDialog({confirm=false},title={Text(if(reorder==null) "Clear bag?" else "Replace current bag?")},
        confirmButton={TextButton({m.replace(reorder);confirm=false}){Text("Confirm",color=palette.ink)}},
        dismissButton={TextButton({confirm=false}){Text("Keep bag",color=palette.ink)}})
    m.choosing?.let { c-> key(c){
        val s=m.shops.find { it.id==c.shop }
        val i=s?.items?.find { it.id==c.dish }
        if(s!=null && i!=null) DishSheet(m,c,s,i)
    } }
    Scaffold(Modifier.imePadding(),bottomBar={
        // Typing needs the room.
        if(!WindowInsets.isImeVisible) Column {
            AnimatedVisibility(m.count>0 && (m.page!=2 || selected!=null) && (selected!=null || m.tracking==null),
                enter=slideInVertically(Motion.settle()){it}+fadeIn()+expandVertically(Motion.settle()),
                exit=slideOutVertically(Motion.settle()){it}+fadeOut()+shrinkVertically(Motion.settle())){
                ExtendedFloatingActionButton(
                    onClick={m.go(2)},containerColor=Mango,contentColor=OnMango,
                    modifier=Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=8.dp)
                        .graphicsLayer { scaleX=bounce.value;scaleY=bounce.value }
                ){
                    Icon(Icons.Default.ShoppingCart,null)
                    Column(Modifier.weight(1f).padding(start=12.dp,top=6.dp,bottom=6.dp)){
                        Row { Text("View bag  ·  ");Rolling("${m.count}") }
                        if(!m.bag.pickup) Text(if(m.fee==0) "Free delivery" else "Includes "+delivery(m.fee),fontSize=12.sp)
                    }
                    Rolling(rm(m.total),weight=FontWeight.Bold)
                }
            }
            // The total and the button stay in sight for the whole page.
            m.shop?.let { s-> if(m.page==2 && selected==null && m.count>0 && m.local.pending==null)
                Button({m.send()},Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=8.dp).heightIn(min=56.dp),
                    enabled=!m.busy && s.away==null && m.lines.none { it.dish.sold }){
                    Text("Place order",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                    Rolling(rm(m.total),weight=FontWeight.Bold)
                }
            }
            ShortNavigationBar(containerColor=palette.surface){
                tabs.forEachIndexed { n,t->
                    ShortNavigationBarItem(
                        selected = (if (m.page < 3) 0 else m.page) == destinations[n],
                        onClick = { m.go(destinations[n]) },
                        icon = { Icon(icons[n], null) },
                        label = { Text(t, maxLines = 1) },
                        colors = ShortNavigationBarItemDefaults.colors(
                            selectedIndicatorColor = Mango, selectedIconColor = OnMango,
                            selectedTextColorTopIconPosition = palette.ink,
                            selectedTextColorStartIconPosition = OnMango, unselectedIconColor = palette.muted,
                            unselectedTextColor = palette.muted
                        )
                    )
                }
            }
        }
    }) { insets->
        Column(Modifier.fillMaxSize().padding(insets),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) TextButton({scope.launch { m.refresh() }}){Text("Offline · Showing saved data · Retry",color=palette.sambal)}
            val here=Place(m.page,selected?.id,m.local.orders.find { it.id==m.tracking }?.id)
            SharedTransitionLayout { AnimatedContent(here,label="screen",transitionSpec={
                if(targetState.order!=initialState.order && targetState.page==initialState.page){
                    val side=if(targetState.order!=null) 1 else -1
                    (slideInHorizontally(Motion.settle()){side*it}+fadeIn()) togetherWith (slideOutHorizontally(Motion.settle()){-side*it/3}+fadeOut())
                } else fadeIn(Motion.settle()) togetherWith fadeOut(Motion.settle())
            }){ place->
                val screen=this
                // Only between a shop's card and its page, so the photo flies from one to the other.
                @Composable fun flying(id:String)=Modifier.sharedElement(rememberSharedContentState(id),screen,
                    boundsTransform={_,_->Motion.settle()},clipInOverlayDuringTransition=OverlayClip(Round))
                val shop=m.shops.find { it.id==place.shop }
                val order=m.local.orders.find { it.id==place.order }
                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter){
                if(shop!=null) ShopPage(m,shop,veg,{veg=it},flying(shop.id),
                    // Keeps the name and buttons over the flying photo, which is drawn above the page.
                    Modifier.renderInSharedTransitionScopeOverlay(zIndexInOverlay=1f).animateEnterExit(fadeIn(Motion.settle()),fadeOut(Motion.settle())))
                else if(order!=null) Tracking(m,order){if(m.count>0){reorder=order;confirm=true}else m.replace(order)}
                else LazyColumn(Modifier.widthIn(max=650.dp).fillMaxSize(),if(place.page==0) home else rememberLazyListState(),
                    contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                    when {
                        place.page==2 -> item { Checkout(m){reorder=null;confirm=true} }
                        place.page==3 -> {
                            item { Heading("Orders") }
                            if(m.local.orders.isEmpty()) item {
                                if(m.offline) Notice(R.drawable.no_connection,"No connection","Reconnect to see your orders.")
                                else Notice(R.drawable.orders_empty,"No orders yet","Your orders will appear here.")
                            }
                            items(m.local.orders,key={it.id}) { o->
                                OrderCard(m,o){if(m.count>0){reorder=o;confirm=true}else m.replace(o)}
                            }
                        }
                        place.page==4 -> item {
                            Column(verticalArrangement=Arrangement.spacedBy(16.dp)){
                                Heading("Your profile")
                                Text("Contact & delivery",fontWeight=FontWeight.Bold)
                                Contact(m)
                                Text("Saved on this device",color=palette.ink)
                                FilledTonalButton({m.go(1)},Modifier.fillMaxWidth().heightIn(min=54.dp)){
                                    Icon(Icons.Default.Favorite,null)
                                    Text("  Saved places",Modifier.weight(1f))
                                    Text("${m.local.saved.size}   ›")
                                }
                                Column(Modifier.fillMaxWidth().background(palette.cream,RoundedCornerShape(30.dp)).padding(22.dp),
                                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                                    Wordmark(Modifier.size(190.dp,74.dp))
                                }
                            }
                        }
                        else -> {
                            if(place.page==0){
                                item {
                                    Row(verticalAlignment=Alignment.CenterVertically){
                                        Column(Modifier.weight(1f).clickable { m.go(4) }){
                                            Text("Deliver to",fontSize=13.sp,color=palette.muted)
                                            Text(m.bag.address.ifBlank { "Kuala Lumpur" }+" ▾",fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                                        }
                                        IconButton({m.go(1)}){Icon(Icons.Default.FavoriteBorder,"Saved places")}
                                    }
                                }
                                item {
                                    TextField(query,{query=it},Modifier.fillMaxWidth().clip(CircleShape),
                                        placeholder={Text("Search dishes or restaurants")},singleLine=true,
                                        leadingIcon={Icon(Icons.Default.Search,null)},
                                        trailingIcon={if(query.isNotEmpty()) IconButton({query=""}){Icon(Icons.Default.Close,"Clear")}},
                                        colors=TextFieldDefaults.colors(focusedContainerColor=palette.cream,unfocusedContainerColor=palette.cream,
                                            focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,cursorColor=palette.ink))
                                }
                                item {
                                    LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                        item { Kind("All","rice",category=="All"){category="All"} }
                                        items(m.shops){ k-> Kind(k.category,k.id,category==k.category){category=k.category} }
                                    }
                                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        FilterChip(free,{free=!free},{Text("Free delivery")},shape=CircleShape)
                                        FilterChip(halal,{halal=!halal},{Text("Halal certified")},shape=CircleShape)
                                        FilterChip(veg,{veg=!veg},{Text("Vegetarian")},shape=CircleShape)
                                        FilterChip(fast,{fast=!fast;top=false},{Text("Fastest")},shape=CircleShape)
                                        FilterChip(top,{top=!top;fast=false},{Text("Top rated")},shape=CircleShape)
                                    }
                                }
                                // Browsing only: a search or filter goes straight to its results.
                                if(query.isEmpty() && category=="All" && !free && !halal && !veg && !fast && !top){
                                    val again=m.local.orders.filter { it.status=="Completed" }.distinctBy { it.shop }
                                        .mapNotNull { o-> m.shops.find { it.id==o.shop && it.away==null }?.let { it to o } }
                                    if(again.isNotEmpty()) item {
                                        Section("Order again")
                                        LazyRow(Modifier.padding(top=12.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)){
                                            items(again){ (s,o)-> Again(s,o){if(m.count>0){reorder=o;confirm=true}else m.replace(o)} }
                                        }
                                    }
                                    item {
                                        val on=m.bag.promo=="FEAST5"
                                        Box(Modifier.fillMaxWidth().clip(Round).background(Cocoa).clickable(!on){ m.bag=m.bag.copy(promo="FEAST5") }){
                                            Box(Modifier.matchParentSize(),contentAlignment=Alignment.CenterEnd){ Photo("sushi",Modifier.width(110.dp).fillMaxHeight()) }
                                            Column(Modifier.padding(16.dp).padding(end=110.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                                Text("RM 5 off food from RM 25",fontWeight=FontWeight.Bold,color=Cream)
                                                Text(if(on) "✓ FEAST5 is in your bag" else "Tap to use FEAST5",fontSize=14.sp,color=Cream)
                                            }
                                        }
                                    }
                                }
                                item { Section("Around you") }
                            } else item { TextButton({m.go(0)}){Text("‹ Explore",color=palette.ink)}; Heading("Saved places") }
                            val results=m.shops.filter { s->
                                if(place.page==1) s.id in m.local.saved else
                                    (!free || s.fee==0) && (!halal || s.halal!=null) && (!veg || s.items.any { it.veg && !it.sold }) && (category=="All" || category==s.category) &&
                                    (listOf(s.name,s.area,s.category)+s.items.map { it.name }).any { it.contains(query,true) }
                            }.sortedBy { if(place.page!=0) 0.0 else if(fast) it.mins.toDouble() else if(top) -it.rating.toDouble() else 0.0 }
                                .sortedBy { place.page==0 && it.away!=null } // Closed ones last.
                            if(m.shops.isEmpty()) item {
                                Notice(R.drawable.something_wrong,"Something went wrong","We couldn’t load any restaurants.")
                                Button({scope.launch { m.refresh() }},Modifier.fillMaxWidth().padding(top=14.dp).heightIn(min=54.dp)){Text("Try again")}
                            } else if(results.isEmpty()) item {
                                if(place.page==1) Notice(R.drawable.saved_empty,"No saved places yet","Tap a heart to save a place.")
                                else Notice(R.drawable.empty_bag,"No matches",if(halal) "We only show halal restaurants whose certificate we’ve checked." else "Try another search or filter.")
                            }
                            itemsIndexed(results,key={_,s->s.id}) { n,s->
                                Box(Modifier.animateItem().settle(n,settled).press { m.selected=s.id }){
                                    Column {
                                        Photo(s.art,flying(s.id).fillMaxWidth().height(168.dp).clip(Round))
                                        Details(s,Modifier.padding(top=8.dp,bottom=6.dp))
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
