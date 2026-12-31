package com.omiga.proplayer.ui

import android.app.Activity
import android.app.UiModeManager
import android.content.res.Configuration
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.omiga.proplayer.R

// ================================================================================
// تكييف الواجهات للهواتف فقط • أجهزة التلفاز تبقى كما هي تمامًا
//   • MainTivi: أعمدة الباقات/القنوات بعرض متناسب + الشريط العلوي لا يفقد أيقوناته
//   • المشغّل: قائمة القنوات بعرض مناسب + زر لمس "القنوات" + ضبط صفوف الأزرار
// ================================================================================
internal object PhoneFit17 {

  /** true = هاتف لمس بشاشة صغيرة — التلفاز/الجهاز اللوحي يستثنى */
  fun isPhone(a: Activity): Boolean {
    val cfg = a.resources.configuration
    val pm = a.packageManager
    val service = a.getSystemService(android.content.Context.UI_MODE_SERVICE) as? UiModeManager
    val tv = Configuration.UI_MODE_TYPE_TELEVISION
    return !((cfg.uiMode and Configuration.UI_MODE_TYPE_MASK) == tv || service?.currentModeType == tv ||
      pm.hasSystemFeature("android.software.leanback") || pm.hasSystemFeature("android.hardware.type.television") ||
      !pm.hasSystemFeature("android.hardware.touchscreen") || cfg.smallestScreenWidthDp >= 600)
  }

  private fun dp(a: Activity, n: Int): Int = (a.resources.displayMetrics.density * n + 0.5f).toInt()

  /** يقلّص عرض أزرار الصف أفقيًا إن تجاوزت المساحة المتاحة */
  private fun fitRow(row: LinearLayout, availablePx: Int) {
    var total = 0
    for (i in 0 until row.childCount) {
      val lp = row.getChildAt(i).layoutParams as? LinearLayout.LayoutParams ?: continue
      total += lp.width.coerceAtLeast(0) + lp.marginStart + lp.marginEnd
    }
    if (total <= availablePx || total <= 0) return
    val scale = availablePx.toFloat() / total
    for (i in 0 until row.childCount) {
      val v = row.getChildAt(i)
      val lp = v.layoutParams as? LinearLayout.LayoutParams ?: continue
      if (lp.width > 0) lp.width = (lp.width * scale).toInt()
      lp.marginStart = (lp.marginStart * scale).toInt()
      lp.marginEnd = (lp.marginEnd * scale).toInt()
      v.layoutParams = lp
    }
  }

  /** واجهة البث المباشر/الأفلام/المسلسلات (MainTiviActivity) */
  fun tivi(a: Activity) {
    if (!isPhone(a)) return
    val w = a.resources.displayMetrics.widthPixels

    // أعمدة الباقات والقنوات بدل 205dp/255dp الثابتة حتى لا تغطي المعاينة والأزرار
    a.findViewById<View>(R.id.rvGroups)?.let { v ->
      val lp = v.layoutParams; lp.width = (w * 0.17f).toInt().coerceIn(dp(a, 105), dp(a, 175)); v.layoutParams = lp
    }
    a.findViewById<View>(R.id.rvChannelsEpg)?.let { v ->
      val lp = v.layoutParams; lp.width = (w * 0.24f).toInt().coerceIn(dp(a, 135), dp(a, 230)); v.layoutParams = lp
    }

    // أزرار تحت المعاينة: أربعة أزرار متساوية تدخل كلها في الشاشة
    (a.findViewById<View>(R.id.btnMultiScreen)?.parent as? LinearLayout)?.let { row ->
      for (i in 0 until row.childCount) {
        val v = row.getChildAt(i)
        val lp = v.layoutParams as? LinearLayout.LayoutParams ?: continue
        lp.width = 0; lp.weight = 1f; lp.marginEnd = dp(a, 3); v.layoutParams = lp
        (v as? Button)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
      }
    }

    // الشريط العلوي: نص الكود/الاسم محدود حتى لا يدفع الساعة والإعدادات خارج الشاشة
    a.findViewById<TextView>(R.id.tvPlaylistHeader)?.let { v ->
      v.setSingleLine(true); v.ellipsize = TextUtils.TruncateAt.END; v.maxWidth = dp(a, 130)
      v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
    }
    for (id in intArrayOf(R.id.navHome, R.id.navTv, R.id.navMovies, R.id.navSeries, R.id.navQuran, R.id.navFav, R.id.navSettings)) {
      a.findViewById<Button>(id)?.let { v ->
        val lp = v.layoutParams as? LinearLayout.LayoutParams ?: return@let
        lp.width = -2; v.layoutParams = lp
        v.setPadding(dp(a, 9), 0, dp(a, 9), 0)
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
      }
    }
  }

  /** مشغّل البث/الفيديو (FullPlayerActivity) */
  fun player(a: Activity) {
    if (!isPhone(a)) return
    val w = a.resources.displayMetrics.widthPixels

    // قائمة القنوات بعرض متناسب حتى لا تغطي كل الأيقونات
    a.findViewById<View>(R.id.leftChannelDrawer)?.let { v ->
      val lp = v.layoutParams; lp.width = (w * 0.62f).toInt().coerceAtMost(dp(a, 500)); v.layoutParams = lp
    }

    // زر لمس لقائمة القنوات (كانت تُفتح بالريموت فقط)
    a.findViewById<View>(R.id.btnHudChannels)?.visibility = View.VISIBLE

    // ضبط صفوف الأزرار إن تجاوزت عرض الشاشة
    (a.findViewById<Button>(R.id.btnLivePrevCh)?.parent as? LinearLayout)?.let { fitRow(it, w - dp(a, 72)) }
    (a.findViewById<Button>(R.id.btnHudPlayPause)?.parent as? LinearLayout)?.let { fitRow(it, w - dp(a, 96)) }
  }
}
