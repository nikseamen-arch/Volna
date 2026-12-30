package ru.volna.radio

import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.sin

// Повторяет drawable/wave.xml (сетка 64x64), но полоски двигаются во время эфира.
// plain — только полоски без синей подложки: кнопка эквалайзера в строгих темах.
class EqualizerDrawable(private val plain:Boolean=false):Drawable(),Animatable{
 private val halves=floatArrayOf(2f,8f,18f,6f,13f,8f,2f)
 private val back=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0xff3968ef.toInt()}
 private val bar=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.WHITE;strokeWidth=4f;strokeCap=Paint.Cap.ROUND}
 private var phase=0f
 var playing=false
  set(v){if(field!=v){field=v;sync();invalidateSelf()}}
 private val anim=ValueAnimator.ofFloat(0f,(Math.PI).toFloat()).apply{
  duration=960;repeatCount=ValueAnimator.INFINITE;interpolator=LinearInterpolator()
  addUpdateListener{phase=it.animatedValue as Float;invalidateSelf()}
 }
 private fun sync(){if(playing&&isVisible)start() else stop()}
 override fun start(){if(!anim.isStarted)anim.start()}
 override fun stop(){anim.cancel()}
 override fun isRunning()=anim.isRunning
 override fun setVisible(visible:Boolean,restart:Boolean):Boolean{
  val changed=super.setVisible(visible,restart);sync();return changed
 }
 override fun draw(c:Canvas){
  c.save()
  c.translate(bounds.left.toFloat(),bounds.top.toFloat())
  c.scale(bounds.width()/64f,bounds.height()/64f)
  if(!plain)c.drawRoundRect(0f,0f,64f,64f,16f,16f,back)
  if(plain){
   for(i in 0..4){
    val h=if(playing)10f+38f*abs(sin(phase+i*1.3f)) else floatArrayOf(18f,32f,44f,26f,38f)[i]
    c.drawLine(8f+i*12f,56f,8f+i*12f,56f-h,bar)
   }
   c.restore();return
  }
  halves.forEachIndexed{i,still->
   val half=if(playing)4f+14f*abs(sin(phase+i*1.3f)) else still
   val x=10f+i*7f
   c.drawLine(x,32f-half,x,32f+half,bar)
  }
  c.restore()
 }
 override fun getIntrinsicWidth()=if(plain)96 else -1
 override fun getIntrinsicHeight()=if(plain)96 else -1
 override fun setAlpha(a:Int){back.alpha=a;bar.alpha=a}
 override fun setColorFilter(f:ColorFilter?){back.colorFilter=f;bar.colorFilter=f}
 @Deprecated("Deprecated in Java")
 override fun getOpacity()=PixelFormat.TRANSLUCENT
}
