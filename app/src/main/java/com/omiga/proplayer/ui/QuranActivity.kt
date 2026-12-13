// OMIGA-QURAN-NEW: emerald glass design
package com.omiga.proplayer.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omiga.proplayer.R

class QuranActivity : AppCompatActivity() {
  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean { SoundHelper.onKey(event); return super.dispatchKeyEvent(event) }


  private lateinit var rvReciters: RecyclerView
  private lateinit var rvSurahs: RecyclerView
  private lateinit var tvReciterTitle: TextView
  private lateinit var etSearch: EditText

  private var allReciters = QuranVault.reciters
  private var selectedReciter = allReciters[0]
  private var currentSurahs: List<StreamChannel> = emptyList()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState); SoundHelper.init(this)
    ImmersiveHelper.applyLandscapeFullscreen(this)
    setContentView(R.layout.activity_quran)
    findViewById<View>(R.id.btnLiveMakkah)?.let { liveFocus06(it) }
    findViewById<View>(R.id.btnLiveMadinah)?.let { liveFocus06(it) }

    findViewById<View>(R.id.btnQuranBack).setOnClickListener { finish() }

    rvReciters = findViewById(R.id.rvReciters)
    rvSurahs = findViewById(R.id.rvSurahs)
    tvReciterTitle = findViewById(R.id.tvCurrentReciterTitle)
    etSearch = findViewById(R.id.etQuranSearch)

    rvReciters.layoutManager = LinearLayoutManager(this)
    rvSurahs.layoutManager = LinearLayoutManager(this)

    // تشغيل بث الحرمين الشريفين المباشر
    findViewById<View>(R.id.btnLiveMakkah)?.setOnClickListener {
      playStreamDirect(QuranVault.liveMakkah)
    }
    findViewById<View>(R.id.btnLiveMadinah)?.setOnClickListener {
      playStreamDirect(QuranVault.liveMadinah)
    }

    rvReciters.adapter = ReciterAdapter(allReciters) { reciter ->
      selectedReciter = reciter
      loadSurahsForReciter(reciter)
    }

    loadSurahsForReciter(selectedReciter)
    garden15=Garden15(this){makkah15->
      playStreamDirect(if(makkah15)QuranVault.liveMakkah else QuranVault.liveMadinah)
    }.also { it.install() }

    etSearch.addTextChangedListener(object : TextWatcher {
      override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
      override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
        val q = s?.toString()?.trim() ?: ""
        filterContent(q)
      }
      override fun afterTextChanged(s: Editable?) {}
    })
  }

  private fun loadSurahsForReciter(reciter: QuranReciter) {
    tvReciterTitle.text = "📖 المصحف بصوت: الشيخ ${reciter.name} (${reciter.rewaya})"
    val list = mutableListOf<StreamChannel>()
    QuranVault.surahs.forEachIndexed { index, name ->
      val sNum = index + 1
      val numStr = sNum.toString().padStart(3, '0')
      val startPg = QuranLibrary.SURAH_START_PAGE.getOrElse(index) { 1 }
      list.add(
        StreamChannel(
          id = "quran_${reciter.id}_$numStr",
          num = sNum,
          name = "سورة $name",
          logo = QuranLibrary.getMushafPageImageUrl(startPg),
          groupName = reciter.name,
          streamUrl = "${reciter.serverUrl}$numStr.mp3",
          epgNow = "الشيخ ${reciter.name} • صفحة $startPg",
          surahNumber = sNum
        )
      )
    }
    currentSurahs = list
    renderSurahList(currentSurahs)
  }

  private fun renderSurahList(list: List<StreamChannel>) {
    rvSurahs.adapter = SurahAdapter(list) { surahChannel, pos ->
      PlayerSession.channelList = list
      PlayerSession.currentIndex = pos
      val itn = Intent(this, FullPlayerActivity::class.java)
      itn.putExtra("IS_QURAN_MODE", true)
      startActivity(itn)
    }
  }

  private fun filterContent(query: String) {
    if (query.isEmpty()) {
      rvReciters.adapter = ReciterAdapter(allReciters) { reciter ->
        selectedReciter = reciter
        loadSurahsForReciter(reciter)
      }
      renderSurahList(currentSurahs)
      return
    }
    val filteredReciters = allReciters.filter { it.name.contains(query, true) || it.rewaya.contains(query, true) }
    rvReciters.adapter = ReciterAdapter(filteredReciters) { reciter ->
      selectedReciter = reciter
      loadSurahsForReciter(reciter)
    }
    val filteredSurahs = currentSurahs.filter { it.name.contains(query, true) }
    renderSurahList(filteredSurahs)
  }

  private var garden15:Garden15?=null
  override fun onStop(){garden15?.stop();super.onStop()}
  override fun onDestroy(){garden15?.destroy();garden15=null;super.onDestroy()}
  private fun liveFocus06(v: View) {
    v.isFocusable = true
    val density = v.resources.displayMetrics.density
    val ring = android.graphics.drawable.GradientDrawable().apply {
      setCornerRadius(12f * density)
      setColor(0x18FFD166)
      setStroke((3f * density + 0.5f).toInt().coerceAtLeast(2), 0xFFFFD166.toInt())
    }
    fun paint06() {
      v.overlay.remove(ring)
      if (v.isFocused && v.width > 0 && v.height > 0) {
        ring.setBounds(0, 0, v.width, v.height)
        v.overlay.add(ring)
      }
    }
    val prior = v.onFocusChangeListener
    v.onFocusChangeListener = View.OnFocusChangeListener { view, focused ->
      prior?.onFocusChange(view, focused)
      paint06()
    }
    v.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> paint06() }
    paint06()
  }

  private fun playStreamDirect(channel: StreamChannel) {
    PlayerSession.channelList = listOf(channel)
    PlayerSession.currentIndex = 0
    startActivity(Intent(this, FullPlayerActivity::class.java)
        .putExtra("com.omiga.proplayer.STANDALONE_HARAM_LIVE", true))
  }

  inner class ReciterAdapter(
    private val list: List<QuranReciter>,
    private val onClick: (QuranReciter) -> Unit
  ) : RecyclerView.Adapter<ReciterAdapter.VH>() {

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
      val name: TextView = v.findViewById(R.id.tvReciterName)
      val rewaya: TextView = v.findViewById(R.id.tvReciterRewaya)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
      val v = LayoutInflater.from(parent.context).inflate(R.layout.item_quran_reciter_card, parent, false)
      return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
      val item = list[position]
      holder.name.text = item.name
      holder.rewaya.text = item.rewaya
      holder.itemView.isSelected = (item.id == selectedReciter.id)
      holder.itemView.setOnClickListener {
        val prevIdx = list.indexOf(selectedReciter)
        selectedReciter = item
        if (prevIdx != -1) notifyItemChanged(prevIdx)
        notifyItemChanged(position)
        onClick(item)
      }
    }

    override fun getItemCount() = list.size
  }

  inner class SurahAdapter(
    private val list: List<StreamChannel>,
    private val onClick: (StreamChannel, Int) -> Unit
  ) : RecyclerView.Adapter<SurahAdapter.VH>() {

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
      val num: TextView = v.findViewById(R.id.tvSurahNumber)
      val name: TextView = v.findViewById(R.id.tvSurahName)
      val details: TextView = v.findViewById(R.id.tvSurahDetails)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
      val v = LayoutInflater.from(parent.context).inflate(R.layout.item_quran_surah_card, parent, false)
      return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
      val item = list[position]
      holder.num.text = "${item.surahNumber}"
      holder.name.text = item.name
      val startPg = QuranLibrary.SURAH_START_PAGE.getOrElse(item.surahNumber - 1) { 1 }
      holder.details.text = "مصحف التجويد الشريف • تبدأ من صفحة $startPg"
      holder.itemView.setOnClickListener { onClick(item, position) }
    }

    override fun getItemCount() = list.size
  }
}

// OMIGA Q15 unified hub. Files are downloaded on demand, never put in the APK.
private class Garden15(val a:android.app.Activity,val live:(Boolean)->Unit){
 private val prefs=a.getSharedPreferences("garden15",0)
 private val gold=0xffffce66.toInt();private val ivory=0xfffff4da.toInt();private val green=0xff062c26.toInt()
 private val handler=android.os.Handler(android.os.Looper.getMainLooper())
 private val pool=java.util.concurrent.Executors.newFixedThreadPool(3)
 private val client=okhttp3.OkHttpClient.Builder().connectTimeout(12,java.util.concurrent.TimeUnit.SECONDS).readTimeout(35,java.util.concurrent.TimeUnit.SECONDS).followSslRedirects(false).build()
 private val dialogs=java.util.LinkedHashSet<android.app.Dialog>()
 private var sound:android.media.MediaPlayer?=null
 private var soundLabel:android.widget.TextView?=null
 private var audioOwner:android.app.Dialog?=null
 private val file=java.io.File(a.filesDir,"warsh-dar-1436.pdf")
 private val names=QuranVault.surahs
 private val chapters=intArrayOf(1,2,50,77,106,128,151,177,187,208,221,235,249,255,262,267,282,293,305,312,322,332,342,350,359,367,377,385,396,404,411,415,418,428,434,440,446,453,458,467,477,483,489,496,499,502,507,511,515,518,520,523,526,528,531,534,537,542,545,549,551,553,554,556,558,560,562,564,566,568,570,572,574,575,577,578,580,582,583,585,586,587,587,589,590,591,591,592,593,594,595,595,596,596,597,597,598,598,599,599,600,600,601,601,601,602,602,602,603,603,603,604,604,604)
 private val parts=intArrayOf(1,22,42,62,82,102,121,142,162,182,201,222,242,262,282,302,322,342,362,382,402,422,442,462,482,502,522,542,562,582)
 private val hizb=intArrayOf(1,11,22,32,42,51,62,72,82,92,102,112,121,132,142,151,162,173,182,192,201,212,222,231,242,252,262,272,282,292,302,312,322,332,342,352,362,371,382,392,402,413,422,431,442,451,462,472,482,491,502,513,522,531,542,553,562,572,582,591)
 private val choice=android.widget.LinearLayout.VERTICAL
 private fun d(n:Int)=(n*a.resources.displayMetrics.density+0.5f).toInt()
 private fun panel(color:Int=green,edge:Int=0x6677b292,wide:Int=1)=android.graphics.drawable.GradientDrawable().apply{setColor(color);cornerRadius=d(9).toFloat();setStroke(d(wide),edge)}
 private fun bar(vertical:Boolean=true)=android.widget.LinearLayout(a).apply{orientation=if(vertical)choice else 0;gravity=17;layoutDirection=0}
 private fun text(s:String,size:Float=16f)=android.widget.TextView(a).apply{text=s;textSize=size;setTextColor(ivory);gravity=17;textDirection=4;setPadding(d(5),0,d(5),0)}
 private fun weight(row:Boolean=true)=android.widget.LinearLayout.LayoutParams(if(row)0 else -1,if(row)-1 else 0,1f).apply{setMargins(d(3),d(2),d(3),d(2))}
 private fun style(v:android.widget.TextView,selected:Boolean){v.background=if(selected)panel(0xff165949.toInt(),gold,3) else panel(0xb005251f.toInt());v.setTextColor(if(selected)gold else ivory)}
 private fun button(s:String,fn:()->Unit)=text(s,15f).apply{id=android.view.View.generateViewId();isFocusable=true;isClickable=true;maxLines=2;style(this,false);setOnFocusChangeListener{_,f->style(this,f)};setOnClickListener{fn()}}
 private fun tell(s:String){android.widget.Toast.makeText(a,s,android.widget.Toast.LENGTH_LONG).show()}
 fun install(){
  val m=a.findViewById<android.view.View>(R.id.btnLiveMakkah);val n=a.findViewById<android.view.View>(R.id.btnLiveMadinah)
  val strip=m.parent as android.widget.LinearLayout
  if(n.parent!==strip)return
  strip.removeAllViews();strip.layoutDirection=0;strip.setPadding(0,0,0,0);strip.layoutParams=strip.layoutParams.apply{height=d(if(a.resources.configuration.screenHeightDp<400)93 else 106)}
  val left=bar();val right=bar();val mecca=button("مكة المكرمة  •  مباشر"){m.performClick()};val medina=button("المدينة المنورة  •  مباشر"){n.performClick()}
  mecca.id=m.id;medina.id=n.id
  val book=button("۞  المصحف الشريف  ۞\nورش عن نافع  •  التجويد الملوّن"){openBook()};book.textSize=16f
  book.background=panel(0xe808332c.toInt(),gold,1);book.setTextColor(gold)
  val radios=button("إذاعات القرآن الكريم"){stations()};val ram=button("هلال رمضان  •  الإمساكية"){ramadan()}
  left.addView(mecca,weight(false));left.addView(radios,weight(false));right.addView(medina,weight(false));right.addView(ram,weight(false))
  strip.addView(left,weight());strip.addView(book,weight());strip.addView(right,weight())
  var low=false
  for(v in listOf(mecca,radios,medina,ram)){
   v.setOnFocusChangeListener{_,f->style(v,f);if(f)low=v===radios || v===ram}
   if(v===mecca || v===radios)v.nextFocusRightId=book.id else v.nextFocusLeftId=book.id
  }
  book.setOnFocusChangeListener{_,f->style(book,f);if(f){book.nextFocusLeftId=if(low)radios.id else mecca.id;book.nextFocusRightId=if(low)ram.id else medina.id}}
  mecca.nextFocusDownId=radios.id;medina.nextFocusDownId=ram.id;radios.nextFocusUpId=mecca.id;ram.nextFocusUpId=medina.id
  book.nextFocusUpId=R.id.etQuranSearch;book.nextFocusDownId=R.id.rvSurahs
  for(v in listOf(mecca,medina,book,radios,ram))v.setOnKeyListener{_,k,e->
   if(k==20 && (v===book || v===ram || v===radios) && e.action==0){
    val rv=a.findViewById<android.view.ViewGroup>(if(v===radios)R.id.rvReciters else R.id.rvSurahs)
    rv.getChildAt(0)?.requestFocus()?:false
   }else false
  }
 }
 fun stop(){sound?.release();sound=null;soundLabel?.text="توقف الصوت";soundLabel=null;audioOwner=null}
 fun destroy(){stop();for(z in dialogs.toList())z.dismiss();pool.shutdownNow();handler.removeCallbacksAndMessages(null)}
 private fun pop(root:android.view.View,full:Boolean=false):android.app.Dialog{
  val z=android.app.Dialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen);z.setContentView(root);dialogs.add(z)
  z.setOnDismissListener{dialogs.remove(z);if(audioOwner===z)stop()};z.show()
  z.window?.apply{setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if(full)0xff031712.toInt() else 0xeb031712.toInt()));decorView.systemUiVisibility=5894;setLayout(-1,-1);addFlags(128)}
  return z
 }
 private fun wrap(title:String)=bar().apply{setPadding(d(16),d(6),d(16),d(6));addView(text(title,19f).apply{setTextColor(gold)},-1,d(37))}
 private fun menu(title:String,rows:List<String>,start:Int=0,click:(Int)->Unit){
  if(rows.isEmpty()){tell("لا توجد عناصر محفوظة");return}
  val base=wrap(title)
  if(title.startsWith("رمضان")){
   base.background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,intArrayOf(0xff08152b.toInt(),0xff10493d.toInt(),0xff705225.toInt()))
  }
  val list=android.widget.ListView(a);list.dividerHeight=d(3);list.isFocusable=true
  list.adapter=object:android.widget.BaseAdapter(){
   override fun getCount()=rows.size
   override fun getItem(i:Int)=rows[i]
   override fun getItemId(i:Int)=i.toLong()
   override fun getView(i:Int,old:android.view.View?,parent:android.view.ViewGroup):android.view.View{
    val v=text(rows[i],16f);v.layoutParams=android.widget.AbsListView.LayoutParams(-1,d(48));v.maxLines=2
    v.background=android.graphics.drawable.StateListDrawable().apply{addState(intArrayOf(android.R.attr.state_selected),panel(0xff165949.toInt(),gold,3));addState(intArrayOf(android.R.attr.state_pressed),panel(green,gold,3));addState(intArrayOf(),panel())};return v
   }
  }
  base.addView(list,weight(false));val z=pop(base);list.setOnItemClickListener{_,_,i,_->z.dismiss();click(i)};list.requestFocus();list.setSelection(start.coerceIn(rows.indices))
 }
 private fun info(title:String,body:String){val b=wrap(title);val scroll=android.widget.ScrollView(a);scroll.addView(text(body,19f).apply{gravity=android.view.Gravity.RIGHT;setLineSpacing(d(5).toFloat(),1.12f);setTextIsSelectable(false)});b.addView(scroll,weight(false));pop(b);scroll.requestFocus()}
 private fun get(url:String):String=client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use{r->check(r.isSuccessful);r.body!!.string()}
 private fun audio(z:android.app.Dialog,label:android.widget.TextView,name:String,url:String,loop:Boolean=false){
  stop();val p=android.media.MediaPlayer();sound=p;audioOwner=z;soundLabel=label;label.text="جارٍ الاتصال • $name"
  fun failed(){if(sound===p){stop();label.text="تعذّر تشغيل $name • جرّب مجددًا"}}
  try{p.setOnPreparedListener{if(sound===it){it.isLooping=loop;it.start();label.text="${if(loop)"تكرار" else "استماع"} • $name"}}
   p.setOnErrorListener{_,_,_->failed();true};p.setOnCompletionListener{if(sound===it)stop()};p.setDataSource(url);p.prepareAsync()
  }catch(_:Exception){failed()}
 }
 private fun stations(){
  val rows=listOf("الجزائر • إذاعة القرآن الكريم" to "https://webradio1.tda.dz:8001/Coran_64K.mp3","السعودية • إذاعة القرآن الكريم" to "https://stream.radiojar.com/0tpy1h0kxtzuv","مصر • القرآن الكريم من القاهرة" to "https://stream.radiojar.com/8s5u5tpdtwzuv","المغرب • محمد السادس للقرآن الكريم • موقع الإذاعة ↗" to "https://www.snrt.ma/fr/idaat-mohammed-assadiss","تفسير القرآن الكريم" to "https://backup.qurango.net/radio/tafseer","تلاوات • مشاري العفاسي" to "https://qurango.net/radio/mishary_alafasi")
  fun pick(i:Int){menu("إذاعات القرآن الكريم",rows.map{it.first},i){j->
   if(j==3){try{a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(rows[j].second)))}catch(_:Exception){tell("تحتاج متصفحًا لفتح موقع الإذاعة المغربية")};return@menu}
   val b=wrap("إذاعات القرآن الكريم");val title=text(rows[j].first,24f);val status=text("",16f);b.addView(title,weight(false));b.addView(status,-1,d(50));val z=pop(b)
   fun play(){audio(z,status,rows[j].first,rows[j].second)}
   val actions=bar(false);actions.addView(button("اختيار إذاعة"){z.dismiss();pick(j)},weight());actions.addView(button("تشغيل / إيقاف"){if(sound==null)play() else stop()},weight());b.addView(actions,-1,d(56));play()
  }};pick(0)
 }
 private fun openBook(){
  if(file.length()==170337614L){reader();return}
  menu("مصحف التجويد • ورش عن نافع من طريق الأزرق",listOf("تنزيل نسخة دار المعرفة من السبيل • ١٦٢ م.ب تقريبًا • للقراءة دون إنترنت","التعرّف على الطبعة ومصدرها","رجوع")){when(it){
   0->download()
   1->info("مصحف التجويد الملوّن","دار المعرفة • دمشق • طبعة ١٤٣٦ هـ\nرواية ورش عن نافع من طريق الأزرق. الصور والألوان ودليل الأحكام من النسخة المطبوعة، وليست نصًا مولّدًا.\nالمصدر: ar.assabile.com/telecharger-le-coran-pdf/tajwid-warsh\nيُحفظ الملف على جهازك فقط عند اختيار التنزيل. استخدمه وفق حقوق الناشر.")
  }}
 }
 private var downloading=false
 private fun download(){
  if(downloading){tell("تنزيل جارٍ");return};downloading=true
  val b=wrap("تنزيل مصحف ورش");val status=text("بدء التنزيل…",19f);b.addView(status,weight(false));b.addView(text("رجوع لإيقاف التنزيل • يمكنك المتابعة لاحقًا"),-1,d(42));val z=pop(b)
  if(java.io.File(a.filesDir,"warsh15.part").length()>=170337614L)java.io.File(a.filesDir,"warsh15.part").delete()
  val call=client.newCall(okhttp3.Request.Builder().url("https://ar.assabile.com/media/pdf-mushaf/tajwid-warsh/tajwid-warsh.pdf").header("Range","bytes="+java.io.File(a.filesDir,"warsh15.part").length()+"-").build())
  z.setOnDismissListener{dialogs.remove(z);call.cancel()}
  pool.execute{
   val tmp=java.io.File(a.filesDir,"warsh15.part");val max=170337614L
   var msg="تعذّر التنزيل • تحقق من الاتصال والمساحة ثم أعد المحاولة"
   try{
    if(tmp.length()>=max)tmp.delete()
    check(a.filesDir.usableSpace>max-tmp.length()+10485760L)
    call.execute().use{r->
     if(r.code==416)tmp.delete();check(r.isSuccessful);val append=r.code==206
     if(append)check(r.header("Content-Range").orEmpty().startsWith("bytes ${tmp.length()}-"))
     var total=if(append)tmp.length() else 0L;var shown=-1
     java.io.FileOutputStream(tmp,append).use{out->val input=r.body!!.byteStream();val buf=ByteArray(65536)
      while(true){val n=input.read(buf);if(n<0)break;total+=n;check(total<=max);out.write(buf,0,n);val pct=(total*100/max).toInt();if(pct!=shown){shown=pct;handler.post{status.text="مصحف التجويد   •   $pct %"}}}
     }
    }
    check(tmp.length()==max);msg="تعذّر مطابقة النسخة المفهرسة • لم يُفتح الملف"
    val digest=java.security.MessageDigest.getInstance("SHA-256");tmp.inputStream().use{val buf=ByteArray(65536);while(true){val n=it.read(buf);if(n<0)break;digest.update(buf,0,n)}}
    val sha=digest.digest().joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
    if(sha!="49d1eb9d9fc4eec031c43abc125ee7767059f6309d4d683b88374d166fa93b44"){tmp.delete();error("edition")}
    check(tmp.renameTo(file));msg=""
   }catch(_:Exception){}
   handler.post{downloading=false;if(z.isShowing){z.dismiss();if(msg.isEmpty())reader() else tell(msg)}}
  }
 }
 private fun reader(start:Int=prefs.getInt("page",1)){
  val base=bar();val heading=text("",14f).apply{setTextColor(gold)};val sheets=bar(false).apply{clipChildren=true};val foot=text("← التالي   •   السابق →   |   OK الفهرس والخيارات   •   ↑ تكبير   •   رجوع للتصغير",13f)
  val left=android.widget.ImageView(a);val right=android.widget.ImageView(a)
  sheets.addView(left,weight());sheets.addView(right,weight());base.addView(heading,-1,d(26));base.addView(sheets,weight(false));base.addView(foot,-1,d(30));val z=pop(base,true)
  var page=start.coerceIn(1,604);var single=prefs.getBoolean("single",false);var dark=prefs.getBoolean("dark",false);var serial=0;var task:java.util.concurrent.Future<*>?=null
  var zoom=1;var pan=0f
  fun draw(){
   if(!z.isShowing)return
   prefs.edit().putInt("page",page).putBoolean("single",single).putBoolean("dark",dark).apply()
   val ticket=++serial;task?.cancel(false);val p=page;val two=!single && p<604 && zoom==1
   left.visibility=if(two)0 else 8;left.setImageDrawable(null);right.setImageDrawable(null);val h=if(two)"$p  •  ${p+1}" else "$p"
   heading.text="ورش عن نافع   |   $h   •   جارٍ العرض…";pan=0f;right.translationY=0f;right.scaleX=zoom.toFloat();right.scaleY=zoom.toFloat()
   val tint=if(dark)android.graphics.ColorMatrixColorFilter(floatArrayOf(-1f,0f,0f,0f,255f,0f,-1f,0f,0f,255f,0f,0f,-1f,0f,255f,0f,0f,0f,1f,0f)) else null
   left.colorFilter=tint;right.colorFilter=tint
   task=pool.submit{
    try{
     val images=ArrayList<android.graphics.Bitmap>()
     android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.MODE_READ_ONLY).use{fd->android.graphics.pdf.PdfRenderer(fd).use{pdf->
      check(pdf.pageCount==606)
      for(i in p..(if(two)p+1 else p))pdf.openPage(i+1).use{pg->
       val w=if(two)960 else 1340;val bmp=android.graphics.Bitmap.createBitmap(w,w*pg.height/pg.width,android.graphics.Bitmap.Config.ARGB_8888);bmp.eraseColor(-1);pg.render(bmp,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);images.add(bmp)
      }
     }}
     handler.post{if(z.isShowing && serial==ticket){right.setImageBitmap(images[0]);if(two)left.setImageBitmap(images[1]);heading.text="ورش عن نافع   •   دار المعرفة   |   $h   |   الجزء ${parts.count{it<=p}}   ${if(dark)"• ألوان ليلية معكوسة" else ""}"}}
    }catch(_:Exception){handler.post{if(ticket==serial)heading.text="تعذّر عرض الصفحة • أعد فتح المصحف"}}
   }
  }
  fun go(p:Int){page=p.coerceIn(1,604);zoom=1;draw()}
  fun suras(title:String,fn:(Int)->Unit){menu(title,names.mapIndexed{i,v->"${i+1}  •  $v   |   ص ${chapters[i]}"},chapters.indexOfLast{it<=page}){fn(it)}}
  fun options(){
   val opts=listOf("فهرس السور","الأجزاء • ٣٠","الأحزاب • ٦٠","بحث باسم السورة أو رقم الصفحة","إضافة / إزالة علامة عند الصفحة $page","العلامات المحفوظة",if(single)"عرض صفحتين" else "عرض صفحة واحدة",if(dark)"الألوان الأصلية" else "الوضع الليلي • يعكس ألوان التجويد","دليل التجويد والألوان","التفسير الميسر حسب السورة","استماع وتكرار سورة • الحصري برواية ورش","إيقاف التلاوة","معاني الكلمات • السراج في بيان غريب القرآن")
   menu("المصحف • حفظ موضع القراءة تلقائي",opts){k->when(k){
    0->suras("السور"){go(chapters[it])}
    1->menu("الأجزاء",parts.mapIndexed{i,p->"الجزء ${i+1}  •  ص $p"}){go(parts[it])}
    2->menu("الأحزاب • أقرب صفحة للبداية",hizb.mapIndexed{i,p->"الحزب ${i+1}  •  ص $p"}){go(hizb[it])}
    3->input("اسم السورة أو الصفحة من 1 إلى 604",""){q->val p=q.toIntOrNull();if(p!=null && p in 1..604)go(p) else{val matches=names.indices.filter{names[it].contains(q)};menu("البحث",matches.map{names[it]}){go(chapters[matches[it]])}}}
    4->{val key="mark$page";val now=!prefs.getBoolean(key,false);prefs.edit().putBoolean(key,now).apply();tell(if(now)"حُفظت الصفحة $page" else "حُذفت العلامة")}
    5->{val marks=(1..604).filter{prefs.getBoolean("mark$it",false)};menu("العلامات",marks.map{"الصفحة $it"}){go(marks[it])}}
    6->{single=!single;go(page)}
    7->{dark=!dark;draw()}
    8->info("دليل التجويد • دار المعرفة","راجع مفتاح الألوان المطبوع أسفل كل صفحة. اضغط ↑ لتكبيرها ثم ↓ للوصول إلى أسفلها.\nللتعلّم استخدم الألوان الأصلية لا الوضع الليلي.\nيبيّن المفتاح أحكام المد والغنة والإخفاء والإدغام والقلقلة وغيرها بحسب مواضعها في الطبعة.")
    9->suras("التفسير الميسر • مرجع مستقل بترقيم حفص"){tafsir(it)}
    10->suras("تلاوة مستقلة • لا تغيّر صفحات المصحف"){i->menu(names[i],listOf("تشغيل السورة","تكرار السورة للحفظ")){mode->audio(z,foot,names[i],"https://cdn.mp3quran.net/audio/mahmoud-husary/r3/"+(i+1).toString().padStart(3,'0')+".mp3",mode==1)}}
    11->stop()
    12->suras("السراج • مرجع مستقل بترقيم حفص"){i->request("معاني الكلمات • QuranEnc","https://quranenc.com/api/v1/translation/sura/arabic_seraj/${i+1}"){raw->
      val verses=org.json.JSONObject(raw).getJSONArray("result")
      val entries=(0 until verses.length()).map{j->val v=verses.getJSONObject(j);"الآية "+v.getString("aya")+"  •  "+v.optString("translation").ifBlank{"لا يوجد شرح هنا"}}
      menu("السراج في بيان غريب القرآن • ${names[i]}",entries){j->info("السراج • QuranEnc",entries[j])}
    }}
   }}
  }
  z.setOnDismissListener{dialogs.remove(z);task?.cancel(false);if(audioOwner===z)stop()}
  z.setOnKeyListener{_,key,e->if(e.action!=0)false else when(key){
   21,22->{val delta=if(key==21)1 else -1;val step=if(single || zoom>1)1 else 2;if(page+delta*step in 1..604)go(page+delta*step) else if(delta<0 && page==2)go(1);true}
   19,20->{if(zoom==1 && key==19){zoom=2;draw();foot.text="↑ ↓ تحريك الصفحة • رجوع للتصغير"}else if(zoom>1){val bound=right.height/2f;pan=(pan+if(key==19)d(55) else -d(55)).coerceIn(-bound,bound);right.translationY=pan};true}
   4->if(zoom>1){go(page);foot.text="← التالي   •   السابق →   |   OK الخيارات   •   ↑ تكبير";true}else false
   23,66,82->{if(e.repeatCount==0)options();true}
   else->false}}
  sheets.setOnClickListener{options()};draw()
 }
 private fun input(title:String,initial:String,fn:(String)->Unit){
  val b=wrap(title);val edit=android.widget.EditText(a);edit.setText(initial);edit.setTextColor(ivory);edit.setSingleLine(true);edit.imeOptions=6;b.addView(edit,-1,d(58));val z=pop(b)
  fun submit(){val value=edit.text.toString().trim();if(value.isNotBlank()){z.dismiss();fn(value)}}
  edit.setOnEditorActionListener{_,_,_->submit();true};b.addView(button("تأكيد"){submit()},-1,d(50));edit.requestFocus()
 }
 private fun request(title:String,url:String,fn:(String)->Unit){
  val b=wrap(title);b.addView(text("جارٍ التحميل…"),weight(false));val z=pop(b)
  pool.execute{val raw=try{get(url)}catch(_:Exception){""};handler.post{if(z.isShowing){z.dismiss();try{fn(raw)}catch(_:Exception){tell("تعذّر جلب البيانات • حاول مجددًا")}}}}
 }
 private fun tafsir(i:Int){request("التفسير الميسر","https://api.alquran.cloud/v1/surah/${i+1}/ar.muyassar"){raw->
  val arr=org.json.JSONObject(raw).getJSONObject("data").getJSONArray("ayahs");val list=(0 until arr.length()).map{j->"${j+1}  •  "+arr.getJSONObject(j).getString("text")};menu("${names[i]}  •  التفسير الميسر",list){j->info(names[i],list[j])}
 }}
 private fun ramadan(){
  val city=prefs.getString("city","Constantine")?:"Constantine";val country=prefs.getString("country","DZ")?:"DZ"
  val year=prefs.getInt("year",1448+((System.currentTimeMillis()-1804896000000L)/30617280000.0).let{kotlin.math.floor(it).toInt()+1})
  menu("رمضان  •  $year هـ   |   $city  •  $country",listOf("الإمساكية والعد التنازلي • حساب تقريبي عبر AlAdhan","تغيير المدينة والدولة","تغيير السنة الهجرية","التراويح والتهجد • الحرم المكي مباشر","التراويح والتهجد • المسجد النبوي مباشر","ختمة في ٣٠ يومًا • جزء يوميًا","أدعية رمضان")){i->when(i){
   0->{val cityEsc=java.net.URLEncoder.encode(city,"UTF-8");val method=when(country){"DZ"->19;"MA"->21;"SA"->4;"EG"->5;else->3}
    request("إمساكية $city","https://api.aladhan.com/v1/hijriCalendarByCity/$year/9?city=$cityEsc&country=$country&method=$method"){raw->calendar(raw,city)}
   }
   1->input("رمز البلد بحرفين • DZ الجزائر • MA المغرب • SA السعودية",country){c->if(c.matches(Regex("[a-zA-Z]{2}")))input("اسم المدينة • يُرسل مع البلد إلى AlAdhan عند طلب الإمساكية",city){v->prefs.edit().putString("city",v.take(70)).putString("country",c.uppercase(java.util.Locale.US)).apply();ramadan()}else tell("أدخل حرفين")}
   2->input("السنة الهجرية",year.toString()){v->val y=v.toIntOrNull();if(y!=null && y in 1400..1550){prefs.edit().putInt("year",y).apply();ramadan()}else tell("تحقق من السنة")}
   3,4->live(i==3)
   5->{val key="khatma$year";val day=prefs.getInt(key,1);menu("الختمة • ${day-1} من 30",listOf("قراءة الجزء ${minOf(day,30)} في مصحف ورش","تأكيد إتمام الجزء","بدء ختمة جديدة")){k->when(k){0->{prefs.edit().putInt("page",parts[minOf(29,day-1)]).apply();openBook()};1->{prefs.edit().putInt(key,minOf(day+1,31)).apply();tell(if(day>=30)"تقبّل الله ختمتك" else "حُفظ التقدم")};2->prefs.edit().putInt(key,1).apply()}}}
   6->info("أدعية رمضان","بعد الإفطار\nذهب الظمأ وابتلّت العروق وثبت الأجر إن شاء الله.\nسنن أبي داود ٢٣٥٧\n\nليلة القدر\nاللهم إنك عفو تحب العفو فاعف عني.\nجامع الترمذي ٣٥١٣\n\nرَبَّنَا تَقَبَّلْ مِنَّا إِنَّكَ أَنْتَ السَّمِيعُ الْعَلِيمُ\nالبقرة ١٢٧")
  }}
 }
 private fun calendar(raw:String,city:String){
  val data=org.json.JSONObject(raw).getJSONArray("data");val zone=java.util.TimeZone.getTimeZone(data.getJSONObject(0).getJSONObject("meta").getString("timezone"))
  val format=java.text.SimpleDateFormat("dd-MM-yyyy HH:mm",java.util.Locale.US).apply{timeZone=zone}
  val events=ArrayList<Pair<Long,String>>();val days=ArrayList<String>();val details=ArrayList<String>();var near=0
  for(i in 0 until data.length()){
   val day=data.getJSONObject(i);val date=day.getJSONObject("date").getJSONObject("gregorian").getString("date");val times=day.getJSONObject("timings")
   fun at(k:String)=times.getString(k).substringBefore(' ')
   for((key,label) in listOf("Imsak" to "الإمساك الاحتياطي","Fajr" to "الفجر • نهاية السحور","Maghrib" to "الإفطار")){
    val ms=format.parse(date+" "+at(key))!!.time;events.add(ms to label);if(ms<System.currentTimeMillis())near=i
   }
   days.add("${i+1} رمضان   •   $date   |   الفجر ${at("Fajr")}   |   المغرب ${at("Maghrib")}")
   details.add("الإمساك الاحتياطي  ${at("Imsak")}   |   الفجر  ${at("Fajr")}\nالشروق  ${at("Sunrise")}   |   الظهر  ${at("Dhuhr")}\nالعصر  ${at("Asr")}   |   المغرب  ${at("Maghrib")}\nالعشاء  ${at("Isha")}\n\nمواقيت حسابية • تحقّق من التقويم الرسمي المحلي وثبوت الشهر.")
  }
  val b=wrap("$city   •   ${zone.id}   •   مواقيت تقديرية");val countdown=text("",19f);b.addView(countdown,weight(false));val z=pop(b)
  b.addView(button("كل أيام رمضان ومواقيت الصلاة"){menu(city,days,near){i->info(days[i],details[i])}},-1,d(52));b.addView(text("المرجع هو التقويم الرسمي المحلي • الإمساك الاحتياطي ليس وقت الفجر",14f),-1,d(43))
  handler.post(object:Runnable{override fun run(){if(!z.isShowing)return;val now=System.currentTimeMillis();countdown.text=events.filter{it.first>now}.distinctBy{it.second}.joinToString("\n"){val t=(it.first-now)/1000;it.second+"    "+(if(t>=86400)"${t/86400} يوم  " else "")+String.format(java.util.Locale.US,"%02d:%02d:%02d",t/3600%24,t/60%60,t%60)}.ifBlank{"انتهت أيام رمضان لهذا العام"};handler.postDelayed(this,1000)}})
 }
}
