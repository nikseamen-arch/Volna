package ru.volna.radio

// Чистая логика без Android: её проверяют тесты app/src/test.

data class Station(val name:String,val url:String,val group:String="Мои станции",val low:String="",val backup:String="",val logo:String="",val type:String="")
const val HLS="hls"
/** HLS узнаётся по расширению или по отметке, которую поставил импорт: у некоторых станций расширения в адресе нет. */
fun isM3u8(u:String)=u.substringBefore('#').substringBefore('?').endsWith(".m3u8",true)
fun isHls(s:Station,u:String)=isM3u8(u)||(s.type==HLS&&u==s.url)
/** Переход с защищённого адреса на открытый. */
fun downgrade(from:String,to:String)=from.startsWith("https://",true)&&!to.startsWith("https://",true)

private val address=Regex("^(https?)://([^/?#\\s]+)([^\\s]*)$",RegexOption.IGNORE_CASE)
fun valid(s:String)=address.matches(s)&&hostOf(s).isNotEmpty()
fun hostOf(s:String)=address.find(s)?.groupValues?.get(2)?.substringAfterLast('@')?.substringBefore(':').orEmpty()

/** Приводит адрес к виду, который понимает сеть: пробелы, кириллица в пути и домене. Пустая строка — адрес не годится. */
fun fixUrl(raw:String):String{
 val m=Regex("^(https?)://([^/?#]+)(.*)$",RegexOption.IGNORE_CASE).find(raw.trim())?:return ""
 val (scheme,authority,rest)=m.destructured
 val user=if('@' in authority)authority.substringBeforeLast('@')+"@" else ""
 val server=authority.substringAfterLast('@')
 val host=server.substringBefore(':')
 val port=if(':' in server)":"+server.substringAfter(':') else ""
 val ascii=if(host.all{it.code<128})host else runCatching{java.net.IDN.toASCII(host)}.getOrDefault("")
 if(ascii.isBlank()&&!server.startsWith("["))return ""
 val path=buildString{
  rest.forEach{c->if(c.code in 33..126&&c !in "\"<>\\^`{|}")append(c)}
 }.let{plain->
  if(plain.length==rest.length)rest
  else buildString{
   var i=0
   while(i<rest.length){
    val cp=rest.codePointAt(i)
    val s=String(Character.toChars(cp))
    if(cp in 33..126&&s !in "\"<>\\^`{|}")append(s)
    else s.toByteArray(Charsets.UTF_8).forEach{append("%%%02X".format(it.toInt() and 255))}
    i+=s.length
   }
  }
 }
 val out=scheme.lowercase()+"://"+user+(if(server.startsWith("["))server else ascii+port)+path
 return if(valid(out))out else ""
}

/** Название после первой запятой вне кавычек: «Rock, Pop & Jazz» сохраняется целиком. */
fun extName(line:String):String{
 var quoted=false
 line.forEachIndexed{i,c->
  if(c=='"')quoted=!quoted
  if(c==','&&!quoted)return line.substring(i+1).trim()
 }
 return ""
}
private fun attribute(line:String,key:String)=Regex("$key=\"([^\"]*)\"",RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)?.trim().orEmpty()

class Parsed(val stations:List<Station>,val skipped:Int)
/** base — адрес, с которого список получен после переадресаций; self — адрес, который ввёл пользователь. */
fun parse(raw:String,group:String,base:String="",self:String=base):Parsed{
 val lines=raw.removePrefix("\uFEFF").lines().map{it.trim()}
 if(lines.any{it.startsWith("#EXT-X-TARGETDURATION")||it.startsWith("#EXT-X-STREAM-INF")||it.startsWith("#EXT-X-MEDIA-SEQUENCE")})
  return if(valid(self))Parsed(listOf(Station(group,self,group,type=if(isM3u8(self))"" else HLS)),0) else Parsed(emptyList(),1)
 var name="";var logo="";var low="";var backup="";var section="";var type=""
 var skipped=0
 val out=mutableListOf<Station>()
 for(l in lines)when{
  l.startsWith("#EXTINF",true)->{name=extName(l);logo=attribute(l,"tvg-logo");section=attribute(l,"group-title")}
  l.startsWith("#EXTGRP:",true)->section=l.drop(8).trim()
  l.startsWith("#LOW:")->low=fixUrl(l.drop(5))
  l.startsWith("#BACKUP:")->backup=fixUrl(l.drop(8))
  l.startsWith("#TYPE:")->type=if(l.drop(6).trim().equals(HLS,true))HLS else ""
  l.isNotBlank()&&!l.startsWith("#")->{
   val absolute=Regex("^[a-z][a-z0-9+.-]*://",RegexOption.IGNORE_CASE).containsMatchIn(l)
   val u=if(absolute||base.isEmpty())fixUrl(l) else runCatching{
    // Кодируем относительный путь через временный адрес, затем соединяем с адресом списка.
    val encoded=fixUrl("http://x/$l").removePrefix("http://x/")
    fixUrl(java.net.URI(base).resolve(encoded).toString())
   }.getOrDefault("")
   if(u.isNotEmpty())out.add(Station(name.ifBlank{hostOf(u)},u,section.ifBlank{group},low,backup,logo,type)) else skipped++
   name="";logo="";low="";backup="";section="";type=""
  }
 }
 return Parsed(out.distinctBy{it.group to it.url},skipped)
}
fun parseList(raw:String,group:String,base:String="")=parse(raw,group,base).stations

private fun clean(s:String)=s.replace('"','\'').replace('\n',' ').replace('\r',' ')
fun exportList(list:List<Station>)="#EXTM3U\n"+list.joinToString(""){
 "#EXTINF:-1 tvg-logo=\"${clean(it.logo)}\" group-title=\"${clean(it.group)}\",${it.name.replace('\n',' ')}\n"+
 (if(it.low.isEmpty())"" else "#LOW:${it.low}\n")+(if(it.backup.isEmpty())"" else "#BACKUP:${it.backup}\n")+(if(it.type.isEmpty())"" else "#TYPE:${it.type}\n")+"${it.url}\n"
}

/** Добавляет импортированные станции. Прежние правки сохраняются, но отметка HLS дополняется. */
fun merge(old:List<Station>,new:List<Station>):List<Station>{
 val types=new.filter{it.type.isNotEmpty()}.associate{(it.group to it.url) to it.type}
 return (old.map{if(it.type.isEmpty())it.copy(type=types[it.group to it.url].orEmpty()) else it}+new).distinctBy{it.group to it.url}
}
/** Один адрес может быть в нескольких плейлистах с разными экономными потоками: сначала ищем точную пару. */
fun pick(all:List<Station>,url:String,group:String,scope:String):Station?{
 val same=all.filter{it.url==url}
 return same.find{it.group==group}?:same.find{it.group==scope}?:same.firstOrNull()?:all.firstOrNull()
}
/** Нужно ли заново открыть эфир после правки играющей станции. */
fun streamChanged(old:Station,new:Station,running:String,quality:Int):Boolean{
 val a=variant(old,quality,0);val b=variant(new,quality,0)
 return a!=b||running !in listOf(new.url,new.low,new.backup)||isHls(old,running)!=isHls(new,running)
}

/** Две строки системного плеера: песня и станция, а без названия песни — станция и программа. */
fun caption(track:String,station:String,app:String)=if(track.isBlank()||track==station)station to app else track to station

/** Форма русского слова при числе. */
fun plural(n:Int,one:String,few:String,many:String)=when{
 n%100 in 11..14->many
 n%10==1->one
 n%10 in 2..4->few
 else->many
}

fun retrySeconds(n:Int)=listOf(2,5,10,15,30,60)[n.coerceIn(0,5)]
fun traffic(kbps:Int,seconds:Int)=kbps*125L*seconds
fun variant(s:Station,quality:Int,attempt:Int):String{
 val urls=(if(quality<=64)listOf(s.low,s.url,s.backup) else listOf(s.url,s.backup,s.low)).filter(::valid).distinct()
 return if(urls.isEmpty())"" else urls[(attempt/2)%urls.size]
}

/** Качество с учётом экономии: спутниковый режим не выше 64, у границы лимита — самый экономный поток. */
fun effectiveQuality(chosen:Int,satellite:Boolean,saver:Boolean,used:Long,limit:Long):Int=when{
 saver&&limit>0&&used*10>=limit*8->32
 satellite->minOf(chosen,64)
 else->chosen
}
/** Байты в памяти, разложенные по дням поступления: полночь между сбросами не переносит их на новые сутки. */
class Tally{
 private val days=HashMap<String,Long>()
 @Synchronized fun add(day:String,bytes:Long){if(bytes>0)days[day]=(days[day]?:0)+bytes}
 /** Ключ — день «2026-12-31» или месяц «2026-12». */
 @Synchronized fun sum(key:String)=days.entries.sumOf{if(it.key.startsWith(key))it.value else 0L}
 @Synchronized fun drain():Map<String,Long> =HashMap(days).also{days.clear()}
}
/** Расход одной станции: байты, секунды эфира, из них при погашенном экране, подключения. rated и kbits дают среднюю измеренную скорость. */
data class Use(val bytes:Long=0,val seconds:Long=0,val dark:Long=0,val links:Int=0,val rated:Long=0,val kbits:Long=0){
 operator fun plus(o:Use)=Use(bytes+o.bytes,seconds+o.seconds,dark+o.dark,links+o.links,rated+o.rated,kbits+o.kbits)
 val kbps get()=if(rated>0)((kbits+rated/2)/rated).toInt() else 0
}
/** Отчёт по станциям в памяти, по дням. Хранятся только названия, без адресов. */
class UseTally{
 private val days=HashMap<String,HashMap<String,Use>>()
 @Synchronized fun add(day:String,station:String,u:Use){
  if(station.isBlank())return
  val m=days.getOrPut(day){HashMap()};m[station]=(m[station]?:Use())+u
 }
 @Synchronized fun of(day:String):Map<String,Use> =HashMap(days[day]?:emptyMap<String,Use>())
 @Synchronized fun drain():Map<String,Map<String,Use>> =HashMap<String,Map<String,Use>>(days).also{days.clear()}
}
fun joinUses(a:Map<String,Use>,b:Map<String,Use>):Map<String,Use> =(a.keys+b.keys).associateWith{(a[it]?:Use())+(b[it]?:Use())}
/** Строка на станцию, числа впереди: в названии может быть любой знак, кроме переноса. */
fun encodeUses(m:Map<String,Use>)=m.entries.joinToString("\n"){(n,u)->
 listOf(u.bytes,u.seconds,u.dark,u.links,u.rated,u.kbits).joinToString(" ")+" "+n.replace('\n',' ').replace('\r',' ')
}
fun decodeUses(raw:String):Map<String,Use>{
 val out=HashMap<String,Use>()
 raw.split('\n').forEach{l->
  val f=l.split(' ',limit=7)
  val n=f.take(6).mapNotNull{it.toLongOrNull()}
  if(f.size==7&&n.size==6&&f[6].isNotBlank())out[f[6]]=(out[f[6]]?:Use())+Use(n[0],n[1],n[2],n[3].toInt(),n[4],n[5])
 }
 return out
}

/** Остаток до ближайшего лимита. Ноль в лимите означает «без ограничения». */
fun remaining(usedDay:Long,limitDay:Long,usedMonth:Long,limitMonth:Long)=minOf(
 if(limitDay>0)(limitDay-usedDay).coerceAtLeast(0) else Long.MAX_VALUE,
 if(limitMonth>0)(limitMonth-usedMonth).coerceAtLeast(0) else Long.MAX_VALUE)
/** Состояние без секунд обратного отсчёта: при погашенном экране виджет не перерисовывается ради них. */
fun quietState(t:String)=t.replace(Regex("\\d+"),"")
/** Масштаб подложки виджета: вдвое крупнее для малых размеров, но не больше 240 тысяч точек. */
fun plateScale(w:Int,h:Int)=minOf(2.0,kotlin.math.sqrt(240_000.0/(w.toDouble()*h))).toFloat()
/** На сколько часов хватит остатка при заданном битрейте. */
fun hoursLeft(used:Long,limit:Long,kbps:Int):Double=if(kbps<=0||limit<=used)0.0 else (limit-used)/traffic(kbps,3600).toDouble()

const val FAVORITES="♥"
/** Соседняя станция внутри выбранного списка. Повторы одного адреса пропускаются, иначе переключение зацикливается. */
fun neighbour(all:List<Station>,url:String,scope:String,step:Int,isFavorite:(Station)->Boolean):Station?{
 val inside=when(scope){""->all;FAVORITES->all.filter(isFavorite);else->all.filter{it.group==scope}}
 val l=inside.ifEmpty{all}.distinctBy{it.url}
 if(l.isEmpty())return null
 val i=l.indexOfFirst{it.url==url}
 return if(i<0)(if(step>0)l.first() else l.last()) else l[Math.floorMod(i+step,l.size)]
}

fun stationMatches(all:List<Station>,group:String,query:String,fav:Boolean,isFavorite:(Station)->Boolean):List<Station> =
 all.filter{(group.isEmpty()||it.group==group)&&(!fav||isFavorite(it))&&it.name.contains(query,true)}

// Считаются только полные сжатые кадры, время берётся из метки следующего кадра.
class AudioMeter{
 private data class Frame(val us:Long,val bytes:Int)
 private val samples=java.util.ArrayDeque<Frame>()
 private var total=0L
 @Synchronized fun clear(){samples.clear();total=0}
 @Synchronized fun add(us:Long,bytes:Int){
  if(bytes<=0)return
  val last=samples.peekLast()
  if(last!=null&&(us<=last.us||us-last.us>1_000_000L))clear()
  samples.addLast(Frame(us,bytes));total+=bytes
  while(us-samples.first.us>10_000_000L||samples.size>4096)total-=samples.removeFirst().bytes
 }
 @Synchronized fun kbps():Int{
  if(samples.size<2)return 0
  val end=samples.last
  val span=end.us-samples.first.us
  if(span<2_000_000L)return 0
  return (((total-end.bytes)*8000L+span/2)/span).toInt()
 }
}
/** Мелкие колебания битрейта не должны каждую секунду перерисовывать виджет. */
fun steady(shown:Int,measured:Int)=if(measured==0||shown==0||kotlin.math.abs(measured-shown)>maxOf(2,shown/20))measured else shown
fun bitrateText(measured:Int,declared:Int):String=when{
 measured>0->"≈$measured кбит/с"
 declared>0->"${(declared+500)/1000} кбит/с"
 else->""
}

fun animateWave(enabled:Boolean,active:Boolean,state:String,logo:Boolean,visible:Boolean=true)=
 enabled&&active&&visible&&!logo&&state.substringBefore("  ·  ")=="В эфире"
