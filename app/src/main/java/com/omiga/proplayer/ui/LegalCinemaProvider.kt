package com.omiga.proplayer.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object LegalCinemaProvider {
  private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).followRedirects(true).build()
  private val cache = ConcurrentHashMap<String, List<StreamChannel>>()

  private fun getJson(url: String): String {
    val req = Request.Builder().url(url).header("User-Agent", "OmigaProLegalCinema/1.0").build()
    http.newCall(req).execute().use { return it.body?.string() ?: "" }
  }

  private fun modernOpen4k(brand: String): List<StreamChannel> = emptyList<StreamChannel>()

  suspend fun fetchFreeLegalCatalog(brand: String, isSeries: Boolean): List<StreamChannel> = withContext(Dispatchers.IO) {
    return@withContext emptyList<StreamChannel>() // V26: المنصات تعتمد حصراً على اشتراك المستخدم
    val cKey = "${brand}_$isSeries"
    cache[cKey]?.let { if (it.isNotEmpty()) return@withContext it }
    val query = when (brand) {
      "NETFLIX" -> if (isSeries) "collection:(television OR classic_tv) AND subject:(sci-fi OR mystery)" else "collection:(feature_films OR opensource_movies) AND subject:(sci-fi OR action)"
      "PRIME"   -> if (isSeries) "collection:(television OR classic_tv) AND subject:(adventure OR action)" else "collection:(feature_films OR sci_fi_horror) AND subject:(adventure OR space)"
      "DISNEY"  -> "collection:animationandcartoons"
      "HBO"     -> if (isSeries) "collection:classic_tv AND subject:(drama OR crime)" else "collection:(feature_films OR film_noir) AND subject:(drama OR mystery)"
      "SHAHID"  -> "mediatype:movies AND (language:Arabic OR language:ara OR title:arabic)"
      "CRUNCHY" -> "mediatype:movies AND (subject:anime OR subject:animation OR collection:animationandcartoons)"
      else      -> "collection:feature_films"
    }
    val out = mutableListOf<StreamChannel>()
    if (!isSeries) out.addAll(modernOpen4k(brand))
    try {
      val fullQ = URLEncoder.encode("($query) AND mediatype:movies AND format:MPEG4 AND NOT subject:adult", "UTF-8")
      val docs = JSONObject(getJson("https://archive.org/advancedsearch.php?q=$fullQ&fl[]=identifier,title,year&sort[]=downloads+desc&rows=65&page=1&output=json")).optJSONObject("response")?.optJSONArray("docs")
      if (docs != null) {
        for (i in 0 until docs.length()) {
          val d = docs.getJSONObject(i); val id = d.optString("identifier"); val t = d.optString("title", "Title ${i + 1}").trim(); val yr = d.optString("year", "")
          if (id.isEmpty() || FamilyShield.isAdultContent(t, id)) continue
          val cat = "🎬 مكتبة $brand المجانية المفتوحة"
          out.add(StreamChannel("ia_$id", out.size + 1, if (yr.isNotEmpty()) "$t ($yr)" else t, "https://archive.org/services/img/$id", cat, "ia://$id", "Free Legal HD", cat, isSeriesItem = isSeries))
        }
      }
    } catch (_: Exception) {}
    val clean = FamilyShield.filterCleanStreams(out)
    if (clean.isNotEmpty()) cache[cKey] = clean
    clean
  }

  suspend fun resolveArchiveItem(ch: StreamChannel): SeriesDetailMeta = withContext(Dispatchers.IO) {
    val ident = ch.streamUrl.removePrefix("ia://").trim()
    val poster = "https://archive.org/services/img/$ident"
    try {
      val root = JSONObject(getJson("https://archive.org/metadata/$ident"))
      val meta = root.optJSONObject("metadata") ?: JSONObject()
      val plot = meta.optString("description", "عرض مرخص ومجاني بجودة عالية مع دعم الترجمة الفورية.").replace(Regex("<[^>]*>"), "").trim().take(350)
      val files = root.optJSONArray("files")
      val mp4s = mutableListOf<Pair<String, Long>>()
      if (files != null) {
        for (i in 0 until files.length()) {
          val f = files.getJSONObject(i); val n = f.optString("name"); val sz = f.optString("size", "0").toLongOrNull() ?: 0L
          if (n.endsWith(".mp4", true) && !n.endsWith(".ia.mp4", true)) mp4s.add(n to sz)
        }
        if (mp4s.isEmpty()) {
          for (i in 0 until files.length()) { val n = files.getJSONObject(i).optString("name"); if (n.endsWith(".mp4", true)) mp4s.add(n to 1L) }
        }
      }
      val chosen = if (ch.isSeriesItem) mp4s.sortedBy { it.first } else listOfNotNull(mp4s.maxByOrNull { it.second })
      val eps = chosen.mapIndexed { idx, (fn, _) ->
        val enc = URLEncoder.encode(fn, "UTF-8").replace("+", "%20").replace("%2F", "/")
        EpisodeUiItem("1", idx + 1, fn.substringAfterLast("/").substringBeforeLast("."), poster, "https://archive.org/download/$ident/$enc")
      }
      SeriesDetailMeta(ch.name, plot, "Open Cinema HD", "★ FREE HD", poster, mapOf("1" to eps))
    } catch (_: Exception) { SeriesDetailMeta(ch.name, "عرض مجاني مفتوح بجودة عالية.", "Open Cinema", "★ HD", poster, emptyMap()) }
  }
}
