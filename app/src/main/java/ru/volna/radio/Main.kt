package ru.volna.radio
import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.text.TextUtils
import android.view.*
import android.widget.*
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

private const val MAX_LIST=4*1024*1024
class Main:Activity(){
 // Состояние экрана. Переживает разворот Fold и пересоздание окна.
 private var settings=false
 private var page=""
 private var group=""
 private var query=""
 private var fav=false
 private var wid=""
 private var notice=false

 private lateinit var look:Look
 private var accent=0
 private var tint=0
 private lateinit var col:LinearLayout
 private var scroll:ScrollView?=null
 private var resumed=false
 private val handler=Handler(Looper.getMainLooper())
 private val refresh=object:Runnable{override fun run(){if(!settings)playerState();handler.postDelayed(this,1000)}}

 // ---------- Жизненный цикл ----------
 override fun onCreate(b:Bundle?){
  glassy=appLook().glass!=null
  if(glassy)setTheme(R.style.Glass)
  super.onCreate(b);channels()
  if(!on("asked")&&Build.VERSION.SDK_INT>=33)permission()
  b?.let{
   settings=it.getBoolean("settings");page=it.getString("page","");group=it.getString("group","")
   query=it.getString("query","");fav=it.getBoolean("fav");wid=it.getString("wid","");notice=it.getBoolean("notice")
  }
  show()
 }
 override fun onSaveInstanceState(b:Bundle){
  super.onSaveInstanceState(b)
  b.putBoolean("settings",settings);b.putString("page",page);b.putString("group",group)
  b.putString("query",query);b.putBoolean("fav",fav);b.putString("wid",wid);b.putBoolean("notice",notice)
 }
 override fun onConfigurationChanged(c:Configuration){super.onConfigurationChanged(c);show(true)}
 override fun onResume(){super.onResume();resumed=true;handler.removeCallbacks(refresh);handler.post(refresh);if(settings)update() else if(look.glass!=null&&veil!=veilColor())show(true)}
 override fun onPause(){resumed=false;stopWave();handler.removeCallbacks(refresh);super.onPause()}
 @Deprecated("Deprecated in Java")
 override fun onBackPressed(){
  when{
   settings&&page.isNotEmpty()->{page=if(page=="use")"net" else "";show()}
   settings->{settings=false;show()}
   query.isNotEmpty()||fav||group.isNotEmpty()->{query="";fav=false;group="";show()}
   else->@Suppress("DEPRECATION") super.onBackPressed()
  }
 }
 private fun open(p:String){settings=true;page=p;show()}

 // ---------- Элементы ----------
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private fun box(color:Int,r:Int)=GradientDrawable().apply{
  val g=look.glass
  if(g!=null&&(color==look.card||color==look.raised)){
   // Стекло: светлее сверху, с тонкой кромкой.
   val fill=faded(look.bottom,g.opacity)
   orientation=GradientDrawable.Orientation.TOP_BOTTOM
   setColors(intArrayOf(faded(look.top,g.opacity),fill,fill))
   setStroke(dp(1),look.edge)
  }else setColor(color)
  cornerRadius=dp(r).toFloat()
 }
 private fun pressed(color:Int,r:Int)=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(look.muted and 0xffffff or 0x33000000),box(color,r),box(Color.WHITE,r))
 private fun toast(t:String)=Toast.makeText(this,t,Toast.LENGTH_LONG).show()
 private fun LinearLayout.row()=LinearLayout(this@Main).also{it.gravity=Gravity.CENTER_VERTICAL;addView(it,LinearLayout.LayoutParams(-1,-2))}
 private fun LinearLayout.gap(h:Int)=addView(View(this@Main),-1,dp(h))
 private fun LinearLayout.label(t:String,size:Int=16,color:Int=look.text,weight:Boolean=false,bold:Boolean=false)=TextView(this@Main).also{v->
  v.text=t;v.textSize=size.toFloat()+(if(size in 14..18)num("scale") else 0);v.setTextColor(color)
  if(bold)v.setTypeface(null,Typeface.BOLD)
  addView(v,if(weight)LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-2,-2))
 }
 private fun TextView.one()=apply{setSingleLine();ellipsize=TextUtils.TruncateAt.END}
 private fun symbol(path:String,color:Int,fill:Boolean=false):Bitmap{
  val b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888)
  val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{this.color=color;style=if(fill)Paint.Style.FILL else Paint.Style.STROKE;strokeWidth=1.8f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
  Canvas(b).apply{scale(4f,4f);drawPath(androidx.core.graphics.PathParser.createPathFromPathData(path)!!,pen)}
  return b
 }
 private fun LinearLayout.icon(desc:String,art:Bitmap,size:Int=44,pad:Int=10,action:()->Unit)=ImageView(this@Main).also{
  it.contentDescription=desc;it.setImageBitmap(art);it.setPadding(dp(pad),dp(pad),dp(pad),dp(pad))
  it.background=pressed(Color.TRANSPARENT,size/2);it.setOnClickListener{action()};addView(it,dp(size),dp(size))
 }
 private fun choose(t:String,items:List<String>,done:(Int)->Unit){AlertDialog.Builder(this).setTitle(t).setItems(items.toTypedArray()){_,i->done(i)}.show()}
 private fun confirm(t:String,text:String,yes:String,done:()->Unit){
  AlertDialog.Builder(this).setTitle(t).setMessage(text).setPositiveButton(yes){_,_->done()}.setNegativeButton(L("Отмена","Cancel"),null).show()
 }
 private fun fields(t:String,items:List<Pair<String,String>>,done:(List<String>)->Unit){
  val l=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(22),dp(8),dp(22),0)}
  val views=items.map{(hint,txt)->
   l.addView(TextView(this).apply{text=hint;textSize=13f;setPadding(dp(4),dp(8),0,0)})
   EditText(this).apply{setText(txt);setSingleLine();l.addView(this)}
  }
  AlertDialog.Builder(this).setTitle(t).setView(ScrollView(this).apply{addView(l)}).setPositiveButton(L("Сохранить","Save")){_,_->done(views.map{it.text.toString().trim()})}.setNegativeButton(L("Отмена","Cancel"),null).show()
 }

 // ---------- Построение окна ----------
 /** Окно создано для стеклянной темы: переключение между стеклом и обычной темой пересоздаёт его. */
 private var glassy=false
 private var veil=0
 private fun blurred()=Build.VERSION.SDK_INT>=31&&windowManager.isCrossWindowBlurEnabled
 /** Затемнение обоев за стеклом: на светлых обоях и без размытия плотнее, чтобы текст читался. */
 private fun veilColor():Int{
  val g=look.glass?:return look.bg
  val light=runCatching{
   android.app.WallpaperManager.getInstance(this).getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM)
    ?.let{c->listOfNotNull(c.primaryColor,c.secondaryColor,c.tertiaryColor).maxOf{it.luminance()}>.35f}
  }.getOrNull()?:true
  return faded(look.bg,(if(light)g.bright else g.dark)+(if(blurred())0 else 20))
 }
 private fun show(keep:Boolean=false){
  stopWave()
  val y=if(settings&&keep)scroll?.scrollY?:0 else 0
  stationList?.let{first=it.firstVisiblePosition;offset=it.getChildAt(0)?.top?:0}
  stationList=null;scroll=null
  look=appLook();accent=accent(num("accent"));tint=readable(accent,look.ground)
  val glass=look.glass
  if((glass!=null)!=glassy){recreate();return}
  veil=veilColor()
  setTheme(if(look.light)android.R.style.Theme_Material_Light_NoActionBar else android.R.style.Theme_Material_NoActionBar)
  @Suppress("DEPRECATION")
  window.apply{
   val bars=if(glass==null)look.bg else Color.TRANSPARENT
   statusBarColor=bars;navigationBarColor=bars
   setBackgroundDrawable(ColorDrawable(veil))
   if(glass!=null){
    addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
    if(Build.VERSION.SDK_INT>=31)setBackgroundBlurRadius(dp(glass.blur))
   }
   decorView.systemUiVisibility=if(look.light)View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
  }
  val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;if(glass==null)setBackgroundColor(look.bg);isFocusableInTouchMode=true}
  setContentView(root)
  if(!settings){home(root);return}
  root.row().apply{
   setPadding(dp(8),dp(6),dp(16),dp(6))
   icon(L("Назад","Back"),symbol("M15,5L8,12L15,19",look.text)){@Suppress("DEPRECATION") onBackPressed()}
   label(titles[page]?:L("Настройки","Settings"),24,look.text,true,true).setPadding(dp(4),0,0,0)
  }
  val s=ScrollView(this).apply{isFillViewport=true}
  col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(4),dp(16),dp(24))}
  s.addView(col);root.addView(s,LinearLayout.LayoutParams(-1,0,1f));scroll=s
  when(page){
   "stations"->stationsPage();"net"->netPage();"use"->usePage();"widgets"->widgetPage();"notify"->notifyPage();"art"->artPage();"look"->lookPage()
   else->mainPage()
  }
  s.post{s.scrollTo(0,y)}
 }
 private fun update(){Widget.refresh(this);show(true)}

 // ---------- Плеер ----------
 private lateinit var cover:ImageView
 private lateinit var title:TextView
 private lateinit var song:TextView
 private lateinit var info:TextView
 private lateinit var play:ImageView
 private lateinit var buffer:ProgressBar
 private lateinit var bufferLabel:TextView
 private lateinit var trafficLabel:TextView
 private lateinit var moon:ImageView
 private var bars:EqualizerDrawable?=null
 private var volume:SeekBar?=null
 private var volumeHeld=false
 private var shownArt=""
 private var shownPlay=-1
 private var shownMoon=-1
 private var stationList:ListView?=null
 private var listKey=Triple("","",false)
 private var first=0
 private var offset=0
 private val love="M12,21L3,12C-2,5 6,-1 12,6C18,-1 26,5 21,12Z"
 private fun stopWave(){bars?.playing=false;if(::cover.isInitialized)(cover.drawable as? EqualizerDrawable)?.playing=false}
 private fun mb(b:Long)=L("%.1f МБ","%.1f MB").format(b/1e6)

 private fun playerState(){
  if(!::cover.isInitialized)return
  val s=current()
  title.text=s?.name?:L("Волна","Volna")
  val line=L.state(Live.state)
  val state=line.substringBefore("  ·  ")
  val rate=line.substringAfter("  ·  ","")
  info.text=if(s==null)L("Добавьте станцию","Add a station") else state+(if(rate.isEmpty())"" else " · $rate")
  // Станция расходует заметно больше выбранного качества, а экономного адреса нет.
  val heavy=Live.rate>num("quality",64)*13/10&&!valid(s?.low.orEmpty())
  info.setTextColor(if(heavy)readable(0xffffa344.toInt(),look.ground) else if(look.pro)look.text else tint)
  song.text=if(Live.active&&Live.track!=s?.name)Live.track else ""
  song.visibility=if(song.text.isEmpty())View.GONE else View.VISIBLE
  val full=bufferSeconds()
  buffer.max=full;buffer.progress=Live.seconds.toInt().coerceAtMost(full)
  bufferLabel.text=L("Запас ${Live.seconds} из $full с","Buffer ${Live.seconds} of $full s")
  trafficLabel.text=if(look.pro)L("Сегодня ","Today ")+mb(Traffic.used(this,day())) else (if(Live.rate>0)L("≈%.0f МБ/ч · ","≈%.0f MB/h · ").format(traffic(Live.rate,3600)/1e6) else "")+L("сегодня ","today ")+mb(Traffic.used(this,day()))
  val active=if(Live.active)1 else 0
  if(active!=shownPlay){
   shownPlay=active
   play.setImageBitmap(symbol(if(active==1)"M5,4H10V20H5Z M14,4H19V20H14Z" else "M6,3L21,12L6,21Z",if(look.pro)look.text else onAccent(accent),true))
   play.contentDescription=if(active==1)L("Остановить","Stop") else L("Слушать","Listen")
  }
  val sleeping=if(Live.sleepAt>0||Live.once>0)1 else 0
  if(sleeping!=shownMoon){shownMoon=sleeping;moon.setImageBitmap(symbol("M20,14.5A8.5,8.5 0 0 1 9.5,4A8.5,8.5 0 1 0 20,14.5Z",if(look.pro)look.text else if(sleeping==1)readable(accent,look.bg) else look.muted,sleeping==1))}
  val mode=str("artMode","auto")
  val art=TrackArt.current(this)
  val key=mode+TrackArt.revision+str("artTraffic","embedded")
  if(key!=shownArt){
   shownArt=key;stopWave()
   if(art!=null)cover.setImageBitmap(art) else cover.setImageDrawable(if(look.pro)VinylDrawable() else EqualizerDrawable())
  }
  (cover.drawable as? EqualizerDrawable)?.playing=animateWave(mode!="static"&&on("eqPlayer",true),Live.active,line,false,resumed&&!settings)
  bars?.playing=animateWave(on("eqPlayer",true),Live.active,line,false,resumed&&!settings)
  if(!volumeHeld)volume?.progress=audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
 }
 private val audio get()=getSystemService(android.media.AudioManager::class.java)
 private fun rateInfo(){
  val s=current()?:return
  val r=if(Live.rate>0)Live.rate else quality()
  val goal=quality()
  val text=(if(Live.rate>0)L("Сейчас: ≈${Live.rate} кбит/с","Now: ≈${Live.rate} kbps") else L("Сейчас: нет измерения","Now: not measured")).let{now->L("$now\nЦель: $goal кбит/с\nРасход: ≈%.0f МБ в час","$now\nTarget: $goal kbps\nData use: ≈%.0f MB per hour")}.format(traffic(r,3600)/1e6)+
   (if(valid(s.low))L("\n\nЭкономный адрес для станции задан.","\n\nThis station has a low-data address.") else L("\n\nПриложение не может сжать чужой поток. Чтобы тратить меньше, укажите экономный адрес этой станции, если он есть у вещателя.","\n\nThe app can't compress someone else's stream. To use less data, enter a low-data address for this station if the broadcaster has one."))
  AlertDialog.Builder(this).setTitle(s.name).setMessage(text).setPositiveButton(L("Изменить станцию","Edit station")){_,_->edit(s)}.setNegativeButton(L("Закрыть","Close"),null).show()
 }
 private fun sleepMenu(){
  val left=if(Live.sleepAt>0)((Live.sleepAt-SystemClock.elapsedRealtime())/60000+1).coerceAtLeast(1) else 0
  val m=listOf(0,15,30,45,60,90,120)
  choose(if(left>0)L("Таймер сна · осталось $left мин","Sleep timer · $left min left") else L("Таймер сна","Sleep timer"),m.map{if(it==0)L("Выключить","Turn off") else L("$it мин","$it min")}){
   Live.once=m[it]
   if(Live.active)command("sleep") else if(m[it]>0)toast(L("Таймер начнётся вместе с эфиром","The timer will start with playback"))
   playerState()
  }
 }

 private fun home(root:LinearLayout){
  shownArt="";shownPlay=-1;shownMoon=-1
  val key=Triple(group,query,fav)
  if(key!=listKey){first=0;offset=0};listKey=key
  val conf=resources.configuration
  val wide=conf.screenWidthDp>=600&&conf.screenHeightDp>=420
  val small=conf.screenWidthDp<340
  bars=null;volume=null
  if(look.pro){proHome(root,wide);return}
  val left:LinearLayout
  val right:LinearLayout
  if(wide){
   root.orientation=LinearLayout.HORIZONTAL;root.setPadding(dp(20),dp(12),dp(20),dp(16))
   left=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;background=box(look.card,28);setPadding(dp(22),dp(16),dp(22),dp(16))}
   right=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
   root.addView(left,LinearLayout.LayoutParams(0,-1,.44f).apply{marginEnd=dp(20)});root.addView(right,LinearLayout.LayoutParams(0,-1,.56f))
  }else{root.setPadding(dp(16),dp(4),dp(16),dp(8));left=root;right=root}

  // Шапка
  val top=right.row().apply{
   label(L("Волна","Volna"),26,look.text,true,true).setPadding(dp(4),0,0,0)
   icon(L("Добавить","Add"),symbol("M12,4V20M4,12H20",look.muted)){add()}
   moon=icon(L("Таймер сна","Sleep timer"),symbol("M20,14.5A8.5,8.5 0 0 1 9.5,4A8.5,8.5 0 1 0 20,14.5Z",look.muted)){sleepMenu()}
   icon(L("Настройки","Settings"),symbol("M4,7H13M17,7H20M4,17H7M11,17H20M17,7a2,2 0 1 1 -4,0a2,2 0 1 1 4,0M11,17a2,2 0 1 1 -4,0a2,2 0 1 1 4,0",look.muted)){open("")}
  }
  top.layoutParams.height=dp(52)

  // Карточка станции
  val card=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
  left.addView(card,LinearLayout.LayoutParams(-1,-2))
  if(!wide){card.background=box(look.card,24);card.setPadding(dp(16),dp(14),dp(16),dp(14))}
  val face=LinearLayout(this).apply{orientation=if(wide)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
  card.addView(face,LinearLayout.LayoutParams(-1,-2))
  cover=ImageView(this).apply{background=box(if(look.glass==null)look.card else 0x40000000,if(wide)36 else 16);clipToOutline=true}
  val art=if(wide)minOf(200,conf.screenHeightDp-330).coerceAtLeast(72) else 68
  face.addView(cover,dp(art),dp(art))
  val lines=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=if(wide)Gravity.CENTER_HORIZONTAL else Gravity.START}
  face.addView(lines,if(wide)LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(14)} else LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(14)})
  title=lines.label("",if(wide)26 else 20,look.text,false,true).one()
  song=lines.label("",14,look.text).one().apply{setPadding(0,dp(3),0,0)}
  info=lines.label("",13,tint).one().apply{setPadding(0,dp(4),0,0);setOnClickListener{rateInfo()}}
  val meters=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(12),0,0);setOnClickListener{rateInfo()}}
  card.addView(meters,LinearLayout.LayoutParams(-1,-2))
  buffer=bar();meters.addView(buffer,LinearLayout.LayoutParams(-1,dp(5)))
  meters.row().apply{
   setPadding(0,dp(6),0,0)
   bufferLabel=label("",12,look.muted,true).one();trafficLabel=label("",12,look.muted).one()
  }

  // Кнопки
  val controls=left.row().apply{gravity=Gravity.CENTER}
  fun side(desc:String,path:String,cmd:String)=controls.icon(desc,symbol(path,look.text,true),56,16){command(cmd)}.apply{background=pressed(if(look.light||wide)look.raised else look.card,28)}
  side(L("Предыдущая станция","Previous station"),"M5,4H8V20H5Z M20,4L9,12L20,20Z","prev")
  play=ImageView(this).apply{background=pressed(accent,50);setOnClickListener{if(stations().isEmpty())add() else command("toggle")}}
  controls.addView(play)
  side(L("Следующая станция","Next station"),"M16,4H19V20H16Z M4,4L15,12L4,20Z","next")

  // Плейлисты
  val strip=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false}
  right.addView(strip,LinearLayout.LayoutParams(-1,dp(44)).apply{bottomMargin=dp(10)})
  val chips=LinearLayout(this);strip.addView(chips)
  fun chip(t:String,selected:Boolean,hold:(()->Unit)?=null,action:()->Unit){
   val v=TextView(this).apply{
    text=t;textSize=14f;gravity=Gravity.CENTER;setPadding(dp(16),0,dp(16),0)
    setTextColor(if(selected)onAccent(accent) else look.text);if(selected)setTypeface(null,Typeface.BOLD)
    background=pressed(if(selected)accent else look.card,20);setOnClickListener{action()}
    if(hold!=null)setOnLongClickListener{hold();true}
   }
   chips.addView(v,LinearLayout.LayoutParams(-2,dp(40)).apply{marginEnd=dp(8)})
   if(selected)strip.post{strip.scrollTo((v.left-dp(48)).coerceAtLeast(0),0)}
  }
  playlists{t,selected,hold,action->chip(t,selected,hold,action)}

  // Поиск и список
  val pane=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=box(look.card,22);clipToOutline=true}
  right.addView(pane,LinearLayout.LayoutParams(-1,0,1f))
  val search=pane.row()
  lateinit var input:EditText
  search.icon(L("Поиск","Search"),symbol("M17,10a7,7 0,1 1,-14 0a7,7 0,1 1,14 0M15,15L21,21",look.muted),48,13){input.requestFocus()}
  input=EditText(this).apply{
   hint=L("Поиск · ","Search · ")+(if(fav)L("Избранное","Favorites") else group.ifBlank{L("Все станции","All stations")})
   setHintTextColor(look.muted);setTextColor(look.text);textSize=15f;setSingleLine();background=null;setPadding(0,0,dp(8),0)
   setText(query);setSelection(query.length);imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
   setOnEditorActionListener{v,_,_->getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken,0);root.requestFocus();true}
  }
  search.addView(input,LinearLayout.LayoutParams(0,dp(48),1f))
  val clear=search.icon(L("Очистить поиск","Clear search"),symbol("M6,6L18,18M18,6L6,18",look.muted),44,13){input.setText("")}
  clear.visibility=if(query.isEmpty())View.GONE else View.VISIBLE
  pane.addView(View(this).apply{setBackgroundColor(look.line)},-1,1)
  val frame=FrameLayout(this);pane.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
  fillStations(frame,input,clear)

  // Подгонка под высоту: клавиатура, разделённый экран, узкий внешний экран Fold.
  fun fit(height:Int){
   val compact=height<dp(560)
   val tiny=height<dp(360)
   fun shown(v:View,b:Boolean){v.visibility=if(b)View.VISIBLE else View.GONE}
   val big=if(compact)56 else 78
   play.layoutParams=LinearLayout.LayoutParams(dp(big),dp(big)).apply{val m=dp(if(small)16 else 28);leftMargin=m;rightMargin=m}
   val pad=dp(big/4);play.setPadding(pad,pad,pad,pad)
   controls.setPadding(0,dp(if(compact)6 else 14),0,dp(if(compact)6 else 14))
   if(!wide){
    shown(top,!tiny);shown(strip,!tiny);shown(card,height>=dp(270));shown(meters,!compact)
    val a=if(compact)44 else 68
    cover.layoutParams=cover.layoutParams.apply{width=dp(a);this.height=dp(a)}
   }
  }
  fit(dp(conf.screenHeightDp))
  root.addOnLayoutChangeListener{_,_,t,_,b,_,ot,_,ob->if(b-t!=ob-ot)root.post{fit(b-t)}}
  playerState()
 }
 /** Вкладки списка: все, избранное и плейлисты. */
 private fun playlists(each:(String,Boolean,(()->Unit)?,()->Unit)->Unit){
  each(L("Все","All"),group.isEmpty()&&!fav,null){group="";fav=false;show()}
  each(L("Избранное","Favorites"),fav,null){fav=true;group="";show()}
  stations().map{it.group}.distinct().forEach{g->each(g,!fav&&group==g,{groupMenu(g)}){group=g;fav=false;show()}}
 }
 private fun fillStations(frame:FrameLayout,input:EditText,clear:View){
  val list=ListView(this).apply{divider=ColorDrawable(look.line);dividerHeight=1;selector=ColorDrawable(Color.TRANSPARENT);if(look.pro)proScroll(this)}
  frame.addView(list,-1,-1);stationList=list
  val empty=TextView(this).apply{gravity=Gravity.CENTER;setTextColor(look.muted);textSize=15f;setPadding(dp(24),0,dp(24),0)}
  frame.addView(empty,-1,-1);list.emptyView=empty
  val all=stations()
  var matches=emptyList<Station>()
  fun filter(){matches=stationMatches(all,group,query,fav){favorite(it)}}
  filter()
  empty.text=if(all.isEmpty())L("Нажмите +, чтобы открыть M3U или указать адрес станции.","Tap + to open an M3U or enter a station address.") else if(fav&&query.isEmpty())L("Отметьте станции сердцем, и они появятся здесь.","Mark stations with a heart and they will appear here.") else L("Нет подходящих станций","No matching stations")
  val outline=symbol(love,if(look.pro)look.text else look.muted);val filled=symbol(love,if(look.pro)look.text else tint,true)
  val dots=symbol("M12,5m-1.6,0a1.6,1.6 0 1 0 3.2,0a1.6,1.6 0 1 0 -3.2,0M12,12m-1.6,0a1.6,1.6 0 1 0 3.2,0a1.6,1.6 0 1 0 -3.2,0M12,19m-1.6,0a1.6,1.6 0 1 0 3.2,0a1.6,1.6 0 1 0 -3.2,0",if(look.pro)look.text else look.muted,true)
  var playing=current()
  val adapter=object:BaseAdapter(){
   override fun notifyDataSetChanged(){playing=current();super.notifyDataSetChanged()}
   override fun getCount()=matches.size
   override fun getItem(i:Int)=matches[i]
   override fun getItemId(i:Int)=i.toLong()
   override fun getView(i:Int,old:View?,parent:ViewGroup):View{
    val s=matches[i]
    val row=old as? LinearLayout?:LinearLayout(this@Main).apply{
     gravity=Gravity.CENTER_VERTICAL;setPadding(dp(16),0,dp(4),0)
     label("",16,look.text,true).one()
     icon(L("Действия","Actions"),dots,40,11){}
     icon(L("Избранное","Favorites"),outline,44,11){}
    }
    val now=s==playing
    row.setBackgroundColor(if(!now)Color.TRANSPARENT else if(look.pro||look.glass==null)look.selected else accent and 0xffffff or 0x44000000)
    (row.getChildAt(0) as TextView).apply{
     text=if(look.pro)"%02d.  %s".format(i+1,s.name) else s.name;minHeight=dp(52);gravity=Gravity.CENTER_VERTICAL
     setTextColor(if(now&&!look.pro)readable(accent,look.selected) else look.text);setTypeface(null,if(now&&!look.pro)Typeface.BOLD else Typeface.NORMAL)
     setOnClickListener{command("select",s.url,if(fav)FAVORITES else group,s.group);handler.postDelayed({if(!settings){(list.adapter as? BaseAdapter)?.notifyDataSetChanged();playerState()}},150)}
     setOnLongClickListener{v->v.startDragAndDrop(ClipData.newPlainText("station",s.name),View.DragShadowBuilder(v),s,0)}
    }
    row.setOnDragListener{_,e->
     val src=e.localState as? Station
     if(e.action==DragEvent.ACTION_DROP&&src!=null&&src!=s&&src in all){
      val a=all.toMutableList();a.remove(src);a.add(all.indexOf(s).coerceAtMost(a.size),src);save(a);handler.post{show(true)}
     }
     src!=null
    }
    row.getChildAt(1).setOnClickListener{stationMenu(s)}
    (row.getChildAt(2) as ImageView).apply{
     setImageBitmap(if(favorite(s))filled else outline)
     contentDescription=if(favorite(s))L("Убрать из избранного","Remove from favorites") else L("В избранное","Add to favorites")
     setOnClickListener{mark(s);filter();notifyDataSetChanged()}
    }
    return row
   }
  }
  list.adapter=adapter
  if(matches.isNotEmpty())list.setSelectionFromTop(first.coerceAtMost(matches.lastIndex),offset)
  input.addTextChangedListener(object:android.text.TextWatcher{
   override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
   override fun afterTextChanged(s:android.text.Editable?){}
   override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){
    query=s.toString();listKey=Triple(group,query,fav);clear.visibility=if(query.isEmpty())View.GONE else View.VISIBLE
    filter();adapter.notifyDataSetChanged();list.setSelection(0)
   }
  })
 }

 // ---------- Строгая компоновка: Graphite Pro и Smoke Pro ----------
 private fun rule(vertical:Boolean=false)=View(this).apply{setBackgroundColor(faded(look.edge,if(vertical)38 else 28))}
 private fun sheet(fill:Int,edge:Int,r:Int=3)=GradientDrawable().apply{setColor(fill);setStroke(dp(1),edge);cornerRadius=dp(r).toFloat()}
 private fun touch(back:android.graphics.drawable.Drawable?)=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33ffffff),back,ColorDrawable(Color.WHITE))
 private fun proScroll(l:ListView)=l.apply{
  isVerticalScrollBarEnabled=true;isScrollbarFadingEnabled=false;scrollBarSize=dp(7);scrollBarStyle=View.SCROLLBARS_INSIDE_INSET
  fun strip(c:Int)=GradientDrawable().apply{setColor(c);cornerRadius=dp(3).toFloat()}
  verticalScrollbarTrackDrawable=strip(0x40000000);verticalScrollbarThumbDrawable=strip(0xff77787c.toInt())
 }
 /** Тонкая линия с круглым бегунком. Для запаса эфира это только показатель, пальцем он не двигается. */
 private fun proSlider(live:Boolean)=SeekBar(this).apply{
  fun strip(c:Int)=GradientDrawable().apply{setColor(c);cornerRadius=dp(1).toFloat()}
  progressDrawable=android.graphics.drawable.LayerDrawable(arrayOf(strip(0x59ffffff),
   android.graphics.drawable.ClipDrawable(strip(0xffe4e5e8.toInt()),Gravity.START,android.graphics.drawable.ClipDrawable.HORIZONTAL))).apply{setId(0,android.R.id.background);setId(1,android.R.id.progress)}
  maxHeight=dp(2);minHeight=dp(2);splitTrack=false
  thumb=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0xffe9eaec.toInt());setSize(dp(14),dp(14))};thumbOffset=dp(7)
  setPadding(dp(7),0,dp(7),0);background=null;isEnabled=live
 }
 private fun proHome(root:LinearLayout,wide:Boolean){
  val conf=resources.configuration
  root.setPadding(dp(8),dp(4),dp(8),dp(8))
  val shell=LinearLayout(this).apply{
   orientation=LinearLayout.VERTICAL;clipToOutline=true;setPadding(dp(1),dp(1),dp(1),dp(1))
   background=sheet(faded(look.top,look.frame),look.edge)
  }
  root.addView(shell,LinearLayout.LayoutParams(-1,0,1f))

  // Шапка
  val top=shell.row().apply{
   setPadding(dp(18),0,dp(6),0)
   label(L("Волна","Volna"),20,look.text,true)
   icon(L("Добавить","Add"),symbol("M12,4V20M4,12H20",look.text)){add()}
   moon=icon(L("Таймер сна","Sleep timer"),symbol("M20,14.5A8.5,8.5 0 0 1 9.5,4A8.5,8.5 0 1 0 20,14.5Z",look.text)){sleepMenu()}
   icon(L("Настройки","Settings"),symbol("M3,6H13M17,6H21M3,12H5M9,12H21M3,18H13M17,18H21M17,6a2,2 0 1 1 -4,0a2,2 0 1 1 4,0M9,12a2,2 0 1 1 -4,0a2,2 0 1 1 4,0M17,18a2,2 0 1 1 -4,0a2,2 0 1 1 4,0",look.text)){open("")}
  }
  top.layoutParams.height=dp(48)
  val topRule=rule();shell.addView(topRule,-1,1)

  val body=LinearLayout(this).apply{orientation=if(wide)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL}
  shell.addView(body,LinearLayout.LayoutParams(-1,0,1f))
  val card=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(18),dp(14),dp(14),dp(12))}
  val right=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
  if(wide){
   body.addView(card,LinearLayout.LayoutParams(0,-1,.44f));body.addView(rule(true),1,-1);body.addView(right,LinearLayout.LayoutParams(0,-1,.56f))
  }else{body.addView(card,LinearLayout.LayoutParams(-1,-2));body.addView(right,LinearLayout.LayoutParams(-1,0,1f))}

  // Плеер
  val face=LinearLayout(this).apply{orientation=if(wide)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
  card.addView(face,LinearLayout.LayoutParams(-1,-2))
  val spine=View(this).apply{background=CaseDrawable()}
  val art=LinearLayout(this).apply{background=sheet(0xff14161c.toInt(),0xffe4e5e8.toInt(),2);setPadding(dp(1),dp(1),dp(1),dp(1))}
  cover=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
  fun size(a:Int){
   art.layoutParams=(art.layoutParams?:LinearLayout.LayoutParams(0,0)).apply{width=dp(a+a/10);height=dp(a)}
   spine.layoutParams=LinearLayout.LayoutParams(dp(a/10),-1);cover.layoutParams=LinearLayout.LayoutParams(0,-1,1f)
  }
  art.addView(spine);art.addView(cover);face.addView(art)
  val full=if(wide)minOf(220,conf.screenHeightDp-400).coerceAtLeast(72) else 86
  size(full)
  if(!wide)face.addView(rule(true),LinearLayout.LayoutParams(1,-1).apply{marginStart=dp(14);topMargin=dp(2);bottomMargin=dp(2)})
  val lines=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
  face.addView(lines,if(wide)LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(16)} else LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(14)})
  if(wide)lines.gravity=Gravity.CENTER_HORIZONTAL
  title=lines.label("",if(wide)24 else 19).one()
  song=lines.label("",14,look.muted).one().apply{setPadding(0,dp(2),0,0)}
  info=lines.label("",14).one().apply{setPadding(0,dp(2),0,0);setOnClickListener{rateInfo()}}
  val controls=lines.row().apply{setPadding(0,dp(4),0,0)}
  fun key(desc:String,action:()->Unit)=ImageView(this).apply{
   contentDescription=desc;scaleType=if(wide)ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.FIT_START;setPadding(0,dp(10),0,dp(10));background=touch(null);setOnClickListener{action()}
   controls.addView(this,LinearLayout.LayoutParams(0,dp(48),1f))
  }
  key(L("Предыдущая станция","Previous station")){command("prev")}.setImageBitmap(symbol("M12,5V19L2,12Z M22,5V19L12,12Z",look.text,true))
  play=key(L("Слушать","Listen")){if(stations().isEmpty())add() else command("toggle")}
  key(L("Следующая станция","Next station")){command("next")}.setImageBitmap(symbol("M2,5V19L12,12Z M12,5V19L22,12Z",look.text,true))
  key(L("Эквалайзер телефона","Phone equalizer")){equalizer()}.setImageDrawable(EqualizerDrawable(true).also{bars=it})

  // Запас эфира и громкость
  val meters=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(6),dp(4),0)}
  card.addView(meters,LinearLayout.LayoutParams(-1,-2))
  meters.row().apply{
   buffer=proSlider(false).apply{contentDescription=L("Запас эфира","Stream buffer")}
   addView(buffer,LinearLayout.LayoutParams(0,dp(36),1f))
   addView(ImageView(this@Main).apply{setImageBitmap(symbol("M3,9V15H7L13,20V4L7,9Z M16,9C17.5,10.5 17.5,13.5 16,15 M18.5,6.5C21.5,9.5 21.5,14.5 18.5,17.5",look.muted))},LinearLayout.LayoutParams(dp(20),dp(20)).apply{marginStart=dp(20);marginEnd=dp(6)})
   volume=proSlider(true).apply{
    contentDescription=L("Громкость","Volume");max=audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
    setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
     override fun onStartTrackingTouch(b:SeekBar){volumeHeld=true}
     override fun onStopTrackingTouch(b:SeekBar){volumeHeld=false}
     override fun onProgressChanged(b:SeekBar,x:Int,user:Boolean){if(user)runCatching{audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,x,0)}}
    })
   }
   addView(volume,LinearLayout.LayoutParams(0,dp(36),1f))
  }
  volumeHeld=false
  meters.row().apply{
   setPadding(dp(4),0,dp(4),0);setOnClickListener{rateInfo()}
   bufferLabel=label("",13,look.text,true).one();trafficLabel=label("",13,look.text).one()
  }

  // Плейлисты
  if(!wide)right.addView(rule(),-1,1)
  val strip=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;setPadding(dp(6),0,dp(6),0);clipToPadding=false}
  right.addView(strip,LinearLayout.LayoutParams(-1,dp(52)))
  val tabs=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL};strip.addView(tabs,FrameLayout.LayoutParams(-2,-1))
  playlists{t,selected,hold,action->
   val v=TextView(this).apply{
    text=t;textSize=14f;gravity=Gravity.CENTER;setPadding(dp(16),0,dp(16),0);setTextColor(look.text);isSelected=selected
    background=touch(sheet(if(selected)0x59ffffff else 0x14000000,faded(Color.WHITE,if(selected)45 else 28),2));setOnClickListener{action()}
    if(hold!=null)setOnLongClickListener{hold();true}
   }
   tabs.addView(v,LinearLayout.LayoutParams(-2,dp(40)).apply{marginEnd=dp(3)})
   if(selected)strip.post{strip.scrollTo((v.left-dp(48)).coerceAtLeast(0),0)}
  }

  // Список
  val frame=FrameLayout(this).apply{setBackgroundColor(faded(look.card,look.glass!!.opacity));setPadding(dp(6),dp(6),dp(4),dp(6))}
  right.addView(frame,LinearLayout.LayoutParams(-1,0,1f))

  // Нижняя панель: файл, плейлисты, поиск
  shell.addView(rule(),-1,1)
  val foot=shell.row().apply{setPadding(dp(8),dp(8),dp(10),dp(8))}
  lateinit var input:EditText
  foot.icon(L("Открыть файл M3U","Open an M3U file"),symbol("M3,19V5H9L11,8H21V19Z",look.text)){pick(1)}
  foot.icon(L("Плейлисты","Playlists"),symbol("M8,6H21M8,12H21M8,18H21M3,6H4M3,12H4M3,18H4",look.text)){
   val names=ArrayList<String>();val acts=ArrayList<()->Unit>()
   playlists{t,_,_,action->names.add(t);acts.add(action)}
   choose(L("Плейлисты","Playlists"),names){acts[it]()}
  }
  foot.icon(L("Поиск","Search"),symbol("M17,10a7,7 0,1 1,-14 0a7,7 0,1 1,14 0M15,15L21,21",look.text)){
   input.requestFocus();getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(input,0)
  }
  val field=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;background=sheet(0x26000000,faded(Color.WHITE,38),2)}
  foot.addView(field,LinearLayout.LayoutParams(0,dp(42),1f).apply{marginStart=dp(8)})
  input=EditText(this).apply{
   hint=L("Быстрый поиск","Quick search");setHintTextColor(look.muted);setTextColor(look.text);textSize=15f;setSingleLine();background=null;setPadding(dp(14),0,dp(8),0)
   setText(query);setSelection(query.length);imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
   setOnEditorActionListener{v,_,_->getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken,0);root.requestFocus();true}
  }
  field.addView(input,LinearLayout.LayoutParams(0,-1,1f))
  val clear=field.icon(L("Очистить поиск","Clear search"),symbol("M6,6L18,18M18,6L6,18",look.text),40,12){input.setText("")}
  clear.visibility=if(query.isEmpty())View.GONE else View.VISIBLE
  fillStations(frame,input,clear)

  // Подгонка под высоту: клавиатура, разделённый экран, узкий внешний экран Fold.
  fun fit(height:Int){
   fun shown(v:View,b:Boolean){v.visibility=if(b)View.VISIBLE else View.GONE}
   val compact=height<dp(560)
   shown(top,height>=dp(430));shown(topRule,height>=dp(430));shown(meters,!compact)
   if(wide)size(if(compact)72 else full) else{shown(strip,height>=dp(430));shown(card,height>=dp(270));size(if(compact)64 else full)}
  }
  fit(dp(conf.screenHeightDp))
  root.addOnLayoutChangeListener{_,_,t,_,b,_,ot,_,ob->if(b-t!=ob-ot)root.post{fit(b-t)}}
  playerState()
 }
 /** Системный эквалайзер. У Samsung это «Качество звука и эффекты». */
 private fun equalizer(){
  @Suppress("DEPRECATION")
  runCatching{startActivityForResult(Intent(android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
   .putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME,packageName).putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE,android.media.audiofx.AudioEffect.CONTENT_TYPE_MUSIC),9)}
   .onFailure{toast(L("В телефоне нет системного эквалайзера","This phone has no system equalizer"))}
 }
 private fun bar()=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{
  val r=dp(3).toFloat()
  fun strip(c:Int)=GradientDrawable().apply{setColor(c);cornerRadius=r}
  progressDrawable=android.graphics.drawable.LayerDrawable(arrayOf(strip(look.muted and 0xffffff or 0x44000000),
   android.graphics.drawable.ClipDrawable(strip(tint),Gravity.START,android.graphics.drawable.ClipDrawable.HORIZONTAL))).apply{setId(0,android.R.id.background);setId(1,android.R.id.progress)}
 }

 // ---------- Станции и плейлисты ----------
 private fun mark(s:Station){p.edit().putBoolean("fav"+s.url,!favorite(s)).apply();Widget.refresh(this)}
 private fun stationMenu(s:Station){
  choose(s.name,listOf(L("Изменить","Edit"),L("Переместить в начало","Move to top"),L("Удалить","Delete"))){i->when(i){
   0->edit(s)
   1->{save(listOf(s)+(stations()-s));show(true)}
   else->confirm(L("Удалить станцию?","Delete the station?"),s.name,L("Удалить","Delete")){
    if(Live.active&&current()==s)command("stop")
    val rest=stations()-s
    if(rest.none{it.url==s.url})p.edit().remove("fav"+s.url).apply()
    save(rest);update()
   }
  }}
 }
 private fun groupMenu(g:String){
  choose(g,listOf(L("Переименовать","Rename"),L("Удалить плейлист","Delete playlist"))){i->
   if(i==0)fields(L("Плейлист","Playlist"),listOf(L("Название","Name") to g)){v->
    val n=v[0]
    if(n.isNotEmpty()&&n!=g){
     save(stations().map{if(it.group==g)it.copy(group=n) else it}.distinctBy{it.group to it.url})
     if(group==g)group=n
     val e=p.edit();for(k in listOf("scope","entry"))if(str(k)==g)e.putString(k,n)
     e.apply()
     update()
    }
   }else{
    val gone=stations().filter{it.group==g}
    confirm(L("Удалить плейлист?","Delete the playlist?"),L("$g: станций — ${gone.size}. Адреса будут удалены из приложения.","$g: ${gone.size} stations. Their addresses will be removed from the app."),L("Удалить","Delete")){
     if(Live.active&&current()?.group==g)command("stop")
     val rest=stations()-gone.toSet()
     val e=p.edit();gone.filter{s->rest.none{it.url==s.url}}.forEach{e.remove("fav"+it.url)}
     if(str("scope")==g)e.putString("scope","")
     e.apply();save(rest);if(group==g)group="";update()
    }
   }
  }
 }
 private fun edit(s:Station=Station("","",group.ifEmpty{L("Мои станции","My stations")})){
  fields(L("Станция","Station"),listOf(L("Название","Name") to s.name,L("Адрес потока","Stream address") to s.url,L("Плейлист","Playlist") to s.group,L("Экономный поток (низкий битрейт)","Low-data stream (low bitrate)") to s.low,L("Резервный поток","Backup stream") to s.backup)){v->
   val urls=listOf(v[1],v[3],v[4]).map{if(it.isEmpty())"" else fixUrl(it).ifEmpty{"!"}}
   if(urls[0].isEmpty()||"!" in urls)toast(L("Проверьте адреса: нужны HTTP или HTTPS","Check the addresses: HTTP or HTTPS is needed"))
   else{
    val a=Station(v[0].ifEmpty{hostOf(urls[0])},urls[0],v[2].ifEmpty{L("Мои станции","My stations")},urls[1],urls[2],s.logo,if(urls[0]==s.url)s.type else "")
    val chosen=current()==s
    val l=stations().toMutableList();val i=l.indexOf(s);if(i<0)l.add(a) else l[i]=a
    if(i>=0){
     val e=p.edit()
     if(a.url!=s.url&&favorite(s))e.putBoolean("fav"+a.url,true)
     if(chosen)e.putString("url",a.url).putString("entry",a.group)
     e.apply()
    }
    save(l.distinctBy{it.group to it.url})
    if(i>=0&&chosen&&Live.active)command("reload")
    update()
   }
  }
 }
 private fun add(){choose(L("Добавить","Add"),listOf(L("Станцию вручную","Station by hand"),L("Файл M3U / M3U8","M3U / M3U8 file"),L("Плейлист по ссылке","Playlist from a link"))){when(it){
  0->edit()
  1->pick(1)
  else->fields(L("Плейлист по ссылке","Playlist from a link"),listOf(L("Ссылка","Link") to "",L("Название","Name") to L("Радио","Radio"))){v->
   val u=fixUrl(v[0])
   if(u.isNotEmpty())load(v[1],u){download(u)} else toast(L("Неверная ссылка","Invalid link"))
  }
 }}}
 private fun pick(code:Int){
  @Suppress("DEPRECATION")
  startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),code)
 }
 private fun create(code:Int,type:String,name:String){
  @Suppress("DEPRECATION")
  startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).putExtra(Intent.EXTRA_TITLE,name),code)
 }
 /** Сам проходит переадресации: стандартный клиент не переходит с http на https. Возвращает данные и конечный адрес. */
 private fun download(from:String):Pair<ByteArray,String>{
  var u=from
  repeat(6){
   gate()
   val c=URL(u).openConnection() as HttpURLConnection
   try{
    c.connectTimeout=15000;c.readTimeout=20000;c.instanceFollowRedirects=false
    when(val code=c.responseCode){
     in 200..299->{
      check(c.contentLengthLong<=MAX_LIST){L("Файл больше 4 МБ","The file is larger than 4 MB")}
      check(c.contentLengthLong<=left()){L("Остатка трафика не хватит на этот файл","Not enough data left for this file")}
      return read(c.inputStream,MAX_LIST,true) to u
     }
     301,302,303,307,308->{
      val next=fixUrl(URL(URL(u),c.getHeaderField("Location").orEmpty()).toString())
      check(next.isNotEmpty()){L("Неверная переадресация","Invalid redirect")}
      check(!downgrade(u,next)){L("Сервер переводит с HTTPS на незащищённый HTTP","The server redirects from HTTPS to unprotected HTTP")}
      u=next
     }
     else->error(L("Сервер ответил кодом $code","The server answered with code $code"))
    }
   }finally{c.disconnect();Traffic.flush(this)}
  }
  error(L("Слишком много переадресаций","Too many redirects"))
 }
 private fun gate(){
  check(online()){L("Нет сети или разрешён только Wi-Fi","No network, or only Wi-Fi is allowed")}
  check(!limit()){L("Достигнут лимит трафика","Data limit reached")}
 }
 private fun read(stream:InputStream,max:Int,network:Boolean=false):ByteArray=stream.use{
  val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192)
  while(true){
   if(network)gate()
   // Лишний байт сверх предела нужен, только чтобы заметить слишком большой файл.
   val want=minOf(b.size.toLong(),max+1L-out.size(),if(network)left().coerceAtLeast(1) else Long.MAX_VALUE).toInt()
   val n=it.read(b,0,want);if(n<0)break
   if(network)count(n.toLong())
   check(out.size()+n<=max){L("Файл больше ${max/1048576} МБ","The file is larger than ${max/1048576} MB")};out.write(b,0,n)
  }
  out.toByteArray()
 }
 private fun local(uri:Uri)=read(contentResolver.openInputStream(uri)!!,MAX_LIST) to ""
 private fun load(g:String,from:String="",source:()->Pair<ByteArray,String>){
  val name=g.ifBlank{L("Радио","Radio")}
  thread{
   try{
    val (bytes,base)=source()
    val raw=String(bytes).let{if('\uFFFD' in it)String(bytes,charset("windows-1251")) else it}
    val r=parse(raw,name,base,from);check(r.stations.isNotEmpty()){L("В файле нет станций с адресами HTTP или HTTPS","The file has no stations with HTTP or HTTPS addresses")}
    runOnUiThread{if(!isFinishing&&!isDestroyed){
     val groups=r.stations.map{it.group}.distinct()
     if(groups.size>1)choose(L("Плейлистов в файле: ${groups.size}","Playlists in the file: ${groups.size}"),listOf(L("Сохранить разделение","Keep them separate"),L("Всё в один — $name","All in one — $name"))){
      accept(if(it==0)r.stations else r.stations.map{s->s.copy(group=name)}.distinctBy{s->s.url},r.skipped)
     }else accept(r.stations,r.skipped)
    }}
   }catch(e:Exception){runOnUiThread{toast(L("Список не открыт. ","The list was not opened. ")+((e as? IllegalStateException)?.message?:L("Проверьте сеть и формат M3U","Check the network and the M3U format")))}}
  }
 }
 private fun accept(l:List<Station>,skipped:Int){
  save(merge(stations(),l))
  group="";query="";fav=false;update()
  toast(L("Добавлено станций: ${l.size}","Stations added: ${l.size}")+(if(skipped>0)L(". Пропущено неподходящих адресов: $skipped",". Unsuitable addresses skipped: $skipped") else ""))
 }
 @Deprecated("Deprecated in Java")
 override fun onActivityResult(req:Int,result:Int,data:Intent?){
  @Suppress("DEPRECATION") super.onActivityResult(req,result,data)
  if(result!=RESULT_OK)return
  val uri=data?.data?:return
  // «wt» обрезает прежний файл: иначе после короткого списка остаётся хвост старого.
  // Текст готовится до открытия файла: при ошибке прежний файл остаётся целым.
  fun write(text:()->String){thread{
   val r=runCatching{val t=text();contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter().use{it.write(t)}}
   runOnUiThread{toast(if(r.isSuccess)L("Сохранено","Saved") else L("Не удалось записать файл","Could not write the file"))}
  }}
  when(req){
   1->fields(L("Импорт M3U","M3U import"),listOf(L("Название плейлиста","Playlist name") to L("Плейлист ${stations().map{it.group}.distinct().size+1}","Playlist ${stations().map{it.group}.distinct().size+1}"))){v->load(v[0]){local(uri)}}
   2->{val l=stations().filter{group==""||it.group==group};write{exportList(l)}}
   3->{val all=p.all;write{makeBackup(all).also{check(it.toByteArray().size<=MAX_BACKUP);checkBackup(it)}}}
   4->confirm(L("Восстановить копию?","Restore the backup?"),L("Станции, избранное и настройки в приложении будут заменены данными из файла.","Stations, favorites and settings in the app will be replaced with the data from the file."),L("Восстановить","Restore")){
    thread{
     // Файл проверяется целиком в фоне. До этого эфир и данные не трогаем.
     val r=runCatching{checkBackup(String(read(contentResolver.openInputStream(uri)!!,MAX_BACKUP)))}
     runOnUiThread{r.onSuccess{
      if(Live.active)command("stop")
      restore(it);group="";query="";fav=false
      if(!isFinishing&&!isDestroyed)update() else Widget.refresh(this)
      toast(L("Восстановлено станций: ${it.stations.size}","Stations restored: ${it.stations.size}"))
     }.onFailure{toast(L("Это не резервная копия «Волны» или файл повреждён. Данные не изменены.","This is not a Volna backup, or the file is damaged. Nothing was changed."))}}
    }
   }
  }
 }

 // ---------- Настройки: общие элементы ----------
 private val titles get()=mapOf("" to L("Настройки","Settings"),"stations" to L("Станции","Stations"),"net" to L("Сеть и звук","Network and sound"),"use" to L("Расход по станциям","Data by station"),"widgets" to L("Виджеты","Widgets"),"notify" to L("Уведомления","Notifications"),"art" to L("Обложки и анимация","Covers and animation"),"look" to L("Оформление","Appearance"))
 private fun panel(color:Int=look.card)=LinearLayout(this).apply{
  orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(4),dp(18),dp(4));background=box(color,if(look.pro)3 else num("curve",22).coerceIn(0,32));clipToOutline=true
  col.addView(this,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(12)})
 }
 private fun head(t:String){col.label(t,14,look.muted).setPadding(dp(8),dp(4),0,dp(8))}
 private fun hint(t:String){col.label(t,13,look.muted).setPadding(dp(8),0,dp(8),dp(12))}
 private fun LinearLayout.line(t:String,sub:String="",action:(()->Unit)?=null):LinearLayout{
  if(childCount>0)addView(View(this@Main).apply{setBackgroundColor(look.line)},-1,1)
  val r=row();r.minimumHeight=dp(56)
  val l=LinearLayout(this@Main).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(9),dp(8),dp(9))}
  r.addView(l,LinearLayout.LayoutParams(0,-2,1f))
  l.label(t,16)
  if(sub!="")l.label(sub,13,look.muted).setPadding(0,dp(2),0,0)
  if(action!=null){
   r.addView(ImageView(this@Main).apply{setImageBitmap(symbol("M9,5L16,12L9,19",look.muted))},dp(20),dp(20))
   r.setOnClickListener{action()}
  }
  return r
 }
 private fun LinearLayout.toggle(t:String,k:String,d:Boolean=false,sub:String="",changed:(Boolean)->Unit={}){
  val r=line(t,sub)
  val sw=Switch(this@Main).apply{
   isChecked=on(k,d);contentDescription=t
   thumbTintList=ColorStateList.valueOf(Color.WHITE)
   trackTintList=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(accent,look.muted))
   trackTintMode=PorterDuff.Mode.SRC_IN
   setOnCheckedChangeListener{_,b->p.edit().putBoolean(k,b).apply();changed(b);handler.post{update()}}
  }
  r.addView(sw);r.setOnClickListener{sw.toggle()}
 }
 private fun LinearLayout.number(t:String,k:String,d:Int,unit:String,range:IntRange,note:String="",changed:()->Unit={}){
  val value=num(k,d)
  line(t,(if(value==0)L("Выключен","Off") else "$value $unit")+note){fields(t,listOf(L("От ${range.first} до ${range.last} $unit","From ${range.first} to ${range.last} $unit") to value.toString())){v->
   val x=v[0].toIntOrNull()
   if(x!=null&&x in range){p.edit().putInt(k,x).apply();changed();update()} else toast(L("Значение вне диапазона","The value is out of range"))
  }}
 }
 private fun LinearLayout.slider(t:String,k:String,now:Int,lo:Int,hi:Int,unit:String){
  val r=line(t)
  val v=r.label("$now$unit",13,look.muted)
  r.addView(SeekBar(this@Main).apply{
   min=lo;max=hi;progress=now;contentDescription=t
   progressTintList=ColorStateList.valueOf(tint);thumbTintList=progressTintList
   setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
    override fun onStartTrackingTouch(b:SeekBar){}
    override fun onProgressChanged(b:SeekBar,x:Int,u:Boolean){v.text="$x$unit"}
    override fun onStopTrackingTouch(b:SeekBar){p.edit().putInt(k,b.progress).apply();update()}
   })
  },dp(140),dp(44))
 }
 private fun LinearLayout.colors(t:String,k:String,chosen:Int,choices:List<Int>){
  line(t)
  val strip=HorizontalScrollView(this@Main).apply{isHorizontalScrollBarEnabled=false}
  val r=LinearLayout(this@Main).apply{setPadding(0,0,0,dp(10))};strip.addView(r);addView(strip,-1,-2)
  choices.forEach{raw->
   val c=if(k.startsWith("ink"))raw else accent(raw)
   r.addView(TextView(this@Main).apply{
    gravity=Gravity.CENTER;textSize=16f;setTextColor(onAccent(c));background=box(c,22).apply{setStroke(dp(1),look.muted and 0xffffff or 0x55000000)}
    text=if(raw==chosen)"✓" else if(raw==SYSTEM_ACCENT)"A" else ""
    contentDescription=(if(raw==SYSTEM_ACCENT)L("Цвет обоев","Wallpaper color") else L("Цвет ","Color ")+"#%06X".format(c and 0xffffff))+(if(raw==chosen)L(", выбран",", selected") else "")
    setOnClickListener{p.edit().putInt(k,raw).apply();update()}
   },LinearLayout.LayoutParams(dp(44),dp(44)).apply{marginEnd=dp(10)})
  }
 }
 private val accents get()=listOf(0xff3987ff.toInt(),0xff42caff.toInt(),0xff946aff.toInt(),0xffff648b.toInt(),0xffe5383b.toInt(),0xffffa344.toInt())+(if(Build.VERSION.SDK_INT>=31)listOf(SYSTEM_ACCENT) else emptyList())
 private fun known(raw:Int)=if(raw==0)0xff3987ff.toInt() else if(raw==0xff398eff.toInt())0xff3987ff.toInt() else raw
 private fun LinearLayout.looks(selected:String,extra:List<Pair<String,String>>,pickLook:(String)->Unit){
  (LOOKS.map{it.id to it.title}+extra).forEach{(id,t)->
   val shown=if(id=="app")appLook() else look(id)
   val r=line(t)
   val swatch=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(shown.top,shown.bottom)).apply{cornerRadius=dp(12).toFloat();setStroke(dp(1),look.muted and 0xffffff or 0x66000000)}
   r.addView(TextView(this@Main).apply{
    background=swatch;gravity=Gravity.CENTER;textSize=16f;setTextColor(shown.text);text=if(id==selected)"✓" else ""
    contentDescription=if(id==selected)L("Выбрана","Selected") else null
   },dp(64),dp(38))
   r.setOnClickListener{pickLook(id)}
  }
 }

 // ---------- Настройки: страницы ----------
 private fun mainPage(){
  panel(if(on("sat"))look.selected else look.card).apply{
   toggle(L("Спутниковый интернет","Satellite internet"),"sat",false,if(on("sat"))L("${quality()} кбит/с · буфер ${bufferSeconds()} с · без загрузки картинок","${quality()} kbps · ${bufferSeconds()} s buffer · no pictures") else L("До 64 кбит/с, запас 60 с, без загрузки картинок","Up to 64 kbps, 60 s buffer, no pictures")){b->satellite(b)}
  }
  val used=Traffic.used(this,month());val cap=monthLimit()
  val rate=if(Live.rate>0)Live.rate else quality()
  panel().apply{
   setPadding(dp(18),dp(14),dp(18),dp(14));setOnClickListener{open("net")}
   row().apply{label(L("Трафик за месяц","Data this month"),16,look.text,true);label(if(cap>0)L("%.0f из %d МБ","%.0f of %d MB").format(used/1e6,num("limit")) else mb(used),15)}
   if(cap>0)addView(bar().apply{max=1000;progress=(used*1000/cap).toInt().coerceAtMost(1000)},LinearLayout.LayoutParams(-1,dp(6)).apply{topMargin=dp(10)})
   label(L("Сегодня ${mb(Traffic.used(this@Main,day()))}. ","Today ${mb(Traffic.used(this@Main,day()))}. ")+(if(cap>0)L("Остатка хватит примерно на %.0f ч при %d кбит/с","What is left lasts about %.0f h at %d kbps").format(hoursLeft(used,cap,rate),rate) else L("При $rate кбит/с уходит ≈%.0f МБ в час","$rate kbps uses ≈%.0f MB per hour").format(traffic(rate,3600)/1e6)),13,look.muted).setPadding(0,dp(8),0,0)
  }
  panel().apply{
   line(L("Станции","Stations"),L("Импорт, плейлисты, резервная копия","Import, playlists, backup")){open("stations")}
   line(L("Сеть и звук","Network and sound"),L("Качество, буфер, лимиты, таймер","Quality, buffer, limits, timer")){open("net")}
   line(L("Виджеты","Widgets"),L("Темы, цвета, содержимое","Themes, colors, content")){open("widgets")}
   line(L("Уведомления","Notifications"),if(allowed())L("Карточка разрешена","The card is allowed") else L("Нет доступа, нажмите для настройки","No access, tap to set up")){open("notify")}
   line(L("Обложки и анимация","Covers and animation"),policyNames[policies.indexOf(str("artTraffic","embedded")).coerceAtLeast(0)]){open("art")}
   line(L("Оформление","Appearance"),if(str("theme","graphite")=="auto")L("Авто, как в системе","Auto, same as the system") else look.title){open("look")}
  }
  panel().apply{
   val codes=listOf("auto","ru","en");val names=listOf(L("Как в телефоне","Same as the phone"),"Русский","English")
   line("Язык · Language",names[codes.indexOf(str("lang","auto")).coerceAtLeast(0)]){choose("Язык · Language",names){p.edit().putString("lang",codes[it]).apply();language();channels();update()}}
  }
  hint(L("Волна $version","Volna $version"))
 }
 private fun satellite(b:Boolean){
  val e=p.edit()
  if(b)e.putInt("beforeQuality",num("quality",64)).putInt("beforeBuffer",num("buffer",30)).putBoolean("beforeReserve",on("reserve"))
   .putInt("quality",minOf(64,num("quality",64))).putInt("buffer",60).putBoolean("reserve",true).putBoolean("auto",true)
  else if(p.contains("beforeQuality"))e.putInt("quality",num("beforeQuality",64)).putInt("buffer",num("beforeBuffer",30)).putBoolean("reserve",on("beforeReserve"))
  e.apply()
 }
 private fun stationsPage(){
  panel().apply{
   line(L("Добавить","Add"),L("Станция, файл M3U или ссылка","Station, M3U file or link")){add()}
   line(L("Экспорт в M3U","Export to M3U"),group.ifEmpty{L("Все станции","All stations")}){create(2,"audio/x-mpegurl","Volna.m3u")}
   line(L("Сортировка","Sorting"),L("По названию","By name")){choose(L("Порядок","Order"),listOf(L("А → Я","A → Z"),L("Я → А","Z → A"))){val l=stations().sortedBy{it.name.lowercase()};save(if(it==0)l else l.reversed());update()}}
  }
  head(L("Плейлисты","Playlists"))
  val all=stations()
  if(all.isEmpty())hint(L("Пока нет ни одного","None yet"))
  else panel().apply{all.groupingBy{it.group}.eachCount().forEach{(g,n)->line(g,L("Станций: $n","Stations: $n")){groupMenu(g)}}}
  head(L("Резервная копия","Backup"))
  panel().apply{
   line(L("Сохранить","Save"),L("Станции, избранное и настройки","Stations, favorites and settings")){create(3,"application/json","Volna-backup.json")}
   line(L("Восстановить","Restore"),L("Заменит текущие данные","Replaces the current data")){pick(4)}
  }
  hint(L("Копия содержит адреса потоков, в том числе личные токены доступа, если они есть в ссылках.","The backup contains stream addresses, including personal access tokens if the links have them."))
 }
 private fun netPage(){
  head(L("Экономия","Saving data"))
  panel().apply{
   val rates=if(on("sat"))listOf(32,64) else listOf(32,64,128,256)
   val real=quality()
   line(L("Качество вещания","Stream quality"),L("${num("quality",64)} кбит/с","${num("quality",64)} kbps")+(if(real<num("quality",64))L(" · сейчас $real для экономии"," · now $real to save data") else "")){choose(L("Целевой битрейт","Target bitrate"),rates.map{L("$it кбит/с  ·  ≈%.0f МБ/ч","$it kbps  ·  ≈%.0f MB/h").format(traffic(it,3600)/1e6)}){p.edit().putInt("quality",rates[it]).apply();update()}}
   toggle(L("Только Wi-Fi","Wi-Fi only"),"wifi",false,L("Останавливать радио без Wi-Fi","Stop the radio without Wi-Fi"))
   number(L("Лимит на месяц","Monthly limit"),"limit",0,L("МБ","MB"),0..1000000)
   number(L("Лимит на день","Daily limit"),"limitDay",0,L("МБ","MB"),0..100000)
   toggle(L("Экономить у границы лимита","Save data near the limit"),"saver",true,L("После 80 % лимита выбирать самый экономный поток","After 80% of the limit, use the lowest-data stream"))
   if(monthLimit()+dayLimit()>0)line(L("Израсходовано","Used"),L("Сегодня ${mb(Traffic.used(this@Main,day()))}, за месяц ${mb(Traffic.used(this@Main,month()))}","Today ${mb(Traffic.used(this@Main,day()))}, this month ${mb(Traffic.used(this@Main,month()))}"))
  }
  hint(L("Качество меняет расход, только если у станции есть экономный адрес или HLS с несколькими вариантами. Счёт приблизительный и не заменяет учёт оператора.","Quality changes data use only if the station has a low-data address or HLS with several variants. The count is approximate and does not replace your operator's."))
  panel().apply{
   val top=Usage.of(this@Main,listOf(day())).maxByOrNull{it.value.bytes}?.key
   line(L("Расход по станциям","Data by station"),L("Сегодня ","Today ")+mb(Traffic.used(this@Main,day()))+(if(top!=null)L(", больше всего $top",", most by $top") else "")){open("use")}
  }
  head(L("Воспроизведение","Playback"))
  panel().apply{
   toggle(L("Автоподключение","Reconnect automatically"),"auto",true,L("Восстанавливать эфир после обрыва","Resume the stream after a drop"))
   number(L("Буфер","Buffer"),"buffer",30,L("с","s"),5..300,if(Live.active)L(" · применится после остановки"," · applies after a stop") else "")
   toggle(L("Накопить запас до старта","Fill the buffer before starting"),"reserve",false,L("Эфир начнётся позже, но реже прервётся","Starts later but breaks up less often"))
   number(L("Таймер сна при каждом запуске","Sleep timer at every start"),"timer",0,L("мин","min"),0..720){Live.once=-1;if(Live.active)command("sleep")}
  }
 }
 private var span=0
 private fun span(seconds:Long):String{
  val m=(seconds+30)/60
  return if(m<60)L("$m мин","$m min") else L("${m/60} ч ${m%60} мин","${m/60} h ${m%60} min")
 }
 private fun links(n:Int)=if(L.en)(if(n==1)"1 connection" else "$n connections") else "$n "+plural(n,"подключение","подключения","подключений")
 private fun usePage(){
  val today=java.time.LocalDate.now()
  val days=when(span){0->listOf(today);1->listOf(today.minusDays(1));else->(6L downTo 0L).map{today.minusDays(it)}}
  val used=Usage.of(this,days.map{it.toString()})
  val total=days.sumOf{Traffic.used(this,it.toString())}
  col.row().apply{
   setPadding(0,0,0,dp(12))
   listOf(L("Сегодня","Today"),L("Вчера","Yesterday"),L("7 дней","7 days")).forEachIndexed{i,t->
    addView(TextView(this@Main).apply{
     text=t;textSize=15f;gravity=Gravity.CENTER;setTextColor(look.text);isSelected=i==span
     background=box(if(i==span)look.selected else look.card,22);setOnClickListener{span=i;show()}
    },LinearLayout.LayoutParams(0,dp(44),1f).apply{if(i>0)marginStart=dp(8)})
   }
  }
  panel().apply{
   setPadding(dp(18),dp(14),dp(18),dp(14))
   val all=used.values.fold(Use()){a,u->a+u}
   row().apply{label(mb(total),28,look.text,true);label(L("${span(all.seconds)} в эфире","${span(all.seconds)} on air"),14,look.muted)}
   fun fact(t:String,v:String)=row().apply{setPadding(0,dp(8),0,0);label(t,14,look.muted,true);label(v,14)}
   fact(L("При погашенном экране","With the screen off"),span(all.dark))
   fact(L("Подключений","Connections"),"${all.links}")
   if(span==2){
    val sums=days.map{Traffic.used(this@Main,it.toString())};val most=sums.max().coerceAtLeast(1)
    row().apply{
     gravity=Gravity.BOTTOM;setPadding(0,dp(14),0,0)
     days.forEachIndexed{i,d->
      val name=d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT,if(L.en)java.util.Locale.ENGLISH else java.util.Locale("ru"))
      addView(LinearLayout(this@Main).apply{
       orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL;contentDescription="$name, ${mb(sums[i])}"
       label("%.0f".format(sums[i]/1e6),12)
       addView(View(this@Main).apply{background=box(if(i==days.lastIndex)accent else look.muted,4)},LinearLayout.LayoutParams(-1,dp(3)+(dp(64)*sums[i]/most).toInt()).apply{topMargin=dp(3);bottomMargin=dp(3)})
       label(name,12,look.muted)
      },LinearLayout.LayoutParams(0,-2,1f).apply{if(i>0)marginStart=dp(8)})
     }
    }
   }
  }
  val rows=used.entries.filter{it.value.bytes>=50_000||it.value.seconds>=60}.sortedByDescending{it.value.bytes}
  // Обложки и импорт, а также байты, скачанные до появления отчёта.
  val rest=total-rows.sumOf{it.value.bytes}
  if(rows.isEmpty())hint(L("По станциям пока ничего нет. Отчёт заполняется, когда играет эфир.","Nothing by station yet. The report fills up while the radio plays."))
  if(rows.isNotEmpty()||rest>=50_000)panel().apply{
   val most=maxOf(rows.firstOrNull()?.value?.bytes?:0,rest,1)
   fun entry(name:String,bytes:Long,below:CharSequence){
    if(childCount>0)addView(View(this@Main).apply{setBackgroundColor(look.line)},-1,1)
    val box=LinearLayout(this@Main).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(12),0,dp(12))}
    addView(box,-1,-2)
    box.row().apply{label(name,16,look.text,true).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END};label(mb(bytes),16).setPadding(dp(10),0,0,0)}
    box.addView(bar().apply{max=1000;progress=(bytes*1000/most).toInt()},LinearLayout.LayoutParams(-1,dp(6)).apply{topMargin=dp(6);bottomMargin=dp(6)})
    box.label("",13,look.muted).text=below
   }
   val goal=num("quality",64)
   rows.forEach{(name,u)->
    val text=android.text.SpannableStringBuilder(span(u.seconds))
    if(u.kbps>0){
     text.append("  ·  ");val from=text.length
     text.append(L("${u.kbps} кбит/с","${u.kbps} kbps"))
     // Тот же запас, что у оранжевой скорости в плеере.
     if(u.kbps>goal*13/10)text.setSpan(android.text.style.ForegroundColorSpan(readable(0xffffa344.toInt(),look.ground)),from,text.length,0)
    }
    entry(name,u.bytes,text.append("  ·  ").append(links(u.links)))
   }
   if(rest>=50_000)entry(L("Прочее","Other"),rest,L("Обложки, импорт и расход до появления отчёта","Covers, imports and data used before this report"))
  }
  hint(L("Оранжевым отмечена скорость выше выбранного качества. Отчёт хранится на телефоне 31 день.","Orange marks a speed above the chosen quality. The report is kept on the phone for 31 days."))
 }
 private val policies=listOf("embedded","network","off")
 private val policyNames get()=listOf(L("Экономия: только из потока","Saving: from the stream only"),L("Загружать по ссылке из потока","Download from the stream's link"),L("Обложки отключены","Covers are off"))
 private fun artPage(){
  panel().apply{
   val modes=listOf("auto","wave","static")
   val names=listOf(L("Обложка или эквалайзер","Cover or equalizer"),L("Всегда эквалайзер","Always equalizer"),L("Статичная иконка","Static icon"))
   line(L("Изображение","Picture"),names[modes.indexOf(str("artMode","auto")).coerceAtLeast(0)]){choose(L("Изображение","Picture"),names){p.edit().putString("artMode",modes[it]).apply();update()}}
   val policy=str("artTraffic","embedded")
   line(L("Загрузка обложек","Cover download"),policyNames[policies.indexOf(policy).coerceAtLeast(0)]+(if(policy=="network"&&on("sat"))L(" · отключено спутниковым режимом"," · turned off by satellite mode") else "")){choose(L("Загрузка обложек","Cover download"),policyNames){p.edit().putString("artTraffic",policies[it]).apply();update()}}
  }
  panel().apply{
   toggle(L("Анимация в плеере","Animation in the player"),"eqPlayer",true,L("Только в эфире","Only while live"))
   toggle(L("Анимация в виджете","Animation in the widget"),"eqHome",true,L("Рядом с названием станции","Next to the station name"))
  }
 }
 private fun lookPage(){
  head(L("Тема программы","App theme"))
  panel().apply{looks(str("theme","graphite"),listOf("auto" to L("Авто: днём иней, ночью графит","Auto: frost by day, graphite by night"))){p.edit().putString("theme",it).apply();update()}}
  panel().apply{
   colors(L("Акцент","Accent"),"accent",known(num("accent")),accents)
   if(!look.pro)slider(L("Скругление карточек","Card corners"),"curve",num("curve",22).coerceIn(0,32),0,32," dp")
   val sizes=listOf(L("Малый","Small"),L("Средний","Medium"),L("Крупный","Large"))
   line(L("Размер текста","Text size"),sizes[(num("scale")/2+1).coerceIn(0,2)]){choose(L("Размер текста","Text size"),sizes){p.edit().putInt("scale",(it-1)*2).apply();update()}}
  }
  if(look.pro)hint(L("В строгих темах главный экран одноцветный и без скруглений. Акцент виден в настройках и виджете.","In the Pro themes the main screen is monochrome with square corners. The accent shows in settings and the widget."))
  hint(L("Буква A берёт акцент из цвета обоев телефона (Android 12 и новее).","The letter A takes the accent from the phone's wallpaper (Android 12 and newer)."))
 }

 // ---------- Виджеты и уведомления ----------
 private val widgetKeys=listOf("ink","accent","opacity","radius","font","station","rate","clock","progress","details","wtheme")
 private fun widgetPage(){
  notice=false
  val ids=Widget.ids(this).sorted()
  if(ids.size==1)wid=ids.first().toString() else if(wid !in ids.map{it.toString()})wid=""
  if(ids.isEmpty())hint(L("Виджет ещё не добавлен на рабочий стол. Настройки применятся, когда вы его добавите.","The widget is not on the home screen yet. The settings will apply when you add it."))
  if(ids.size>1)panel().apply{
   val manager=android.appwidget.AppWidgetManager.getInstance(this@Main)
   val names=listOf(L("Общие настройки","Shared settings"))+ids.mapIndexed{i,id->
    val o=manager.getAppWidgetOptions(id)
    L("Виджет","Widget")+" ${i+1} · ${o.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)} × ${o.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)} dp"
   }
   val keys=listOf("")+ids.map{it.toString()}
   line(L("Настроить","Set up"),names[keys.indexOf(wid).coerceAtLeast(0)]){choose(L("Виджет","Widget"),names){wid=keys[it];update()}}
   fun reset(which:List<String>){val e=p.edit();which.forEach{id->widgetKeys.forEach{e.remove(it+id)}};e.apply();update()}
   if(wid.isEmpty())line(L("Применить ко всем виджетам","Apply to all widgets"),L("Сбросить индивидуальные значения","Reset individual values")){reset(ids.map{it.toString()})}
   else line(L("Сбросить этот виджет","Reset this widget"),L("Использовать общие значения","Use the shared values")){reset(listOf(wid))}
  }
  design(wid)
 }
 private fun notifyPage(){
  notice=true
  val nm=channels()
  panel().apply{
   toggle(L("Дополнительная карточка","Extra card"),"extra",false,L("Отдельно от плеера Android","Separate from the Android player")){if(it&&!allowed())permission()}
   line(L("Разрешение","Permission"),if(allowed())L("Карточка разрешена","The card is allowed") else L("Нет доступа, нажмите для настройки","No access, tap to set up")){if(nm.areNotificationsEnabled())sys("panel") else permission()}
   line(L("Проверить карточку","Test the card"),L("Показать на 20 секунд без запуска потока","Show for 20 seconds without starting the stream")){
    if(!allowed()){if(!nm.areNotificationsEnabled())permission() else sys("panel")}
    else{
     nm.notify(783,Notification.Builder(this@Main,"panel").setSmallIcon(R.drawable.status_wave).setShowWhen(false).setTimeoutAfter(20000)
      .setStyle(Notification.DecoratedCustomViewStyle()).setContentTitle(L("Проверка уведомлений","Notification test")).setContentIntent(Widget.open(this@Main))
      .setCustomContentView(Widget.card(this@Main,"N",275,46)).setCustomBigContentView(Widget.card(this@Main,"N",295,102)).build())
     toast(L("Откройте шторку и разверните карточку","Open the notification shade and expand the card"))
    }
   }
   line(L("Системный медиаплеер","System media player"),if(nm.getNotificationChannel("radio").importance==0)L("Канал отключён","The channel is off") else L("Настройки канала Android","Android channel settings")){sys("radio")}
  }
  design("N")
 }
 private fun design(k:String){
  val st=style(k)
  head(L("Предпросмотр","Preview"))
  val width=(resources.configuration.screenWidthDp-32).coerceIn(220,450)
  val preview=Widget.card(this,k,if(k=="N")295 else width,100,true).apply(this,col)
  fun disable(v:View){v.setOnClickListener(null);v.isClickable=false;if(v is ViewGroup)for(i in 0 until v.childCount)disable(v.getChildAt(i))}
  disable(preview)
  col.addView(preview,LinearLayout.LayoutParams(-1,dp(104)).apply{bottomMargin=dp(14)})
  head(L("Тема","Theme"))
  panel().apply{
   looks(themeId(k),listOf("auto" to L("Авто: днём иней, ночью графит","Auto: frost by day, graphite by night"),"app" to L("Как в программе","Same as the app"))){id->
    // Новая тема задаёт свои цвет текста и прозрачность.
    p.edit().putString("wtheme$k",id).remove("ink$k").remove("opacity$k").apply();update()
   }
  }
  panel().apply{
   val chosen=if(p.contains("accent$k"))num("accent$k") else if(k=="N")0 else num("accent")
   colors(L("Акцент","Accent"),"accent$k",known(chosen),accents)
   colors(L("Цвет текста","Text color"),"ink$k",st.ink,listOf(Color.WHITE,0xff14161a.toInt(),0xff9fc9ff.toInt(),0xffd1b3ff.toInt(),0xffffdfbb.toInt()))
   slider(L("Непрозрачность","Opacity"),"opacity$k",st.opacity,0,100,"%")
   slider(L("Скругление","Corners"),"radius$k",st.radius,0,40," dp")
   slider(L("Размер текста","Text size"),"font$k",st.font,11,22," sp")
  }
  head(L("Что показывать","What to show"))
  panel().apply{
   listOf("station" to L("Название станции","Station name"),"rate" to L("Битрейт","Bitrate"),"clock" to L("Время в эфире","Time on air"),"progress" to L("Полоса буфера","Buffer bar"),"details" to L("Текущая композиция","Current track")).forEach{(key,t)->toggle(t,key+k,k=="N"||on(key,true))}
  }
  hint(if(k=="N")L("Вид системного плеера определяет Android. Разверните карточку, чтобы увидеть все поля.","Android decides how the system player looks. Expand the card to see every field.") else L("Обои просвечивают, но не размываются: Android не даёт этого сторонним виджетам. Растяните виджет, чтобы увидеть больше сведений.","The wallpaper shows through but is not blurred: Android does not allow that for third-party widgets. Stretch the widget to see more."))
 }
 private fun permission(){
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0&&(!on("asked")||shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS"))){
   p.edit().putBoolean("asked",true).apply()
   requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),71)
  }else sys("")
 }
 private fun sys(channel:String){
  val i=Intent(if(channel=="")"android.settings.APP_NOTIFICATION_SETTINGS" else "android.settings.CHANNEL_NOTIFICATION_SETTINGS")
   .putExtra("android.provider.extra.APP_PACKAGE",packageName).putExtra("android.provider.extra.CHANNEL_ID",channel)
  runCatching{startActivity(i)}.onFailure{startActivity(Intent("android.settings.APPLICATION_DETAILS_SETTINGS",Uri.parse("package:$packageName")))}
 }
 override fun onRequestPermissionsResult(code:Int,a:Array<out String>,v:IntArray){super.onRequestPermissionsResult(code,a,v);update()}
}
