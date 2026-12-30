package ru.volna.radio
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import androidx.core.graphics.ColorUtils

/**
 * Стекло окна программы, как в лаунчере: opacity — плотность карточек, blur — размытие обоев (dp),
 * dark и bright — затемнение тёмных и светлых обоев (%), ground — самый светлый фон под текстом, по нему считается контраст.
 */
class Glass(val opacity:Int,val blur:Int,val dark:Int,val bright:Int,val ground:Int)

/** Одна тема описывает окно программы и виджет: top/bottom — «стекло» виджета, edge — светлая кромка. */
class Look(
 val id:String,private val ru:String,private val english:String,val light:Boolean,
 val bg:Int,val card:Int,val line:Int,val selected:Int,val raised:Int,
 val text:Int,val muted:Int,val top:Int,val bottom:Int,val edge:Int,val opacity:Int,val glass:Glass?=null,
 /** Строгая компоновка с рамкой и нумерованным списком: плотность стекла шапки и нижней панели, %. 0 — обычная. */
 val frame:Int=0
){
 val pro get()=frame>0
 val title get()=L(ru,english)
 /** Фон, на котором должен читаться текст. */
 val ground get()=glass?.ground?:card
}
private fun hex(s:String)=Color.parseColor(s)
val LOOKS=listOf(
 Look("graphite","Graphite Glass · графитовое стекло","Graphite Glass",false,hex("#0B0C0F"),hex("#191B20"),0x1affffff,hex("#1F3354"),hex("#24272C"),Color.WHITE,hex("#B8BAC2"),hex("#2B2D32"),hex("#191B20"),0x26ffffff,82,
  Glass(82,18,45,60,hex("#2A2C31"))),
 Look("smoked","Smoke Glass · дымчатое стекло","Smoke Glass",false,hex("#14161C"),hex("#393B42"),0x26ffffff,hex("#3C5377"),hex("#464A51"),Color.WHITE,hex("#D8D9DE"),hex("#5D5E64"),hex("#393B42"),0x40ffffff,60,
  Glass(60,30,25,52,hex("#585B62"))),
 Look("graphitepro","Graphite Pro · строгий графит","Graphite Pro",false,hex("#0C0F17"),hex("#1B1C1F"),0x26ffffff,hex("#3E3F43"),hex("#2A2C31"),Color.WHITE,hex("#C6C8CF"),hex("#2B2F3D"),hex("#1B1C1F"),0x80ffffff.toInt(),86,
  Glass(95,8,50,64,hex("#3A3D47")),45),
 Look("smokepro","Smoke Pro · строгая дымка","Smoke Pro",false,hex("#12161F"),hex("#1D1E21"),0x2effffff,hex("#434448"),hex("#33363D"),Color.WHITE,hex("#DADCE2"),hex("#56606F"),hex("#2A2D34"),0x99ffffff.toInt(),64,
  Glass(92,8,22,58,hex("#5C6472")),36),
 Look("frost","Light Frost · светлый иней","Light Frost",true,hex("#DFE2E6"),hex("#F4F5F7"),hex("#D6DADE"),hex("#D3E2F8"),Color.WHITE,hex("#14161A"),hex("#4A515B"),hex("#F6F7F9"),hex("#D0D4DA"),0xbfffffff.toInt(),91),
 Look("navy","Тёмно-синяя · как раньше","Dark blue",false,hex("#060A12"),hex("#141F31"),hex("#25344B"),hex("#1D3A66"),hex("#1F2E47"),Color.WHITE,hex("#A5B6CB"),hex("#203144"),hex("#0E1828"),0x44ffffff,82)
)
const val SYSTEM_ACCENT=1
private const val BLUE=0xff3987ff.toInt()

fun Context.night()=resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
fun Context.look(id:String):Look=(if(id=="auto")(if(night())"graphite" else "frost") else id).let{v->LOOKS.find{it.id==v}?:LOOKS[0]}
fun Context.appLook()=look(str("theme","graphite"))

/** Акцент для заливок: выбранный цвет либо цвет обоев (Android 12 и новее). */
fun Context.accent(raw:Int):Int=when{
 raw==0->BLUE
 raw==SYSTEM_ACCENT->if(Build.VERSION.SDK_INT>=31)getColor(android.R.color.system_accent1_400) else BLUE
 else->raw or 0xff000000.toInt()
}
/** Тот же цвет, но читаемый как текст: затемняется или осветляется до контраста 4,5:1. */
fun readable(color:Int,ground:Int):Int{
 var c=color
 val target=if(ColorUtils.calculateLuminance(ground)>.4)Color.BLACK else Color.WHITE
 repeat(12){
  if(ColorUtils.calculateContrast(c,ground)>=4.5)return c
  c=ColorUtils.blendARGB(c,target,.12f)
 }
 return c
}
fun faded(c:Int,percent:Int)=ColorUtils.setAlphaComponent(c,percent.coerceIn(0,100)*255/100)
fun onAccent(c:Int)=if(ColorUtils.calculateLuminance(c)>.42)0xff10151c.toInt() else Color.WHITE

/** Готовое оформление виджета k: "" — общее, номер — отдельный виджет, "N" — карточка в шторке. */
class Style(val look:Look,val accent:Int,val ink:Int,val opacity:Int,val radius:Int,val font:Int)
fun Context.themeId(k:String)=when{
 k=="N"->str("wthemeN","graphite")
 else->str("wtheme$k",str("wtheme","app"))
}
fun Context.style(k:String):Style{
 val id=themeId(k)
 val look=if(id=="app")appLook() else look(id)
 fun value(key:String,d:Int,themed:Boolean):Int=when{
  p.contains(key+k)->num(key+k,d)
  k=="N"||themed&&p.contains("wtheme$k")->d
  else->num(key,d)
 }
 return Style(look,readable(accent(value("accent",0,false)),look.glass?.ground?:look.bottom),value("ink",look.text,true),value("opacity",look.opacity,true).coerceIn(0,100),
  value("radius",20,false).coerceIn(0,40),value("font",16,false).coerceIn(11,22))
}
