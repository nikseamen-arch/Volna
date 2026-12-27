package ru.volna.radio
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class BackupTest{
 private val list=listOf(Station("A, «1»","https://a.com/1","Джаз","https://a.com/low","",""),Station("B","http://b.com/live?t=1","Рок",type=HLS))
 private fun copy(items:String)="""{"app":"volna","format":1,"items":$items}"""
 private fun rejected(raw:String)=assertTrue(raw.take(200),runCatching{checkBackup(raw)}.isFailure)

 @Test fun fullCycle(){
  val all=mapOf("list" to encodeStations(list),"sat" to true,"limit" to 500,"favhttps://a.com/1" to true,"accent" to -16711936,"stamp" to 5L,"ver" to 8,"asked" to true)
  val r=checkBackup(makeBackup(all))
  assertEquals(list,r.stations)
  assertEquals(all-setOf("ver","asked"),r.values)
 }
 @Test fun cleanInstallHasList(){
  val r=checkBackup(makeBackup(mapOf("ver" to 8)))
  assertTrue(r.stations.isEmpty());assertEquals("[]",r.values["list"])
 }
 @Test fun oldStationsWithoutType(){
  assertEquals(listOf(Station("A","http://a.com","g")),decodeStations("""[["A","http://a.com","g","","",""]]"""))
  assertEquals(listOf(Station("A","http://a.com","g")),checkBackup(copy("""{"list":["s","[[\"A\",\"http://a.com\",\"g\",\"\",\"\",\"\"]]"]}""")).stations)
 }
 @Test fun damagedCopies(){
  rejected("не json");rejected("{}");rejected(copy("{}"))
  rejected("""{"app":"другое","format":1,"items":{"list":["s","[]"]}}""")
  // Неизвестный тег раньше молча стирал весь список.
  rejected(copy("""{"list":["x","[]"]}"""));rejected(copy("""{"list":["s","мусор"]}"""))
  rejected(copy("""{"list":["s","[[\"A\",\"ftp://a\",\"g\"]]"]}"""))
  rejected(copy("""{"list":["s","[[\"A\",\"http://a.com\",\"g\",\"file:///x\"]]"]}"""))
  for(bad in listOf(""""limit":["s","500"]""",""""limit":["i",-1]""",""""limitDay":["i","5"]""",""""limit":["b",true]""",""""wifi":["i",1]""",""""wifi":["b","true"]""",""""theme":["i",1]""",""""sat":["b"]""",""""favhttp://a.com":["i",1]"""))
   rejected(copy("""{"list":["s","[]"],$bad}"""))
 }
 @Test fun manyStations(){
  val many=(0 until 65000).map{Station("Station","https://example.org/$it","Radio")}
  val raw=makeBackup(mapOf("list" to encodeStations(many)))
  assertTrue(raw.length>4*1024*1024&&raw.toByteArray().size<MAX_BACKUP)
  assertEquals(65000,checkBackup(raw).stations.size)
 }
}
