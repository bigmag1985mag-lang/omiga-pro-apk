package com.omiga.proplayer.ui

import android.app.Activity
import android.app.UiModeManager
import android.content.res.Configuration
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omiga.proplayer.R

// ================================================================================
// تكييف الواجهات للهواتف فقط • أجهزة التلفاز تبقى كما هي تمامًا 100%
// ================================================================================
internal object PhoneFit17 {

    /** true = هاتف لمس بشاشة صغيرة — التلفاز يستثنى تمامًا */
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

    /** واجهة البث المباشر (MainTiviActivity) للهاتف فقط */
    fun tivi(a: Activity) {
        if (!isPhone(a)) return
        try {
            val w = a.resources.displayMetrics.widthPixels

            // توسيع قائمتي الباقات والقنوات لظهور الأسماء كاملة
            a.findViewById<RecyclerView>(R.id.rvGroups)?.let { v ->
                val lp = v.layoutParams
                lp.width = (w * 0.22f).toInt().coerceIn(dp(a, 155), dp(a, 215))
                v.layoutParams = lp
                v.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                    override fun onChildViewAttachedToWindow(view: View) {
                        view.findViewById<TextView>(R.id.tvGroupName)?.apply {
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            setSingleLine(true)
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        view.findViewById<TextView>(R.id.tvGroupCount)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    }
                    override fun onChildViewDetachedFromWindow(view: View) {}
                })
            }

            a.findViewById<RecyclerView>(R.id.rvChannelsEpg)?.let { v ->
                val lp = v.layoutParams
                lp.width = (w * 0.32f).toInt().coerceIn(dp(a, 205), dp(a, 295))
                v.layoutParams = lp
                v.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                    override fun onChildViewAttachedToWindow(view: View) {
                        view.findViewById<TextView>(R.id.tvChName)?.apply {
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            setSingleLine(true)
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        view.findViewById<TextView>(R.id.tvChNum)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    }
                    override fun onChildViewDetachedFromWindow(view: View) {}
                })
            }

            // ضبط صندوق الفيديو المصغر ليكون بنسبة 16:9 متناسقة وفي أقصى اليمين
            val topPreview = a.findViewById<LinearLayout>(R.id.topPreviewRow)
            val miniBox = a.findViewById<FrameLayout>(R.id.miniPlayerContainer)
            if (topPreview != null && miniBox != null) {
                topPreview.gravity = Gravity.END
                topPreview.post {
                    val availW = topPreview.width - topPreview.paddingStart - topPreview.paddingEnd
                    if (availW > dp(a, 120)) {
                        val maxH = dp(a, 142)
                        val calcH = (availW * 9) / 16
                        val finalH = calcH.coerceAtMost(maxH)
                        val finalW = if (finalH < calcH) (finalH * 16) / 9 else availW
                        val lp = miniBox.layoutParams as? LinearLayout.LayoutParams
                        if (lp != null) {
                            lp.width = finalW
                            lp.height = finalH
                            lp.weight = 0f
                            lp.gravity = Gravity.END
                            miniBox.layoutParams = lp
                        }
                    }
                }
            }

            // ترتيب الأزرار الأربعة في صفين:
            // الصف العلوي: ملء الشاشة + شاشات متعددة
            // الصف السفلي: المفضلة + البحث
            val btnFull = a.findViewById<Button>(R.id.btnFullQuick)
            val btnMulti = a.findViewById<Button>(R.id.btnMultiScreen)
            val btnFav = a.findViewById<Button>(R.id.btnFavQuick)
            val btnSearch = a.findViewById<Button>(R.id.navSearch)

            val row1 = btnMulti?.parent as? LinearLayout
            val infoBox = row1?.parent as? LinearLayout
            if (row1 != null && infoBox != null && btnFull != null && btnMulti != null && btnFav != null && btnSearch != null) {
                row1.removeAllViews()
                row1.orientation = LinearLayout.HORIZONTAL
                row1.gravity = Gravity.END
                val lp1 = row1.layoutParams as? LinearLayout.LayoutParams
                lp1?.height = dp(a, 32)
                lp1?.bottomMargin = dp(a, 4)

                fun styleBtn(b: Button, title: String) {
                    b.text = title
                    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    b.layoutParams = LinearLayout.LayoutParams(0, dp(a, 32), 1f).apply {
                        marginEnd = dp(a, 4)
                    }
                }

                styleBtn(btnFull, "⛶ ملء الشاشة")
                styleBtn(btnMulti, "⊞ شاشات متعددة")
                row1.addView(btnFull)
                row1.addView(btnMulti)

                val row2 = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 32)).apply {
                        topMargin = dp(a, 2)
                    }
                }
                styleBtn(btnFav, "⭐ المفضلة")
                styleBtn(btnSearch, "🔍 بحث")
                row2.addView(btnFav)
                row2.addView(btnSearch)

                val idx = infoBox.indexOfChild(row1)
                if (idx >= 0 && infoBox.findViewWithTag<View>("phone_quick_row2") == null) {
                    row2.tag = "phone_quick_row2"
                    infoBox.addView(row2, idx + 1)
                }
            }

            // شريط التنقل العلوي
            a.findViewById<TextView>(R.id.tvPlaylistHeader)?.let { v ->
                v.setSingleLine(true); v.ellipsize = TextUtils.TruncateAt.END; v.maxWidth = dp(a, 130)
                v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            }
            for (id in intArrayOf(R.id.navHome, R.id.navTv, R.id.navMovies, R.id.navSeries, R.id.navQuran, R.id.navFav, R.id.navSettings)) {
                a.findViewById<Button>(id)?.let { v ->
                    val lp = v.layoutParams as? LinearLayout.LayoutParams ?: return@let
                    lp.width = -2; v.layoutParams = lp
                    v.setPadding(dp(a, 8), 0, dp(a, 8), 0)
                    v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** واجهة التفعيل (ActivationActivity) للهاتف فقط */
    fun activation(a: Activity) {
        if (!isPhone(a)) return
        try {
            // 1. تكبير الشعار واسم OMIGA PRO في الأعلى بأمان تام
            val ivLogo = a.findViewById<ImageView>(R.id.ivActLogo)
            if (ivLogo != null) {
                val lp = ivLogo.layoutParams
                lp.width = dp(a, 58)
                lp.height = dp(a, 58)
                ivLogo.layoutParams = lp
                (ivLogo.parent as? LinearLayout)?.let { head ->
                    head.layoutParams.height = dp(a, 62)
                    for (i in 0 until head.childCount) {
                        val c = head.getChildAt(i)
                        if (c is LinearLayout) {
                            (c.getChildAt(0) as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                            (c.getChildAt(1) as? TextView)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                        }
                    }
                }
            }

            // 2. إعادة توزيع الأزرار:
            // اليمين: QR + Xtream
            // اليسار: Stalker + M3U
            // الوسط: QR Code + زر التحقق Vérifier
            val tabQr = a.findViewById<Button>(R.id.tabActQr) ?: return
            val tabXtream = a.findViewById<Button>(R.id.tabActXtream) ?: return
            val tabM3u = a.findViewById<Button>(R.id.tabActM3u) ?: return
            val tabStalker = a.findViewById<Button>(R.id.tabActStalker) ?: return
            val tabsRow = a.findViewById<LinearLayout>(R.id.actTabsRow) ?: return
            val verifyBtn = a.findViewById<Button>(R.id.btnCheckActivation)
            val syncStatus = a.findViewById<TextView>(R.id.tvActivationSyncStatus)

            val qrBox = a.findViewById<View>(R.id.qrActBox) ?: return
            val centerFrame = qrBox.parent as? FrameLayout ?: return
            val root = centerFrame.parent as? LinearLayout ?: return

            // إزالة الأزرار من الصف القديم
            tabsRow.removeAllViews()
            tabsRow.visibility = View.GONE

            fun styleSideBtn(btn: Button, title: String) {
                btn.text = title
                btn.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 46)).apply {
                    setMargins(0, dp(a, 5), 0, dp(a, 5))
                }
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            }

            // العمود الأيمن (QR + Xtream)
            val rightCol = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(a, 115), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                    marginStart = dp(a, 8)
                }
            }
            styleSideBtn(tabQr, "QR")
            styleSideBtn(tabXtream, "Xtream")
            rightCol.addView(tabQr)
            rightCol.addView(tabXtream)

            // العمود الأيسر (Stalker + M3U)
            val leftCol = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(a, 115), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                    marginEnd = dp(a, 8)
                }
            }
            styleSideBtn(tabStalker, "Stalker")
            styleSideBtn(tabM3u, "M3U")
            leftCol.addView(tabStalker)
            leftCol.addView(tabM3u)

            // العمود الأوسط: يحتوي على مركز التفعيل (QR أو النموذج) + زر التحقق
            val midCol = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }

            val idx = root.indexOfChild(centerFrame)
            root.removeView(centerFrame)
            centerFrame.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)

            // ضبط أبعاد كود QR لتناسب الشاشة العرضية للهاتف بنزول خفيف للأسفل
            qrBox.setPadding(0, dp(a, 8), 0, 0)
            a.findViewById<View>(R.id.ivQrCode)?.parent?.let { qFrame ->
                if (qFrame is View) {
                    val lp = qFrame.layoutParams
                    lp.width = dp(a, 160)
                    lp.height = dp(a, 160)
                    qFrame.layoutParams = lp
                }
            }

            a.findViewById<TextView>(R.id.tvMacAddr)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            a.findViewById<TextView>(R.id.tvPairingCode)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            a.findViewById<TextView>(R.id.tvDeviceId)?.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)

            midCol.addView(centerFrame)

            // وضع زر التحقق وحالة المزامنة أسفل كود QR مباشرة داخل العمود الأوسط
            if (verifyBtn != null) {
                (verifyBtn.parent as? ViewGroup)?.removeView(verifyBtn)
                verifyBtn.layoutParams = LinearLayout.LayoutParams(dp(a, 175), dp(a, 36)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(a, 4)
                    bottomMargin = dp(a, 2)
                }
                verifyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                midCol.addView(verifyBtn)
            }

            if (syncStatus != null) {
                (syncStatus.parent as? ViewGroup)?.removeView(syncStatus)
                syncStatus.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(a, 16)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                syncStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                midCol.addView(syncStatus)
            }

            // حاوية أفقية رئيسية: [اليسار: Stalker/M3U] [الوسط: QR] [اليمين: QR/Xtream]
            val horizontalRow = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            }

            horizontalRow.addView(leftCol)
            horizontalRow.addView(midCol)
            horizontalRow.addView(rightCol)

            root.addView(horizontalRow, idx)

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** مشغّل البث/الفيديو (FullPlayerActivity) */
    fun player(a: Activity) {
        if (!isPhone(a)) return
        try {
            val w = a.resources.displayMetrics.widthPixels
            a.findViewById<View>(R.id.leftChannelDrawer)?.let { v ->
                val lp = v.layoutParams; lp.width = (w * 0.62f).toInt().coerceAtMost(dp(a, 500)); v.layoutParams = lp
            }
            a.findViewById<View>(R.id.btnHudChannels)?.visibility = View.VISIBLE
            (a.findViewById<Button>(R.id.btnLivePrevCh)?.parent as? LinearLayout)?.let { fitRow(it, w - dp(a, 72)) }
            (a.findViewById<Button>(R.id.btnHudPlayPause)?.parent as? LinearLayout)?.let { fitRow(it, w - dp(a, 96)) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
