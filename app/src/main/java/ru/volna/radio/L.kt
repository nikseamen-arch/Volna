package ru.volna.radio

/** Язык программы. Исходный — русский; английская строка стоит рядом с русской. */
object L{
 @Volatile var en=false
 operator fun invoke(ru:String,english:String)=if(en)english else ru

 /** [setting] — auto, ru или en; [system] — код языка телефона. */
 fun choose(setting:String,system:String){en=setting=="en"||setting!="ru"&&system!="ru"}

 /** Состояние эфира хранится по-русски: по нему решают, двигать ли эквалайзер. Переводится только при показе. */
 fun state(text:String):String{
  if(!en)return text
  var t=text
  for((ru,english) in states)t=t.replace(ru,english)
  return repeat.replace(t,"Retry in $1 s")
 }
 private val repeat=Regex("Повтор через (\\d+) с")
 private val states=listOf(
  "Повторное подключение" to "Reconnecting","Подключение" to "Connecting","Лимит трафика" to "Data limit reached",
  "Поток недоступен" to "Stream unavailable","Ожидание сети" to "Waiting for network","Ожидание Wi-Fi" to "Waiting for Wi-Fi",
  "Таймер сна" to "Sleep timer","В эфире" to "Live","Приостановлено" to "Suspended","Буферизация" to "Buffering",
  "Пауза" to "Paused","кбит/с" to "kbps"
 )
}
