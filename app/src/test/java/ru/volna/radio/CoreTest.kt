package ru.volna.radio
import org.junit.Assert.*
import org.junit.Test

class CoreTest{
 private val s=Station("Радио","https://example.com/a","test","https://example.com/b","https://example.com/c")

 @Test fun exportAndImportKeepEverything(){
  val list=listOf(s,Station("Earth, Wind & Fire","http://a.com/1","Джаз"))
  assertEquals(list,parseList(exportList(list),"другое"))
 }
 @Test fun relativeAddressesAndBom(){
  assertEquals("https://example.com/stream",parseList("\uFEFF#EXTM3U\r\n#EXTINF:-1,One\r\n../stream\nfile:///data","g","https://example.com/a/list").single().url)
  assertEquals("https://example.com/a/my%20stream",parseList("my stream","g","https://example.com/a/list").single().url)
 }
 @Test fun hlsIsOneStation(){
  assertEquals(s.url,parseList("#EXTM3U\n#EXT-X-TARGETDURATION:5\nseg.ts","g",s.url).single().url)
 }
 @Test fun commasInNames(){
  assertEquals("Rock, Pop & Jazz",parseList("#EXTINF:-1,Rock, Pop & Jazz\nhttp://a.com/1","g").single().name)
  assertEquals("Имя",parseList("#EXTINF:-1 tvg-name=\"a,b\" group-title=\"News\",Имя\nhttp://a.com/1","g").single().name)
 }
 @Test fun groups(){
  assertEquals("News",parseList("#EXTINF:-1 group-title=\"News\",X\nhttp://a.com/1","g").single().group)
  assertEquals("Rock",parseList("#EXTINF:-1,X\n#EXTGRP:Rock\nhttp://a.com/1","g").single().group)
  assertEquals("g",parseList("#EXTINF:-1,X\nhttp://a.com/1","g").single().group)
 }
 @Test fun addresses(){
  assertEquals("http://a.com/my%20stream",fixUrl("http://a.com/my stream"))
  assertTrue(fixUrl("http://радио.рф/live").startsWith("http://xn--"))
  assertEquals("http://a.com/x%7Cy",fixUrl("http://a.com/x|y"))
  assertEquals("http://a.com/%D1%8D",fixUrl("http://a.com/э"))
  assertEquals("http://my_host.com:8000/a?b=1%20",fixUrl("http://my_host.com:8000/a?b=1%20"))
  assertEquals("http://u:p@a.com/1",fixUrl("HTTP://u:p@a.com/1"))
  assertEquals("http://[::1]:80/a",fixUrl("http://[::1]:80/a"))
  for(bad in listOf("","ftp://a.com","http://","просто текст","file:///data"))assertEquals(bad,"",fixUrl(bad))
  assertEquals(1,parse("ftp://a\nhttp://b.com","g").skipped)
 }
 @Test fun economyVariants(){
  assertEquals(s.low,variant(s,64,0));assertEquals(s.url,variant(s,128,0));assertEquals(s.backup,variant(s,128,2))
  assertEquals("",variant(Station("x","нет"),64,0))
  assertEquals(28800000L,traffic(64,3600))
  assertEquals(listOf(2,5,10,15,30,60,60),(0..6).map(::retrySeconds))
 }
 @Test fun qualityFollowsLimits(){
  assertEquals(256,effectiveQuality(256,false,true,0,0))
  assertEquals(64,effectiveQuality(256,true,true,0,0))
  assertEquals(32,effectiveQuality(32,true,true,0,0))
  assertEquals(128,effectiveQuality(128,false,true,79,100))
  assertEquals(32,effectiveQuality(128,false,true,80,100))
  assertEquals(128,effectiveQuality(128,false,false,99,100))
  assertEquals(1.0,hoursLeft(0,28800000,64),.001);assertEquals(0.0,hoursLeft(5,5,64),0.0)
 }
 @Test fun nextNeverLoopsOnDuplicates(){
  val l=listOf(Station("A1","1","A"),Station("X","x","A"),Station("A3","3","A"),Station("X","x","B"),Station("B2","b2","B"))
  var url="1"
  val seen=List(4){url=neighbour(l,url,"",1){false}!!.url;url}
  assertEquals(listOf("x","3","b2","1"),seen)
  assertEquals("x",neighbour(l,"b2","B",1){false}!!.url)
  assertEquals("3",neighbour(l,"1","A",-1){false}!!.url)
  assertEquals("3",neighbour(l,"1",FAVORITES,1){it.url=="3"}!!.url)
  assertNull(neighbour(emptyList(),"1","",1){false})
 }
 @Test fun search(){
  val many=(1..1000).map{Station("Станция $it","https://example.com/$it",if(it%2==0)"A" else "B")}
  assertEquals(1000,stationMatches(many,"","",false){false}.size)
  assertEquals(many.last(),stationMatches(many,"A","СТАНЦИЯ 1000",false){false}.single())
  assertTrue(stationMatches(many,"B","",true){it==many.last()}.isEmpty())
 }
 @Test fun animationOnlyOnAir(){
  assertTrue(animateWave(true,true,"В эфире  ·  ≈128 кбит/с",false))
  for(state in listOf("Пауза","Буферизация","Повторное подключение","Ожидание сети","Подключение"))assertFalse(animateWave(true,true,state,false))
  assertFalse(animateWave(false,true,"В эфире",false));assertFalse(animateWave(true,true,"В эфире",true))
  assertFalse(animateWave(true,true,"В эфире",false,false));assertFalse(animateWave(true,false,"В эфире",false))
 }
 @Test fun bitrate(){
  val m=AudioMeter()
  assertEquals("128 кбит/с",bitrateText(0,128000));assertEquals("",bitrateText(0,-1))
  for(i in 0..99)m.add(i*20000L,160)
  assertEquals(0,m.kbps());m.add(2000000,320);assertEquals(64,m.kbps())
  for(i in 101..600)m.add(i*20000L,320)
  assertEquals(128,m.kbps());m.add(0,1);assertEquals(0,m.kbps())
  assertEquals(128,steady(128,131));assertEquals(140,steady(128,140));assertEquals(0,steady(128,0));assertEquals(64,steady(0,64))
 }
 @Test fun addressAfterRedirect(){
  val list="#EXTM3U\nlive.mp3"
  assertEquals("https://b.com/radio/live.mp3",parse(list,"g","https://b.com/radio/list.m3u","https://a.com/start").stations.single().url)
  assertTrue(downgrade("https://a.com","http://a.com"))
  assertFalse(downgrade("http://a.com","https://a.com"));assertFalse(downgrade("http://a.com","http://b.com"));assertFalse(downgrade("HTTPS://a.com","https://b.com"))
 }
 @Test fun hlsWithoutExtension(){
  val raw="#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=64000\nlow/index"
  val h=parse(raw,"g","https://cdn.com/x","https://a.com/live?token=1").stations.single()
  assertEquals("https://a.com/live?token=1",h.url);assertEquals(HLS,h.type)
  assertTrue(isHls(h,h.url));assertFalse(isHls(h,"https://a.com/low.mp3"));assertFalse(isHls(s,s.url))
  assertTrue(isHls(s,"https://a.com/a.M3U8?x=1"));assertFalse(isM3u8("https://a.com/a?x=.m3u8"))
  assertEquals("",parse(raw,"g","https://a.com/a.m3u8").stations.single().type)
  assertEquals(listOf(h),parseList(exportList(listOf(h)),"другое"))
  // Повторный импорт дополняет старую запись, не теряя её правок.
  assertEquals(listOf(h.copy(name="Моё",type=HLS)),merge(listOf(h.copy(name="Моё",type="")),listOf(h)))
 }
 @Test fun sameAddressInTwoGroups(){
  val a=Station("A","http://x.com","A","http://a.com/low");val b=Station("B","http://x.com","B","http://b.com/low")
  val l=listOf(a,b)
  assertEquals(b,pick(l,b.url,"B",""));assertEquals(b,pick(l,b.url,"","B"));assertEquals(b,pick(l,b.url,"B",FAVORITES))
  assertEquals(a,pick(l,a.url,"",""));assertEquals(a,pick(l,"нет","B","B"));assertNull(pick(emptyList(),"","",""))
  val c=Station("C","http://c.com","B");val three=l+c
  val n=neighbour(three,b.url,"B",1){false}!!
  assertEquals(c,n);assertEquals(b,neighbour(three,n.url,"B",-1){false})
 }
 @Test fun editingRunningStation(){
  assertFalse(streamChanged(s,s.copy(name="Новое",group="Другая"),s.low,64))
  assertTrue(streamChanged(s,s.copy(low="https://n.com"),s.low,64))
  assertFalse(streamChanged(s,s.copy(low="https://n.com"),s.url,128))
  assertTrue(streamChanged(s,s.copy(url="https://n.com"),s.url,128))
  // Играет резервный поток, а правят другое поле.
  assertFalse(streamChanged(s,s.copy(name="Новое"),s.backup,64));assertTrue(streamChanged(s,s.copy(backup=""),s.backup,64))
 }
 @Test fun trafficByDay(){
  val t=Tally();t.add("2026-12-31",100);t.add("2027-01-01",30);t.add("2027-01-01",5);t.add("2027-01-01",0)
  assertEquals(100L,t.sum("2026-12"));assertEquals(35L,t.sum("2027-01-01"));assertEquals(35L,t.sum("2027-01"))
  assertEquals(mapOf("2026-12-31" to 100L,"2027-01-01" to 35L),t.drain());assertEquals(0L,t.sum("2027-01"));assertTrue(t.drain().isEmpty())
  assertEquals(Long.MAX_VALUE,remaining(5,0,5,0));assertEquals(20L,remaining(80,100,10,1000));assertEquals(1L,remaining(80,100,999,1000));assertEquals(0L,remaining(120,100,0,0))
 }
 @Test fun quietWidget(){
  assertEquals(quietState("Повтор через 59 с"),quietState("Повтор через 8 с"))
  assertNotEquals(quietState("Повтор через 8 с"),quietState("Ожидание сети"))
  assertEquals(2f,plateScale(280,100),0f)
  val z=plateScale(480,250);assertTrue(480*z*250*z<=240_100f&&z>1f)
 }
 @Test fun systemPlayerDoesNotRepeatTheStation(){
  assertEquals("groove" to "Волна",caption("groove","groove","Волна"))
  assertEquals("groove" to "Волна",caption(" ","groove","Волна"))
  assertEquals("Song" to "groove",caption("Song","groove","Волна"))
 }
 @Test fun reportKeepsEveryStationApart(){
  val t=UseTally()
  t.add("2026-12-29","Rock, Pop & Jazz 80",Use(bytes=1000,links=1))
  t.add("2026-12-29","Rock, Pop & Jazz 80",Use(seconds=5,dark=5,rated=5,kbits=155))
  t.add("2026-12-29","groove",Use(bytes=7))
  t.add("2026-12-30","groove",Use(bytes=9))
  t.add("2026-12-29","",Use(bytes=100))
  val day=t.of("2026-12-29")
  assertEquals(setOf("Rock, Pop & Jazz 80","groove"),day.keys)
  assertEquals(31,day.getValue("Rock, Pop & Jazz 80").kbps)
  assertEquals(day,decodeUses(encodeUses(day)))
  assertEquals(2,t.drain().size)
  assertTrue(t.of("2026-12-29").isEmpty())
 }
 @Test fun reportSurvivesBrokenLines(){
  assertTrue(decodeUses("").isEmpty())
  assertEquals(mapOf("A" to Use(1,2,3,4,5,6)),decodeUses("broken\n1 2 3 4 5 6 A\n1 x 3 4 5 6 B"))
  assertEquals(0,Use(bytes=5).kbps)
  assertEquals(mapOf("A" to Use(bytes=3)),joinUses(mapOf("A" to Use(bytes=1)),mapOf("A" to Use(bytes=2))))
 }
 @Test fun russianWordForms(){
  fun w(n:Int)=plural(n,"подключение","подключения","подключений")
  assertEquals(listOf("подключение","подключения","подключений","подключений","подключение","подключений"),listOf(1,3,5,11,21,112).map(::w))
 }
}
