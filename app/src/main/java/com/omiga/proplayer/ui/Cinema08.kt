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
    // 24-unit vector icons. The drawing is compact; the remote and touch targets stay large.
    private inner class Symbol09(var caption09:String):TextView(a){
        private val ink09=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{
            strokeCap=android.graphics.Paint.Cap.ROUND;strokeJoin=android.graphics.Paint.Join.ROUND;strokeWidth=1.85f
        }
        private val path09=android.graphics.Path()
        init{contentDescription=caption09;setWillNotDraw(false)}
        fun icon09(name09:String){if(caption09!=name09){caption09=name09;contentDescription=name09;invalidate()}}
        override fun onDraw(c:android.graphics.Canvas){
            val d=dp(22).toFloat();c.save();c.translate((width-d)/2f,(height-d)/2f);c.scale(d/24f,d/24f)
            val p=ink09;p.color=currentTextColor;p.style=android.graphics.Paint.Style.STROKE
            fun line(x:Int,y:Int,z:Int,w:Int)=c.drawLine(x.toFloat(),y.toFloat(),z.toFloat(),w.toFloat(),p)
            fun box(x:Int,y:Int,z:Int,w:Int)=c.drawRoundRect(x.toFloat(),y.toFloat(),z.toFloat(),w.toFloat(),2f,2f,p)
            fun tri(x:Int,y:Int,z:Int,w:Int,k:Int,l:Int){path09.reset();path09.moveTo(x.toFloat(),y.toFloat());path09.lineTo(z.toFloat(),w.toFloat());path09.lineTo(k.toFloat(),l.toFloat());path09.close();p.style=android.graphics.Paint.Style.FILL;c.drawPath(path09,p);p.style=android.graphics.Paint.Style.STROKE}
            when(caption09){
                "رجوع"->{line(3,12,21,12);line(3,12,11,4);line(3,12,11,20)}
                "تشغيل"->tri(6,3,6,21,21,12)
                "إيقاف مؤقت"->{p.style=android.graphics.Paint.Style.FILL;box(5,4,10,20);box(14,4,19,20)}
                "−10 ث","+10 ث"->{if(caption09.startsWith("+"))c.scale(-1f,1f,12f,12f);tri(2,12,11,5,11,19);tri(11,12,21,5,21,19)}
                "التالية","السابقة"->{if(caption09=="السابقة")c.scale(-1f,1f,12f,12f);tri(4,4,4,20,17,12);p.strokeWidth=3f;line(19,5,19,19);p.strokeWidth=1.85f}
                "الحلقات"->{box(2,6,19,20);line(6,3,22,3);line(22,3,22,16);tri(9,9,9,17,15,13)}
                "الصوت"->{line(3,9,3,15);line(3,9,7,9);line(3,15,7,15);line(7,9,12,5);line(7,15,12,19);line(12,5,12,19);c.drawArc(8f,7f,18f,17f,-49f,98f,false,p);c.drawArc(4f,3f,22f,21f,-49f,98f,false,p)}
                "الترجمة"->{box(2,4,22,20);line(5,12,8,12);line(11,12,19,12);line(5,16,13,16);line(16,16,19,16)}
                "الجودة"->{box(2,4,22,19);line(7,15,7,13);line(12,15,12,10);line(17,15,17,7)}
                "السرعة"->{c.drawArc(2f,3f,22f,23f,145f,250f,false,p);line(12,14,17,8);c.drawCircle(12f,14f,1.5f,p)}
                "أبعاد الصورة"->repeat(4){line(3,9,3,4);line(3,4,8,4);c.rotate(90f,12f,12f)}
                "شكل الترجمة"->{line(4,5,20,5);line(12,5,12,16);line(8,16,16,16);line(4,20,20,20)}
                "تشغيل تلقائي"->{box(1,6,23,18);tri(13,8,13,16,19,12);c.drawCircle(6f,12f,2f,p)}
                else->{c.drawArc(3f,3f,21f,21f,-133f,300f,false,p);line(5,2,5,8);line(5,8,11,8);tri(10,9,10,16,16,12)}
            }
            c.restore()
        }
    }
    private val back=Symbol09("رجوع")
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
        (v as TextView).setTextColor(if(on)0xffffd454.toInt() else Color.WHITE)
        v.setBackgroundColor(Color.TRANSPARENT)
        v.scaleX=if(on)1.16f else 1f;v.scaleY=v.scaleX
    }
    private fun wire(v:View){
        v.isFocusable=true;v.isFocusableInTouchMode=true;paint(v,false)
        v.setOnFocusChangeListener{w,on-> paint(w,on);if(on){if(w.parent===row)lastButton=w;focus=w;timer=now()+5500;if(loaded)update()}}
    }
    private fun button(text:String, action:()->Unit):TextView{
        val b=Symbol09(text);wire(b);buttons.add(b)
        if(row.childCount>0)row.addView(View(a).apply{isFocusable=false;isClickable=false},LP(0,1,1f))
        row.addView(b,LP(dp(42),dp(44)))
        b.setOnClickListener{cancelNext();show(b);action()};return b
    }
    init {
        root.layoutDirection=View.LAYOUT_DIRECTION_LTR
        root.background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xdd000000.toInt(),0x0c000000,0x00000000,0x37000000,0xf9000000.toInt()))
        root.setOnClickListener{cancelNext();hide()}
        val top=LinearLayout(a);top.gravity=Gravity.CENTER_VERTICAL
        root.addView(top,FP(-1,dp(46),Gravity.TOP).apply{setMargins(dp(22),dp(14),dp(22),0)})
        wire(back);back.setOnClickListener{a.finish()};top.addView(back,LP(dp(44),dp(42)))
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
        scroll.isFillViewport=true;scroll.isHorizontalScrollBarEnabled=false;scroll.isFocusable=false;scroll.addView(row);panel.addView(scroll,LP(-1,dp(46)))
        scroll.addOnLayoutChangeListener { _,l,_,r,_,_,_,_,_ ->
            val w=r-l
            if(w>0 && buttons.isNotEmpty()){
                val targetWidth=(w/buttons.size).coerceIn(dp(28),dp(42))
                buttons.forEach{button->if(button.layoutParams.width!=targetWidth){
                    val lp=button.layoutParams;lp.width=targetWidth;button.layoutParams=lp
                }}
            }
        }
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
    fun resumeEarly14(){
        if(!stopped && !restored && canSeek()){
            restored=true;val x=prefs.getLong(key,0L)
            if(p.currentPosition<4000 && x>=10000 && p.duration-x>15000)p.seekTo(x)
        }
    }
    fun ready(){loaded=true;resumeEarly14();update()}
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
        (play as Symbol09).icon09(when{p.playbackState==Player.STATE_ENDED->"إعادة";p.playWhenReady->"إيقاف مؤقت";else->"تشغيل"})
        pos.text=fmt(x);duration.text=if(d>0)fmt(d) else "--:--"
        if(d>0 && !dragging){seek.progress=(x*10000/d).toInt();seek.secondaryProgress=(p.bufferedPosition*10000/d).toInt()}
        status.text=when{
            deadline>0->"الحلقة التالية خلال ${((deadline-now()+999)/1000).coerceAtLeast(0)} ث   •   رجوع للإلغاء"
            pending>=0->"${fmt(x)}   •   اترك السهم للتأكيد"
            d<=0->""
            else->(if(next && d-x in 1L..60000L)"الحلقة التالية متاحة   •   " else "")+(if(focus is Symbol09)"${focus.contentDescription}     •     " else "")+"المتبقي  ${fmt(d-x)}"
        }
    }
    fun tick(){
        if(stopped || !loaded)return
        if(p.playbackState==Player.STATE_READY)resumeEarly14()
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
