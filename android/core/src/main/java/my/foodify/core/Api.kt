package my.foodify.core

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL

class Rejected(msg:String):Exception(msg)

/** Calls the Foodify service as whoever holds the token: a customer, shop or rider. */
class Api(private val token:()->String) {
    val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }

    suspend inline fun <reified T> request(path:String,body:String?=null):T=json.decodeFromString<T>(send(path,body))

    suspend fun send(path:String,body:String?=null):String=withContext(Dispatchers.IO){
        val c=URL("http://10.0.2.2:8787/$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout=4000
            c.readTimeout=8000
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
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
