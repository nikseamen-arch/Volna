package ru.volna.radio
import android.app.*
import android.content.*
import android.net.*
import android.net.wifi.WifiManager
import android.os.*
import androidx.media3.common.*
import androidx.media3.datasource.*
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.*

class Radio:MediaSessionService(){
 private val h=Handler(Looper.getMainLooper())
 private lateinit var ex:ExoPlayer
 private lateinit var session:MediaSession
 private val meter=AudioMeter()
 private var wanted=false
 private var attempts=0
 private var retry=0L
 private var sleep=0L
 private var stable=0
 private var status=""
 private var track=""
 private var pending=false
 private var runningUrl=""
 private var running:Station?=null
 /** Название станции, которой сейчас достаются байты. Читается из потока загрузки. */
 @Volatile private var payer=""
 private var ticked=0L
 private var runningQuality=0
 private var sinceUrl=""
 private var outage=0L
 private val cm by lazy{getSystemService(ConnectivityManager::class.java)}
 private val power by lazy{getSystemService(PowerManager::class.java)}
 // Во время обрыва ExoPlayer отпускает свои блокировки, и телефон засыпает, не дождавшись повтора.
 private val wake by lazy{power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"volna:reconnect").apply{setReferenceCounted(false)}}
 @Suppress("DEPRECATION")
 private val wifi by lazy{(applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"volna:reconnect").apply{setReferenceCounted(false)}}
 private val network=object:ConnectivityManager.NetworkCallback(){
  override fun onAvailable(n:Network){h.post{if(wanted&&retry>0&&online())startStream()}}
 }
 private val exhausted=Runnable{if(wanted&&limit())halt("Лимит трафика")}
 /** Проверяет остаток перед каждым соединением и чтением, поэтому быстрый буфер или сегмент HLS не проскакивает лимит. */
 private inner class Guard(private val d:DataSource):DataSource{
  private fun check(){if(limit()){h.removeCallbacks(exhausted);h.post(exhausted);throw java.io.IOException("Лимит трафика")}}
  override fun addTransferListener(l:TransferListener)=d.addTransferListener(l)
  override fun open(s:DataSpec):Long{check();return d.open(s)}
  override fun read(b:ByteArray,o:Int,n:Int):Int{check();return d.read(b,o,n)}
  override fun getUri():Uri?=d.uri
  override fun getResponseHeaders():Map<String,List<String>> =d.responseHeaders
  override fun close()=d.close()
 }
 private val begin=Runnable{pending=false;if(wanted)startStream()}

 override fun onCreate(){
  super.onCreate()
  channels()
  setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).setChannelId("radio").setNotificationId(781).build())
  // Спутниковый канал отвечает медленно, а многие станции переадресуют с http на https.
  val source=DefaultHttpDataSource.Factory().setUserAgent("Volna/$version").setAllowCrossProtocolRedirects(true)
   .setConnectTimeoutMs(15000).setReadTimeoutMs(20000).setTransferListener(object:TransferListener{
    override fun onTransferInitializing(s:DataSource,d:DataSpec,n:Boolean){}
    override fun onTransferStart(s:DataSource,d:DataSpec,n:Boolean){}
    override fun onTransferEnd(s:DataSource,d:DataSpec,n:Boolean){}
    override fun onBytesTransferred(s:DataSource,d:DataSpec,n:Boolean,b:Int){if(n){count(b.toLong());Usage.add(payer,Use(bytes=b.toLong()))}}
   })
  val duration=bufferSeconds()*1000
  val delay=if(on("reserve"))duration-1000 else 2000
  val load=DefaultLoadControl.Builder().setBufferDurationsMs(duration,duration,delay,minOf(delay,if(on("sat"))10000 else 5000)).setPrioritizeTimeOverSizeThresholds(true).build()
  ex=ExoPlayer.Builder(this,MeterFactory(this,meter)).setLoadControl(load).setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory{Guard(source.createDataSource())})).setAudioAttributes(AudioAttributes.DEFAULT,true).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
  ex.addListener(object:Player.Listener{
   override fun onPlayerError(error:PlaybackException){lost()}
   override fun onPlaybackStateChanged(state:Int){if(state==Player.STATE_ENDED)lost()}
   override fun onMediaMetadataChanged(m:MediaMetadata){track=m.title?.toString().orEmpty();if(wanted)TrackArt.request(this@Radio,m)}
   override fun onPlayWhenReadyChanged(ready:Boolean,reason:Int){
    // Звук забрало другое приложение или отключили наушники: закрываем поток, чтобы не тратить трафик.
    if(!ready&&wanted&&(reason==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY||reason==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS))halt()
   }
  })
  val controls=object:ForwardingPlayer(ex){
   override fun play(){if(!wanted)startStream() else ex.play()}
   override fun pause(){halt()}
   override fun stop(){halt()}
   override fun setPlayWhenReady(v:Boolean){if(v)play() else pause()}
   override fun seekToNext(){step(1)}
   override fun seekToPrevious(){step(-1)}
   override fun seekToNextMediaItem(){step(1)}
   override fun seekToPreviousMediaItem(){step(-1)}
   // Пока песня неизвестна, вместо повтора станции стоит название программы.
   override fun getMediaMetadata():MediaMetadata{
    val m=super.getMediaMetadata();val name=ex.currentMediaItem?.mediaMetadata?.title?.toString()?:return m
    val (title,artist)=caption(m.title?.toString().orEmpty(),name,L("Волна","Volna"))
    return m.buildUpon().setTitle(title).setArtist(artist).build()
   }
   override fun getAvailableCommands()=super.getAvailableCommands().buildUpon().addAll(Player.COMMAND_SEEK_TO_NEXT,Player.COMMAND_SEEK_TO_PREVIOUS,Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM).build()
   override fun isCommandAvailable(c:Int)=availableCommands.contains(c)
  }
  session=MediaSession.Builder(this,controls).setBitmapLoader(TrackArt.loader(this)).setSessionActivity(Widget.open(this)).build()
  // Эфир запускают командой, а не контроллером Media3. Без этой строки служба не знает о сессии и не показывает системный плеер.
  addSession(session)
  cm.registerDefaultNetworkCallback(network)
  h.post(tick)
 }
 override fun onGetSession(c:MediaSession.ControllerInfo)=session

 private fun note(text:String):Notification=Notification.Builder(this,"radio").setSmallIcon(R.drawable.status_wave)
  .setContentTitle(current()?.name?:L("Волна","Volna")).setContentText(L.state(text)).setContentIntent(Widget.open(this)).setOnlyAlertOnce(true).setOngoing(true)
  .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource("android",android.R.drawable.ic_media_pause),L("Остановить","Stop"),
   PendingIntent.getForegroundService(this,7,Intent(this,Radio::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)).build())
  // Та же сессия, чтобы системный плеер не пропадал при смене станции и повторном подключении.
  .setStyle(Notification.MediaStyle().setMediaSession(session.platformToken).setShowActionsInCompactView(0))
  .setVisibility(Notification.VISIBILITY_PUBLIC).build()
 private fun hold(text:String){startForeground(781,note(text))}
 // Пока плеер остановлен между попытками, Media3 снимает сервис с переднего плана. Держим его сами.
 override fun onUpdateNotification(session:MediaSession,startInForegroundRequired:Boolean){
  if(wanted&&(ex.playbackState==Player.STATE_IDLE||ex.playbackState==Player.STATE_ENDED))hold(Live.state.substringBefore("  ·  "))
  else super.onUpdateNotification(session,startInForegroundRequired)
 }
 override fun onTaskRemoved(rootIntent:Intent?){if(!wanted)super.onTaskRemoved(rootIntent)}

 override fun onStartCommand(i:Intent?,f:Int,id:Int):Int{
  if(i?.action !in listOf("toggle","select","prev","next","sleep","stop","reload"))return super.onStartCommand(i,f,id)
  if(!wanted)hold("Подключение")
  when(i?.action){
   "sleep"->{armSleep();if(!wanted)halt()}
   "stop"->halt()
   "reload"->reload()
   "prev"->step(-1)
   "next"->step(1)
   "select"->{
    val e=p.edit().putString("url",i.getStringExtra("url")).putString("entry",i.getStringExtra("entry").orEmpty())
    i.getStringExtra("scope")?.let{e.putString("scope",it)}
    e.apply();attempts=0;startStream()
   }
   else->if(wanted)halt() else startStream()
  }
  return START_NOT_STICKY
 }
 private fun armSleep(){
  val m=if(Live.once>=0)Live.once else num("timer")
  sleep=if(m==0)0 else SystemClock.elapsedRealtime()+m*60000L
  Live.sleepAt=sleep
 }
 private fun engage(){
  if(wanted)return
  hold("Подключение");wanted=true;armSleep()
 }
 private fun step(n:Int){
  val s=neighbour(stations(),str("url").ifEmpty{current()?.url.orEmpty()},str("scope"),n){favorite(it)}?:return halt()
  p.edit().putString("url",s.url).putString("entry",s.group).apply()
  if(limit())return halt("Лимит трафика")
  // Быстрое перелистывание не открывает поток каждой промежуточной станции.
  engage();attempts=0;retry=0;stable=0;track="";pending=true
  TrackArt.clear();meter.clear();ex.stop();publish("Подключение")
  h.removeCallbacks(begin);h.postDelayed(begin,600)
 }
 /** Правка играющей станции: заново открываем эфир, только если изменился сам поток. */
 private fun reload(){
  if(!wanted)return halt()
  val s=current()?:return halt()
  val old=running
  // При ожидании сети или повтора новый адрес возьмёт следующая попытка.
  if(pending||retry>0||old==null){attempts=0;return}
  if(streamChanged(old,s,runningUrl,runningQuality)){attempts=0;startStream()} else running=s
 }
 private fun startStream(){
  val s=current()?:return halt()
  if(limit())return halt("Лимит трафика")
  engage()
  h.removeCallbacks(begin);pending=false
  if(sinceUrl!=s.url){sinceUrl=s.url;Live.since=SystemClock.elapsedRealtime()}
  TrackArt.clear();meter.clear();retry=0;stable=0;track=""
  ex.stop()
  if(!online()){retry=1;stayAwake();publish("Ожидание сети");return}
  val q=quality()
  val u=variant(s,q,attempts)
  if(u.isEmpty())return halt("Поток недоступен")
  runningUrl=u;runningQuality=q;running=s
  payer=s.name;Usage.add(payer,Use(links=1))
  ex.trackSelectionParameters=ex.trackSelectionParameters.buildUpon().setMaxAudioBitrate(q*1000).setForceLowestBitrate(q<=32).build()
  val item=MediaItem.Builder().setUri(u).setMediaMetadata(MediaMetadata.Builder().setArtist(s.name).setTitle(s.name).build())
  if(isHls(s,u))item.setMimeType(MimeTypes.APPLICATION_M3U8)
  ex.setMediaItem(item.build());ex.prepare();ex.play();publish("Подключение")
 }
 private fun stayAwake(){
  val now=SystemClock.elapsedRealtime()
  if(outage==0L)outage=now
  // Не дольше десяти минут на один обрыв, иначе ожидание сети посадит батарею.
  val left=600_000L-(now-outage)
  if(left>0){wake.acquire(left+5000);if(!wifi.isHeld)wifi.acquire()} else rest()
 }
 private fun rest(){if(wake.isHeld)wake.release();if(wifi.isHeld)wifi.release()}
 private fun lost(){
  if(!wanted||retry>0)return
  if(limit())return halt("Лимит трафика")
  if(!on("auto",true))return halt("Поток недоступен")
  retry=SystemClock.elapsedRealtime()+retrySeconds(attempts++)*1000
  stayAwake()
  publish("Повторное подключение")
  runCatching{hold("Повторное подключение")}
 }
 private fun halt(msg:String="Пауза"){
  wanted=false;pending=false;h.removeCallbacks(begin);TrackArt.clear();retry=0;sleep=0;attempts=0;outage=0;sinceUrl="";running=null
  Live.sleepAt=0;Live.once=-1
  ex.pause();ex.stop();rest()
  Traffic.flush(this)
  publish(msg);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
 }
 private fun publish(t:String){
  val b=(ex.totalBufferedDuration/1000).coerceAtLeast(0)
  val playing=wanted&&ex.isPlaying
  Live.rate=if(playing)steady(Live.rate,meter.kbps()) else 0
  val rate=if(playing)bitrateText(Live.rate,ex.audioFormat?.averageBitrate?:0) else ""
  Live.active=wanted;Live.track=track;Live.seconds=b
  Live.state=t+(if(rate.isNotEmpty())"  ·  $rate" else "")
  // При погашенном экране виджет обновляется только при смене станции, песни или состояния.
  val screen=power.isInteractive
  val key="${if(screen)t else quietState(t)}$track$wanted${str("url")}"+if(screen)"$rate${b/5}" else ""
  if(status!=key){status=key;Widget.refresh(this)}
 }
 private val tick=object:Runnable{
  override fun run(){
   val now=SystemClock.elapsedRealtime()
   // Не больше пяти секунд за раз: после сна телефона отсчёт не должен прыгнуть.
   val passed=((now-ticked)/1000).coerceIn(0,5)
   if(passed>0){
    if(ticked>0&&wanted&&ex.isPlaying)Usage.add(payer,Use(seconds=passed,dark=if(power.isInteractive)0 else passed,
     rated=if(Live.rate>0)passed else 0,kbits=Live.rate*passed))
    // Остаток секунды переходит в следующий отсчёт.
    ticked=if(now-ticked<6000)ticked+passed*1000 else now
   }
   if(outage!=0L&&now-outage>600_000L)rest()
   if(wanted)TrackArt.request(this@Radio,ex.mediaMetadata)
   if(wanted&&!pending)when{
    limit()->halt("Лимит трафика")
    sleep>0&&now>=sleep->halt("Таймер сна")
    on("wifi")&&!online()&&cm.activeNetwork!=null->{if(retry==0L){ex.stop();retry=1};publish("Ожидание Wi-Fi")}
    retry>0&&now>=retry&&online()->startStream()
    retry>0->publish(if(online())"Повтор через ${(retry-now)/1000+1} с" else "Ожидание сети")
    quality()!=runningQuality->current()?.let{s->
     // Переподключаемся, только если для нового качества действительно есть другой поток.
     val q=quality();if(isHls(s,runningUrl)||variant(s,q,0)!=variant(s,runningQuality,0)){attempts=0;startStream()} else{runningQuality=q}
    }
    ex.isPlaying->{if(++stable>10){attempts=0;if(outage!=0L){outage=0;rest()}};publish("В эфире")}
    ex.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE->publish("Приостановлено")
    else->publish("Буферизация")
   }
   h.postDelayed(this,if(wanted)1000 else 5000)
  }
 }
 override fun onDestroy(){
  cm.unregisterNetworkCallback(network);h.removeCallbacksAndMessages(null)
  Traffic.flush(this);TrackArt.clear();rest()
  if(wanted){wanted=false;publish("Пауза")}
  session.release();ex.release();super.onDestroy()
 }
}
