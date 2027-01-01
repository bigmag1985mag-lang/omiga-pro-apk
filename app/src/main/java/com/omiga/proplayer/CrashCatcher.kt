package com.omiga.proplayer

import android.content.*
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log

class CrashCatcher : ContentProvider() {
  override fun onCreate(): Boolean {
    val ctx = context ?: return true
    val old = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { t, e ->
      val text = "OMIGA CRASH\nAndroid ${Build.VERSION.SDK_INT} ${Build.MODEL}\n" + Log.getStackTraceString(e).take(6000)
      try {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("crash", text))
      } catch (_: Throwable) {}
      try {
        val name = "omiga_crash_${System.currentTimeMillis()}.txt"
        if (Build.VERSION.SDK_INT >= 29) {
          val v = ContentValues()
          v.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
          v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
          val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
          if (uri != null) ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
        } else {
          java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name).writeText(text)
        }
      } catch (_: Throwable) {}
      old?.uncaughtException(t, e)
    }
    return true
  }
  override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
  override fun getType(u: Uri): String? = null
  override fun insert(u: Uri, v: ContentValues?): Uri? = null
  override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
  override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
