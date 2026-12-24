package ru.volna.radio
import android.content.*
import android.content.res.Configuration
import android.net.*
import org.json.*
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

val Context.p:SharedPreferences get()=getSharedPreferences("radio",0)
// Чтение терпимо к чужому типу значения: повреждённая резервная копия не должна ронять приложение.
fun Context.str(k:String,d:String="")=runCatching{p.getString(k,d)?:d}.getOrDefault(d)
fun Context.num(k:String,d:Int=0)=runCatching{p.getInt(k,d)}.getOrDefault(d)
fun Context.on(k:String,d:Boolean=false)=runCatching{p.getBoolean(k,d)}.getOrDefault(d)
val Context.version:String get()=runCatching{packageManager.getPackageInfo(packageName,0).versionName}.getOrNull().orEmpty()

/** Состояние эфира живёт в памяти процесса: раньше оно каждую секунду переписывало файл со всеми станциями. */
object Live{
 @Volatile var active=false
 @Volatile var state="Пауза"
 @Volatile var track=""
 @Volatile var seconds=0L
 @Volatile var since=0L
 @Volatile var rate=0
 /** Разовый таймер в минутах, -1 — брать из настроек. */
 @Volatile var once=-1
 @Volatile var sleepAt=0L
}

private var listText:String?=null
private var listCache=emptyList<Station>()
@Synchronized fun Context.stations():List<Station>{
 val raw=str("list","[]")
 if(raw==listText)return listCache
 listCache=runCatching{decodeStations(raw)}.getOrDefault(emptyList())
 listText=raw
 return listCache
}
fun decodeStations(raw:String):List<Station>{
 val a=JSONArray(raw)
 return (0 until a.length()).map{val x=a.getJSONArray(it);Station(x.getString(0),x.getString(1),x.getString(2),x.optString(3),x.optString(4),x.optString(5))}
}
fun Context.save(l:List<Station>){
 val a=JSONArray()
 l.forEach{a.put(JSONArray(listOf(it.name,it.url,it.group,it.low,it.backup,it.logo)))}
 p.edit().putString("list",a.toString()).apply()
}
fun Context.current():Station?=stations().let{l->val u=str("url");l.find{it.url==u}?:l.firstOrNull()}
fun Context.favorite(s:Station)=on("fav"+s.url)

fun Context.online():Boolean{
 val cm=getSystemService(ConnectivityManager::class.java)
 val caps=cm.getNetworkCapabilities(cm.activeNetwork)?:return false
 return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&(!on("wifi")||caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
}

fun day()=LocalDate.now().toString()
fun month()=day().take(7)
/** Счётчик трафика: копится в памяти и сбрасывается на диск раз в полминуты и при остановке. */
object Traffic{
 private val pending=AtomicLong()
 private var saved=0L
 private fun file(c:Context)=c.getSharedPreferences("traffic",0)
 fun add(c:Context,bytes:Long){
  if(bytes<=0)return
  pending.addAndGet(bytes)
  if(android.os.SystemClock.elapsedRealtime()-saved>30_000L)flush(c)
 }
 @Synchronized fun flush(c:Context){
  saved=android.os.SystemClock.elapsedRealtime()
  val b=pending.getAndSet(0);if(b<=0)return
  val d=day();val m=d.take(7);val f=file(c)
  f.edit().putLong(d,f.getLong(d,0)+b).putLong(m,f.getLong(m,0)+b).apply()
 }
 @Synchronized fun used(c:Context,key:String)=file(c).getLong(key,0)+pending.get()
 /** Перенос счётчиков 1.3.1 и удаление дневных записей старше двух месяцев. */
 fun migrate(c:Context){
  val old=c.p.all.filterKeys{it.matches(Regex("\\d{4}-\\d{2}(-\\d{2})?"))}
  val f=file(c);val e=f.edit()
  if(old.isNotEmpty()){
   val clean=c.p.edit()
   old.forEach{(k,v)->if(v is Long&&!f.contains(k))e.putLong(k,v);clean.remove(k)}
   clean.apply()
  }
  val edge=LocalDate.now().minusDays(62).toString()
  f.all.keys.filter{it.length==10&&it<edge}.forEach{e.remove(it)}
  e.apply()
 }
}
fun Context.count(bytes:Long)=Traffic.add(this,bytes)
fun Context.monthLimit()=num("limit")*1000000L
fun Context.dayLimit()=num("limitDay")*1000000L
fun Context.limit()=(monthLimit()>0&&Traffic.used(this,month())>=monthLimit())||(dayLimit()>0&&Traffic.used(this,day())>=dayLimit())
fun Context.quality()=minOf(
 effectiveQuality(num("quality",64),on("sat"),on("saver",true),Traffic.used(this,month()),monthLimit()),
 effectiveQuality(num("quality",64),on("sat"),on("saver",true),Traffic.used(this,day()),dayLimit()))
fun Context.bufferSeconds()=num("buffer",30).coerceIn(5,300)

fun Context.command(a:String,u:String="",scope:String?=null){
 if(stations().isEmpty()){startActivity(Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return}
 startForegroundService(Intent(this,Radio::class.java).setAction(a).putExtra("url",u).putExtra("scope",scope))
}

private val local=setOf("asked","ver")
fun Context.backup():String{
 val items=JSONObject()
 p.all.forEach{(k,v)->if(k !in local)when(v){
  is Boolean->items.put(k,JSONArray(listOf("b",v)))
  is Int->items.put(k,JSONArray(listOf("i",v)))
  is Long->items.put(k,JSONArray(listOf("l",v)))
  is String->items.put(k,JSONArray(listOf("s",v)))
 }}
 return JSONObject().put("app","volna").put("format",1).put("items",items).toString()
}
/** Возвращает число станций. Файл проверяется целиком до первой записи. */
fun Context.restore(raw:String):Int{
 val o=JSONObject(raw)
 require(o.getString("app")=="volna"&&o.getInt("format")==1)
 val items=o.getJSONObject("items")
 val list=decodeStations(items.getJSONArray("list").getString(1))
 require(list.all{valid(it.url)})
 val e=p.edit()
 p.all.keys.filter{it !in local}.forEach{e.remove(it)}
 items.keys().forEach{k->
  val v=items.getJSONArray(k)
  if(k !in local)when(v.getString(0)){
   "b"->e.putBoolean(k,v.getBoolean(1))
   "i"->e.putInt(k,v.getInt(1))
   "l"->e.putLong(k,v.getLong(1))
   "s"->e.putString(k,v.getString(1))
  }
 }
 e.apply()
 return list.size
}

class Volna:android.app.Application(){
 override fun onCreate(){
  super.onCreate()
  Traffic.migrate(this)
  if(num("ver")<8){
   val e=p.edit().putInt("ver",8)
   if(on("light"))e.putString("theme","frost")
   p.all.keys.filter{it.startsWith("shade")||it in listOf("light","active","state","track","seconds","since","brightness","alpha")}.forEach{e.remove(it)}
   e.apply()
   // Логотипы станций скачивались, но нигде не показывались.
   cacheDir.listFiles()?.filter{it.name.startsWith("logo")}?.forEach{it.delete()}
  }
  channels().cancel(782)
 }
 override fun onConfigurationChanged(c:Configuration){super.onConfigurationChanged(c);Widget.refresh(this)}
}
