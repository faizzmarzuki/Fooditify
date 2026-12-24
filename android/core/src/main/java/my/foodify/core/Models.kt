package my.foodify.core

import kotlinx.serialization.Serializable

@Serializable data class Dish(val id:String,val name:String,val detail:String,val price:Int,val sold:Boolean=false)
@Serializable data class Shop(val id:String,val name:String,val category:String,val area:String,val rating:String,
    val mins:Int,val fee:Int,val items:List<Dish>,val closed:Boolean=false)
@Serializable data class Order(val id:String,val shop:String,val status:String,val summary:String,val created:String,
    val qty:Map<String,Int>,val total:Int,val rating:Int,val pickup:Boolean,
    val riderName:String?=null,
    /** Where the rider is. Only sent while the order is on the way. */
    val lat:Double?=null,val lng:Double?=null){
    val stages get()=listOf("Received","Preparing","Ready","On the way","Completed").filterNot { pickup && it=="On the way" }
    val active get()=status!="Completed" && status!="Cancelled"
}

fun rm(n:Int)="RM %.2f".format(java.util.Locale.US,n/100.0)
