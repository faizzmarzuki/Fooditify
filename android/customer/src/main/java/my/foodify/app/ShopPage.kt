@file:OptIn(ExperimentalMaterial3Api::class)
package my.foodify.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.foodify.core.*
import my.foodify.core.R
import my.foodify.app.R as Own

/** The menu in its parts, in the shop's order. Dishes without one come last. */
private fun List<Dish>.parts()=groupBy { it.section.ifEmpty { "More" } }.toList().sortedBy { (_,d)-> d.any { it.section=="" } }

/** A shop's page. The tapped photo grows into the header, which shrinks to a title bar on scroll. */
@Composable internal fun ShopPage(m:Store,s:Shop,veg:Boolean,only:(Boolean)->Unit,photo:Modifier,above:Modifier){
    var find by rememberSaveable { mutableStateOf<String?>(null) }
    val list=rememberLazyListState()
    BackHandler(find!=null){ find=null }
    AnimatedContent(find!=null,label="find",transitionSpec={Motion.through()}){ if(it) Find(m,s,find.orEmpty()){ q-> find=q } else Menu(m,s,list,veg,only,photo,above){ find="" } }
}
@Composable private fun Menu(m:Store,s:Shop,list:LazyListState,veg:Boolean,only:(Boolean)->Unit,photo:Modifier,above:Modifier,search:()->Unit){
    val some=s.items.any { it.veg }
    val parts=remember(s.items,veg){ (if(veg && some) s.items.filter { it.veg } else s.items).parts() }
    val tabs=parts.size>1
    /** Where each part starts in the list, after the header and the tabs. */
    val starts=parts.runningFold(2){ at,(_,d)-> at+1+d.size }.dropLast(1)
    val scope=rememberCoroutineScope()
    val density=LocalDensity.current
    // The offline line already takes the room for the clock.
    val bar=if(m.offline) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // The bag's bar keeps clear of the system buttons itself.
    val foot=if(m.count>0) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val tall=240.dp+bar
    val start=with(density){ (tall-bar-130.dp).toPx() }
    val span=with(density){ 60.dp.toPx() }
    // 0 with the photo open, 1 once the title bar has replaced it.
    val folded by remember { derivedStateOf {
        if(list.firstVisibleItemIndex>0) 1f else ((list.firstVisibleItemScrollOffset-start)/span).coerceIn(0f,1f)
    } }
    var info by rememberSaveable { mutableStateOf(false) }
    // The title bar, and the tabs once they rest below it.
    val top=with(density){ (bar+64.dp).roundToPx() }
    var high by remember { mutableIntStateOf(0) }
    val stuck by remember(top){ derivedStateOf { list.layoutInfo.visibleItemsInfo.find { it.index==1 }?.let { it.offset<=top }?:(list.firstVisibleItemIndex>0) } }
    // A tapped part stays chosen while the list moves there, even when it is too short to reach the top.
    var aim by remember(parts){ mutableStateOf<Int?>(null) }
    LaunchedEffect(list){ list.interactionSource.interactions.collect { if(it is DragInteraction.Start) aim=null } }
    val here by remember(starts,top){ derivedStateOf {
        if(!list.canScrollForward && list.canScrollBackward) starts.lastIndex
        else { val at=list.layoutInfo.visibleItemsInfo.lastOrNull { it.offset<=top+high+1 }?.index?:0;starts.indexOfLast { it<=at }.coerceAtLeast(0) }
    } }
    val row:@Composable (Modifier)->Unit={ modifier-> Tabs(parts.map { it.first },aim?:here,modifier){ n->
        aim=n
        scope.launch { list.animateScrollToItem(starts[n],-top-high) }
    } }
    Box(Modifier.widthIn(max=650.dp).fillMaxSize()){
        LazyColumn(state=list,contentPadding=PaddingValues(bottom=24.dp+foot)){
            item {
                Box {
                    Photo(s.art,Modifier.graphicsLayer { if(list.firstVisibleItemIndex==0) translationY=list.firstVisibleItemScrollOffset/2f }
                        .then(photo).fillMaxWidth().height(tall))
                    Column(Modifier.padding(top=tall-24.dp).then(above).fillMaxWidth()
                        .background(palette.surface,RoundedCornerShape(topStart=24.dp,topEnd=24.dp)).padding(16.dp,20.dp,16.dp,0.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Details(s,large=true)
                        Item(Own.drawable.ic_info,"Hours and shop info",s.shut?:s.hours?.let { "Today: "+span(it[java.time.LocalDate.now().dayOfWeek.value-1]) }?:s.area){ info=true }
                        if(s.away!=null){
                            if(s.closed) Notice(R.drawable.shop_closed,"Paused for now","This restaurant isn’t taking orders. Check back soon.")
                            else Notice(R.drawable.shop_closed,"Closed now","${s.shut}. You can still look at the menu.")
                            Quiet("Find somewhere open",Modifier.fillMaxWidth()){ m.go(0) }
                        } else if(s.items.isNotEmpty() && s.items.all { it.sold }){
                            Notice(R.drawable.sold_out,"Everything is sold out","The kitchen has run out for now. Check back later.")
                            Quiet("Find another restaurant",Modifier.fillMaxWidth()){ m.go(0) }
                        }
                        if(some && !s.items.all { it.veg }) Chip("Vegetarian only",veg){only(!veg)}
                        if(!tabs && s.items.isNotEmpty()) Heading("Menu",Modifier.padding(top=12.dp))
                    }
                }
            }
            // Always there, so the list's numbering doesn't depend on it.
            item("tabs"){ if(tabs) row(Modifier.onSizeChanged { high=it.height }) }
            if(s.items.isEmpty()) item {
                Notice(R.drawable.menu_empty,"No dishes yet","This restaurant is still setting up its menu.")
                Quiet("Find another restaurant",Modifier.fillMaxWidth().padding(horizontal=16.dp)){ m.go(0) }
            }
            parts.forEach { (name,dishes)->
                item("part $name"){ if(tabs) Heading(name,Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade()).padding(16.dp,24.dp,16.dp,4.dp)) }
                items(dishes,key={it.id}){ i-> Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade()).padding(horizontal=16.dp)){ DishRow(m,s,i) } }
            }
        }
        val ground=palette.surface
        // Keeps the clock readable over a dark or busy photo.
        Box(above.fillMaxWidth().height(bar+24.dp).background(Brush.verticalGradient(listOf(ground.copy(alpha=.75f),Color.Transparent))))
        Column(above.fillMaxWidth()){
            Row(Modifier.fillMaxWidth().drawBehind { drawRect(ground,alpha=folded) }.statusBarsPadding().padding(horizontal=16.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                Tool(R.drawable.ic_back,"Back",floats=true){ m.back() }
                Text(s.name,Modifier.weight(1f).graphicsLayer { alpha=folded }.clearAndSetSemantics {},style=Type.head,textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(s.items.isNotEmpty()) Tool(R.drawable.ic_search,"Search this menu",floats=true,tap=search)
                Heart(m,s)
            }
            if(tabs && stuck) row(Modifier)
        }
        if(m.count==0) Shade(foot,Modifier.align(Alignment.BottomCenter),foot=true)
    }
    if(info) Info(s){ info=false }
}
@Composable private fun Tabs(names:List<String>,now:Int,modifier:Modifier,tap:(Int)->Unit){
    val at=now.coerceIn(names.indices)
    SecondaryScrollableTabRow(at,modifier.fillMaxWidth(),containerColor=palette.surface,contentColor=palette.ink,edgePadding=16.dp,
        indicator={ TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(at),color=palette.ink) },divider={ HorizontalDivider() }){
        names.forEachIndexed { n,name-> Tab(n==at,{ tap(n) },selectedContentColor=palette.ink,unselectedContentColor=palette.muted,text={ Text(name,style=Type.label,maxLines=1) }) }
    }
}
/** Search inside one menu. */
@Composable private fun Find(m:Store,s:Shop,query:String,change:(String?)->Unit){
    val focus=remember { FocusRequester() }
    LaunchedEffect(Unit){ focus.requestFocus() }
    val q=query.trim()
    val hits=s.items.filter { d-> listOf(d.name,d.detail,d.section).any { it.contains(q,true) } }
    Column(Modifier.widthIn(max=650.dp).fillMaxSize().statusBarsPadding()){
        Row(Modifier.padding(16.dp,8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
            Tool(R.drawable.ic_back,"Close search"){ change(null) }
            Search(query,"Search ${s.name}",Modifier.weight(1f).focusRequester(focus)){ change(it) }
        }
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp,8.dp,16.dp,24.dp)){
            if(hits.isEmpty()) item {
                Notice(R.drawable.search_empty,"Nothing found","${s.name} has no dish that matches “$q”.")
                Quiet("See the whole menu",Modifier.fillMaxWidth()){ change(null) }
            }
            items(hits,key={it.id}){ i-> Box(Modifier.animateItem(Motion.fade(),Motion.move(),Motion.fade())){ DishRow(m,s,i) } }
        }
    }
}
/** What people ask about a shop before they order. */
@Composable private fun Info(s:Shop,close:()->Unit){
    val context=LocalContext.current
    var problem by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(close,sheetState=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded))){
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp,0.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Title(s.name,s.category)
            Fact(R.drawable.ic_pin,"Where it is",s.area)
            s.halal?.let { Fact(R.drawable.ic_verified,"Halal certified","Certificate ${it.number}, valid until ${it.day}. We checked it.") }
            if(s.phone!="") Item(R.drawable.ic_call,"Call the restaurant",s.phone){
                problem=if(runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+s.phone))) }.isSuccess) null else "This device can’t make calls."
            }
            Problem(problem)
            Section("Opening hours")
            s.away?.let { Mark(it,false) }
            s.hours?.let { h-> Column(verticalArrangement=Arrangement.spacedBy(12.dp)){ Daily(h) } }?:Text("This restaurant hasn’t shared its hours. It’s open unless it says Paused.",color=palette.muted)
        }
    }
}
@Composable private fun Fact(icon:Int,title:String,detail:String){
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},horizontalArrangement=Arrangement.spacedBy(16.dp)){
        Glyph(icon)
        Column(Modifier.weight(1f)){ Text(title,style=Type.strong);Text(detail,color=palette.muted) }
    }
}
