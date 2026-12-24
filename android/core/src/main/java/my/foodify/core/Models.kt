package my.foodify.core

import kotlinx.serialization.Serializable

@Serializable data class Dish(val id:String,val name:String,val detail:String,val price:Int,val sold:Boolean=false,val veg:Boolean=false,
    val sizes:List<Choice> = emptyList(),val extras:List<Choice> = emptyList(),val photo:String?=null){
    /** Its photo. The first one shares the dish's id, and each change gets a new one. */
    val art get()=photo?:id
    val custom get()=sizes.isNotEmpty() || extras.isNotEmpty()
    /** The least it can cost. */
    val from get()=price+(sizes.minOfOrNull { it.price }?:0)
    /** The price of one as picked, or null when the menu no longer offers that. */
    fun unit(p:Pick):Int?{
        if(sizes.isEmpty()!=(p.size=="")) return null
        val size=if(p.size=="") 0 else sizes.find { it.name==p.size }?.price?:return null
        return price+size+p.extras.sumOf { x-> extras.find { it.name==x }?.price?:return null }
    }
}
/** A size or an extra. Its price is added to the dish's own. */
@Serializable data class Choice(val name:String,val price:Int)
/** A dish as the customer wants it. */
@Serializable data class Pick(val dish:String,val size:String="",val extras:List<String> = emptyList(),val note:String=""){
    /** The same choices share one line in the bag. A dish as it comes is just its id. */
    val key get()=if(size=="" && extras.isEmpty() && note=="") dish
        else listOf(dish,size,extras.sorted().joinToString("\u001f"),note).joinToString("\u001e")
    val chosen get()=listOf(size).filter { it!="" }+extras
}
@Serializable data class Shop(val id:String,val name:String,val category:String,val area:String,val rating:String,
    val mins:Int,val fee:Int,val items:List<Dish>,val closed:Boolean=false,
    /** Checked by an admin. Customers only get it while it is valid. */
    val halal:Certificate?=null,
    /** Sent by the shop and not approved. Only the shop gets it. */
    val claim:Certificate?=null,
    /** Monday to Sunday: when each day opens and closes, or null on a day off. Without hours it is open unless paused. */
    val hours:List<List<String>?>?=null,
    /** When it next opens. Only sent while its hours say it is closed. */
    val shut:String?=null,
    /** The shop's own photo. Without one it uses the photo that ships with the app. */
    val photo:String?=null,val phone:String=""){
    val art get()=photo?:id
    /** Why nobody can order now. */
    val away get()=if(closed) "Paused" else shut?.let { "Closed  ·  $it" }
}
/** One day's completed orders, and what customers paid for them. */
@Serializable data class DayTotal(val orders:Int,val total:Int,
    /** What a rider earned. */
    val pay:Int=0)
val days=listOf("Monday","Tuesday","Wednesday","Thursday","Friday","Saturday","Sunday")
fun clock(t:String)=java.time.LocalTime.parse(t).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a",java.util.Locale.ENGLISH))!!
fun span(day:List<String>?)=if(day==null) "Closed" else if(day[0]==day[1]) "Open 24 hours" else clock(day[0])+" – "+clock(day[1])
@Serializable data class Certificate(val number:String,val until:String,val refused:Boolean=false){
    val day get()=java.time.LocalDate.parse(until).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
}
@Serializable data class Order(val id:String,val shop:String,val status:String,val summary:String,val created:String,
    val qty:Map<String,Int>,val total:Int,val rating:Int,val pickup:Boolean,val picks:Map<String,Pick> = emptyMap(),
    val riderName:String?=null,val riderKind:String="rider",val riderPhone:String="",val shopPhone:String="",
    /** Stars this customer gave, by who got them, and how many chat messages there are. */
    val rated:Map<String,Int> = emptyMap(),val messages:Int=0,
    /** Where the shop and the customer's door are. */
    val from:List<Double>?=null,val to:List<Double>?=null,
    /** The line between them, whether it follows roads, and how far along it the rider is. */
    val path:List<List<Double>> = emptyList(),val road:Boolean=false,val step:Double?=null,
    /** About when it gets there, in seconds since 1970. */
    val arrive:Long?=null,
    /** When the shop expects it to be ready, in seconds since 1970, or why the shop declined it. */
    val due:Long?=null,val reason:String?=null,
    /** Where the rider is. Only sent while the order is on the way. */
    val lat:Double?=null,val lng:Double?=null){
    val stages get()=listOf("Received","Preparing","Ready","On the way","Completed").filterNot { pickup && it=="On the way" }
    val active get()=status!="Completed" && status!="Cancelled"
}

fun clock(due:Long):String=java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
    .format(java.time.Instant.ofEpochSecond(due).atZone(java.time.ZoneId.systemDefault()))
fun rm(n:Int)="RM %.2f".format(java.util.Locale.US,n/100.0)
