@file:OptIn(ExperimentalMaterial3Api::class,ExperimentalMaterial3ExpressiveApi::class)
package my.foodify.shop

import android.graphics.BitmapFactory
import android.media.*
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import my.foodify.core.*
import my.foodify.core.R

class MainActivity:ComponentActivity(){
    private val m by viewModels<Store>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(android.os.Build.VERSION.SDK_INT>=29) window.isNavigationBarContrastEnforced=false
        setContent { FoodifyTheme { ShopApp(m) } }
    }
}

@Composable private fun ShopApp(m:Store){
    val owner=LocalLifecycleOwner.current
    LaunchedEffect(owner,m.key){ if(m.key!="") owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){ m.watch() } }
    val view=LocalView.current
    // Orders only ring while the app is open, so the screen stays on.
    DisposableEffect(m.key,m.awake){ view.keepScreenOn=m.key!="" && m.awake;onDispose { view.keepScreenOn=false } }
    Ring(m)
    Ringing(m)
    val offline=m.offline && m.key!=""
    Surface(Modifier.fillMaxSize()){
        Column {
            if(offline) Box(Modifier.background(palette.surface).statusBarsPadding()){ Offline("No connection. New orders can’t ring. Trying again…") }
            AnimatedContent(m.key!="",(if(offline) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier).weight(1f),label="screen",transitionSpec={Motion.through()}){
                if(it) Main(m) else Center(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))){ Welcome(m) }
            }
        }
    }
}
/** How far the back gesture has gone, for the page it would leave. */
internal val LocalSlip=staticCompositionLocalOf { Animatable(0f) }
/** Going back, with the page shrinking a little under the finger first. */
@Composable internal fun Leave(on:Boolean=true,leave:()->Unit){
    val slip=LocalSlip.current
    PredictiveBackHandler(on){ steps->
        try { steps.collect { slip.snapTo(it.progress) };leave() }
        finally { withContext(NonCancellable){ slip.animateTo(0f,Motion.quick()) } }
    }
}
@Composable internal fun Modifier.slips():Modifier {
    val slip=LocalSlip.current
    return graphicsLayer { val k=slip.value;scaleX=1-k*.1f;scaleY=scaleX;clip=k>0;shape=RoundedCornerShape(24.dp) }
}
@Composable internal fun Center(modifier:Modifier=Modifier,content:@Composable ()->Unit)=
    Box(modifier.fillMaxSize(),Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ content() } }
private val lines=listOf(R.drawable.ic_orders_outline,R.drawable.ic_menu,my.foodify.shop.R.drawable.ic_shop_outline)
private val tabs=listOf("Orders" to R.drawable.ic_orders,"Menu" to R.drawable.ic_menu,"Shop" to R.drawable.ic_shop)
@Composable private fun Main(m:Store){
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // What is open on top of a tab: a dish on the menu, or one of the shop's pages.
    var dish by rememberSaveable { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(m.fails){ if(m.error!=null){ delay(6000);m.error=null } }
    val said=remember { SnackbarHostState() }
    val lanes=List(3){ rememberLazyListState() }
    val dishes=rememberLazyGridState()
    val rows=rememberLazyListState()
    val scope=rememberCoroutineScope()
    LaunchedEffect(m.saved){
        if(m.saved==null) return@LaunchedEffect
        // A page that only had one thing to save is finished with.
        if(m.saved==page && page!="halal") page=null
        said.showSnackbar("Saved");m.saved=null
    }
    if(m.shop==null) return Center(Modifier.safeDrawingPadding()){ Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){ // A shop newer than the menu in the app.
        Waiting(m,"Getting your shop…","Your orders and menu")
        Plain("Sign out",Modifier.fillMaxWidth()){ m.signOut() }
    } }
    val item=m.shop?.items?.find { it.id==dish }
    val open=when(tab){
        1 -> if(m.draft!=null) "draft" else if(m.options!=null && item!=null) "options" else if(item!=null) "dish" else null
        2 -> page
        else -> null
    }
    BackHandler(tab!=0 && open==null){ tab=0 }
    Scaffold(Modifier.imePadding(),contentWindowInsets=WindowInsets(0),snackbarHost={ SnackbarHost(said) },bottomBar={ Column {
        // Forms show what went wrong beside their own button.
        Box(Modifier.padding(horizontal=16.dp)){ Problem(m.error.takeIf { open==null || open=="dish" }) }
        // Hidden on a page of its own, unless an order is ringing and needs an answer first.
        AnimatedVisibility(open==null || m.fresh.isNotEmpty(),enter=expandVertically(Motion.move()),exit=shrinkVertically(Motion.move())){
            ShortNavigationBar(containerColor=palette.fill){
                tabs.forEachIndexed { n,(name,icon)-> ShortNavigationBarItem(tab==n,{
                    if(tab!=n) tab=n
                    // The open tab goes back to its top.
                    else scope.launch { when(n){ 0->lanes.forEach { launch { it.animateScrollToItem(0) } };1->dishes.animateScrollToItem(0);else->rows.animateScrollToItem(0) } }
                },{
                    BadgedBox({ if(n==0 && m.fresh.isNotEmpty()) Badge(containerColor=palette.danger,contentColor=palette.surface){ Text("${m.fresh.size}") } }){ Glyph(if(tab==n) icon else lines[n]) }
                },{Text(name,maxLines=1)},colors=ShortNavigationBarItemDefaults.colors(palette.ink,palette.ink,palette.ink,palette.top,palette.muted,palette.muted)) }
            }
        }
    } }){ insets->
        AnimatedContent(tab to open,Modifier.padding(insets).consumeWindowInsets(insets).slips(),label="page",transitionSpec={
            if(targetState.first==initialState.first) Motion.drill(targetState.second!=null && (initialState.second in listOf(null,"dish") || targetState.second!!.startsWith(initialState.second+"."))) else Motion.through()
        }){ (tab,open)-> Box(Modifier.fillMaxSize().background(palette.surface).then(if(open!=null && m.fresh.isEmpty()) Modifier.navigationBarsPadding() else Modifier)){
            // Keeps the dish while its page slides away.
            val shown=remember { item }?.let { old-> m.shop?.items?.find { it.id==old.id }?:old }
            when {
                open=="draft" -> { val d=m.draft?:remember { m.draft };if(d!=null) Center { NewDish(m,d) } }
                open=="options" -> { val o=m.options?:remember { m.options };if(o!=null && shown!=null) Center { Choices(m,shown,o) } }
                open=="dish" -> if(shown!=null) Center { DishPage(m,shown){ dish=null } }
                open!=null -> Center { ShopPage(m,open){ page=it } }
                tab==0 -> Board(m,lanes)
                tab==1 -> Menu(m,dishes){ dish=it }
                else -> Center { Settings(m,rows){ page=it } }
            }
        } }
    }
}

private val names=listOf("New","Cooking","Ready")
@Composable private fun Board(m:Store,lanes:List<LazyListState>){
    val now by clockNow()
    val lists=listOf(m.fresh,m.cooking,m.ready)
    Column(Modifier.fillMaxSize()){
        Header(m)
        Gone(m)
        if(!m.loaded) Box(Modifier.padding(16.dp)){ Waiting(m,"Getting your orders…","Your orders") }
        else BoxWithConstraints(Modifier.weight(1f)){
            if(maxWidth>=700.dp) Row(Modifier.fillMaxSize()){
                names.forEachIndexed { k,name-> Column(Modifier.weight(1f)){
                    Section("$name  ·  ${lists[k].size}",Modifier.padding(16.dp,8.dp))
                    Lane(m,k,lists[k],now,lanes[k])
                } }
            } else Column {
                val pager=rememberPagerState { 3 }
                val scope=rememberCoroutineScope()
                PrimaryTabRow(pager.targetPage,containerColor=palette.surface,contentColor=palette.ink,divider={HorizontalDivider()},
                    indicator={ TabRowDefaults.PrimaryIndicator(Modifier.tabIndicatorOffset(pager.targetPage,true),width=Dp.Unspecified,color=palette.ink) }){
                    names.forEachIndexed { k,name-> Tab(pager.targetPage==k,{ scope.launch { pager.animateScrollToPage(k,animationSpec=Motion.move()) } },
                        selectedContentColor=palette.ink,unselectedContentColor=palette.muted){
                        BasicText(if(lists[k].isEmpty()) name else "$name ${lists[k].size}",Modifier.padding(4.dp,14.dp),
                            style=Type.strong.copy(if(pager.targetPage==k) palette.ink else palette.muted),maxLines=1,autoSize=TextAutoSize.StepBased(minFontSize=8.sp,maxFontSize=16.sp))
                    } }
                }
                HorizontalPager(pager,Modifier.weight(1f)){ Lane(m,it,lists[it],now,lanes[it]) }
            }
        }
    }
}
@Composable private fun Header(m:Store){
    val shop=m.shop?:return
    // The button drops to a second line when the text is large.
    FlowRow(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp,8.dp),horizontalArrangement=Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically){
        Column(verticalArrangement=Arrangement.spacedBy(2.dp)){ Heading(shop.name);Doors(shop) }
        Pause(m,shop)
    }
}
/** Whether customers can order, and the button that changes it. */
@Composable internal fun Doors(shop:Shop)=Mark(if(shop.closed) "Paused" else shop.shut?:"Open for orders",shop.away==null)
@Composable internal fun Pause(m:Store,shop:Shop,modifier:Modifier=Modifier){
    var ask by remember { mutableStateOf(false) }
    Quiet(if(shop.closed) "Open shop" else "Pause",modifier,if(shop.closed) R.drawable.ic_play else R.drawable.ic_pause,!m.busy){ if(shop.closed) m.open(true) else ask=true }
    if(ask) Confirm("Pause new orders?","Customers can’t order until you open again. Orders you already have stay on the board.","Pause","Stay open",close={ask=false}){ m.open(false) }
}
/** Before the first answer: what is coming, or why it isn't. */
@Composable internal fun Waiting(m:Store,text:String,what:String){
    if(!m.offline) return Column{ Loading(modifier=Modifier.semantics { contentDescription=text }) }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Notice(R.drawable.no_connection,"No connection","$what will show when you’re back online. Check the Wi-Fi or mobile data.")
        Quiet("Try again",Modifier.fillMaxWidth()){ m.retry() }
    }
}

@Composable private fun Menu(m:Store,list:LazyGridState,open:(String)->Unit){
    val dishes=m.shop?.items.orEmpty()
    var find by rememberSaveable { mutableStateOf("") }
    val shown=if(find.isBlank()) dishes else dishes.filter { d-> listOf(d.name,d.detail,d.section).any { it.contains(find.trim(),true) } }
    // Sections in the order the menu has them, each with its name before its dishes. Dishes without one come last.
    val groups=shown.groupBy { it.section.ifEmpty { "No section" } }.toList().sortedBy { (_,l)-> l.any { it.section=="" } }
    val rows=groups.flatMap { (name,list)-> (if(groups.size==1 && list[0].section=="") emptyList() else listOf(name))+list }
    LaunchedEffect(m.saved){
        // Bring a new dish into view, after the title.
        val at=rows.indexOfFirst { it is Dish && it.id==m.saved }+1
        withFrameNanos {}
        if(at>0 && list.layoutInfo.visibleItemsInfo.none { it.index==at }) list.animateScrollToItem(at)
    }
    Column {
    Bar("Menu",scrolled=list.canScrollBackward){ Quiet("Add a dish",Modifier.padding(end=16.dp),R.drawable.ic_add){ m.draft=Draft(java.util.UUID.randomUUID().toString()) } }
    LazyVerticalGrid(GridCells.Adaptive(320.dp),Modifier.fillMaxSize(),list,contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp),horizontalArrangement=Arrangement.spacedBy(32.dp)){
        item("title",{GridItemSpan(maxLineSpan)}){ Column(Modifier.padding(bottom=8.dp)){
            if(dishes.size>8) Entry("Search your menu",find){ find=it }
        } }
        if(dishes.isEmpty()) item("empty",{GridItemSpan(maxLineSpan)}){ Notice(R.drawable.menu_empty,"No dishes yet","Customers see each dish as soon as you add it.") }
        if(dishes.isNotEmpty() && shown.isEmpty()) item("none",{GridItemSpan(maxLineSpan)}){ Column {
            Notice(R.drawable.search_empty,"No dish called “${find.trim()}”","Check the spelling, or clear the search to see your whole menu.")
            Quiet("Clear search",Modifier.fillMaxWidth()){ find="" }
        } }
        itemsIndexed(rows,{_,d-> if(d is Dish) d.id else "section $d"},{_,d-> GridItemSpan(if(d is Dish) 1 else maxLineSpan) }){ n,d-> Column(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){
            if(d !is Dish) return@Column Section("$d",Modifier.padding(top=if(n==0) 8.dp else 24.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                val dim by animateFloatAsState(if(d.sold) .45f else 1f,Motion.fade(),label="dim")
                Row(Modifier.weight(1f).clip(Soft).clickable(onClickLabel="Edit"){ open(d.id) }.padding(vertical=12.dp),Arrangement.spacedBy(12.dp),Alignment.CenterVertically){
                    Photo(d.art,Modifier.size(64.dp).clip(Soft).graphicsLayer { alpha=dim })
                    Column(Modifier.weight(1f)){
                        Text(d.name,style=Type.strong)
                        Text(rm(d.price)+d.choices,color=palette.muted,style=Type.label.copy(fontWeight=null))
                        if(d.sold) Text("Sold out",color=palette.danger,style=Type.label)
                    }
                }
                OnOff(!d.sold,Modifier.padding(start=12.dp).semantics { contentDescription=d.name+" is available" },!m.busy){ m.sold(d,!it) }
            }
        } }
    }
    }
}
private val Dish.choices get()=listOf(sizes.size to "size",extras.size to "extra").filter { it.first>0 }.joinToString(""){ (n,w)-> "  ·  $n $w"+if(n==1) "" else "s" }
@Composable private fun DishPage(m:Store,d:Dish,back:()->Unit){
    Leave(leave=back)
    var price by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    Page(back=back,title=d.name){
        Photo(d.art,Modifier.fillMaxWidth().height(200.dp).clip(Round))
        if(d.detail!="") Text(d.detail,color=palette.muted)
        Group {
            Toggle("Available",if(d.sold) "Sold out. Customers can’t order it." else null,!d.sold,!m.busy){ m.sold(d,!it) }
            Toggle("Vegetarian","No meat, poultry or seafood",d.veg,!m.busy){ m.veg(d,it) }
            Item(R.drawable.ic_edit,"Name, photo and section",if(d.section=="") "In no section" else "In ${d.section}"){ m.draft=Draft(d) }
            Item(R.drawable.ic_pay,"Price",end=rm(d.price)){ price=true }
            Item(R.drawable.ic_add,"Sizes and extras",end=if(d.custom) "${d.sizes.size+d.extras.size}" else "None"){ m.options=Options(d.id,d.sizes,d.extras) }
        }
        Item(R.drawable.ic_delete,"Remove from menu",danger=true){ if(!m.busy) ask=true }
    }
    if(price) Price(d,{ price=false }){ price=false;m.price(d,it) }
    if(ask) Confirm("Remove ${d.name}?","It leaves your menu for good, with its photo. Orders you already have keep it. If it’s only run out, mark it sold out.","Remove","Keep it",close={ask=false}){ m.remove(d) }
}
@Composable internal fun Toggle(title:String,detail:String?,on:Boolean,enabled:Boolean=true,change:(Boolean)->Unit){
    Row(Modifier.grouped().toggleable(on,enabled=enabled,role=Role.Switch,onValueChange=change).heightIn(min=60.dp).padding(16.dp,10.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){ Text(title,style=Type.strong);if(detail!=null) Text(detail,color=palette.muted,style=Type.label.copy(fontWeight=null)) }
        OnOff(on,enabled=enabled)
    }
}

@Composable internal fun Past(m:Store,back:()->Unit){
    val zone=java.time.ZoneId.systemDefault()
    fun day(t:Ticket)=java.time.Instant.ofEpochSecond(t.placed).atZone(zone).toLocalDate()
    val days=m.past.groupBy(::day)
    val at=rememberLazyListState()
    Column {
    Bar("Past orders",back,at.canScrollBackward)
    LazyColumn(Modifier.fillMaxSize(),at,contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item("title"){ Text("Finished, declined and cancelled orders, newest first.",color=palette.muted) }
        if(days.isEmpty()) item("empty"){
            if(m.loaded) Notice(R.drawable.orders_empty,"No past orders yet","Orders move here once they’re handed over or declined.")
            else Waiting(m,"Getting your orders…","Past orders")
        }
        days.forEach { (d,list)->
            item(d.toString()){
                Section(named(d,"EEEE, d MMM"),Modifier.padding(top=8.dp))
            }
            items(list,{it.id}){ t-> Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){ Slip(m,t,{ Text(clock(t.placed),color=palette.muted) }){
                if(t.status=="Completed") Mark("Completed  ·  "+rm(t.total)+if(t.method=="cash") " in cash" else " paid online",true)
                else Mark(if(t.reason in reasons) "Declined  ·  "+t.reason else if(t.reason!=null) "Cancelled  ·  "+t.reason else "Cancelled by the customer",false)
                t.refund?.let { Mark(if(it.done) "${rm(it.sen)} sent back to the customer" else "${rm(it.sen)} is on its way back to the customer",if(it.done) true else null) }
                t.riderName?.let { Text("Delivered by $it",color=palette.muted) }
                if(t.rating>0) Row(Modifier.clearAndSetSemantics { contentDescription="${t.rating} out of 5 stars from the customer" },Arrangement.spacedBy(4.dp)){ Glyph(R.drawable.ic_star,size=20.dp);Text("${t.rating} from the customer") }
            } } }
        }
        item("older"){ Older(m.older,m::more) }
    }
    }
}
@Composable internal fun Sales(m:Store,open:(String)->Unit,back:()->Unit){
    // A finished order leaves the board, so count again then, and each minute so the day can change.
    LaunchedEffect(m.tickets){ while(true){ m.count();delay(60000) } }
    Page(back=back,title="Sales"){
        Text("What customers paid for completed orders, including delivery.",color=palette.muted)
        Takings(m.sales,m.offline,"order",R.drawable.sales_empty,"An order counts once it’s handed over.")
        m.sales?.takeIf { w-> w.any { it.food>0 } }?.let { w-> Panel {
            val food=w.sumOf { it.food };val cut=w.sumOf { it.commission }
            Text("What you keep this week",style=Type.strong)
            Row { Text("Food sold",Modifier.weight(1f));Money(food) }
            Row { Text("Foodify commission, ${m.shop?.commission}%",Modifier.weight(1f));Money(-cut) }
            Row { Text("You keep",Modifier.weight(1f),style=Type.strong);Money(food-cut,style=Type.strong) }
            Text("Worked out on your menu prices, before discounts. Nothing is charged yet.",color=palette.muted,style=Type.small)
        } }
        Item(R.drawable.ic_paper,"Statements","What Foodify owes you, week by week"){ open("sales.statements") }
    }
}
@Composable private fun picker(use:(android.net.Uri)->Unit):()->Unit {
    val choose=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){ if(it!=null) use(it) }
    return { choose.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}
/** The photo just chosen, else the one in use. */
@Composable private fun Chosen(new:ByteArray?,old:String?,open:()->Unit){
    val photo=remember(new){ new?.let { BitmapFactory.decodeByteArray(it,0,it.size).asImageBitmap() } }
    AnimatedContent(photo,Modifier.fillMaxWidth().height(200.dp).clip(Round).background(palette.fill).clickable(onClickLabel="Choose a photo",onClick=open),
        transitionSpec={ fadeIn(Motion.fade()) togetherWith fadeOut(Motion.fade()) },label="photo"){
        if(it!=null) Image(it,"Your photo",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else if(old!=null) Photo(old,Modifier.fillMaxSize())
        else Image(painterResource(R.drawable.menu_empty),null,Modifier.fillMaxSize().padding(12.dp))
    }
}
/** The big photo customers see. A new one is shown here first, and only goes out when the shop says so. */
@Composable internal fun Cover(m:Store,back:()->Unit){
    val new=m.cover
    val open=picker { m.choose(it){ small-> m.cover=small } }
    Page({
        Problem(m.error)
        if(new!=null) Big("Use this photo",busy=m.busy){ m.cover(new) }
        Quiet(if(new==null) "Change photo" else "Choose another",Modifier.fillMaxWidth(),R.drawable.ic_camera,!m.busy,open)
    },back,"Shop photo"){
        Text(if(new==null) "The big picture on the home screen and your page." else "Customers don’t see this one yet.",color=palette.muted)
        Chosen(new,m.shop?.art,open)
    }
}
@Composable internal fun Phone(m:Store,back:()->Unit){
    var text by rememberSaveable { mutableStateOf(m.shop?.phone.orEmpty()) }
    Page({
        Problem(m.error)
        Big("Save number",text!=m.shop?.phone.orEmpty(),m.busy){ m.phone(text.trim()) }
    },back,"Phone number"){
        Text("Customers and riders can call it while they have an order with you.",color=palette.muted)
        Entry("Phone number",text,keys=KeyboardOptions(keyboardType=KeyboardType.Phone)){ text=it }
    }
}
@Composable internal fun Week(m:Store,hours:List<List<String>?>,back:()->Unit){
    // The day, and 0 for when it opens or 1 for when it closes.
    var pick by remember { mutableStateOf<Pair<Int,Int>?>(null) }
    fun set(n:Int,d:List<String>?){ m.hours=hours.toMutableList().also { it[n]=d } }
    Page({
        Problem(m.error)
        Big("Save hours",hours.any { it!=null } && hours!=m.shop?.hours,m.busy){ m.hours(hours) }
        if(m.shop?.hours!=null) Plain("Clear hours",Modifier.fillMaxWidth(),true,!m.busy){ m.hours(null) }
    },back,"Opening hours"){
        Text("Customers can only order in these hours. Pause still closes your shop at any time.",color=palette.muted)
        Group { hours.forEachIndexed { n,d->
            Column(Modifier.grouped().animateContentSize(Motion.move()).padding(bottom=if(d==null) 0.dp else 12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Toggle(days[n],if(d==null) "Closed" else if(d[0]==d[1]) "Open 24 hours" else if(d[1]<d[0]) "Closes the next day" else null,d!=null){ set(n,if(it) listOf("10:00","22:00") else null) }
                if(d!=null) FlowRow(Modifier.padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Quiet("Opens "+clock(d[0])){ pick=n to 0 }
                    Quiet("Closes "+clock(d[1])){ pick=n to 1 }
                }
                if(d!=null && n==0) Plain("Copy Monday to every day",Modifier.padding(horizontal=4.dp)){ m.hours=List(7){ d } }
            }
        } }
    }
    pick?.let { (n,k)->
        val d=hours[n]?:return@let
        val state=rememberTimePickerState(d[k].take(2).toInt(),d[k].takeLast(2).toInt(),false)
        AlertDialog({pick=null},title={Text(days[n]+if(k==0) " opens at" else " closes at")},text={
            Column(Modifier.verticalScroll(rememberScrollState())){ TimePicker(state,colors=TimePickerDefaults.colors(clockDialColor=palette.fill)) }
        },confirmButton={ Plain("Choose"){
            val t="%02d:%02d".format(java.util.Locale.ROOT,state.hour,state.minute)
            set(n,if(k==0) listOf(t,d[1]) else listOf(d[0],t));pick=null
        } },dismissButton={ Plain("Cancel"){pick=null} })
    }
}
/** The shop's halal certificate, and where checking it has got to. */
@Composable internal fun Halal(m:Store,back:()->Unit){
    val shop=m.shop?:return
    val old=shop.halal
    val claim=shop.claim
    val today=java.time.LocalDate.now().toString()
    var days by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    var number by rememberSaveable { mutableStateOf(claim?.number.orEmpty()) }
    var until by rememberSaveable { mutableStateOf(claim?.until.orEmpty()) }
    Page({
        Problem(m.error)
        Big("Send to check",number.trim().length>2 && until!="" && (claim==null || claim.refused || number!=claim.number || until!=claim.until),m.busy){ m.halal(Certificate(number,until)) }
        if(old!=null || claim!=null) Plain("Remove certificate",Modifier.fillMaxWidth(),true,!m.busy){ask=true}
    },back,"Halal certificate"){
        Text("In Malaysia, only certified restaurants can be called halal. Customers see it once we’ve checked your certificate.",color=palette.muted)
        if(old!=null) Panel {
            val ended=old.until<today
            Mark(if(ended) "Expired on ${old.day}" else "Halal certified until ${old.day}",!ended)
            Text(old.number,color=palette.muted)
        }
        if(claim!=null) Panel {
            Mark(if(claim.refused) "We couldn’t confirm this one. Check the details and send it again." else "Being checked by Foodify",if(claim.refused) false else null)
            Text("${claim.number}  ·  until ${claim.day}",color=palette.muted)
        }
        Section(if(old!=null || claim!=null) "New details" else "Your certificate")
        Text("Copy these from your JAKIM or state certificate.",color=palette.muted)
        Entry("Certificate number",number,keys=KeyboardOptions(capitalization=KeyboardCapitalization.Characters)){ number=it.take(60) }
        Quiet(if(until=="") "Choose expiry date" else "Expires "+Certificate("",until).day,Modifier.fillMaxWidth(),R.drawable.ic_clock){ days=true }
    }
    if(days){
        val now=java.time.LocalDate.now()
        val day=86400000L
        val pick=rememberDatePickerState(initialSelectedDateMillis=until.ifEmpty { null }?.let { java.time.LocalDate.parse(it).toEpochDay()*day },
            yearRange=now.year..now.year+3,selectableDates=object:SelectableDates {
                override fun isSelectableDate(utcTimeMillis:Long)=utcTimeMillis/day>=now.toEpochDay()
            })
        DatePickerDialog({days=false},confirmButton={ Plain("Choose",enabled=pick.selectedDateMillis!=null){
            until=java.time.LocalDate.ofEpochDay(pick.selectedDateMillis!!/day).toString();days=false
        } },dismissButton={ Plain("Cancel"){days=false} }){ DatePicker(pick,colors=DatePickerDefaults.colors(todayContentColor=palette.ink)) }
    }
    if(ask) Confirm("Remove your halal certificate?","Customers stop seeing your shop as halal certified. To show it again, you’ll need another check.","Remove","Keep it",close={ask=false}){ m.halal(null) }
}
@Composable private fun NewDish(m:Store,d:Draft){
    val open=picker { m.choose(it){ small-> m.draft=m.draft?.copy(photo=small) } }
    val words=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences)
    val sections=m.shop?.items.orEmpty().map { it.section }.filter { it!="" }.distinct().ifEmpty { listOf("Mains","Sides","Drinks","Desserts") }
    fun leave(){ m.draft=null }
    Leave(leave=::leave)
    Page({
        Problem(m.error)
        if(d.old!=null) Big("Save",d.name.isNotBlank() && (d.photo!=null || d.name!=d.old.name || d.detail!=d.old.detail || d.section.trim()!=d.old.section),m.busy){ m.edit(d) }
        else Big("Add to menu",d.photo!=null && d.name.isNotBlank() && d.sen>0,m.busy){ m.add(d) }
    },::leave,if(d.old==null) "New dish" else "Edit dish"){
        Chosen(d.photo,d.old?.art,open)
        Quiet(if(d.photo==null && d.old==null) "Choose a photo" else "Change photo",Modifier.fillMaxWidth(),R.drawable.ic_camera,tap=open)
        Entry("Name",d.name,keys=words){ m.draft=d.copy(name=it.take(60)) }
        Entry("Description (optional)",d.detail,keys=words,lines=4){ m.draft=d.copy(detail=it.take(200)) }
        if(d.old==null) Sen("Price, for example 1250 for RM 12.50",d.sen){ m.draft=d.copy(sen=it) }
        Entry("Section (optional), for example Drinks",d.section,keys=words){ m.draft=d.copy(section=it.take(30)) }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){ sections.forEach { n-> Chip(n,d.section.trim()==n,true){ m.draft=d.copy(section=if(d.section.trim()==n) "" else n) } } }
    }
}
@Composable private fun Choices(m:Store,d:Dish,o:Options){
    fun leave(){ m.options=null }
    Leave(leave=::leave)
    Page({
        Problem(m.error)
        Big("Save",(o.sizes+o.extras).none { it.name.isBlank() } && (o.sizes!=d.sizes || o.extras!=d.extras),m.busy){ m.options(o) }
    },::leave,d.name){
        Text("The dish is ${rm(d.price)}. Each size or extra can add to that.",color=palette.muted)
        ChoiceList("Sizes","Customers must pick one","Add a size",o.sizes,6,d.price){ m.options=o.copy(sizes=it) }
        ChoiceList("Extras","Customers can pick any","Add an extra",o.extras,20,null){ m.options=o.copy(extras=it) }
    }
}
@Composable private fun ChoiceList(title:String,rule:String,more:String,list:List<Choice>,most:Int,base:Int?,change:(List<Choice>)->Unit){
    Column(Modifier.semantics(mergeDescendants=true){heading()}){ Text(title,style=Type.head);Text(rule,color=palette.muted) }
    list.forEachIndexed { n,c->
        fun set(new:Choice)=change(list.toMutableList().also { it[n]=new })
        Panel {
            Entry("Name",c.name,keys=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences)){ set(c.copy(name=it.take(40))) }
            Sen("Adds, for example 250 for RM 2.50",c.price){ set(c.copy(price=it)) }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(if(base!=null) "Customers pay "+rm(base+c.price) else if(c.price==0) "Free" else "",Modifier.weight(1f),color=palette.muted)
                Plain("Remove",danger=true){ change(list.filterIndexed { k,_-> k!=n }) }
            }
        }
    }
    if(list.size<most) Quiet(more,Modifier.fillMaxWidth(),R.drawable.ic_add){ change(list+Choice("",0)) }
}
/** Digits fill in from the right, as on a card machine, so there is no decimal point to get wrong. */
@Composable private fun Sen(label:String,sen:Int,modifier:Modifier=Modifier,change:(Int)->Unit){
    OutlinedTextField(TextFieldValue(rm(sen),TextRange(rm(sen).length)),{ typed->
        typed.text.filter(Char::isDigit).toIntOrNull()?.let { if(it<=100000) change(it) }
    },modifier.fillMaxWidth(),label={Text(label)},singleLine=true,textStyle=Type.title,shape=Soft,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),colors=edges())
}
@Composable private fun Price(d:Dish,close:()->Unit,save:(Int)->Unit){
    var sen by rememberSaveable { mutableIntStateOf(0) }
    val focus=remember { FocusRequester() }
    LaunchedEffect(Unit){ focus.requestFocus() }
    AlertDialog(close,title={Text(d.name)},text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("Now ${rm(d.price)}. Type the new price, for example 1250 for RM 12.50.")
            Sen("New price",sen,Modifier.focusRequester(focus)){ sen=it }
        }
    },confirmButton={ Plain(if(sen>0) "Save ${rm(sen)}" else "Save",enabled=sen>0 && sen!=d.price){save(sen)} },dismissButton={ Plain("Cancel",tap=close) })
}

/** One stage of the kitchen. */
@Composable private fun Lane(m:Store,stage:Int,list:List<Ticket>,now:Long,at:LazyListState){
    LazyColumn(Modifier.fillMaxSize(),at,contentPadding=PaddingValues(16.dp,16.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(list.isEmpty()) item("empty"){ Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){ if(m.loaded) Empty(m,stage) } }
        // A ticket fades in where it belongs, and the rest slide to make room.
        items(list,{it.id}){ t-> Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){
            when(stage){ 0 -> Fresh(m,t,now);1 -> Cooking(m,t,now);else -> Ready(m,t) }
        } }
    }
}
@Composable private fun Empty(m:Store,stage:Int){
    val closed=m.shop?.away!=null
    val shut=m.shop?.let { if(it.closed) null else it.shut }
    when {
        stage==1 -> Notice(R.drawable.shop_kitchen,"Nothing cooking","Orders you accept appear here.")
        stage==2 -> Notice(R.drawable.rider_pickup,"Nothing to hand over","Packed orders wait here to be collected.")
        else -> Notice(if(closed) R.drawable.shop_closed else R.drawable.shop_open,if(shut!=null) "Closed now" else if(closed) "Orders are paused" else "Open and waiting",
            if(shut!=null) "Change your hours in Shop." else if(closed) "Customers can’t order until you open." else "New orders ring here. Keep Foodify open on this screen.")
    }
}

@Composable private fun Slip(m:Store,t:Ticket,side:@Composable ()->Unit,lead:@Composable ()->Unit={},content:@Composable ColumnScope.()->Unit){
    Panel {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.weight(1f)){
                Text(t.number,style=Type.head)
                Text((if(t.pickup) "Pickup" else "Delivery")+"  ·  "+t.name,color=palette.muted)
            }
            side()
        }
        lead()
        HorizontalDivider()
        Food(t)
        Doing(t)
        content()
        if(t.lat!=null && t.lng!=null) LiveMap(t.from,t.to,Modifier.fillMaxWidth().height(200.dp).clip(Soft),listOf(t.lat,t.lng),t.riderKind=="walker",t.path,t.road,t.step,t.status=="On the way",still=true)
        Together(m.api,t.id,"staff",t.status,listOfNotNull(Person("buyer",t.name,t.phone),t.riderName?.let { Person("rider",it,t.riderPhone,t.riderKind=="walker") }),t.rated,t.messages)
    }
}
/** The dishes and notes, read from across a kitchen, so the dishes are the largest text on the ticket. */
@Composable internal fun Food(t:Ticket)=Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
    if(t.lines.isEmpty()) t.summary.split(Regex(", (?=\\d+ × )")).forEach { Text(it,style=Type.title) } // Orders from before sizes and extras have no lines.
    t.lines.forEach { l-> Column {
        Text("${l.qty} × ${l.name}",style=Type.title)
        l.chosen.forEach { Text("+ $it",Modifier.padding(start=36.dp),style=Type.head) }
        if(l.note!="") Text("“${l.note}”",Modifier.padding(start=36.dp),color=palette.danger,style=Type.head)
    } }
    if(t.note!="") Text("Note: "+t.note,Modifier.fillMaxWidth().background(palette.fill,Soft).padding(12.dp),style=Type.head)
}
@Composable private fun Fresh(m:Store,t:Ticket,now:Long){
    Slip(m,t,{},{ t.until?.let { Left(it-now) } }){
        Owed(t)
        Answer(m,t)
    }
}

@Composable private fun Cooking(m:Store,t:Ticket,now:Long){
    Slip(m,t,{ t.due?.let { Timer(it-now,t.mins*60) } }){
        if(!t.close) t.riderName?.let { Mark("$it is coming to collect",true) }
        Big("Packed and ready",!m.busy){ m.advance(t,"Ready") }
    }
}
/** Fills as the prep time runs out, then counts how late the order is. */
@Composable private fun Timer(left:Long,whole:Int){
    val late=left<0
    val part by animateFloatAsState((1-left/whole.toFloat()).coerceIn(0f,1f),tween(1000,easing=LinearEasing),label="timer")
    val track=palette.line
    val ink=if(late) palette.danger else palette.ink
    val minutes=if(late) (-left)/60 else (left+59)/60
    Box(Modifier.size(88.dp*LocalDensity.current.fontScale.coerceIn(1f,1.6f)).drawBehind {
        val pen=Stroke(7.dp.toPx(),cap=StrokeCap.Round)
        val box=Size(size.width-pen.width,size.height-pen.width)
        val at=Offset(pen.width/2,pen.width/2)
        drawArc(track,0f,360f,false,at,box,style=pen)
        drawArc(ink,-90f,360*part,false,at,box,style=pen)
    }.clearAndSetSemantics { contentDescription=if(late) "$minutes minutes late" else "$minutes minutes left" },contentAlignment=Alignment.Center){
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            Text("$minutes",style=Type.title.copy(lineHeight=26.sp),color=ink)
            Text(if(late) "late" else "min",style=Type.small.copy(lineHeight=13.sp),color=if(late) palette.danger else palette.muted)
        }
    }
}

@Composable private fun Ready(m:Store,t:Ticket){
    var ask by remember { mutableStateOf(false) }
    Slip(m,t,{}){
        when {
            t.pickup -> {
                Text("Check the order number on the customer’s phone.",color=palette.muted)
                Owed(t)
                Big("Collected",!m.busy){ m.advance(t,"Completed") }
            }
            t.status=="On the way" && t.riderName!=null -> Text("Call or chat with ${t.riderName} below.",color=palette.muted)
            t.status=="On the way" -> {
                Mark("You’re delivering this one",true)
                Text(t.address,style=Type.strong)
                Owed(t)
                Big("Delivered",!m.busy){ m.advance(t,"Completed") }
            }
            t.code!=null -> {
                Owed(t)
                Column(Modifier.fillMaxWidth().background(Mango,Soft).padding(12.dp).semantics(mergeDescendants=true){},horizontalAlignment=Alignment.CenterHorizontally){
                    Text("Give this code to ${t.riderName}",color=OnMango,style=Type.label)
                    Text(t.code,Modifier.semantics { contentDescription="Pickup code "+t.code.toList().joinToString(" ") },color=OnMango,style=Type.display.copy(letterSpacing=8.sp))
                }
            }
            t.norider -> Big("Deliver it yourself",!m.busy){ ask=true }
            else -> {
                Mark("Waiting for a rider",null)
                Quiet("Deliver it yourself",Modifier.fillMaxWidth()){ ask=true }
            }
        }
    }
    if(ask) Confirm("Deliver ${t.number} yourself?","Riders will no longer be offered this order."+if(t.owed>0) " Collect ${rm(t.owed)} in cash at the door." else "","Deliver it","Wait for a rider",danger=false,close={ask=false}){ m.advance(t,"On the way") }
}
