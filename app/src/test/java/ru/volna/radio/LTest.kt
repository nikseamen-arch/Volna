package ru.volna.radio
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class LTest{
 @After fun back(){L.en=false}
 @Test fun followsThePhoneUnlessChosen(){
  L.choose("auto","ru");assertFalse(L.en)
  L.choose("auto","de");assertTrue(L.en)
  L.choose("ru","en");assertFalse(L.en)
  L.choose("en","ru");assertTrue(L.en)
 }
 @Test fun statesAreTranslatedForShowOnly(){
  val live="В эфире  ·  ≈128 кбит/с"
  assertEquals(live,L.state(live))
  L.en=true
  assertEquals("Live  ·  ≈128 kbps",L.state(live))
  assertEquals("Retry in 59 s",L.state("Повтор через 59 с"))
  assertEquals("Reconnecting",L.state("Повторное подключение"))
  assertTrue(animateWave(true,true,live,false))
 }
 /** Каждое состояние, которое пишет Radio.kt, должно переводиться. */
 @Test fun noStateIsForgotten(){
  L.en=true
  val source=java.io.File("src/main/java/ru/volna/radio/Radio.kt").readText()
  val said=Regex("(?:publish|halt|hold)\\(\"([^\"]+)\"\\)").findAll(source).map{it.groupValues[1]}.toSet()
  assertTrue(said.size>5)
  for(t in said)assertFalse(t,L.state(t).any{it in 'А'..'я'})
 }
}
