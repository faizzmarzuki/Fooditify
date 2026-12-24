package my.foodify.core

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL

const val BASE="http://10.0.2.2:8787/"

class Rejected(msg:String):Exception(msg)
class Reply(val text:String,val tag:String)

/** Calls the Foodify service as whoever holds the token: a customer, shop or rider. */
class Api(private val token:()->String) {
    val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }

    suspend inline fun <reified T> request(path:String,body:String?=null):T=json.decodeFromString<T>(send(path,body).text)

    /** Pass the tag of the last reply as seen to wait up to 25 seconds for a different one. */
    suspend fun send(path:String,body:String?=null,seen:String=""):Reply=withContext(Dispatchers.IO){
        val c=URL(BASE+path).openConnection() as HttpURLConnection
        // A blocked read ignores cancellation, so close the connection when the app leaves the screen.
        val leaving=launch(start=CoroutineStart.UNDISPATCHED){ try { awaitCancellation() } finally { c.disconnect() } }
        try {
            c.connectTimeout=4000
            c.readTimeout=if(seen=="") 8000 else 35000
            if(seen!="") c.setRequestProperty("If-None-Match",seen)
            c.setRequestProperty("Authorization","Bearer "+token())
            if(body!=null){
                c.doOutput=true
                c.setRequestProperty("Content-Type","application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            if(c.responseCode==400){
                val msg=c.errorStream.bufferedReader().use { it.readText() }
                throw Rejected(json.parseToJsonElement(msg).jsonObject.getValue("error").jsonPrimitive.content)
            }
            Reply(c.inputStream.bufferedReader().use { it.readText() },c.getHeaderField("ETag").orEmpty())
        } finally { leaving.cancel() }
    }
}
