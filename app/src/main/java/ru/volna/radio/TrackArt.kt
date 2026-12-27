package ru.volna.radio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.SettableFuture
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

// Same process as the player, widgets and media session. Only small decoded images survive.
object TrackArt {
 private const val MAX=256*1024
 private val worker=Executors.newSingleThreadExecutor()
 private val main=Handler(Looper.getMainLooper())
 private val cache=object:android.util.LruCache<String,Bitmap>(16){}
 private var pending:ListenableFuture<Bitmap>?=null
 private var key=""
 @Volatile var image:Bitmap?=null
  private set
 @Volatile var revision=0L
  private set
 private val missing get()=Futures.immediateFailedFuture<Bitmap>(IllegalStateException("Нет обложки"))
 fun enabled(c:Context)=c.str("artMode","auto")=="auto"&&c.str("artTraffic","embedded")!="off"
 fun current(c:Context)=if(enabled(c)&&Live.active)image else null
 @Synchronized fun clear(){key="";pending=null;image=null;revision++}
 private fun decode(data:ByteArray):Bitmap?{
  if(data.isEmpty()||data.size>MAX)return null
  val o=BitmapFactory.Options().apply{inJustDecodeBounds=true}
  BitmapFactory.decodeByteArray(data,0,data.size,o)
  if(o.outWidth !in 1..8192||o.outHeight !in 1..8192)return null
  o.inSampleSize=1
  while(maxOf(o.outWidth,o.outHeight)/o.inSampleSize>512)o.inSampleSize*=2
  o.inJustDecodeBounds=false
  val b=BitmapFactory.decodeByteArray(data,0,data.size,o)?:return null
  val scale=minOf(1f,192f/maxOf(b.width,b.height))
  return Bitmap.createScaledBitmap(b,(b.width*scale).toInt().coerceAtLeast(1),(b.height*scale).toInt().coerceAtLeast(1),true)
 }
 private fun networkAllowed(c:Context)=enabled(c)&&c.str("artTraffic","embedded")=="network"&&!c.on("sat")&&c.online()&&!c.limit()
 private fun download(c:Context,u:String,alive:()->Boolean):ByteArray?{
  if(!alive()||!networkAllowed(c)||!valid(u))return null
  val connection=URL(u).openConnection() as HttpURLConnection
  try{
   connection.instanceFollowRedirects=false;connection.connectTimeout=4000;connection.readTimeout=4000
   if(connection.responseCode!=200||connection.contentLengthLong>MAX)return null
   val out=java.io.ByteArrayOutputStream()
   connection.inputStream.use{input->
    val buf=ByteArray(8192)
    while(true){
     // Эфир остановлен или песня сменилась: дочитывать картинку незачем.
     if(!alive()||!networkAllowed(c))return null
     val n=input.read(buf,0,minOf(buf.size,MAX+1-out.size()).toLong().coerceAtMost(c.left().coerceAtLeast(1)).toInt())
     if(n<0)break
     c.count(n.toLong())
     if(out.size()+n>MAX)return null
     out.write(buf,0,n)
    }
   }
   return out.toByteArray()
  } finally {connection.disconnect();Traffic.flush(c)}
 }
 @Synchronized fun request(owner:Context,m:MediaMetadata):ListenableFuture<Bitmap>{
  val c=owner.applicationContext
  if(!Live.active)return missing
  val title=m.title?.toString().orEmpty()
  val track=title.isNotBlank()&&title!=c.current()?.name
  val data=m.artworkData?.takeIf{it.size in 1..MAX}
  val url=m.artworkUri?.toString()?.takeIf{valid(it)}
  val next=listOf(c.str("url"),title,m.artist?.toString().orEmpty(),data?.contentHashCode().toString(),url.orEmpty(),c.str("artMode","auto"),c.str("artTraffic","embedded"),c.on("sat").toString()).joinToString("\u0001")
  if(next==key)return pending?:missing
  clear();key=next
  if(!enabled(c)||!track||(data==null&&url==null))return missing
  val future=SettableFuture.create<Bitmap>();pending=future
  fun alive()=synchronized(this){key==next&&pending===future}
  worker.execute{
   if(!alive()){future.setException(IllegalStateException("Композиция изменилась"));return@execute}
   val result=runCatching{
    cache.get(next)?: (data?.let(::decode)?:url?.let{download(c,it,::alive)}?.let(::decode))?.also{cache.put(next,it)}
   }.getOrNull()
   main.post{
    synchronized(this){
     if(key!=next||pending!==future||!enabled(c)||!Live.active){future.setException(IllegalStateException("Композиция изменилась"));return@post}
     image=result;revision++
     if(result!=null)future.set(result) else future.setException(IllegalStateException("Обложка недоступна"))
     Widget.refresh(c)
    }
   }
  }
  return future
 }
 fun loader(c:Context)=object:BitmapLoader{
  override fun supportsMimeType(mimeType:String)=mimeType.startsWith("image/")
  override fun decodeBitmap(data:ByteArray):ListenableFuture<Bitmap> = missing
  override fun loadBitmap(uri:Uri):ListenableFuture<Bitmap> = missing
  override fun loadBitmapFromMetadata(metadata:MediaMetadata):ListenableFuture<Bitmap>?=request(c,metadata)
 }
}
