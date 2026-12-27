package ru.volna.radio
import android.app.*
import android.appwidget.*
import android.content.*
import android.os.*
import android.widget.RemoteViews
import android.graphics.*
class Heart:BroadcastReceiver(){
 override fun onReceive(c:Context,i:Intent){with(c){current()?.let{val k="fav"+it.url;p.edit().putBoolean(k,!on(k)).apply();Widget.refresh(c)}}}
}
fun Context.channels():NotificationManager=getSystemService(NotificationManager::class.java).apply{
 createNotificationChannels(listOf(NotificationChannel("radio",L("Медиаплеер","Media player"),2),NotificationChannel("panel",L("Карточка эфира","Live card"),2).apply{setShowBadge(false)}))
}
fun Context.allowed()=channels().let{it.areNotificationsEnabled()&&it.getNotificationChannel("panel").importance!=0}
class Widget:AppWidgetProvider(){
 override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){ids.forEach{render(c,m,it)}}
 override fun onAppWidgetOptionsChanged(c:Context,m:AppWidgetManager,id:Int,b:Bundle){render(c,m,id)}
 companion object{
 fun ids(c:Context)=AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c,Widget::class.java))
 fun refresh(c:Context)=with(c){
 val m=AppWidgetManager.getInstance(c);ids(c).forEach{render(c,m,it)}
 val nm=channels()
 if(Live.active&&on("extra",true)&&allowed()){
 val n=Notification.Builder(c,"panel").setSmallIcon(R.drawable.status_wave).setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
 .setContentTitle(current()?.name?:L("Волна","Volna")).setContentText(L.state(Live.state)).setContentIntent(open(c)).apply{TrackArt.current(c)?.let{setLargeIcon(it)}}
 .setStyle(Notification.DecoratedCustomViewStyle()).setCustomContentView(card(c,"N",275,46))
 .setCustomBigContentView(card(c,"N",295,102)).build()
 nm.notify(782,n)
 }else nm.cancel(782)
 }
// Подложка «стекло»: градиент темы и светлая кромка. Рисуется крупнее показа, но с пределом размера, и кэшируется.
 private val plates=android.util.LruCache<String,Bitmap>(6)
 private fun glass(w:Int,h:Int,s:Style,edge:Boolean):Bitmap{
 val key="$w $h ${s.look.id} ${s.opacity} ${s.radius} $edge"
 plates.get(key)?.let{return it}
 val zoom=plateScale(w,h)
 val b=Bitmap.createBitmap((w*zoom).toInt(),(h*zoom).toInt(),Bitmap.Config.ARGB_8888)
 val alpha=s.opacity*255/100
 fun tint(c:Int)=c and 0xffffff or (alpha shl 24)
 val pen=Paint(Paint.ANTI_ALIAS_FLAG)
 pen.shader=LinearGradient(0f,0f,0f,h.toFloat(),tint(s.look.top),tint(s.look.bottom),Shader.TileMode.CLAMP)
 Canvas(b).apply{
 scale(b.width/w.toFloat(),b.height/h.toFloat())
 val r=s.radius.toFloat()
 drawRoundRect(0f,0f,w.toFloat(),h.toFloat(),r,r,pen)
 if(edge&&alpha>0){pen.shader=null;pen.style=Paint.Style.STROKE;pen.strokeWidth=1f;pen.color=s.look.edge
 drawRoundRect(.5f,.5f,w-.5f,h-.5f,r,r,pen)}
 }
 plates.put(key,b)
 return b
 }
 fun open(c:Context)=PendingIntent.getActivity(c,0,Intent(c,Main::class.java),PendingIntent.FLAG_IMMUTABLE)
 fun render(c:Context,m:AppWidgetManager,id:Int){
 val opt=m.getAppWidgetOptions(id)
 val land=c.resources.configuration.orientation==2
 val w=opt.getInt(if(land)AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,280)
 val h=opt.getInt(if(land)AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,100)
 m.updateAppWidget(id,card(c,id.toString(),w,h))
 }
 fun card(c:Context,k:String,w:Int,h:Int,demo:Boolean=false):RemoteViews=with(c){
 val art=TrackArt.current(c)
 val panel=k=="N"
 val mode=str("artMode","auto")
 val enabled=!panel&&mode!="static"&&on("eqHome",true)
 val showIcon=if(panel)art!=null&&h>=76 else w>=250||w<225
 val moving=animateWave(enabled,Live.active,Live.state,art!=null,showIcon&&!demo)
 val r=RemoteViews(packageName,if(moving)R.layout.player_wave else R.layout.player)
 val st=style(k)
 fun flag(key:String)=on(key+k,k=="N"||on(key,true))
 val accent=st.accent
 val fg=st.ink
 val size=st.font
 val active=Live.active||demo
 val s=current()
 val wide=w>=225
 val tall=h>=76
 val tm=SystemClock.elapsedRealtime()
 fun visible(id:Int,b:Boolean)=r.setViewVisibility(id,if(b)0 else 8)
 fun text(id:Int,v:String,color:Int,sz:Int){
 r.setTextViewText(id,v);r.setTextColor(id,color);r.setTextViewTextSize(id,2,sz.toFloat())
 }
 fun bind(id:Int,a:String,u:String="",scope:String?=null,entry:String=""){
 r.setOnClickPendingIntent(id,if(s==null)open(c) else PendingIntent.getForegroundService(c,31*k.hashCode()+id,Intent(c,Radio::class.java).setAction(a).putExtra("url",u).putExtra("scope",scope).putExtra("entry",entry),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
 }
 r.setOnClickPendingIntent(R.id.base,open(c))
 val width=w.coerceIn(100,480)
 val height=h.coerceIn(44,250)
 val brush=Paint(3)
 val bg=glass(width,height,st,!panel)
 r.setImageViewBitmap(R.id.back,bg)
 val seconds=if(demo)18L else Live.seconds
 val bar=Bitmap.createBitmap(320,6,Bitmap.Config.ARGB_8888)
 bar.eraseColor(fg and 0xffffff or 0x33000000)
 brush.style=Paint.Style.FILL;brush.color=accent
 Canvas(bar).drawRect(0f,0f,320f*seconds/(if(demo)30 else bufferSeconds()),6f,brush)
 r.setImageViewBitmap(R.id.progress,bar)
 visible(R.id.progress,flag("progress")&&h>=56)
 text(R.id.title,s?.name?:if(demo)"Radio Record" else L("Добавить M3U","Add an M3U"),fg,size)
 visible(R.id.title,wide&&flag("station"))
 val state=L.state(if(demo)"В эфире  ·  128 кбит/с" else Live.state)
 val rate=state.substringAfter("  ·  ","")
 text(R.id.detail,state.substringBefore("  ·  ")+(if(active)L(" · $seconds с"," · $seconds s") else ""),accent,12)
 visible(R.id.detail,wide)
 val song=listOf(rate.takeIf{flag("rate")},(if(demo)"Deep & Tech" else Live.track).takeIf{flag("details")&&it!=s?.name}).filterNot{it.isNullOrBlank()}.joinToString("  ·  ")
 text(R.id.song,song,fg,12);visible(R.id.song,tall&&wide&&(song!=""||flag("clock")))
 r.setChronometer(R.id.time,if(demo)tm-765000 else Live.since.takeIf{it>0}?:tm,null,active)
 r.setTextColor(R.id.time,accent);visible(R.id.time,wide&&tall&&active&&flag("clock"))
 if(!moving){
 if(art!=null)r.setImageViewBitmap(R.id.logo,art) else r.setImageViewResource(R.id.logo,R.drawable.wave)
 visible(R.id.logo,showIcon)
 }
 visible(R.id.prev,wide);visible(R.id.next,wide);visible(R.id.fav,w>=315||tall&&wide)
 fun button(id:Int,path:String,color:Int,desc:String,stroke:Boolean=false){
 val b=Bitmap.createBitmap(72,72,Bitmap.Config.ARGB_8888)
 brush.color=color;brush.style=if(stroke)Paint.Style.STROKE else Paint.Style.FILL;brush.strokeWidth=1.7f
 Canvas(b).apply{scale(3f,3f);drawPath(androidx.core.graphics.PathParser.createPathFromPathData(path)!!,brush)}
 r.setImageViewBitmap(id,b);r.setContentDescription(id,desc)
 }
 button(R.id.prev,"M4,4h3v16H4z M20,4L8,12l12,8z",fg,L("Предыдущая","Previous"))
 button(R.id.next,"M17,4h3v16h-3z M4,4l12,8L4,20z",fg,L("Следующая","Next"))
 button(R.id.play,if(active)"M5,4h5v16H5z M14,4h5v16h-5z" else "M5,3l15,9L5,21z",accent,if(active)L("Пауза","Pause") else L("Играть","Play"))
 button(R.id.fav,"M12,21L3,12C-2,5 6,-1 12,6C18,-1 26,5 21,12Z",accent,L("Избранное","Favorites"),!on("fav"+s?.url))
 r.setOnClickPendingIntent(R.id.fav,PendingIntent.getBroadcast(c,0,Intent(c,Heart::class.java),PendingIntent.FLAG_IMMUTABLE))
 bind(R.id.play,"toggle");bind(R.id.prev,"prev");bind(R.id.next,"next")
 val fav=if(wide&&h>=115)stations().asSequence().filter{on("fav"+it.url)}.take(3).toList() else emptyList()
 listOf(R.id.f0,R.id.f1,R.id.f2).forEachIndexed{i,v->
 visible(v,h>=115+i*30&&i<fav.size&&wide)
 fav.getOrNull(i)?.let{text(v,"♥   "+it.name,fg,13);bind(v,"select",it.url,FAVORITES,it.group)}
 }
 r
 }
 }
}
