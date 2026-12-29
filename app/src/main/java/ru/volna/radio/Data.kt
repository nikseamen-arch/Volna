package ru.volna.radio
import android.content.*
import android.content.res.Configuration
import android.net.*
import java.time.LocalDate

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
@Synchronized fun Context.save(l:List<Station>){
 val text=encodeStations(l)
 p.edit().putString("list",text).apply()
 listCache=l;listText=text
}
/** entry — плейлист выбранной записи: один адрес может встречаться в нескольких. */
fun Context.current():Station?=pick(stations(),str("url"),str("entry"),str("scope"))
fun Context.favorite(s:Station)=on("fav"+s.url)

fun Context.online():Boolean{
 val cm=getSystemService(ConnectivityManager::class.java)
 val caps=cm.getNetworkCapabilities(cm.activeNetwork)?:return false
 return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&(!on("wifi")||caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
}

fun day()=LocalDate.now().toString()
fun month()=day().take(7)
/** Счётчик трафика: общий для эфира, импорта и обложек. Копится в памяти, на диск — раз в полминуты и при остановке. */
object Traffic{
 private val pending=Tally()
 @Volatile private var saved=0L
 private fun file(c:Context)=c.getSharedPreferences("traffic",0)
 fun add(c:Context,bytes:Long){
  if(bytes<=0)return
  pending.add(day(),bytes)
  if(android.os.SystemClock.elapsedRealtime()-saved>30_000L)flush(c)
 }
 @Synchronized fun flush(c:Context){
  saved=android.os.SystemClock.elapsedRealtime()
  Usage.flush(c)
  val f=file(c);val sums=HashMap<String,Long>()
  pending.drain().forEach{(d,b)->for(k in listOf(d,d.take(7)))sums[k]=(sums[k]?:0)+b}
  if(sums.isEmpty())return
  val e=f.edit();sums.forEach{(k,b)->e.putLong(k,f.getLong(k,0)+b)};e.apply()
 }
 @Synchronized fun used(c:Context,key:String)=file(c).getLong(key,0)+pending.sum(key)
 /** Перенос счётчиков 1.3.1 и удаление дневных записей старше двух месяцев. */
 fun migrate(c:Context){
  val old=c.p.all.filterKeys{it.matches(Regex("\\d{4}-\\d{2}(-\\d{2})?"))}
  val f=file(c);var e=f.edit()
  if(old.isNotEmpty()){
   // Прежние записи удаляются, только когда новые уже на диске. Повтор переноса ничего не удваивает.
   old.forEach{(k,v)->if(v is Long&&!f.contains(k))e.putLong(k,v)}
   if(!e.commit())return
   val clean=c.p.edit();old.keys.forEach{clean.remove(it)};clean.apply()
  }
  e=f.edit()
  val edge=LocalDate.now().minusDays(62).toString()
  f.all.keys.filter{it.length==10&&it<edge}.forEach{e.remove(it)}
  e.apply()
 }
}
/** Отчёт по станциям: копится в памяти и пишется вместе со счётчиком трафика. Хранится 31 день, в резервную копию не входит. */
object Usage{
 private val pending=UseTally()
 private fun file(c:Context)=c.getSharedPreferences("usage",0)
 fun add(station:String,u:Use)=pending.add(day(),station,u)
 @Synchronized fun flush(c:Context){
  val fresh=pending.drain()
  if(fresh.isEmpty())return
  val f=file(c);val e=f.edit()
  fresh.forEach{(d,m)->e.putString(d,encodeUses(joinUses(stored(c,d),m)))}
  val edge=LocalDate.now().minusDays(30).toString()
  f.all.keys.filter{it<edge}.forEach{e.remove(it)}
  e.apply()
 }
 private fun stored(c:Context,d:String)=decodeUses(runCatching{file(c).getString(d,"")}.getOrNull().orEmpty())
 @Synchronized fun of(c:Context,days:List<String>):Map<String,Use> =days.fold(emptyMap()){all,d->joinUses(all,joinUses(stored(c,d),pending.of(d)))}
}
fun Context.count(bytes:Long)=Traffic.add(this,bytes)
fun Context.monthLimit()=num("limit")*1000000L
fun Context.dayLimit()=num("limitDay")*1000000L
fun Context.left()=remaining(Traffic.used(this,day()),dayLimit(),Traffic.used(this,month()),monthLimit())
fun Context.limit()=left()<=0
fun Context.quality()=minOf(
 effectiveQuality(num("quality",64),on("sat"),on("saver",true),Traffic.used(this,month()),monthLimit()),
 effectiveQuality(num("quality",64),on("sat"),on("saver",true),Traffic.used(this,day()),dayLimit()))
fun Context.bufferSeconds()=num("buffer",30).coerceIn(5,300)

fun Context.command(a:String,u:String="",scope:String?=null,entry:String=""){
 // Остановить эфир и поправить таймер можно и без станций.
 if(a !in listOf("stop","sleep","reload")&&stations().isEmpty()){startActivity(Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return}
 startForegroundService(Intent(this,Radio::class.java).setAction(a).putExtra("url",u).putExtra("scope",scope).putExtra("entry",entry))
}

/** Записывает уже проверенную копию. */
fun Context.restore(r:Restored){
 val e=p.edit()
 p.all.keys.filter{it !in localKeys}.forEach{e.remove(it)}
 r.values.forEach{(k,v)->when(v){
  is Boolean->e.putBoolean(k,v)
  is Int->e.putInt(k,v)
  is Long->e.putLong(k,v)
  is String->e.putString(k,v)
 }}
 e.apply()
}

/** Читает выбор языка: auto — как в телефоне. */
fun Context.language()=L.choose(str("lang","auto"),resources.configuration.locales[0].language)

class Volna:android.app.Application(){
 override fun onCreate(){
  super.onCreate()
  language()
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
 override fun onConfigurationChanged(c:Configuration){super.onConfigurationChanged(c);language();Widget.refresh(this)}
}
