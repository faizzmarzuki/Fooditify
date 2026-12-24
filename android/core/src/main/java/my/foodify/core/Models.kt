package my.foodify.core

import kotlinx.serialization.Serializable

@Serializable data class Dish(val id:String,val name:String,val detail:String,val price:Int,val sold:Boolean=false)
@Serializable data class Shop(val id:String,val name:String,val category:String,val area:String,val rating:String,
    val mins:Int,val fee:Int,val items:List<Dish>,val closed:Boolean=false)
@Serializable data class Order(val id:String,val shop:String,val status:String,val summary:String,val created:String,
    val qty:Map<String,Int>,val total:Int,val rating:Int,val pickup:Boolean,
    val riderName:String?=null,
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
