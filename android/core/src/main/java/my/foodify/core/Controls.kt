@file:OptIn(ExperimentalLayoutApi::class,ExperimentalMaterial3Api::class)
package my.foodify.core

import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

/** Scrolls its content between a bar that stays at the top and controls within reach of a thumb. Keeps clear of the status bar itself. */
@Composable fun Page(controls:(@Composable ColumnScope.()->Unit)?=null,back:(()->Unit)?=null,title:String?=null,actions:@Composable RowScope.()->Unit={},content:@Composable ColumnScope.()->Unit){
    val scroll=rememberScrollState()
    Column(Modifier.fillMaxSize().background(palette.surface)){
        if(back!=null || title!=null) Bar(title,back,scroll.canScrollBackward,actions) else Spacer(Modifier.statusBarsPadding())
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(16.dp,8.dp,16.dp,24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            content()
        }
        if(controls!=null) Dock(scroll.canScrollForward,controls)
    }
}
/** The bar at the top of a page, for lists that don't use [Page]. It reaches under the clock and takes a tone once something has scrolled beneath it. */
@Composable fun Bar(title:String?,back:(()->Unit)?=null,scrolled:Boolean=false,actions:@Composable RowScope.()->Unit={}){
    val tone by animateColorAsState(if(scrolled) palette.fill else palette.surface,Motion.fade(),label="bar")
    TopAppBar({ if(title!=null) Text(title,Modifier.semantics { heading() },autoSize=TextAutoSize.StepBased(16.sp,24.sp),style=Type.title,maxLines=1,overflow=TextOverflow.Ellipsis) },
        navigationIcon={ if(back!=null) IconButton(back,Modifier.semantics { contentDescription="Back" }){ Glyph(R.drawable.ic_back,palette.ink) } },
        actions=actions,windowInsets=WindowInsets.statusBars,colors=TopAppBarDefaults.topAppBarColors(containerColor=tone,scrolledContainerColor=tone))
}
/** A whole page of its own: clear of the navigation bar and the keyboard, and no wider than is easy to read. Its [Page] minds the status bar. */
@Composable internal fun Whole(content:@Composable BoxScope.()->Unit)=
    Box(Modifier.fillMaxSize().background(palette.surface).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom)),Alignment.TopCenter){ Box(Modifier.widthIn(max=650.dp),content=content) }
/** The controls at the foot of a page. A line shows there is more above them. */
@Composable fun Dock(more:Boolean,controls:@Composable ColumnScope.()->Unit){
    val line by animateColorAsState(if(more) palette.line else palette.line.copy(alpha=0f),Motion.fade(),label="line")
    Column(Modifier.fillMaxWidth().drawBehind { drawRect(line,size=Size(size.width,1.dp.toPx())) }.padding(16.dp,12.dp,16.dp,12.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp),content=controls)
}
@Composable fun Heading(s:String,modifier:Modifier=Modifier)=Text(s,modifier.semantics { heading() },style=Type.title)
@Composable fun Section(s:String,modifier:Modifier=Modifier)=Text(s,modifier.semantics { heading() },style=Type.head)
@Composable fun Title(title:String,detail:String){
    Column(Modifier.semantics(mergeDescendants=true){liveRegion=LiveRegionMode.Polite},verticalArrangement=Arrangement.spacedBy(4.dp)){
        Heading(title)
        Text(detail,color=palette.muted)
    }
}
@Composable fun Panel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    Column(modifier.fillMaxWidth().border(1.dp,palette.line,Round).clip(Round).animateContentSize(Motion.move()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}
@Composable fun Glyph(@DrawableRes icon:Int,tint:Color=LocalContentColor.current,size:Dp=24.dp)=Icon(painterResource(icon),null,Modifier.size(size),tint)

/** A card that answers the finger: a ripple inside its shape, and it gives a little. */
@Composable fun Modifier.press(tap:()->Unit)=press(Round,tap)
@Composable fun Modifier.press(shape:Shape,tap:()->Unit):Modifier {
    val touch=remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if(down) .98f else 1f,Motion.quick(),label="press")
    return graphicsLayer { scaleX=scale;scaleY=scale }.clip(shape).clickable(touch,ripple(),role=Role.Button,onClick=tap)
}
/** The last failure, next to the control that caused it. */
@Composable fun Problem(error:String?){
    // Keeps the words while it closes.
    var last by remember { mutableStateOf("") }
    if(error!=null) last=error
    AnimatedVisibility(error!=null,enter=expandVertically(Motion.move())+fadeIn(Motion.fade()),exit=shrinkVertically(Motion.move())+fadeOut(Motion.fade())){
        Mark(last,false,Modifier.padding(vertical=4.dp).semantics { liveRegion=LiveRegionMode.Assertive })
    }
}
/** How something stands, in an icon and words so it never depends on colour. Null is neither good nor bad. */
@Composable fun Mark(text:String,good:Boolean?,modifier:Modifier=Modifier,style:TextStyle=Type.label){
    val tint=when(good){ true->palette.good;false->palette.danger;null->palette.muted }
    Row(modifier,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Icon(painterResource(when(good){ true->R.drawable.ic_check;false->R.drawable.ic_flag;null->R.drawable.ic_clock }),null,Modifier.size(with(LocalDensity.current){ 20.sp.toDp() }),tint)
        Text(text,color=tint,style=style)
    }
}
/** Shown while there is no connection. */
@Composable fun Offline(text:String,tap:(()->Unit)?=null){
    Row(Modifier.fillMaxWidth().background(palette.ink).then(if(tap!=null) Modifier.clickable(onClick=tap) else Modifier).padding(16.dp,10.dp)
        .semantics { liveRegion=LiveRegionMode.Polite },horizontalArrangement=Arrangement.Center){ Text(text,color=palette.surface,style=Type.label,textAlign=TextAlign.Center) }
}
/** The one main thing to do. The amount rolls when it changes. */
@Composable fun Big(label:String,enabled:Boolean=true,busy:Boolean=false,amount:String?=null,modifier:Modifier=Modifier,tap:()->Unit){
    Button({ if(!busy) tap() },ButtonShapes(Round,Soft),modifier.fillMaxWidth().heightIn(min=56.dp),enabled,ButtonDefaults.buttonColors(disabledContainerColor=palette.fill,disabledContentColor=palette.muted),
        contentPadding=PaddingValues(24.dp,8.dp)){
        AnimatedContent(busy,Modifier.weight(1f),transitionSpec={Motion.through()},contentAlignment=Alignment.Center,label="busy"){ now->
            if(now) Box(Modifier.fillMaxWidth(),Alignment.Center){ CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription=label },LocalContentColor.current,2.5.dp) }
            else Row(Modifier.fillMaxWidth(),if(amount==null) Arrangement.Center else Arrangement.SpaceBetween,Alignment.CenterVertically){
                Text(label,textAlign=TextAlign.Center)
                if(amount!=null) Rolling(amount)
            }
        }
    }
}
/** Ends a list of past orders. More is null while older ones are on their way. */
@Composable fun Older(more:Boolean?,tap:()->Unit){
    if(more==null) Loading(1)
    else if(more) Quiet("Show older orders",Modifier.fillMaxWidth(),tap=tap)
}
private val Pressed=RoundedCornerShape(8.dp)
/** A second thing to do. It is drawn 40 high, and Material makes it 48 for the finger. */
@Composable fun Quiet(label:String,modifier:Modifier=Modifier,@DrawableRes icon:Int?=null,enabled:Boolean=true,tap:()->Unit){
    FilledTonalButton(tap,ButtonShapes(Soft,Pressed),modifier.heightIn(min=40.dp),enabled,ButtonDefaults.buttonColors(palette.top,palette.ink,palette.fill,palette.muted),
        contentPadding=PaddingValues(16.dp,8.dp)){
        if(icon!=null){ Glyph(icon,size=20.dp);Spacer(Modifier.width(8.dp)) }
        Text(label,textAlign=TextAlign.Center,style=Type.label)
    }
}
@Composable fun Plain(label:String,modifier:Modifier=Modifier,danger:Boolean=false,enabled:Boolean=true,tap:()->Unit){
    TextButton(tap,ButtonShapes(Soft,Pressed),modifier.heightIn(min=40.dp),enabled,ButtonDefaults.textButtonColors(contentColor=if(danger) palette.danger else palette.ink,disabledContentColor=palette.muted),
        contentPadding=PaddingValues(12.dp,8.dp)){ Text(label,textAlign=TextAlign.Center,style=Type.label) }
}
/** A round icon button. Over a photo or a map it floats. */
@Composable fun Tool(@DrawableRes icon:Int,label:String,modifier:Modifier=Modifier,floats:Boolean=false,tint:Color=palette.ink,count:Int=0,tap:()->Unit){
    BadgedBox({ if(count>0) Badge(containerColor=palette.danger,contentColor=palette.surface){ Text("$count") } },modifier){
        Surface(tap,Modifier.size(48.dp).semantics { contentDescription=label },shape=CircleShape,color=if(floats) palette.surface else palette.fill,contentColor=tint,shadowElevation=if(floats) 4.dp else 0.dp){
            Box(contentAlignment=Alignment.Center){ Glyph(icon) }
        }
    }
}
private val LocalGroup=compositionLocalOf { false }
/** Rows that belong together. Keep other groups 24dp away, and put no lines between the rows. */
@Composable fun Group(modifier:Modifier=Modifier,rows:@Composable ColumnScope.()->Unit)=CompositionLocalProvider(LocalGroup provides true){
    Column(modifier.fillMaxWidth().clip(Round),verticalArrangement=Arrangement.spacedBy(2.dp),content=rows)
}
/** The look of one row: put it before the click and the row's own padding. On its own a row is a group of one. */
@Composable fun Modifier.grouped()=fillMaxWidth().clip(if(LocalGroup.current) RoundedCornerShape(4.dp) else Round).background(palette.fill)
/** One line of a list, with somewhere to go. */
@Composable fun Item(@DrawableRes icon:Int,title:String,detail:String?=null,danger:Boolean=false,end:String?=null,tap:()->Unit){
    val ink=if(danger) palette.danger else palette.ink
    Row(Modifier.grouped().clickable(role=Role.Button,onClick=tap).heightIn(min=60.dp).padding(16.dp,10.dp),
        horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
        Glyph(icon,ink)
        Column(Modifier.weight(1f)){
            Text(title,color=ink,style=Type.strong)
            if(detail!=null) Text(detail,color=palette.muted,style=Type.label.copy(fontWeight=null))
        }
        if(end!=null) Text(end,color=palette.muted,style=LocalTextStyle.current.copy(fontFeatureSettings="tnum"))
    }
}
/** Turns one thing on or off, or with [one] picks it out of a few. The tick shows it is on without the colour. */
@Composable fun Chip(label:String,on:Boolean,one:Boolean=false,tap:()->Unit){
    val touch=LocalHapticFeedback.current
    FilterChip(on,{ touch.performHapticFeedback(HapticFeedbackType.SegmentTick);tap() },{ Text(label,Modifier.padding(vertical=6.dp),style=Type.label,maxLines=1) },
        if(one) Modifier.semantics { role=Role.RadioButton } else Modifier,leadingIcon=if(on){{ Glyph(R.drawable.ic_check,size=18.dp) }} else null,shape=CircleShape,border=null,
        colors=FilterChipDefaults.filterChipColors(palette.fill,palette.ink,selectedContainerColor=palette.ink,selectedLabelColor=palette.surface,selectedLeadingIconColor=palette.surface))
}
/** The edge shows where a field is, and that it is the one being typed in. */
@Composable fun edges()=OutlinedTextFieldDefaults.colors(focusedBorderColor=palette.ink,unfocusedBorderColor=palette.muted,errorBorderColor=palette.danger,cursorColor=palette.ink,
    errorCursorColor=palette.danger,focusedLabelColor=palette.ink,unfocusedLabelColor=palette.muted,errorLabelColor=palette.danger,errorSupportingTextColor=palette.danger)
/** The lead is fixed text in front, fills is what the phone may offer to fill in, and the problem is what is wrong with it. */
@Composable fun Entry(label:String,value:String,style:TextStyle=Type.body,keys:KeyboardOptions=KeyboardOptions.Default,lines:Int=1,
    lead:String?=null,fills:ContentType?=null,problem:String?=null,act:KeyboardActions=KeyboardActions.Default,change:(String)->Unit){
    OutlinedTextField(value,change,Modifier.fillMaxWidth().then(if(fills!=null) Modifier.semantics { contentType=fills } else Modifier),label={Text(label)},textStyle=style,
        leadingIcon=lead?.let {{ Text(it,Modifier.padding(start=16.dp,end=4.dp),color=palette.ink,style=style) }},isError=problem!=null,
        supportingText=problem?.let {{ Text(it,Modifier.semantics { liveRegion=LiveRegionMode.Assertive }) }},
        keyboardOptions=keys,keyboardActions=act,singleLine=lines==1,maxLines=lines,shape=Soft,
        colors=edges())
}
/** Asks before something that is hard to undo. */
@Composable fun Confirm(title:String,detail:String?,yes:String,no:String,danger:Boolean=true,close:()->Unit,act:()->Unit){
    AlertDialog(close,title={Text(title)},text=detail?.let {{ Text(it,color=palette.muted) }},
        confirmButton={ Plain(yes,danger=danger){ close();act() } },dismissButton={ Plain(no,tap=close) })
}
/** An amount in sen. Its digits are equally wide, so a column of them lines up. */
@Composable fun Money(sen:Int,modifier:Modifier=Modifier,style:TextStyle=LocalTextStyle.current,color:Color=Color.Unspecified)=Text(rm(sen),modifier,color,style=style.copy(fontFeatureSettings="tnum"))
/** Text that rolls to its new value. */
@Composable fun Rolling(text:String,modifier:Modifier=Modifier,style:TextStyle=LocalTextStyle.current){
    AnimatedContent(text,modifier,label="roll",
        transitionSpec={(slideInVertically(Motion.quick()){it/2}+fadeIn(Motion.fade())) togetherWith (slideOutVertically(Motion.quick()){-it/2}+fadeOut(Motion.fade())) using SizeTransform(false)}){
        Text(it,style=style.copy(fontFeatureSettings="tnum"),maxLines=1)
    }
}
/** A switch. Without a change its whole row does the switching. */
@Composable fun OnOff(on:Boolean,modifier:Modifier=Modifier,enabled:Boolean=true,change:((Boolean)->Unit)?=null){
    val touch=LocalHapticFeedback.current
    Switch(on,change?.let {{ now-> touch.performHapticFeedback(if(now) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff);it(now) }},modifier,
        if(on){{ Glyph(R.drawable.ic_check,size=16.dp) }} else null,enabled,SwitchDefaults.colors(checkedThumbColor=palette.surface,checkedTrackColor=palette.ink,checkedIconColor=palette.ink))
}
@Composable fun Stars(given:Int,label:(Int)->String,enabled:Boolean=true,tap:(Int)->Unit){
    val touch=LocalHapticFeedback.current
    Row { (1..5).forEach { n->
        val on=n<=given
        val tint by animateColorAsState(if(on) palette.ink else palette.muted,Motion.fade(),label="star")
        IconButton({ touch.performHapticFeedback(HapticFeedbackType.SegmentTick);tap(n) },Modifier.semantics { contentDescription=label(n);selected=n==given },enabled){ Glyph(if(on) R.drawable.ic_star else R.drawable.ic_star_line,tint,28.dp) }
    } }
}
/** Where an order has got to. Each part fills once, when it is reached. */
@Composable fun Steps(count:Int,now:Int){
    Row(Modifier.clearAndSetSemantics {},horizontalArrangement=Arrangement.spacedBy(4.dp)){
        repeat(count){ k->
            val full by animateFloatAsState(if(k<=now) 1f else 0f,Motion.move(),label="step")
            val ink=palette.ink
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(palette.line).drawBehind { drawRect(ink,size=Size(size.width*full.coerceIn(0f,1f),size.height)) })
        }
    }
}
/** Done. The mark is drawn once. */
@Composable fun Tick(){
    val part=remember { Animatable(0f) }
    LaunchedEffect(Unit){ part.animateTo(1f,tween(450,100,FastOutSlowInEasing)) }
    val good=palette.good;val ink=palette.surface
    Canvas(Modifier.size(56.dp)){
        drawCircle(good)
        val path=Path().apply { moveTo(size.width*.29f,size.height*.52f);lineTo(size.width*.44f,size.height*.66f);lineTo(size.width*.72f,size.height*.36f) }
        val drawn=Path()
        PathMeasure().apply { setPath(path,false);getSegment(0f,length*part.value,drawn,true) }
        drawPath(drawn,ink,style=Stroke(4.5.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
    }
}
/** Stands in for rows that are on their way, in the shape they will have. It stays still, and a fast answer never shows it. */
@Composable fun Loading(rows:Int=4,photo:Boolean=false,modifier:Modifier=Modifier){
    val seen=remember { Animatable(0f) }
    LaunchedEffect(Unit){ delay(250);seen.animateTo(1f,Motion.fade()) }
    @Composable fun bar(part:Float,tall:Int)=Box(Modifier.fillMaxWidth(part).height(tall.dp).background(palette.high,CircleShape))
    Column(modifier.fillMaxWidth().graphicsLayer { alpha=seen.value }.clearAndSetSemantics { contentDescription="Loading" },verticalArrangement=Arrangement.spacedBy(24.dp)){
        repeat(rows){ n-> Row(horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
            if(photo) Box(Modifier.size(72.dp).background(palette.high,Soft))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)){ bar(if(n%2==0) .6f else .45f,16);bar(if(n%2==0) .85f else .7f,12) }
        } }
    }
}
/** Fills an empty or failed screen. */
@Composable fun Notice(@DrawableRes art:Int,title:String,detail:String){
    Column(Modifier.fillMaxWidth().padding(vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
        ArtMotion(art,Modifier.padding(bottom=12.dp).widthIn(max=220.dp).fillMaxWidth().aspectRatio(4/3f))
        Text(title,style=Type.head,textAlign=TextAlign.Center)
        Text(detail,Modifier.widthIn(max=300.dp),color=palette.muted,textAlign=TextAlign.Center)
    }
}
/** Today and this week so far, from Monday. Null until the first answer. */
@Composable fun Takings(week:List<DayTotal>?,offline:Boolean,unit:String,art:Int,hint:String){
    fun count(n:Int)=if(n==1) "1 $unit" else "$n ${unit}s"
    if(week==null){
        if(offline) Notice(R.drawable.no_connection,"No connection","Your totals will show when you’re back online.")
        else Loading()
        return
    }
    Column(Modifier.semantics(mergeDescendants=true){}){
        Text("Today",color=palette.muted)
        Rolling(rm(week.last().total),style=Type.display)
        Text(count(week.last().orders),color=palette.muted)
    }
    if(week.all { it.orders==0 }) return Notice(art,"No ${unit}s yet this week",hint)
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},Arrangement.SpaceBetween){
        Section("This week")
        Text(rm(week.sumOf { it.total }),style=Type.head)
    }
    val most=week.maxOf { it.total }.coerceAtLeast(1)
    week.forEachIndexed { n,d-> Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},verticalArrangement=Arrangement.spacedBy(6.dp)){
        var grown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit){ grown=true }
        val size by animateFloatAsState(if(grown) d.total.toFloat()/most else 0f,Motion.move(),label="day")
        val today=n==week.lastIndex
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            Text(if(today) "Today" else days[n],Modifier.padding(end=12.dp),style=if(today) Type.strong else Type.body)
            Text(if(d.orders==0) "No ${unit}s" else count(d.orders)+"  ·  "+rm(d.total),color=if(d.orders==0) palette.muted else palette.ink)
        }
        if(d.total>0) Box(Modifier.fillMaxWidth(size.coerceIn(.01f,1f)).height(8.dp).background(if(today) Mango else palette.line,RoundedCornerShape(4.dp)))
    } }
}
/** Each day and its times, which drop to a second line when the text is large. */
@Composable fun Daily(hours:List<List<String>?>)=hours.forEachIndexed { n,d->
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},horizontalArrangement=Arrangement.SpaceBetween){
        Text(days[n],Modifier.padding(end=12.dp));Text(span(d),color=if(d==null) palette.muted else palette.ink)
    }
}
