package ru.volna.radio

import android.graphics.*
import android.graphics.drawable.Drawable

/** Пластинка вместо обложки в строгих темах. Рисуется кодом, сеть и картинки не нужны. */
class VinylDrawable:Drawable(){
 private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
 override fun draw(c:Canvas){
  val r=minOf(bounds.width(),bounds.height())/2f*.96f
  val x=bounds.exactCenterX();val y=bounds.exactCenterY()
  fun disc(k:Float,color:Int){pen.shader=null;pen.style=Paint.Style.FILL;pen.color=color;c.drawCircle(x,y,r*k,pen)}
  disc(1f,0xff0d0e10.toInt())
  // Блики: два светлых сектора друг против друга.
  pen.style=Paint.Style.FILL
  pen.shader=SweepGradient(x,y,intArrayOf(0x00ffffff,0x08ffffff,0x4dffffff,0x08ffffff,0x00ffffff,0x08ffffff,0x40ffffff,0x08ffffff,0x00ffffff),floatArrayOf(0f,.07f,.13f,.2f,.35f,.55f,.63f,.7f,1f))
  c.drawCircle(x,y,r*.98f,pen);pen.shader=null
  pen.style=Paint.Style.STROKE;pen.strokeWidth=r*.008f;pen.color=0x59000000
  var k=.44f
  while(k<.96f){c.drawCircle(x,y,r*k,pen);k+=.035f}
  disc(.38f,0xff7d8aa3.toInt());disc(.055f,0xff14161c.toInt())
 }
 override fun setAlpha(a:Int){}
 override fun setColorFilter(f:ColorFilter?){}
 @Deprecated("Deprecated in Java")
 override fun getOpacity()=PixelFormat.TRANSLUCENT
}
/** Корешок коробки диска слева от обложки. */
class CaseDrawable:Drawable(){
 private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
 override fun draw(c:Canvas){
  val b=RectF(bounds);val w=b.width();val h=b.height()
  pen.shader=LinearGradient(b.left,0f,b.right,0f,intArrayOf(0x66ffffff,0x26ffffff,0x59ffffff),null,Shader.TileMode.CLAMP);c.drawRect(b,pen);pen.shader=null
  pen.color=0x99ffffff.toInt();pen.strokeWidth=maxOf(1f,w*.07f)
  for(k in floatArrayOf(.12f,.88f))c.drawLine(b.left,b.top+h*k,b.right,b.top+h*k,pen)
  c.drawLine(b.right,b.top,b.right,b.bottom,pen)
 }
 override fun setAlpha(a:Int){}
 override fun setColorFilter(f:ColorFilter?){}
 @Deprecated("Deprecated in Java")
 override fun getOpacity()=PixelFormat.TRANSLUCENT
}
