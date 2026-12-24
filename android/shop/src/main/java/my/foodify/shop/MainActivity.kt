package my.foodify.shop

import android.content.*
import android.graphics.BitmapFactory
import android.media.*
import android.net.Uri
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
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
        Column(Modifier.safeDrawingPadding(),horizontalAlignment=Alignment.CenterHorizontally){
            if(m.offline) Text("No connection. New orders can’t ring. Trying again…",Modifier.fillMaxWidth().background(palette.cream).padding(12.dp)
                .semantics { liveRegion=LiveRegionMode.Assertive },color=palette.sambal,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            AnimatedContent(m.key!="",Modifier.weight(1f),label="screen",transitionSpec={
                (slideInHorizontally(Motion.settle()){it/3}+fadeIn(Motion.settle())) togetherWith fadeOut(Motion.snap())
            }){ if(it) Board(m) else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ SignIn(m) } } }
        }
    }
}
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
        Problem(m.error,m.fails)
        Big(if(m.busy) "Checking…" else "Sign in",key.isNotBlank() && !m.busy){ m.signIn(key) }
    }){
        Wordmark(Modifier.size(150.dp,58.dp))
        Box(Modifier.fillMaxWidth().height(230.dp)){ Drift(R.drawable.shop_kitchen) }
        Title("Welcome, shop","Paste the shop key your Foodify admin gave you.")
        Entry("Shop key",key,LocalTextStyle.current,KeyboardOptions(keyboardType=KeyboardType.Password)){ key=it }
    }
}

private val names=listOf("New","Cooking","Ready")
@Composable private fun Board(m:Store){
    val now by produceState(System.currentTimeMillis()/1000){ while(true){ delay(1000);value=System.currentTimeMillis()/1000 } }
    val lists=listOf(m.fresh,m.cooking,m.ready)
    LaunchedEffect(m.fails){ if(m.error!=null){ delay(6000);m.error=null } }
    var menu by rememberSaveable { mutableStateOf(false) }
    BackHandler(menu){ menu=false }
    Column(Modifier.fillMaxSize()){
        Header(m,menu){ menu=!menu }
        if(menu) Menu(m,Modifier.weight(1f)) else BoxWithConstraints(Modifier.weight(1f)){
            if(maxWidth>=700.dp) Row(Modifier.fillMaxSize().padding(horizontal=10.dp)){
                names.forEachIndexed { k,name->
                    Column(Modifier.weight(1f)){
                        Text("$name · ${lists[k].size}",Modifier.padding(10.dp,8.dp).semantics { heading() },fontSize=20.sp,fontWeight=FontWeight.Bold)
                        Lane(m,k,lists[k],now)
                    }
                }
            } else Column {
                val pager=rememberPagerState { 3 }
                val scope=rememberCoroutineScope()
                Row(Modifier.fillMaxWidth().padding(14.dp,4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    names.forEachIndexed { k,name-> Tab(name,lists[k].size,pager.targetPage==k,k==0 && lists[0].isNotEmpty(),Modifier.weight(1f)){
                        scope.launch { pager.animateScrollToPage(k,animationSpec=Motion.settle()) }
                    } }
                }
                HorizontalPager(pager,Modifier.weight(1f)){ Lane(m,it,lists[it],now) }
            }
        }
        if(m.error!=null) Box(Modifier.padding(18.dp,0.dp,18.dp,12.dp)){ Problem(m.error,m.fails) }
    }
}

@Composable private fun Header(m:Store,menu:Boolean,flip:()->Unit){
    val shop=m.shop?:return
    var ask by remember { mutableStateOf(false) }
    // The buttons drop to a second line when the text is large.
    FlowRow(Modifier.fillMaxWidth().padding(18.dp,8.dp),horizontalArrangement=Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically){
        Column {
            Text(shop.name,Modifier.semantics { heading() },fontSize=24.sp,fontWeight=FontWeight.ExtraBold)
            Text(if(shop.closed) "○ Paused" else if(shop.shut!=null) "○ Closed" else "● Open",color=if(shop.away!=null) palette.sambal else palette.pandan,fontWeight=FontWeight.Bold)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Quiet(if(!menu) "Menu" else if(m.fresh.isEmpty()) "Orders" else "Orders · ${m.fresh.size}",tap=flip)
            Quiet(if(shop.closed) "Open shop" else "Pause"){ if(shop.closed) m.open(true) else ask=true }
        }
    }
    if(ask) AlertDialog({ask=false},title={Text("Pause new orders?")},
        text={Text("Customers can’t order until you open again. Orders you already have stay on the board.")},
        confirmButton={TextButton({ask=false;m.open(false)}){Text("Pause",color=palette.sambal)}},
        dismissButton={TextButton({ask=false}){Text("Stay open",color=palette.ink)}})
}
@Composable private fun Tab(name:String,count:Int,on:Boolean,ringing:Boolean,modifier:Modifier,tap:()->Unit){
    val fill by animateColorAsState(if(on) Mango else palette.cream,Motion.snap(),label="tab")
    val beat=if(ringing) loop(1000).value else 0f
    Box(modifier.graphicsLayer { val s=1+wave(beat)*.025f;scaleX=s;scaleY=s }.heightIn(min=52.dp).clip(CircleShape).background(fill)
        .clickable(onClick=tap).semantics { role=Role.Tab;selected=on },contentAlignment=Alignment.Center){
        BasicText(if(count>0) "$name $count" else name,Modifier.padding(horizontal=8.dp),
            style=LocalTextStyle.current.copy(color=if(on) OnMango else palette.ink,fontWeight=FontWeight.Bold),maxLines=1,
            autoSize=TextAutoSize.StepBased(minFontSize=8.sp,maxFontSize=16.sp))
    }
}

@Composable private fun Menu(m:Store,modifier:Modifier){
    val draft=m.draft
    if(draft!=null) return Box(modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ NewDish(m,draft) } }
    val dishes=m.shop?.items.orEmpty()
    m.options?.let { o-> dishes.find { it.id==o.dish }?.let { d->
        return Box(modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ Choices(m,d,o) } }
    } }
    m.hours?.let { return Box(modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ Week(m,it) } } }
    var sales by rememberSaveable { mutableStateOf(false) }
    if(sales) return Box(modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ Sales(m){ sales=false } } }
    var past by rememberSaveable { mutableStateOf(false) }
    if(past) return Box(modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp)){ Past(m){ past=false } } }
    val list=rememberLazyGridState()
    LaunchedEffect(m.saved){
        if(m.saved==null) return@LaunchedEffect
        // Bring a new dish into view.
        val at=dishes.indexOfFirst { it.id==m.saved }+4 // After the button, the shop photo, the hours and the certificate.
        withFrameNanos {}
        if(at>3 && list.layoutInfo.visibleItemsInfo.none { it.index==at }) list.animateScrollToItem(at)
        delay(2500);m.saved=null
    }
    LazyVerticalGrid(GridCells.Adaptive(320.dp),modifier.fillMaxWidth(),list,contentPadding=PaddingValues(10.dp,8.dp,10.dp,24.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item("add",{GridItemSpan(maxLineSpan)}){ Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Quiet("Sales",Modifier.weight(1f)){ sales=true }
                Quiet("Past orders",Modifier.weight(1f)){ past=true }
            }
            Quiet("Add a dish",Modifier.fillMaxWidth()){ m.draft=Draft(java.util.UUID.randomUUID().toString()) }
        } }
        item("cover",{GridItemSpan(maxLineSpan)}){ Cover(m) }
        item("hours",{GridItemSpan(maxLineSpan)}){ Hours(m) }
        item("halal",{GridItemSpan(maxLineSpan)}){ Halal(m) }
        if(dishes.isEmpty()) item("empty",{GridItemSpan(maxLineSpan)}){ Notice(R.drawable.menu_empty,"No dishes yet","Customers see each dish as soon as you add it.") }
        items(dishes,{it.id}){ Box(Modifier.animateItem()){ Item(m,it) } }
    }
}
@Composable private fun Past(m:Store,back:()->Unit){
    BackHandler(onBack=back)
    val zone=java.time.ZoneId.systemDefault()
    fun day(t:Ticket)=java.time.Instant.ofEpochSecond(t.placed).atZone(zone).toLocalDate()
    val days=m.past.groupBy(::day)
    val today=java.time.LocalDate.now()
    Column(Modifier.fillMaxSize()){
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            item("title"){ Title("Past orders","Finished, declined and cancelled orders, newest first.") }
            if(days.isEmpty()) item("empty"){
                if(m.loaded) Notice(R.drawable.orders_empty,"No past orders yet","Orders move here once they’re handed over or declined.")
                else if(m.offline) Notice(R.drawable.no_connection,"No connection","Past orders will show when you’re back online.")
                else Text("Getting your orders…",color=palette.muted)
            }
            days.forEach { (d,list)->
                item(d.toString()){
                    Text(if(d==today) "Today" else if(d==today.minusDays(1)) "Yesterday"
                        else d.format(java.time.format.DateTimeFormatter.ofPattern(if(d.year==today.year) "EEEE, d MMM" else "EEEE, d MMM yyyy",java.util.Locale.ENGLISH)),
                        Modifier.padding(top=8.dp).semantics { heading() },fontSize=20.sp,fontWeight=FontWeight.Bold)
                }
                items(list,{it.id}){ t-> Box(Modifier.animateItem()){ Slip(t,{ Text(clock(t.placed),color=palette.muted) }){
                    if(t.status=="Completed") Text("✓ Completed  ·  "+rm(t.total),color=palette.pandan,fontWeight=FontWeight.Bold)
                    else Text(if(t.reason!=null) "✕ Declined  ·  "+t.reason else "✕ Cancelled",color=palette.sambal,fontWeight=FontWeight.Bold)
                    t.riderName?.let { Text("Delivered by $it",color=palette.muted) }
                    if(t.rating>0) Text("★ ${t.rating} from the customer",Modifier.semantics { contentDescription="${t.rating} out of 5 stars from the customer" })
                } } }
            }
        }
        Quiet("Back to menu",Modifier.fillMaxWidth().padding(18.dp,0.dp,18.dp,14.dp),back)
    }
}
private fun orders(n:Int)=if(n==1) "1 order" else "$n orders"
@Composable private fun Sales(m:Store,back:()->Unit){
    BackHandler(onBack=back)
    // A finished order leaves the board, so count again then, and each minute so the day can change.
    LaunchedEffect(m.tickets){ while(true){ m.count();delay(60000) } }
    Page({ Quiet("Back to menu",Modifier.fillMaxWidth(),back) }){
        Title("Sales","What customers paid for completed orders, including delivery.")
        val week=m.sales
        if(week==null){
            if(m.offline) Notice(R.drawable.no_connection,"No connection","Your sales will show when you’re back online.")
            else Text("Adding up your sales…",color=palette.muted)
        } else {
            Panel { Column(Modifier.semantics(mergeDescendants=true){}){
                Text("Today",fontSize=19.sp,fontWeight=FontWeight.Bold)
                Text(rm(week.last().total),fontSize=40.sp,fontWeight=FontWeight.ExtraBold,lineHeight=46.sp)
                Text(orders(week.last().orders),color=palette.muted)
            } }
            if(week.all { it.orders==0 }) Notice(R.drawable.sales_empty,"No sales yet this week","An order counts once it’s handed over.")
            else Panel {
                Column(Modifier.semantics(mergeDescendants=true){}){
                    Text("This week",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Text(rm(week.sumOf { it.total })+"  ·  "+orders(week.sumOf { it.orders }),fontSize=17.sp)
                }
                val most=week.maxOf { it.total }.coerceAtLeast(1)
                week.forEachIndexed { n,d-> Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},verticalArrangement=Arrangement.spacedBy(6.dp)){
                    var grown by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit){ grown=true }
                    val size by animateFloatAsState(if(grown) d.total.toFloat()/most else 0f,Motion.settle(),label="day")
                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text(if(n==week.lastIndex) days[n]+", today" else days[n],Modifier.padding(end=12.dp),fontWeight=if(n==week.lastIndex) FontWeight.Bold else null)
                        Text(if(d.orders==0) "No orders" else rm(d.total)+"  ·  "+orders(d.orders),color=if(d.orders==0) palette.muted else palette.ink)
                    }
                    if(d.total>0) Box(Modifier.fillMaxWidth(size.coerceIn(.01f,1f)).height(10.dp).background(Mango,RoundedCornerShape(topEnd=4.dp,bottomEnd=4.dp)))
                } }
            }
        }
    }
}
@Composable private fun Saved(on:Boolean)=AnimatedVisibility(on,enter=scaleIn(Motion.pop())+fadeIn(),exit=fadeOut()){
    Text("✓ Saved",Modifier.semantics { liveRegion=LiveRegionMode.Polite },color=palette.pandan,fontWeight=FontWeight.Bold)
}
@Composable private fun picker(use:(android.net.Uri)->Unit):()->Unit {
    val choose=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){ if(it!=null) use(it) }
    return { choose.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}
/** The photo just chosen, else the one in use. */
@Composable private fun Chosen(new:ByteArray?,old:String?,open:()->Unit){
    val photo=remember(new){ new?.let { BitmapFactory.decodeByteArray(it,0,it.size).asImageBitmap() } }
    AnimatedContent(photo,Modifier.fillMaxWidth().height(200.dp).clip(Round).background(palette.cream).clickable(onClickLabel="Choose a photo",onClick=open),
        transitionSpec={ (scaleIn(Motion.settle(),.9f)+fadeIn()) togetherWith fadeOut() },label="photo"){
        if(it!=null) Image(it,"Your photo",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else if(old!=null) Photo(old,Modifier.fillMaxSize())
        else Image(painterResource(R.drawable.menu_empty),null,Modifier.fillMaxSize().padding(12.dp))
    }
}
/** The big photo customers see. A new one is shown here first, and only goes out when the shop says so. */
@Composable private fun Cover(m:Store){
    val shop=m.shop?:return
    val new=m.cover
    val open=picker { m.choose(it){ small-> m.cover=small } }
    Panel {
        Text("Shop photo",Modifier.semantics { heading() },fontSize=19.sp,fontWeight=FontWeight.Bold)
        Text(if(new==null) "The big picture on the home screen and your page." else "Customers don’t see this one yet.",color=palette.muted)
        Chosen(new,shop.art,open)
        if(new!=null){
            Big(if(m.busy) "Saving…" else "Use this photo",!m.busy){ m.cover(new) }
            Quiet("Cancel",Modifier.fillMaxWidth()){ m.cover=null }
        } else FlowRow(itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Quiet("Change photo",tap=open)
            Saved(m.saved=="cover")
        }
    }
}
@Composable private fun Hours(m:Store){
    val hours=m.shop?.hours
    Panel {
        Text("Opening hours",Modifier.semantics { heading() },fontSize=19.sp,fontWeight=FontWeight.Bold)
        if(hours==null) Text("Not set. Customers can order whenever your shop isn’t paused.",color=palette.muted)
        else Daily(hours)
        FlowRow(itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Quiet(if(hours==null) "Set hours" else "Change hours"){ m.hours=hours?:List(7){ listOf("10:00","22:00") } }
            if(hours!=null) TextButton({m.hours(null)},Modifier.heightIn(min=48.dp),enabled=!m.busy){Text("Clear hours",color=palette.sambal,fontSize=16.sp)}
            Saved(m.saved=="hours")
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Week(m:Store,hours:List<List<String>?>){
    // The day, and 0 for when it opens or 1 for when it closes.
    var pick by remember { mutableStateOf<Pair<Int,Int>?>(null) }
    fun set(n:Int,d:List<String>?){ m.hours=hours.toMutableList().also { it[n]=d } }
    BackHandler { m.hours=null }
    Page({
        Big(if(m.busy) "Saving…" else "Save",!m.busy && hours.any { it!=null }){ m.hours(hours) }
        Quiet("Cancel",Modifier.fillMaxWidth()){ m.hours=null }
    }){
        Title("Opening hours","Customers can only order in these hours. Pause still closes your shop at any time.")
        hours.forEachIndexed { n,d-> Panel {
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(d!=null,role=Role.Switch){ set(n,if(it) listOf("10:00","22:00") else null) },
                verticalAlignment=Alignment.CenterVertically){
                Text(days[n],Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.Bold)
                Switch(d!=null,null)
            }
            if(d==null) Text("Closed",color=palette.muted) else {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Quiet("Opens "+clock(d[0])){ pick=n to 0 }
                    Quiet("Closes "+clock(d[1])){ pick=n to 1 }
                }
                if(d[1]<=d[0]) Text(if(d[0]==d[1]) "Open 24 hours" else "Closes the next day",color=palette.muted)
                if(n==0) TextButton({m.hours=List(7){ d }},Modifier.heightIn(min=48.dp)){Text("Copy Monday to every day",color=palette.ink,fontSize=16.sp)}
            }
        } }
    }
    pick?.let { (n,k)->
        val d=hours[n]?:return@let
        val state=rememberTimePickerState(d[k].take(2).toInt(),d[k].takeLast(2).toInt(),false)
        AlertDialog({pick=null},title={Text(days[n]+if(k==0) " opens at" else " closes at")},text={
            Column(Modifier.verticalScroll(rememberScrollState())){ TimePicker(state,colors=TimePickerDefaults.colors(clockDialColor=palette.surface)) }
        },confirmButton={Button({
            val t="%02d:%02d".format(java.util.Locale.ROOT,state.hour,state.minute)
            set(n,if(k==0) listOf(t,d[1]) else listOf(d[0],t));pick=null
        }){Text("Choose",fontWeight=FontWeight.Bold)}},dismissButton={TextButton({pick=null}){Text("Cancel",color=palette.ink)}})
    }
}
/** The shop's halal certificate, and where checking it has got to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Halal(m:Store){
    val shop=m.shop?:return
    val old=shop.halal
    val claim=shop.claim
    val today=java.time.LocalDate.now().toString()
    var edit by rememberSaveable { mutableStateOf(false) }
    var days by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    // Kept after sending, so a refused number can be corrected.
    var number by rememberSaveable { mutableStateOf("") }
    var until by rememberSaveable { mutableStateOf("") }
    Panel {
        Text("Halal certificate",Modifier.semantics { heading() },fontSize=19.sp,fontWeight=FontWeight.Bold)
        if(old!=null){
            val ended=old.until<today
            Text(if(ended) "Expired on ${old.day}" else "✓ Halal certified until ${old.day}",color=if(ended) palette.sambal else palette.pandan,fontWeight=FontWeight.Bold)
            Text(old.number,color=palette.muted)
        }
        if(claim!=null){
            Text(if(claim.refused) "We couldn’t confirm this one. Check the details and send it again." else "Being checked by Foodify",
                color=if(claim.refused) palette.sambal else palette.ink,fontWeight=FontWeight.Bold)
            Text("${claim.number} · until ${claim.day}",color=palette.muted)
        }
        if(old==null && claim==null) Text("In Malaysia, only certified restaurants can be called halal. Customers see it once we’ve checked your certificate.",color=palette.muted)
        FlowRow(itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Quiet(if(claim!=null) "Change details" else if(old!=null) "Renew" else "Add certificate"){
                if(claim!=null){ number=claim.number;until=claim.until }
                edit=true
            }
            if(old!=null || claim!=null) TextButton({ask=true},Modifier.heightIn(min=48.dp),enabled=!m.busy){Text("Remove",color=palette.sambal,fontSize=16.sp)}
            Saved(m.saved=="halal")
        }
    }
    if(edit && !days) AlertDialog({edit=false},title={Text("Halal certificate")},text={
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("Copy these from your JAKIM or state certificate.")
            Entry("Certificate number",number,LocalTextStyle.current,KeyboardOptions(capitalization=KeyboardCapitalization.Characters)){ number=it.take(60) }
            Quiet(if(until=="") "Choose expiry date" else "Expires "+Certificate("",until).day,Modifier.fillMaxWidth()){ days=true }
        }
    },confirmButton={Button({edit=false;m.halal(Certificate(number,until))},enabled=!m.busy && number.trim().length>2 && until!=""){Text("Send to check",fontWeight=FontWeight.Bold)}},
        dismissButton={TextButton({edit=false}){Text("Cancel",color=palette.ink)}})
    if(days){
        val now=java.time.LocalDate.now()
        val day=86400000L
        val pick=rememberDatePickerState(initialSelectedDateMillis=until.ifEmpty { null }?.let { java.time.LocalDate.parse(it).toEpochDay()*day },
            yearRange=now.year..now.year+3,selectableDates=object:SelectableDates {
                override fun isSelectableDate(utcTimeMillis:Long)=utcTimeMillis/day>=now.toEpochDay()
            })
        DatePickerDialog({days=false},confirmButton={TextButton({
            until=java.time.LocalDate.ofEpochDay(pick.selectedDateMillis!!/day).toString();days=false
        },enabled=pick.selectedDateMillis!=null){Text("Choose",color=palette.ink)}},
            dismissButton={TextButton({days=false}){Text("Cancel",color=palette.ink)}}){ DatePicker(pick,colors=DatePickerDefaults.colors(todayContentColor=palette.ink)) }
    }
    if(ask) AlertDialog({ask=false},title={Text("Remove your halal certificate?")},
        text={Text("Customers stop seeing your shop as halal certified. To show it again, you’ll need another check.")},
        confirmButton={TextButton({ask=false;m.halal(null)}){Text("Remove",color=palette.sambal)}},
        dismissButton={TextButton({ask=false}){Text("Keep it",color=palette.ink)}})
}
@Composable private fun Item(m:Store,d:Dish){
    var edit by rememberSaveable { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val dim by animateFloatAsState(if(d.sold) .45f else 1f,Motion.settle(),label="dim")
    Panel {
        Row(Modifier.graphicsLayer { alpha=dim },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Photo(d.art,Modifier.size(72.dp,64.dp).clip(Round))
            Column {
                Text(d.name,fontSize=19.sp,fontWeight=FontWeight.Bold)
                Text(rm(d.price),fontSize=17.sp)
                if(d.custom) Text(listOf(d.sizes.size to "size",d.extras.size to "extra").filter { it.first>0 }
                    .joinToString(" · "){ (n,w)-> "$n $w"+if(n==1) "" else "s" },color=palette.muted)
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(!d.sold,enabled=!m.busy,role=Role.Switch){ m.sold(d,!it) },
            verticalAlignment=Alignment.CenterVertically){
            Text(if(d.sold) "Sold out" else "Available",Modifier.weight(1f),color=if(d.sold) palette.sambal else palette.pandan,fontWeight=FontWeight.Bold)
            Switch(!d.sold,null,enabled=!m.busy)
        }
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(d.veg,enabled=!m.busy,role=Role.Switch){ m.veg(d,it) },
            verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){ Text("Vegetarian",fontWeight=FontWeight.Bold);Text("No meat, poultry or seafood",fontSize=14.sp,color=palette.muted) }
            Switch(d.veg,null,enabled=!m.busy)
        }
        FlowRow(itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Quiet("Edit details"){ m.draft=Draft(d) }
            Quiet("Change price"){ edit=true }
            Quiet("Sizes & extras"){ m.options=Options(d.id,d.sizes,d.extras) }
            TextButton({ask=true},Modifier.heightIn(min=48.dp),enabled=!m.busy){Text("Remove",color=palette.sambal,fontSize=16.sp)}
            Saved(m.saved==d.id)
        }
    }
    if(edit) Price(d,{ edit=false }){ edit=false;m.price(d,it) }
    if(ask) AlertDialog({ask=false},title={Text("Remove ${d.name}?")},
        text={Text("It leaves your menu for good, with its photo. Orders you already have keep it. If it’s only run out, mark it sold out.")},
        confirmButton={TextButton({ask=false;m.remove(d)}){Text("Remove",color=palette.sambal)}},
        dismissButton={TextButton({ask=false}){Text("Keep it",color=palette.ink)}})
}
@Composable private fun NewDish(m:Store,d:Draft){
    val open=picker { m.choose(it){ small-> m.draft=m.draft?.copy(photo=small) } }
    BackHandler { m.draft=null }
    Page({
        if(d.old!=null) Big(if(m.busy) "Saving…" else "Save",!m.busy && d.name.isNotBlank() && (d.photo!=null || d.name!=d.old.name || d.detail!=d.old.detail)){ m.edit(d) }
        else Big(if(m.busy) "Adding…" else "Add to menu",!m.busy && d.photo!=null && d.name.isNotBlank() && d.sen>0){ m.add(d) }
        Quiet("Cancel",Modifier.fillMaxWidth()){ m.draft=null }
    }){
        Heading(if(d.old==null) "New dish" else "Edit dish")
        Chosen(d.photo,d.old?.art,open)
        Quiet(if(d.photo==null && d.old==null) "Choose a photo" else "Change photo",Modifier.fillMaxWidth(),open)
        Entry("Name",d.name,LocalTextStyle.current,KeyboardOptions(capitalization=KeyboardCapitalization.Sentences)){ m.draft=d.copy(name=it.take(60)) }
        Entry("Description (optional)",d.detail,LocalTextStyle.current,KeyboardOptions(capitalization=KeyboardCapitalization.Sentences)){ m.draft=d.copy(detail=it.take(200)) }
        if(d.old==null) Sen("Price, for example 1250 for RM 12.50",d.sen){ m.draft=d.copy(sen=it) }
    }
}
@Composable private fun Choices(m:Store,d:Dish,o:Options){
    BackHandler { m.options=null }
    Page({
        Big(if(m.busy) "Saving…" else "Save",!m.busy && (o.sizes+o.extras).none { it.name.isBlank() }){ m.options(o) }
        Quiet("Cancel",Modifier.fillMaxWidth()){ m.options=null }
    }){
        Title(d.name,"The dish is ${rm(d.price)}. Each size or extra can add to that.")
        ChoiceList("Sizes","Customers must pick one","Add a size",o.sizes,6,d.price){ m.options=o.copy(sizes=it) }
        ChoiceList("Extras","Customers can pick any","Add an extra",o.extras,20,null){ m.options=o.copy(extras=it) }
    }
}
@Composable private fun ChoiceList(title:String,rule:String,more:String,list:List<Choice>,most:Int,base:Int?,change:(List<Choice>)->Unit){
    Column(Modifier.semantics(mergeDescendants=true){heading()}){ Text(title,fontSize=22.sp,fontWeight=FontWeight.ExtraBold);Text(rule,color=palette.muted) }
    list.forEachIndexed { n,c->
        fun set(new:Choice)=change(list.toMutableList().also { it[n]=new })
        Panel {
            Entry("Name",c.name,LocalTextStyle.current,KeyboardOptions(capitalization=KeyboardCapitalization.Sentences)){ set(c.copy(name=it.take(40))) }
            Sen("Adds, for example 250 for RM 2.50",c.price){ set(c.copy(price=it)) }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(if(base!=null) "Customers pay "+rm(base+c.price) else if(c.price==0) "Free" else "",Modifier.weight(1f),color=palette.muted)
                TextButton({change(list.filterIndexed { k,_-> k!=n })},Modifier.heightIn(min=48.dp)){Text("Remove",color=palette.sambal,fontSize=16.sp)}
            }
        }
    }
    if(list.size<most) Quiet(more,Modifier.fillMaxWidth()){ change(list+Choice("",0)) }
}
/** Digits fill in from the right, as on a card machine, so there is no decimal point to get wrong. */
@Composable private fun Sen(label:String,sen:Int,modifier:Modifier=Modifier,change:(Int)->Unit){
    OutlinedTextField(TextFieldValue(rm(sen),TextRange(rm(sen).length)),{ typed->
        typed.text.filter(Char::isDigit).toIntOrNull()?.let { if(it<=100000) change(it) }
    },modifier.fillMaxWidth(),label={Text(label)},singleLine=true,
        textStyle=LocalTextStyle.current.copy(fontSize=30.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center),
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
        colors=OutlinedTextFieldDefaults.colors(focusedLabelColor=palette.ink,focusedBorderColor=palette.ink,cursorColor=palette.ink))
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
    },confirmButton={ Button({save(sen)},enabled=sen>0 && sen!=d.price){Text(if(sen>0) "Save ${rm(sen)}" else "Save",fontWeight=FontWeight.Bold)} },
        dismissButton={TextButton(close){Text("Cancel",color=palette.ink)}})
}

/** One stage of the kitchen. */
@Composable private fun Lane(m:Store,stage:Int,list:List<Ticket>,now:Long){
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(10.dp,8.dp,10.dp,24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(list.isEmpty()) item("empty"){ Box(Modifier.animateItem().padding(8.dp)){ if(m.loaded) Empty(m,stage) } }
        else if(stage==1) item("scene"){
            Box(Modifier.animateItem().fillMaxWidth().height(150.dp)){ Art(R.drawable.shop_kitchen);Steam() }
        }
        items(list,{it.id}){ t->
            Box(Modifier.animateItem(fadeInSpec=Motion.settle(),placementSpec=Motion.settle(),fadeOutSpec=Motion.snap())){
                when(stage){ 0 -> Fresh(m,t,now);1 -> Cooking(m,t,now);else -> Ready(m,t) }
            }
        }
    }
}
@Composable private fun Empty(m:Store,stage:Int){
    val closed=m.shop?.away!=null
    val shut=m.shop?.let { if(it.closed) null else it.shut }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
        when {
            stage==1 -> Notice(R.drawable.shop_kitchen,"Nothing cooking","Orders you accept appear here.")
            stage==2 -> Notice(R.drawable.rider_pickup,"Nothing to hand over","Packed orders wait here to be collected.")
            else -> {
                Box(Modifier.fillMaxWidth().height(230.dp)){ Drift(if(closed) R.drawable.shop_closed else R.drawable.shop_open) }
                Text(if(shut!=null) "Closed now" else if(closed) "Orders are paused" else "Open and waiting",fontSize=20.sp,fontWeight=FontWeight.Bold)
                Text(if(shut!=null) "$shut. Change your hours in Menu." else if(closed) "Customers can’t order until you open." else "New orders ring here. Keep Foodify open on this screen.",
                    color=palette.muted,textAlign=TextAlign.Center)
                TextButton({m.signOut()},Modifier.heightIn(min=48.dp),enabled=!m.busy){Text("Sign out",color=palette.muted)}
            }
        }
    }
}

@Composable private fun Slip(t:Ticket,side:@Composable ()->Unit,content:@Composable ColumnScope.()->Unit){
    Panel {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Column(Modifier.weight(1f)){
                Text(t.number,fontSize=19.sp,fontWeight=FontWeight.ExtraBold)
                Text((if(t.pickup) "Pickup" else "Delivery")+" · "+t.name,color=palette.muted)
            }
            side()
        }
        // Orders from before sizes and extras have no lines.
        if(t.lines.isEmpty()) t.summary.split(Regex(", (?=\\d+ × )")).forEach { Text(it,fontSize=20.sp,fontWeight=FontWeight.SemiBold) }
        t.lines.forEach { l-> Column {
            Text("${l.qty} × ${l.name}",fontSize=20.sp,fontWeight=FontWeight.SemiBold)
            l.chosen.forEach { Text("+ $it",Modifier.padding(start=28.dp),fontSize=18.sp) }
            if(l.note!="") Text("“${l.note}”",Modifier.padding(start=28.dp),fontSize=18.sp,color=palette.sambal,fontWeight=FontWeight.Bold)
        } }
        if(t.note!="") Text("Note: "+t.note,Modifier.fillMaxWidth().border(1.5.dp,palette.sambal,Round).padding(12.dp),fontWeight=FontWeight.Bold)
        content()
    }
}
private val reasons=listOf("Too busy right now","Something is sold out","Closing soon")
@Composable private fun Fresh(m:Store,t:Ticket,now:Long){
    var ask by remember { mutableStateOf(false) }
    var mins by rememberSaveable { mutableIntStateOf(m.usual) }
    var landed by rememberSaveable { mutableStateOf(false) }
    val drop=remember { Animatable(if(landed) 0f else -70f) }
    LaunchedEffect(Unit){ landed=true;drop.animateTo(0f,Motion.pop()) }
    Box(Modifier.graphicsLayer { translationY=drop.value.dp.toPx() }){
        Slip(t,{ Text("Waiting "+span(now-t.placed),color=palette.sambal,fontWeight=FontWeight.Bold) }){
            Text(rm(t.total)+" in cash",color=palette.muted)
            Text("Minutes until ready",Modifier.padding(top=4.dp),fontWeight=FontWeight.Bold)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                listOf(10,15,20,30,45).forEach { n->
                    FilterChip(mins==n,{mins=n},{Text("$n",Modifier.padding(vertical=12.dp),color=if(mins==n) OnMango else palette.ink,fontSize=17.sp,fontWeight=FontWeight.Bold)},
                        Modifier.semantics { contentDescription="$n minutes" },shape=CircleShape)
                }
            }
            Big("Accept",!m.busy){ m.accept(t,mins) }
            TextButton({ask=true},Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!m.busy){Text("Decline",color=palette.sambal,fontSize=16.sp)}
        }
    }
    if(ask) AlertDialog({ask=false},title={Text("Decline ${t.number}?")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("The customer sees the reason you choose.")
            reasons.forEach { why-> Quiet(why,Modifier.fillMaxWidth()){ ask=false;m.decline(t,why) } }
        }
    },confirmButton={TextButton({ask=false}){Text("Keep order",color=palette.ink)}})
}
private fun span(s:Long)=s.coerceAtLeast(0).let { "%d:%02d".format(java.util.Locale.US,it/60,it%60) }

@Composable private fun Cooking(m:Store,t:Ticket,now:Long){
    Slip(t,{ t.due?.let { Timer(it-now,t.mins*60) } }){
        t.riderName?.let { Text("$it is coming to collect.",color=palette.pandan,fontWeight=FontWeight.Bold) }
        Big("Packed and ready",!m.busy){ m.advance(t,"Ready") }
    }
}
/** Fills as the prep time runs out, then counts how late the order is. */
@Composable private fun Timer(left:Long,whole:Int){
    val late=left<0
    val part by animateFloatAsState((1-left/whole.toFloat()).coerceIn(0f,1f),tween(1000,easing=LinearEasing),label="timer")
    val track=palette.line
    val ink=if(late) palette.sambal else Mango
    val minutes=if(late) (-left)/60 else (left+59)/60
    Box(Modifier.size(68.dp*LocalDensity.current.fontScale.coerceIn(1f,1.6f)).drawBehind {
        val pen=Stroke(7.dp.toPx(),cap=StrokeCap.Round)
        val edge=pen.width/2
        val box=androidx.compose.ui.geometry.Size(size.width-pen.width,size.height-pen.width)
        val at=androidx.compose.ui.geometry.Offset(edge,edge)
        drawArc(track,0f,360f,false,at,box,style=pen)
        drawArc(ink,-90f,360*part,false,at,box,style=pen)
    }.clearAndSetSemantics { contentDescription=if(late) "$minutes minutes late" else "$minutes minutes left" },contentAlignment=Alignment.Center){
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            Text("$minutes",fontSize=19.sp,lineHeight=20.sp,fontWeight=FontWeight.ExtraBold,color=if(late) palette.sambal else palette.ink)
            Text(if(late) "late" else "min",fontSize=12.sp,lineHeight=13.sp,color=if(late) palette.sambal else palette.muted)
        }
    }
}

@Composable private fun Ready(m:Store,t:Ticket){
    val context=LocalContext.current
    var ask by remember { mutableStateOf(false) }
    Slip(t,{}){
        when {
            t.pickup -> {
                Text("Check the order number on the customer’s phone.")
                Big("Collected · take ${rm(t.total)}",!m.busy){ m.advance(t,"Completed") }
            }
            t.status=="On the way" -> {
                Text("You’re delivering this one",color=palette.pandan,fontWeight=FontWeight.Bold)
                Text(t.address)
                Quiet("Call ${t.name}",Modifier.fillMaxWidth()){
                    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+t.phone))) }.onFailure { m.error="This device can’t make calls." }
                }
                Big("Delivered · take ${rm(t.total)}",!m.busy){ m.advance(t,"Completed") }
            }
            t.code!=null -> {
                Text("Give this code to ${t.riderName}",fontWeight=FontWeight.Bold)
                Code(t.code)
            }
            else -> {
                Text("Waiting for a rider",color=palette.muted,fontWeight=FontWeight.Bold)
                Quiet("Deliver it yourself",Modifier.fillMaxWidth()){ ask=true }
            }
        }
    }
    if(ask) AlertDialog({ask=false},title={Text("Deliver ${t.number} yourself?")},text={Text("Riders will no longer be offered this order.")},
        confirmButton={TextButton({ask=false;m.advance(t,"On the way")}){Text("Deliver it",color=palette.ink)}},
        dismissButton={TextButton({ask=false}){Text("Wait for a rider",color=palette.ink)}})
}
/** Flips in when a rider takes the order. */
@Composable private fun Code(code:String){
    var shown by rememberSaveable(code){ mutableStateOf(false) }
    val turn by animateFloatAsState(if(shown) 0f else -90f,Motion.pop(),label="flip")
    LaunchedEffect(code){ shown=true }
    Text(code,Modifier.fillMaxWidth().graphicsLayer { rotationX=turn;cameraDistance=14f }.background(Mango,Round).padding(12.dp)
        .semantics { contentDescription="Pickup code "+code.toList().joinToString(" ") },
        color=OnMango,fontSize=44.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=12.sp,textAlign=TextAlign.Center)
}
