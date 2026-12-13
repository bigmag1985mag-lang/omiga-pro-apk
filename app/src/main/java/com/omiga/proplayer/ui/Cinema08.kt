package com.omiga.proplayer.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.ui.*
import android.view.KeyEvent.*
import android.widget.LinearLayout.LayoutParams as LP
import android.widget.FrameLayout.LayoutParams as FP

// Only attached for long-form video. The TV drawer, live player and Quran keep the original controls.
internal class Cinema08(val a:Activity,val pv:PlayerView,val p:Player,val title:String,
    identity:String,val episodes:List<String>,val index:Int,val change:(Int)->Unit,val subs:()->Unit) {
    private val prefs=a.getSharedPreferences("cinema08",0)
    private val key="pos."+android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()),10)
    private val original=p.trackSelectionParameters
    private val speed=p.playbackParameters
    private val aspect=pv.resizeMode
    private val root=FrameLayout(a)
    private val panel=LinearLayout(a)
    private val seek=SeekBar(a)
    private val buttons=mutableListOf<TextView>()
    private val scroll=HorizontalScrollView(a)
    private val row=LinearLayout(a)
    private val red=0xffed3443.toInt()
    private fun dp(i:Int)=(i*a.resources.displayMetrics.density+.5f).toInt()
    private fun label(s:String,size:Float=14f)=TextView(a).apply {
        text=s; textSize=size;gravity=Gravity.CENTER;setTextColor(Color.WHITE);setSingleLine(true)
        ellipsize=android.text.TextUtils.TruncateAt.END;setTypeface(null,android.graphics.Typeface.BOLD)
    }
    private val pos=label("00:00",13f);private val duration=label("--:--",13f)
    private val status=label("",13f)
    private val back=label("←  رجوع",15f)
    private val play:TextView
    private var focus:View=back
    private var timer=0L;private var lastSave=0L;private var pending=-1L
    private var dragging=false;private var stopped=false;private var loaded=false;private var restored=false
    private var popup:AlertDialog?=null
    private var deadline=0L;private var cancelled=false
    private var lastStep=0L
    private val next get()=index>=0 && index<episodes.lastIndex
    private fun now()=SystemClock.elapsedRealtime()
    private fun fmt(ms:Long):String {
        val s=ms.coerceAtLeast(0)/1000
        return if(s>=3600) java.lang.String.format(java.util.Locale.US,"%d:%02d:%02d",s/3600,s/60%60,s%60)
        else java.lang.String.format(java.util.Locale.US,"%02d:%02d",s/60,s%60)
    }
    private fun surface(c:Int)=GradientDrawable().apply{setColor(c);cornerRadius=dp(8).toFloat()}
    private fun paint(v:View,on:Boolean){
        if(v===seek){seek.thumbTintList=android.content.res.ColorStateList.valueOf(if(on) Color.WHITE else red);seek.scaleY=if(on)1.4f else 1f;return}
        (v as TextView).setTextColor(if(on)Color.BLACK else Color.WHITE)
        v.background=surface(if(on)Color.WHITE else 0x30ffffff)
    }
    private fun wire(v:View){
        v.isFocusable=true;v.isFocusableInTouchMode=true;paint(v,false)
        v.setOnFocusChangeListener{w,on-> paint(w,on);if(on){if(w.parent===row)lastButton=w;focus=w;timer=now()+5500}}
    }
    private fun button(text:String, action:()->Unit):TextView{
        val b=label(text);wire(b);b.setPadding(dp(13),0,dp(13),0);buttons.add(b)
        row.addView(b,LP(-2,dp(40)).apply{setMargins(dp(4),dp(3),dp(4),dp(3))})
        b.setOnClickListener{cancelNext();show(b);action()};return b
    }
    init {
        root.layoutDirection=View.LAYOUT_DIRECTION_LTR
        root.background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xdd000000.toInt(),0x18000000,0x02000000,0x65000000,0xf9000000.toInt()))
        root.setOnClickListener{cancelNext();hide()}
        val top=LinearLayout(a);top.gravity=Gravity.CENTER_VERTICAL
        root.addView(top,FP(-1,dp(46),Gravity.TOP).apply{setMargins(dp(22),dp(14),dp(22),0)})
        wire(back);back.setOnClickListener{a.finish()};top.addView(back,LP(dp(92),dp(38)))
        val name=label(title,18f);name.gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
        top.addView(name,LP(0,-1,1f).apply{setMargins(dp(16),0,dp(12),0)})
        top.addView(View(a).apply{setBackgroundColor(red)},LP(dp(4),dp(25)))
        panel.orientation=LinearLayout.VERTICAL
        root.addView(panel,FP(-1,-2,Gravity.BOTTOM).apply{setMargins(dp(18),0,dp(18),dp(16))})
        status.gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL;panel.addView(status,LP(-1,dp(26)))
        val line=LinearLayout(a);line.gravity=Gravity.CENTER_VERTICAL;panel.addView(line,LP(-1,dp(44)))
        line.addView(pos,LP(dp(74),-1));line.addView(seek,LP(0,-1,1f));line.addView(duration,LP(dp(74),-1))
        seek.max=10000;seek.progressTintList=android.content.res.ColorStateList.valueOf(red)
        seek.secondaryProgressTintList=android.content.res.ColorStateList.valueOf(0xaaffffff.toInt());wire(seek)
        seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onStartTrackingTouch(b:SeekBar){dragging=true;cancelNext();show(seek)}
            override fun onProgressChanged(b:SeekBar,n:Int,user:Boolean){if(user && canSeek()){pending=n*p.duration/10000;pos.text=fmt(pending);if(!dragging)commit()}}
            override fun onStopTrackingTouch(b:SeekBar){dragging=false;commit();show(seek)}
        })
        scroll.isHorizontalScrollBarEnabled=false;scroll.isFocusable=false;scroll.addView(row);panel.addView(scroll,LP(-1,dp(46)))
        play=button("تشغيل"){toggle()};button("−10 ث"){skip(-1,0);commit()};button("+10 ث"){skip(1,0);commit()}
        if(episodes.isNotEmpty()){
            if(next)button("التالية"){go(index+1)}
            button("الحلقات"){browse()}
            if(index>0)button("السابقة"){go(index-1)}
        }
        button("الصوت"){tracks(C.TRACK_TYPE_AUDIO)};button("الترجمة"){if(loaded)subs()}
        button("الجودة"){tracks(C.TRACK_TYPE_VIDEO)};button("السرعة"){
            val list=listOf(.5f,.75f,1f,1.25f,1.5f,1.75f,2f)
            menu("سرعة التشغيل",list.map{"$it ×"},list.indexOf(p.playbackParameters.speed)){p.setPlaybackSpeed(list[it])}
        }
        button("أبعاد الصورة"){
            val modes=listOf(AspectRatioFrameLayout.RESIZE_MODE_FIT,AspectRatioFrameLayout.RESIZE_MODE_FILL,AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
            menu("أبعاد الصورة",listOf("تناسب أصلي","ملء الشاشة","تكبير"),modes.indexOf(pv.resizeMode)){pv.resizeMode=modes[it]}
        }
        button("من البداية"){if(canSeek()){prefs.edit().remove(key).apply();restored=true;p.seekTo(0L);p.play()}else unavailable()}
        button("شكل الترجمة"){appearance()}
        if(next)button("تشغيل تلقائي"){menu("تشغيل الحلقة التالية",listOf("إيقاف","بعد انتهاء الحلقة"),if(prefs.getBoolean("auto",false))1 else 0){prefs.edit().putBoolean("auto",it==1).apply();cancelled=it!=1}}
        a.addContentView(root,ViewGroup.LayoutParams(-1,-1));style();show(play)
    }
    private fun browse(){
        val season=Regex("""(?i)(?:season\s*|الموسم\s*|[sS]\s*)([0-9٠-٩]+)""")
        val sections=episodes.indices.groupBy{season.find(episodes[it])?.groupValues?.get(1)}
        if(sections.size==1 || sections.containsKey(null)){
            menu("الحلقات المتاحة",episodes,index){if(it!=index)go(it)};return
        }
        val groups=sections.values.toList()
        menu("المواسم المتاحة",sections.keys.map{"الموسم $it"},groups.indexOfFirst{index in it}){n->
            val ids=groups[n];menu("الحلقات",ids.map{episodes[it]},ids.indexOf(index)){i->if(ids[i]!=index)go(ids[i])}
        }
    }
    private fun style(){
        val colors=intArrayOf(Color.WHITE,Color.YELLOW,Color.CYAN)
        pv.subtitleView?.apply{
            setApplyEmbeddedStyles(false);setFractionalTextSize(floatArrayOf(.041f,.055f,.073f)[prefs.getInt("size",1)])
            setStyle(CaptionStyleCompat(colors[prefs.getInt("color",0)],if(prefs.getInt("bg",0)==1)0xb0000000.toInt() else Color.TRANSPARENT,Color.TRANSPARENT,CaptionStyleCompat.EDGE_TYPE_OUTLINE,Color.BLACK,null))
        }
    }
    private fun appearance(){
        menu("شكل الترجمة النصية",listOf("الحجم","اللون","الخلفية")){i->
            val k=listOf("size","color","bg")[i];val labels=listOf(listOf("صغير","متوسط","كبير"),listOf("أبيض","أصفر","سماوي"),listOf("شفافة","داكنة"))[i]
            menu("اختر",labels,prefs.getInt(k,if(i==0)1 else 0)){prefs.edit().putInt(k,it).apply();style()}
        }
    }
    private fun menu(name:String,labels:List<String>,selected:Int=-1,action:(Int)->Unit){
        if(stopped || a.isFinishing || a.isDestroyed)return
        val d=AlertDialog.Builder(a,android.R.style.Theme_Material_Dialog_Alert).setTitle(name)
            .setSingleChoiceItems(labels.toTypedArray(),selected){dialog,i->dialog.dismiss();if(!stopped)action(i)}.create()
        popup=d;d.setOnDismissListener{if(popup===d){popup=null;if(!stopped)show()}};d.show()
        if(selected in labels.indices)d.listView.setSelection(selected)
    }
    private fun tracks(type:Int){
        if(!loaded)return
        val options=mutableListOf("تلقائي");val overrides=mutableListOf<TrackSelectionOverride>();var selected=0
        for(g in p.currentTracks.groups)if(g.type==type)for(i in 0 until g.length)if(g.isTrackSupported(i)){
            val f=g.getTrackFormat(i);val rate=if(f.bitrate>0)" • ${f.bitrate/1000} kb/s" else ""
            val text=if(type==C.TRACK_TYPE_VIDEO && f.height>0)"${f.height}p" else listOfNotNull(f.label,f.language).distinct().joinToString(" ").ifBlank{"مسار ${options.size}"}
            if(g.isTrackSelected(i)&&p.trackSelectionParameters.overrides.containsKey(g.mediaTrackGroup))selected=options.size
            options.add(text+rate);overrides.add(TrackSelectionOverride(g.mediaTrackGroup,i))
        }
        menu(if(type==C.TRACK_TYPE_VIDEO)"الجودة المتاحة" else "مسارات الصوت",options,selected){i->
            val b=p.trackSelectionParameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type,false)
            if(i>0)b.setOverrideForType(overrides[i-1]);p.trackSelectionParameters=b.build()
        }
    }
    private fun canSeek()=loaded && p.duration>0 && p.isCurrentMediaItemSeekable
    private fun unavailable(){Toast.makeText(a,"التنقل غير متاح حالياً لهذا المصدر",Toast.LENGTH_SHORT).show()}
    private fun go(i:Int){if(i in episodes.indices && !stopped)change(i)}
    fun ready(){loaded=true;update()}
    fun show(v:View=focus){
        if(stopped)return
        timer=now()+5500;root.visibility=View.VISIBLE;focus=v;if(v.parent===row)lastButton=v;if(!v.requestFocus())v.requestFocusFromTouch();paint(v,true)
        if(v.parent===row)scroll.post{if(!stopped && v===focus)scroll.smoothScrollTo((v.left+v.width/2-scroll.width/2).coerceAtLeast(0),0)}
    }
    private fun hide(){commit();root.visibility=View.GONE}
    fun tap(){cancelNext();if(root.visibility==View.VISIBLE)hide() else show()}
    private fun cancelNext(){if(deadline>0){cancelled=true;deadline=0;status.text=""}}
    private fun toggle(){if(!loaded)return
        if(p.playbackState==Player.STATE_ENDED){p.seekTo(0);p.play()}else if(p.playWhenReady)p.pause() else p.play();tick()}
    private fun skip(dir:Int,repeat:Int){
        if(!canSeek()){if(repeat==0)unavailable();return}
        if(repeat>0 && now()-lastStep<135)return
        lastStep=now();val step=when{repeat>=24->60000L;repeat>=9->30000L;else->10000L}
        pending=((if(pending>=0)pending else p.currentPosition)+step*dir).coerceIn(0L,p.duration)
        update()
    }
    private fun commit(){val x=pending;pending=-1;if(x>=0 && canSeek()){restored=true;p.seekTo(x)}}
    private fun save(){if(!restored || !canSeek())return
        val x=p.currentPosition;val e=prefs.edit()
        if(x<10000 || p.duration-x<15000 || p.playbackState==Player.STATE_ENDED)e.remove(key) else e.putLong(key,x)
        e.apply();lastSave=now()
    }
    private fun update(){
        if(!loaded)return
        val x=if(pending>=0)pending else p.currentPosition.coerceAtLeast(0L);val d=p.duration
        play.text=when{p.playbackState==Player.STATE_ENDED->"إعادة";p.playWhenReady->"Ⅱ  إيقاف مؤقت";else->"▶  تشغيل"}
        pos.text=fmt(x);duration.text=if(d>0)fmt(d) else "--:--"
        if(d>0 && !dragging){seek.progress=(x*10000/d).toInt();seek.secondaryProgress=(p.bufferedPosition*10000/d).toInt()}
        status.text=when{
            deadline>0->"الحلقة التالية خلال ${((deadline-now()+999)/1000).coerceAtLeast(0)} ث   •   رجوع للإلغاء"
            pending>=0->"${fmt(x)}   •   اترك السهم للتأكيد"
            d<=0->""
            else->(if(next && d-x in 1L..60000L)"الحلقة التالية متاحة   •   " else "")+"المتبقي  ${fmt(d-x)}"
        }
    }
    fun tick(){
        if(stopped || !loaded)return
        if(!restored && p.playbackState==Player.STATE_READY && canSeek()){
            restored=true;val x=prefs.getLong(key,0L)
            if(p.currentPosition<4000 && x>=10000 && p.duration-x>15000)p.seekTo(x)
        }
        if(now()-lastSave>=10000)save()
        if(!a.hasWindowFocus() || popup!=null){timer=now()+5000;cancelNext();return}
        if(p.playbackState==Player.STATE_ENDED && next && !cancelled && prefs.getBoolean("auto",false)){
            if(deadline==0L){deadline=now()+10000;show()}
            else if(now()>=deadline){cancelNext();go(index+1);return}
        }else if(p.playbackState!=Player.STATE_ENDED){deadline=0;cancelled=false}
        if(root.visibility!=View.VISIBLE)return
        if(!dragging && pending>=0 && now()-lastStep>1200)commit()
        update();if(now()>timer && !dragging && p.isPlaying && pending<0)hide()
    }
    fun key(e:KeyEvent):Boolean{
        val k=e.keyCode
        if(k==KEYCODE_CHANNEL_UP || k==KEYCODE_CHANNEL_DOWN)return true
        if(k !in keys)return false
        if(e.action==ACTION_UP){if(!dragging)commit();return true}
        if(e.action!=ACTION_DOWN)return true
        if(e.repeatCount>0 && k !in repeatKeys)return true
        val visible=root.visibility==View.VISIBLE;val counting=deadline>0;cancelNext();timer=now()+5500
        if(k==KEYCODE_BACK || k==KEYCODE_ESCAPE){when{counting->show();visible->hide();else->a.finish()};return true}
        if(k==KEYCODE_MEDIA_PLAY_PAUSE || k==KEYCODE_SPACE){show();toggle();return true}
        if(k==KEYCODE_MEDIA_PLAY || k==KEYCODE_MEDIA_PAUSE){if(loaded){if(k==KEYCODE_MEDIA_PLAY)p.play() else p.pause()};show();return true}
        if(k==KEYCODE_MEDIA_FAST_FORWARD || k==KEYCODE_MEDIA_REWIND){show(seek);skip(if(k==KEYCODE_MEDIA_REWIND)-1 else 1,e.repeatCount);return true}
        if(k==KEYCODE_MEDIA_NEXT || k==KEYCODE_MEDIA_PREVIOUS){go(index+if(k==KEYCODE_MEDIA_NEXT)1 else -1);return true}
        if(!visible){show();return true}
        val n=buttons.indexOf(focus)
        when(k){
            KEYCODE_DPAD_LEFT,KEYCODE_DPAD_RIGHT->{val dir=if(k==KEYCODE_DPAD_RIGHT)1 else -1
                if(focus===seek)skip(dir,e.repeatCount) else if(n>=0 && (e.repeatCount==0 || now()-lastStep>145)){
                    lastStep=now();show(buttons[(n+dir+buttons.size)%buttons.size])}}
            KEYCODE_DPAD_UP->show(if(focus===seek || focus===back)back else seek)
            KEYCODE_DPAD_DOWN->show(if(focus===back)seek else if(focus===seek)lastButton else focus)
            KEYCODE_DPAD_CENTER,KEYCODE_ENTER,KEYCODE_NUMPAD_ENTER->if(focus===seek){commit();show(lastButton)}else focus.performClick()
            KEYCODE_MENU->hide()
        }
        return true
    }
    private lateinit var lastButton:View
    private val repeatKeys=setOf(KEYCODE_DPAD_LEFT,KEYCODE_DPAD_RIGHT,KEYCODE_MEDIA_REWIND,KEYCODE_MEDIA_FAST_FORWARD)
    private val keys=repeatKeys+setOf(KEYCODE_BACK,KEYCODE_ESCAPE,KEYCODE_DPAD_UP,KEYCODE_DPAD_DOWN,KEYCODE_DPAD_CENTER,KEYCODE_ENTER,KEYCODE_NUMPAD_ENTER,KEYCODE_MENU,KEYCODE_MEDIA_PLAY_PAUSE,KEYCODE_SPACE,KEYCODE_MEDIA_PLAY,KEYCODE_MEDIA_PAUSE,KEYCODE_MEDIA_NEXT,KEYCODE_MEDIA_PREVIOUS)
    fun close(){
        if(stopped)return
        stopped=true;save();popup?.dismiss();popup=null
        if(pv.player===p){p.trackSelectionParameters=original;p.playbackParameters=speed;pv.resizeMode=aspect}
        pv.subtitleView?.apply{setApplyEmbeddedStyles(true);setUserDefaultStyle();setUserDefaultTextSize()}
        (root.parent as? ViewGroup)?.removeView(root)
    }
}
