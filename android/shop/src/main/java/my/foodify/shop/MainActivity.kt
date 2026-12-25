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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import my.foodify.core.*
import my.foodify.core.R

class MainActivity:ComponentActivity(){
    private val m by viewModels<Store>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FoodifyTheme { ShopApp(m) } }
    }
}

@Composable private fun ShopApp(m:Store){
    val owner=LocalLifecycleOwner.current
    LaunchedEffect(owner,m.key){ if(m.key!="") owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){ m.watch() } }
    val view=LocalView.current
    // Orders only ring while the app is open, so the screen stays on.
    DisposableEffect(m.key){ view.keepScreenOn=m.key!="";onDispose { view.keepScreenOn=false } }
    Ring(m)
    Surface(Modifier.fillMaxSize()){
        Column {
            if(m.offline) Box(Modifier.background(palette.surface).statusBarsPadding()){ Offline("No connection. New orders can’t ring. Trying again…") }
            AnimatedContent(m.key!="",(if(m.offline) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier).weight(1f),label="screen",transitionSpec={Motion.through()}){
                if(it) Main(m) else Center(Modifier.safeDrawingPadding()){ SignIn(m) }
            }
        }
    }
}
@Composable private fun Center(modifier:Modifier=Modifier,content:@Composable ()->Unit)=
    Box(modifier.fillMaxSize(),Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ content() } }
/** Rings and buzzes until every new order is answered. */
// shortcut: silent when the app is closed or the phone is locked, needs push notifications before a pilot
@Composable private fun Ring(m:Store){
    val context=LocalContext.current
    val touch=LocalHapticFeedback.current
    val owner=LocalLifecycleOwner.current
    LaunchedEffect(owner){ owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
        snapshotFlow { m.fresh.isNotEmpty() }.collectLatest { on->
            if(!on) return@collectLatest
            val bell=MediaPlayer()
            try {
                // The alarm channel still sounds when the phone is on silent.
                bell.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                context.assets.openFd("ring.wav").use { bell.setDataSource(it.fileDescriptor,it.startOffset,it.length) }
                bell.prepare()
                while(true){
                    bell.start()
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    delay(3000)
                }
            } finally { bell.release() }
        }
    } }
}

@Composable private fun SignIn(m:Store){
    var key by rememberSaveable { mutableStateOf("") }
    Page({
        Problem(m.error)
        Big("Sign in",key.isNotBlank(),m.busy){ m.signIn(key) }
    }){
        Wordmark(Modifier.size(120.dp,46.dp))
        Art(R.drawable.shop_kitchen,Modifier.fillMaxWidth().height(200.dp))
        Title("Welcome, shop","Paste the shop key your Foodify admin gave you.")
        Entry("Shop key",key,keys=KeyboardOptions(keyboardType=KeyboardType.Password)){ key=it }
    }
}

private val tabs=listOf("Orders" to R.drawable.ic_orders,"Menu" to R.drawable.ic_menu,"Shop" to R.drawable.ic_shop)
@Composable private fun Main(m:Store){
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // What is open on top of a tab: a dish on the menu, or one of the shop's pages.
    var dish by rememberSaveable { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(m.fails){ if(m.error!=null){ delay(6000);m.error=null } }
    LaunchedEffect(m.saved){
        if(m.saved==null) return@LaunchedEffect
        // A page that only had one thing to save is finished with.
        if(m.saved==page && page!="halal") page=null
        delay(2500);m.saved=null
    }
    val item=m.shop?.items?.find { it.id==dish }
    val open=when(tab){
        1 -> if(m.draft!=null) "draft" else if(m.options!=null && item!=null) "options" else if(item!=null) "dish" else null
        2 -> page
        else -> null
    }
    BackHandler(tab!=0 && open==null){ tab=0 }
    Scaffold(Modifier.imePadding(),contentWindowInsets=WindowInsets(0),bottomBar={ Column {
        Column(Modifier.padding(horizontal=16.dp)){
            // Forms show what went wrong beside their own button.
            Problem(m.error.takeIf { open==null || open=="dish" })
            AnimatedVisibility(m.saved!=null,enter=expandVertically(Motion.move())+fadeIn(Motion.fade()),exit=shrinkVertically(Motion.move())+fadeOut(Motion.fade())){
                Mark("Saved",true,Modifier.padding(vertical=8.dp).semantics { liveRegion=LiveRegionMode.Polite })
            }
        }
        // Hidden on a page of its own, unless an order is ringing and needs an answer first.
        AnimatedVisibility(open==null || m.fresh.isNotEmpty(),enter=expandVertically(Motion.move()),exit=shrinkVertically(Motion.move())){ Column {
            HorizontalDivider()
            ShortNavigationBar(containerColor=palette.surface){
                tabs.forEachIndexed { n,(name,icon)-> ShortNavigationBarItem(tab==n,{tab=n},{
                    BadgedBox({ if(n==0 && m.fresh.isNotEmpty()) Badge(containerColor=palette.danger,contentColor=palette.surface){ Text("${m.fresh.size}") } }){ Glyph(icon) }
                },{Text(name,maxLines=1)},colors=ShortNavigationBarItemDefaults.colors(palette.ink,palette.ink,palette.ink,palette.fill,palette.muted,palette.muted)) }
            }
        } }
    } }){ insets->
        AnimatedContent(tab to open,Modifier.padding(insets),label="page",transitionSpec={
            if(targetState.first==initialState.first) Motion.drill(targetState.second!=null && initialState.second in listOf(null,"dish")) else Motion.through()
        }){ (tab,open)-> Box(Modifier.fillMaxSize().background(palette.surface).statusBarsPadding().then(if(open!=null && m.fresh.isEmpty()) Modifier.navigationBarsPadding() else Modifier)){
            // Keeps the dish while its page slides away.
            val shown=remember { item }?.let { old-> m.shop?.items?.find { it.id==old.id }?:old }
            when {
                open=="draft" -> { val d=m.draft?:remember { m.draft };if(d!=null) Center { NewDish(m,d) } }
                open=="options" -> { val o=m.options?:remember { m.options };if(o!=null && shown!=null) Center { Choices(m,shown,o) } }
                open=="dish" -> if(shown!=null) Center { DishPage(m,shown){ dish=null } }
                open!=null -> Center { ShopPage(m,open){ page=null } }
                tab==0 -> Board(m)
                tab==1 -> Menu(m){ dish=it }
                else -> Center { Settings(m){ page=it } }
            }
        } }
    }
}

private val names=listOf("New","Cooking","Ready")
@Composable private fun Board(m:Store){
    val now by produceState(System.currentTimeMillis()/1000){ while(true){ delay(1000);value=System.currentTimeMillis()/1000 } }
    val lists=listOf(m.fresh,m.cooking,m.ready)
    Column(Modifier.fillMaxSize()){
        Header(m)
        BoxWithConstraints(Modifier.weight(1f)){
            if(maxWidth>=700.dp) Row(Modifier.fillMaxSize()){
                names.forEachIndexed { k,name-> Column(Modifier.weight(1f)){
                    Section("$name  ·  ${lists[k].size}",Modifier.padding(16.dp,8.dp))
                    Lane(m,k,lists[k],now)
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
                HorizontalPager(pager,Modifier.weight(1f)){ Lane(m,it,lists[it],now) }
            }
        }
    }
}
@Composable private fun Header(m:Store){
    val shop=m.shop?:return
    var ask by remember { mutableStateOf(false) }
    // The button drops to a second line when the text is large.
    FlowRow(Modifier.fillMaxWidth().padding(16.dp,8.dp),horizontalArrangement=Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically){
        Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
            Heading(shop.name)
            Mark(if(shop.closed) "Paused" else shop.shut?:"Open for orders",shop.away==null)
        }
        Quiet(if(shop.closed) "Open shop" else "Pause",icon=if(shop.closed) R.drawable.ic_play else R.drawable.ic_pause,enabled=!m.busy){ if(shop.closed) m.open(true) else ask=true }
    }
    if(ask) Confirm("Pause new orders?","Customers can’t order until you open again. Orders you already have stay on the board.","Pause","Stay open",close={ask=false}){ m.open(false) }
}

@Composable private fun Menu(m:Store,open:(String)->Unit){
    val dishes=m.shop?.items.orEmpty()
    val list=rememberLazyGridState()
    LaunchedEffect(m.saved){
        // Bring a new dish into view, after the title.
        val at=dishes.indexOfFirst { it.id==m.saved }+1
        withFrameNanos {}
        if(at>0 && list.layoutInfo.visibleItemsInfo.none { it.index==at }) list.animateScrollToItem(at)
    }
    LazyVerticalGrid(GridCells.Adaptive(320.dp),Modifier.fillMaxSize(),list,contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp),horizontalArrangement=Arrangement.spacedBy(32.dp)){
        item("title",{GridItemSpan(maxLineSpan)}){ FlowRow(Modifier.fillMaxWidth().padding(bottom=8.dp),Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically){
            Heading("Menu")
            Quiet("Add a dish",icon=R.drawable.ic_add){ m.draft=Draft(java.util.UUID.randomUUID().toString()) }
        } }
        if(dishes.isEmpty()) item("empty",{GridItemSpan(maxLineSpan)}){ Notice(R.drawable.menu_empty,"No dishes yet","Customers see each dish as soon as you add it.") }
        itemsIndexed(dishes,{_,d->d.id}){ n,d-> Column(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){
            if(n>0) HorizontalDivider()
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
                Switch(!d.sold,{ m.sold(d,!it) },Modifier.padding(start=12.dp).semantics { contentDescription=d.name+" is available" },enabled=!m.busy)
            }
        } }
    }
}
private val Dish.choices get()=listOf(sizes.size to "size",extras.size to "extra").filter { it.first>0 }.joinToString(""){ (n,w)-> "  ·  $n $w"+if(n==1) "" else "s" }
@Composable private fun DishPage(m:Store,d:Dish,back:()->Unit){
    BackHandler(onBack=back)
    var price by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    Page(back=back){
        Photo(d.art,Modifier.fillMaxWidth().height(200.dp).clip(Round))
        Column { Heading(d.name);if(d.detail!="") Text(d.detail,color=palette.muted) }
        Column {
            Toggle("Available",if(d.sold) "Sold out. Customers can’t order it." else null,!d.sold,!m.busy){ m.sold(d,!it) }
            HorizontalDivider()
            Toggle("Vegetarian","No meat, poultry or seafood",d.veg,!m.busy){ m.veg(d,it) }
            HorizontalDivider()
            Item(R.drawable.ic_edit,"Name, description and photo"){ m.draft=Draft(d) }
            HorizontalDivider()
            Item(R.drawable.ic_pay,"Price",end=rm(d.price)){ price=true }
            HorizontalDivider()
            Item(R.drawable.ic_add,"Sizes and extras",end=if(d.custom) "${d.sizes.size+d.extras.size}" else "None"){ m.options=Options(d.id,d.sizes,d.extras) }
            HorizontalDivider()
            Item(R.drawable.ic_delete,"Remove from menu",danger=true){ if(!m.busy) ask=true }
        }
    }
    if(price) Price(d,{ price=false }){ price=false;m.price(d,it) }
    if(ask) Confirm("Remove ${d.name}?","It leaves your menu for good, with its photo. Orders you already have keep it. If it’s only run out, mark it sold out.","Remove","Keep it",close={ask=false}){ m.remove(d) }
}
@Composable private fun Toggle(title:String,detail:String?,on:Boolean,enabled:Boolean=true,change:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=60.dp).toggleable(on,enabled=enabled,role=Role.Switch,onValueChange=change).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){ Text(title,style=Type.strong);if(detail!=null) Text(detail,color=palette.muted,style=Type.label.copy(fontWeight=null)) }
        Switch(on,null,enabled=enabled)
    }
}

@Composable private fun Settings(m:Store,open:(String)->Unit){
    val shop=m.shop?:return
    val today=java.time.LocalDate.now()
    LazyColumn(contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp)){ item { Column {
        Heading("Your shop",Modifier.padding(bottom=8.dp))
        Item(R.drawable.ic_chart,"Sales","Today and this week"){ open("sales") }
        HorizontalDivider()
        Item(R.drawable.ic_history,"Past orders","Finished, declined and cancelled"){ open("past") }
        Section("What customers see",Modifier.padding(top=24.dp,bottom=4.dp))
        Item(R.drawable.ic_camera,"Shop photo","The big picture on your page"){ open("cover") }
        HorizontalDivider()
        Item(R.drawable.ic_clock,"Opening hours",shop.hours?.let { "Today: "+span(it[today.dayOfWeek.value-1]) }?:"Not set"){ m.hours=shop.hours?:List(7){ listOf("10:00","22:00") };open("hours") }
        HorizontalDivider()
        Item(R.drawable.ic_call,"Phone number",shop.phone.orEmpty().ifEmpty { "Not set" }){ open("phone") }
        HorizontalDivider()
        Item(R.drawable.ic_verified,"Halal certificate",when {
            shop.claim?.refused==true -> "Not confirmed"
            shop.claim!=null -> "Being checked"
            shop.halal!=null -> if(shop.halal!!.until<today.toString()) "Expired" else "Until ${shop.halal!!.day}"
            else -> "Not added"
        }){ open("halal") }
        HorizontalDivider(Modifier.padding(top=24.dp))
        Item(R.drawable.ic_out,"Sign out"){ if(!m.busy) m.signOut() }
    } } }
}
@Composable private fun ShopPage(m:Store,page:String,back:()->Unit){
    fun leave(){ m.cover=null;m.hours=null;m.fewer();back() }
    BackHandler(onBack=::leave)
    when(page){
        "sales" -> Sales(m,back)
        "past" -> Past(m,::leave)
        "cover" -> Cover(m,::leave)
        "phone" -> Phone(m,back)
        "hours" -> { val h=m.hours?:remember { m.hours };if(h!=null) Week(m,h,::leave) }
        else -> Halal(m,back)
    }
}
@Composable private fun Past(m:Store,back:()->Unit){
    val zone=java.time.ZoneId.systemDefault()
    fun day(t:Ticket)=java.time.Instant.ofEpochSecond(t.placed).atZone(zone).toLocalDate()
    val days=m.past.groupBy(::day)
    val today=java.time.LocalDate.now()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item("title"){ Column(verticalArrangement=Arrangement.spacedBy(16.dp)){ Tool(R.drawable.ic_back,"Back",tap=back);Title("Past orders","Finished, declined and cancelled orders, newest first.") } }
        if(days.isEmpty()) item("empty"){
            if(m.loaded) Notice(R.drawable.orders_empty,"No past orders yet","Orders move here once they’re handed over or declined.")
            else if(m.offline) Notice(R.drawable.no_connection,"No connection","Past orders will show when you’re back online.")
            else Text("Getting your orders…",color=palette.muted)
        }
        days.forEach { (d,list)->
            item(d.toString()){
                Section(if(d==today) "Today" else if(d==today.minusDays(1)) "Yesterday"
                    else d.format(java.time.format.DateTimeFormatter.ofPattern(if(d.year==today.year) "EEEE, d MMM" else "EEEE, d MMM yyyy",java.util.Locale.ENGLISH)),Modifier.padding(top=8.dp))
            }
            items(list,{it.id}){ t-> Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){ Slip(m,t,{ Text(clock(t.placed),color=palette.muted) }){
                if(t.status=="Completed") Mark("Completed  ·  "+rm(t.total),true)
                else Mark(if(t.reason!=null) "Declined  ·  "+t.reason else "Cancelled",false)
                t.riderName?.let { Text("Delivered by $it",color=palette.muted) }
                if(t.rating>0) Row(Modifier.clearAndSetSemantics { contentDescription="${t.rating} out of 5 stars from the customer" },Arrangement.spacedBy(4.dp)){ Glyph(R.drawable.ic_star,size=20.dp);Text("${t.rating} from the customer") }
            } } }
        }
        item("older"){ Older(m.older,m::more) }
    }
}
@Composable private fun Sales(m:Store,back:()->Unit){
    // A finished order leaves the board, so count again then, and each minute so the day can change.
    LaunchedEffect(m.tickets){ while(true){ m.count();delay(60000) } }
    Page(back=back){
        Title("Sales","What customers paid for completed orders, including delivery.")
        Takings(m.sales,m.offline,"order",R.drawable.sales_empty,"An order counts once it’s handed over.")
        m.sales?.takeIf { w-> w.any { it.food>0 } }?.let { w-> Panel {
            val food=w.sumOf { it.food };val cut=w.sumOf { it.commission }
            Text("What you keep this week",style=Type.strong)
            Row { Text("Food sold",Modifier.weight(1f));Text(rm(food)) }
            Row { Text("Foodify commission, ${m.shop?.commission}%",Modifier.weight(1f));Text("−"+rm(cut)) }
            Row { Text("You keep",Modifier.weight(1f),style=Type.strong);Text(rm(food-cut),style=Type.strong) }
            Text("Worked out on your menu prices, before discounts. Nothing is charged yet.",color=palette.muted,style=Type.small)
        } }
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
@Composable private fun Cover(m:Store,back:()->Unit){
    val new=m.cover
    val open=picker { m.choose(it){ small-> m.cover=small } }
    Page({
        Problem(m.error)
        if(new!=null) Big("Use this photo",busy=m.busy){ m.cover(new) }
        Quiet(if(new==null) "Change photo" else "Choose another",Modifier.fillMaxWidth(),R.drawable.ic_camera,!m.busy,open)
    },back){
        Title("Shop photo",if(new==null) "The big picture on the home screen and your page." else "Customers don’t see this one yet.")
        Chosen(new,m.shop?.art,open)
    }
}
@Composable private fun Phone(m:Store,back:()->Unit){
    var text by rememberSaveable { mutableStateOf(m.shop?.phone.orEmpty()) }
    Page({
        Problem(m.error)
        Big("Save number",text!=m.shop?.phone.orEmpty(),m.busy){ m.phone(text.trim()) }
    },back){
        Title("Phone number","Customers and riders can call it while they have an order with you.")
        Entry("Phone number",text,keys=KeyboardOptions(keyboardType=KeyboardType.Phone)){ text=it }
    }
}
@Composable private fun Week(m:Store,hours:List<List<String>?>,back:()->Unit){
    // The day, and 0 for when it opens or 1 for when it closes.
    var pick by remember { mutableStateOf<Pair<Int,Int>?>(null) }
    fun set(n:Int,d:List<String>?){ m.hours=hours.toMutableList().also { it[n]=d } }
    Page({
        Problem(m.error)
        Big("Save hours",hours.any { it!=null } && hours!=m.shop?.hours,m.busy){ m.hours(hours) }
        if(m.shop?.hours!=null) Plain("Clear hours",Modifier.fillMaxWidth(),true,!m.busy){ m.hours(null) }
    },back){
        Title("Opening hours","Customers can only order in these hours. Pause still closes your shop at any time.")
        Column { hours.forEachIndexed { n,d->
            if(n>0) HorizontalDivider()
            Column(Modifier.animateContentSize(Motion.move()).padding(bottom=if(d==null) 0.dp else 12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Toggle(days[n],if(d==null) "Closed" else if(d[0]==d[1]) "Open 24 hours" else if(d[1]<d[0]) "Closes the next day" else null,d!=null){ set(n,if(it) listOf("10:00","22:00") else null) }
                if(d!=null) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Quiet("Opens "+clock(d[0])){ pick=n to 0 }
                    Quiet("Closes "+clock(d[1])){ pick=n to 1 }
                }
                if(d!=null && n==0) Plain("Copy Monday to every day"){ m.hours=List(7){ d } }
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
@Composable private fun Halal(m:Store,back:()->Unit){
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
    },back){
        Title("Halal certificate","In Malaysia, only certified restaurants can be called halal. Customers see it once we’ve checked your certificate.")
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
    fun leave(){ m.draft=null }
    BackHandler(onBack=::leave)
    Page({
        Problem(m.error)
        if(d.old!=null) Big("Save",d.name.isNotBlank() && (d.photo!=null || d.name!=d.old.name || d.detail!=d.old.detail),m.busy){ m.edit(d) }
        else Big("Add to menu",d.photo!=null && d.name.isNotBlank() && d.sen>0,m.busy){ m.add(d) }
    },::leave){
        Heading(if(d.old==null) "New dish" else "Edit dish")
        Chosen(d.photo,d.old?.art,open)
        Quiet(if(d.photo==null && d.old==null) "Choose a photo" else "Change photo",Modifier.fillMaxWidth(),R.drawable.ic_camera,tap=open)
        Entry("Name",d.name,keys=words){ m.draft=d.copy(name=it.take(60)) }
        Entry("Description (optional)",d.detail,keys=words,lines=4){ m.draft=d.copy(detail=it.take(200)) }
        if(d.old==null) Sen("Price, for example 1250 for RM 12.50",d.sen){ m.draft=d.copy(sen=it) }
    }
}
@Composable private fun Choices(m:Store,d:Dish,o:Options){
    fun leave(){ m.options=null }
    BackHandler(onBack=::leave)
    Page({
        Problem(m.error)
        Big("Save",(o.sizes+o.extras).none { it.name.isBlank() } && (o.sizes!=d.sizes || o.extras!=d.extras),m.busy){ m.options(o) }
    },::leave){
        Title(d.name,"The dish is ${rm(d.price)}. Each size or extra can add to that.")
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
    TextField(TextFieldValue(rm(sen),TextRange(rm(sen).length)),{ typed->
        typed.text.filter(Char::isDigit).toIntOrNull()?.let { if(it<=100000) change(it) }
    },modifier.fillMaxWidth(),label={Text(label)},singleLine=true,textStyle=Type.title,shape=Soft,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
        colors=TextFieldDefaults.colors(focusedContainerColor=palette.fill,unfocusedContainerColor=palette.fill,cursorColor=palette.ink,
            focusedLabelColor=palette.muted,unfocusedLabelColor=palette.muted,focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent))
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
@Composable private fun Lane(m:Store,stage:Int,list:List<Ticket>,now:Long){
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp,16.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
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

@Composable private fun Slip(m:Store,t:Ticket,side:@Composable ()->Unit,content:@Composable ColumnScope.()->Unit){
    Panel {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.weight(1f)){
                Text(t.number,style=Type.head)
                Text((if(t.pickup) "Pickup" else "Delivery")+"  ·  "+t.name,color=palette.muted)
            }
            side()
        }
        HorizontalDivider()
        // Read from across a kitchen, so the dishes are the largest text on the ticket.
        if(t.lines.isEmpty()) t.summary.split(Regex(", (?=\\d+ × )")).forEach { Text(it,style=Type.head) } // Orders from before sizes and extras have no lines.
        t.lines.forEach { l-> Column {
            Text("${l.qty} × ${l.name}",style=Type.head)
            l.chosen.forEach { Text("+ $it",Modifier.padding(start=28.dp),style=Type.body) }
            if(l.note!="") Text("“${l.note}”",Modifier.padding(start=28.dp),color=palette.danger,style=Type.strong)
        } }
        if(t.note!="") Text("Note: "+t.note,Modifier.fillMaxWidth().background(palette.fill,Soft).padding(12.dp),style=Type.strong)
        content()
        if(t.lat!=null && t.lng!=null) LiveMap(t.from,t.to,Modifier.fillMaxWidth().height(200.dp).clip(Soft),listOf(t.lat,t.lng),t.riderKind=="walker",t.path,t.road,t.step,t.status=="On the way",still=true)
        Together(m.api,t.id,"staff",t.status,listOfNotNull(Person("buyer",t.name,t.phone),t.riderName?.let { Person("rider",it,t.riderPhone,t.riderKind=="walker") }),t.rated,t.messages)
    }
}
private val reasons=listOf("Too busy right now","Something is sold out","Closing soon")
@Composable private fun Fresh(m:Store,t:Ticket,now:Long){
    var ask by remember { mutableStateOf(false) }
    var mins by rememberSaveable { mutableIntStateOf(m.usual) }
    Slip(m,t,{ Column(horizontalAlignment=Alignment.End){ Text("Waiting",style=Type.small,color=palette.muted);Text(wait(now-t.placed),style=Type.head.copy(fontFeatureSettings="tnum")) } }){
        Text(rm(t.total)+" in cash",color=palette.muted)
        Text("Minutes until ready",style=Type.strong)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf(10,15,20,30,45).forEach { n-> Box(Modifier.semantics(mergeDescendants=true){ contentDescription="$n minutes" }){ Chip("$n",mins==n){mins=n} } }
        }
        Big("Accept",!m.busy){ m.accept(t,mins) }
        Plain("Decline",Modifier.fillMaxWidth(),true,!m.busy){ask=true}
    }
    if(ask) AlertDialog({ask=false},title={Text("Decline ${t.number}?")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("The customer sees the reason you choose.",color=palette.muted)
            reasons.forEach { why-> Quiet(why,Modifier.fillMaxWidth()){ ask=false;m.decline(t,why) } }
        }
    },confirmButton={ Plain("Keep order"){ask=false} })
}
private fun wait(s:Long)=s.coerceAtLeast(0).let { "%d:%02d".format(java.util.Locale.US,it/60,it%60) }

@Composable private fun Cooking(m:Store,t:Ticket,now:Long){
    Slip(m,t,{ t.due?.let { Timer(it-now,t.mins*60) } }){
        t.riderName?.let { Mark("$it is coming to collect",true) }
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
    Box(Modifier.size(64.dp*LocalDensity.current.fontScale.coerceIn(1f,1.6f)).drawBehind {
        val pen=Stroke(5.dp.toPx(),cap=StrokeCap.Round)
        val box=Size(size.width-pen.width,size.height-pen.width)
        val at=Offset(pen.width/2,pen.width/2)
        drawArc(track,0f,360f,false,at,box,style=pen)
        drawArc(ink,-90f,360*part,false,at,box,style=pen)
    }.clearAndSetSemantics { contentDescription=if(late) "$minutes minutes late" else "$minutes minutes left" },contentAlignment=Alignment.Center){
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            Text("$minutes",style=Type.head.copy(lineHeight=20.sp),color=ink)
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
                Big("Collected",!m.busy,amount=rm(t.total)){ m.advance(t,"Completed") }
            }
            t.status=="On the way" -> {
                Mark("You’re delivering this one",true)
                Text(t.address)
                Big("Delivered",!m.busy,amount=rm(t.total)){ m.advance(t,"Completed") }
            }
            t.code!=null -> Column(Modifier.fillMaxWidth().background(Mango,Soft).padding(12.dp).semantics(mergeDescendants=true){},horizontalAlignment=Alignment.CenterHorizontally){
                Text("Give this code to ${t.riderName}",color=OnMango,style=Type.label)
                Text(t.code,Modifier.semantics { contentDescription="Pickup code "+t.code.toList().joinToString(" ") },color=OnMango,style=Type.display.copy(letterSpacing=8.sp))
            }
            else -> {
                Mark("Waiting for a rider",null)
                Quiet("Deliver it yourself",Modifier.fillMaxWidth()){ ask=true }
            }
        }
    }
    if(ask) Confirm("Deliver ${t.number} yourself?","Riders will no longer be offered this order.","Deliver it","Wait for a rider",danger=false,close={ask=false}){ m.advance(t,"On the way") }
}
