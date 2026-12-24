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
}
