package ru.volna.radio
import org.json.*

// Формат резервной копии и списка станций. Без Android: проверяет BackupTest.

const val MAX_BACKUP=32*1024*1024
val localKeys=setOf("asked","ver","lang")

fun decodeStations(raw:String):List<Station>{
 val a=JSONArray(raw)
 return (0 until a.length()).map{val x=a.getJSONArray(it);Station(x.getString(0),x.getString(1),x.getString(2),x.optString(3),x.optString(4),x.optString(5),x.optString(6))}
}
fun encodeStations(l:List<Station>):String{
 val a=JSONArray()
 l.forEach{a.put(JSONArray(listOf(it.name,it.url,it.group,it.low,it.backup,it.logo,it.type)))}
 return a.toString()
}

/** Список станций есть в копии всегда, даже пустой: иначе копию чистой установки нельзя восстановить. */
fun makeBackup(all:Map<String,*>):String{
 val items=JSONObject()
 (mapOf("list" to "[]")+all).forEach{(k,v)->if(k !in localKeys)when(v){
  is Boolean->items.put(k,JSONArray(listOf("b",v)))
  is Int->items.put(k,JSONArray(listOf("i",v)))
  is Long->items.put(k,JSONArray(listOf("l",v)))
  is String->items.put(k,JSONArray(listOf("s",v)))
 }}
 return JSONObject().put("app","volna").put("format",1).put("items",items).toString()
}

class Restored(val values:Map<String,Any>,val stations:List<Station>)
private val texts=setOf("list","theme","url","scope","entry","artMode","artTraffic")
private val flags=setOf("sat","wifi","saver","auto","reserve","extra","eqHome","eqPlayer","beforeReserve")
private val numbers=mapOf("limit" to 0..1000000,"limitDay" to 0..100000,"timer" to 0..720,"quality" to 1..100000,"buffer" to 1..100000,
 "beforeQuality" to 1..100000,"beforeBuffer" to 1..100000)

/** Разбирает копию целиком. Любая ошибка — исключение, а хранилище ещё не тронуто. */
fun checkBackup(raw:String):Restored{
 val o=JSONObject(raw)
 require(o.getString("app")=="volna"&&o.getInt("format")==1)
 val items=o.getJSONObject("items")
 val values=HashMap<String,Any>()
 for(k in items.keys())if(k !in localKeys){
  val a=items.getJSONArray(k)
  require(a.length()==2){k}
  val v=a.get(1)
  val value:Any=when(a.getString(0)){
   "b"->v as? Boolean
   "i"->v as? Int
   "l"->(v as? Long)?:(v as? Int)?.toLong()
   "s"->v as? String
   else->null
  }?:throw IllegalArgumentException(k)
  if(k in texts)require(value is String){k}
  if(k in flags||k.startsWith("favhttp"))require(value is Boolean){k}
  numbers[k]?.let{range->require(value is Int&&value in range){k}}
  values[k]=value
 }
 val list=decodeStations(values["list"] as? String?:throw IllegalArgumentException("list"))
 require(list.all{s->valid(s.url)&&listOf(s.low,s.backup).all{it.isEmpty()||valid(it)}}){"адреса"}
 return Restored(values,list)
}
