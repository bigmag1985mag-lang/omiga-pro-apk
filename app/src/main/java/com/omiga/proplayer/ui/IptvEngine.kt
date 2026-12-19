package com.omiga.proplayer.ui

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.io.*
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class StalkerAuthSession(
  val endpoint: String,
  val baseOrigin: String,
  val headers: Map<String, String>, val token: String = ""
)

object IptvRepository {
  private val client: OkHttpClient by lazy {
    try {
      val tm = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
        override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>, a: String) {}
        override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>, a: String) {}
        override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
      })
      val sc = javax.net.ssl.SSLContext.getInstance("TLS")
      sc.init(null, tm, java.security.SecureRandom())
      OkHttpClient.Builder().connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES)).retryOnConnectionFailure(true)
        .sslSocketFactory(sc.socketFactory, tm[0] as javax.net.ssl.X509TrustManager)
        .hostnameVerifier { _, _ -> true }
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    } catch (_: Exception) { OkHttpClient() }
  }

  private val memCache = ConcurrentHashMap<String, List<StreamChannel>>()
  private val expiryCache = ConcurrentHashMap<String, String>()
  private val omigaInflight = ConcurrentHashMap<String, Deferred<List<StreamChannel>>>()
  private val omigaScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val portalSyncMutex = Mutex()
  private val OMIGA_SE_RX = Regex("""s\d{1,2}[\s._-]*e\d{1,2}""", RegexOption.IGNORE_CASE)
  private val stalkerCache = ConcurrentHashMap<String, StalkerAuthSession>()
  private val stalkerProfileCache = ConcurrentHashMap<String, String>()
  var lastPlaybackHeaders: Map<String, String> = emptyMap()

  private const val MAG_UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"

  // Progressive snapshots, valid only for the identical fetch task. Never saved to disk.
  private fun step14(n:Int):Boolean = n==8 || n==24 || n==128 || n==512 || n==1500 ||
      (n>=2500 && n%2500==0 && n<=50000) || (n>50000 && n%10000==0)
  private val previews10=java.util.concurrent.ConcurrentHashMap<kotlinx.coroutines.Job,List<StreamChannel>>()
  private fun readLive09(url09:String,ua09:String,cat09:Thread,keys09:Set<String>,
      emit09:(List<StreamChannel>)->Unit, row09:(JSONObject,Int)->StreamChannel): List<StreamChannel> {
    val req09=Request.Builder().url(url09).header("User-Agent",ua09).header("Accept-Encoding","gzip").build()
    client.newCall(req09).execute().use { response09 ->
      val body09=response09.body ?: return emptyList()
      if(!response09.isSuccessful)return emptyList()
      val compressed09=response09.header("Content-Encoding","")?.contains("gzip",true)==true
      fun reader09(s:java.io.InputStream):java.io.BufferedReader {
        val raw09=if(compressed09)java.util.zip.GZIPInputStream(s,16384) else s
        return java.io.BufferedReader(java.io.InputStreamReader(raw09,Charsets.UTF_8),16384)
      }
      val rows09=ArrayList<StreamChannel>()
      // Do not stall the streams socket while the separate categories request is pending.
      val waiting09=ArrayList<JSONObject>()
      fun accept09(v09:JSONObject){
        rows09.add(row09(v09,rows09.size))
        if(step14(rows09.size))emit09(rows09)
      }
      fun drain09(){
        if(waiting09.isNotEmpty()){
          cat09.join()
          for(v09 in waiting09)accept09(v09)
          waiting09.clear()
        }
      }
      try {
        android.util.JsonReader(reader09(body09.source().peek().inputStream())).use { json09 ->
          json09.isLenient=true;json09.beginArray()
          while(json09.hasNext()){
            val obj09=JSONObject();json09.beginObject()
            while(json09.hasNext()){
              val k09=json09.nextName()
              if(k09 !in keys09){json09.skipValue();continue}
              when(json09.peek()){
                android.util.JsonToken.STRING,android.util.JsonToken.NUMBER->obj09.put(k09,json09.nextString())
                android.util.JsonToken.BOOLEAN->obj09.put(k09,json09.nextBoolean())
                android.util.JsonToken.NULL->json09.nextNull()
                else->throw IllegalArgumentException("non-scalar")
              }
            }
            json09.endObject()
            if(cat09.isAlive)waiting09.add(obj09) else {drain09();accept09(obj09)}
          }
          json09.endArray();drain09()
          if(json09.peek()!=android.util.JsonToken.END_DOCUMENT)throw IllegalArgumentException("trailing data")
        }
        return rows09
      }catch(interrupted:InterruptedException){throw interrupted}
      catch(_:Exception){
        // Preserve the previous parser on unusual server JSON. No second download.
        val array09=JSONArray(reader09(body09.byteStream()).use{it.readText()})
        cat09.join();return (0 until array09.length()).map{row09(array09.getJSONObject(it),it)}
      }
    }
  }

  fun clearAllCache() {
    synchronized(omigaInflight) {
      memCache.clear()
      omigaInflight.clear()
      omigaReport02 = null
      previews10.clear()
    }
    expiryCache.clear()
    stalkerCache.clear()
    stalkerProfileCache.clear()
  }

  private fun httpGet(url: String, headers: Map<String, String> = emptyMap(), ua: String = "VLC/3.0.20 LibVLC/3.0.20"): String {
    val rb = Request.Builder().url(url).header("User-Agent", ua).header("Accept-Encoding", "gzip")
    headers.forEach { (k, v) -> rb.header(k, v) }
    client.newCall(rb.build()).execute().use { resp ->
      val body = resp.body ?: return ""
      val stream = if (resp.header("Content-Encoding", "")?.contains("gzip", true) == true)
        java.util.zip.GZIPInputStream(body.byteStream()) else body.byteStream()
      return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
  }

  private fun cleanJsonBody(raw: String): String {
    val start = raw.indexOf('{')
    val startArr = raw.indexOf('[')
    if (start == -1 && startArr == -1) return raw.trim()
    if (start != -1 && (startArr == -1 || start < startArr)) return raw.substring(start).trim()
    return raw.substring(startArr).trim()
  }

  // =========================================================================
  // محرك STALKER / MINISTRA الشامل لجميع أنواع البورتالات (MAG250 / MAG254)
  // =========================================================================
  private fun stalkerHandshakeUniversal(rawPortalUrl: String, macInput: String, forceFresh: Boolean = false): StalkerAuthSession {
    val cleanMac = macInput.trim().uppercase().replace("-", ":").replace(Regex("[^0-9A-F:]"), "").ifEmpty { "00:1A:79:44:55:66" }
    val cacheKey = "${rawPortalUrl.trim()}|$cleanMac"
    if (!forceFresh) stalkerCache[cacheKey]?.let { return it }

    var inputUrl = rawPortalUrl.trim()
    if (!inputUrl.startsWith("http", true)) inputUrl = "http://$inputUrl"

    val serverCookies = mutableListOf<String>()
    var resolvedUrl = inputUrl
    try {
      val probe = Request.Builder().url(inputUrl).header("User-Agent", MAG_UA).header("Accept-Encoding", "identity").build()
      client.newCall(probe).execute().use { resp ->
        resolvedUrl = resp.request.url.toString()
        resp.headers("Set-Cookie").forEach { sc ->
          val kv = sc.substringBefore(";").trim()
          if (kv.isNotEmpty() && !kv.startsWith("mac=", true)) serverCookies.add(kv)
        }
      }
    } catch (_: Exception) {}

    val parsed = Uri.parse(resolvedUrl)
    val origin = "${parsed.scheme}://${parsed.authority}"
    var pathPart = (parsed.path ?: "").trimEnd('/')
    listOf("/c/index.html", "/index.html", "/c", "/portal.php", "/server/load.php", "/stalker_portal/c", "/stalker_portal/server/load.php", "/ministra/c").forEach { suf ->
      if (pathPart.endsWith(suf, true)) pathPart = pathPart.dropLast(suf.length)
    }
    val rootWithSub = origin + pathPart

    val candidates = linkedSetOf(
      "$rootWithSub/portal.php" to "$rootWithSub/c/",
      "$rootWithSub/server/load.php" to "$rootWithSub/c/",
      "$rootWithSub/stalker_portal/server/load.php" to "$rootWithSub/stalker_portal/c/",
      "$origin/stalker_portal/server/load.php" to "$origin/stalker_portal/c/",
      "$origin/portal.php" to "$origin/c/",
      "$origin/server/load.php" to "$origin/c/",
      "$origin/c/portal.php" to "$origin/c/",
      "$origin/ministra/portal.php" to "$origin/ministra/c/"
    )

    val sn = SecurityVault.sha256("SN_$cleanMac").uppercase().take(13)
    val devId = SecurityVault.sha256("DEV1_$cleanMac").uppercase()
    val devId2 = SecurityVault.sha256("DEV2_$cleanMac").uppercase()
    val sig = SecurityVault.sha256("$sn$cleanMac").uppercase()

    val macCookies = listOf(
      "mac=$cleanMac; stb_lang=en; timezone=Europe/Paris; adid=$sn",
      "mac=${URLEncoder.encode(cleanMac, "UTF-8")}; stb_lang=en; timezone=Europe/Paris"
    )

    for ((ep, ref) in candidates) {
      for (mc in macCookies) {
        try {
          val h = mutableMapOf(
            "Cookie" to (serverCookies + mc).joinToString("; "),
            "X-User-Agent" to "Model: MAG254; Link: WiFi",
            "Referer" to ref,
            "Accept" to "*/*",
            "Accept-Encoding" to "identity",
            "Connection" to "Keep-Alive"
          )
          // بعض البوابات لا تقبل token فارغاً في البداية وتطلب handshake مباشر
          for (hsUrl in listOf("$ep?type=stb&action=handshake&token=&JsHttpRequest=1-xml", "$ep?type=stb&action=handshake&prehash=0&JsHttpRequest=1-xml")) {
            val req = Request.Builder().url(hsUrl).header("User-Agent", MAG_UA)
            h.forEach { (k, v) -> req.header(k, v) }
            var body = ""
            client.newCall(req.build()).execute().use { r ->
              r.headers("Set-Cookie").forEach { sc ->
                val kv = sc.substringBefore(";").trim()
                if (kv.isNotEmpty() && !kv.startsWith("mac=", true) && !serverCookies.contains(kv)) serverCookies.add(kv)
              }
              body = cleanJsonBody(r.body?.string() ?: "")
            }
            if (body.contains("token")) {
              val jsObj = JSONObject(body).optJSONObject("js")
              val tk = jsObj?.optString("token") ?: ""
              val rnd = jsObj?.optString("random") ?: ""
              if (tk.isNotEmpty()) {
                h["Cookie"] = (serverCookies + mc).joinToString("; ")
                h["Authorization"] = "Bearer $tk"
                val metrics = URLEncoder.encode("""{"mac":"$cleanMac","sn":"$sn","model":"MAG254","type":"STB","uid":"$devId","random":"$rnd"}""", "UTF-8")
                val profileRaw = try { httpGet("$ep?type=stb&action=get_profile&hd=1&ver=ImageDescription%3A%200.2.18-r23-254&num_banks=2&sn=$sn&stb_type=MAG254&client_type=STB&image_version=218&video_out=hdmi&device_id=$devId&device_id2=$devId2&signature=$sig&auth_second_step=1&hw_version=2.6-IB-00&not_valid_token=0&metrics=$metrics&token=$tk&JsHttpRequest=1-xml", h, MAG_UA) } catch (_: Exception) { "" }
                if (profileRaw.isNotBlank()) stalkerProfileCache[cacheKey] = profileRaw
                try { httpGet("$ep?type=stb&action=do_auth&login=&password=&device_id=$devId&device_id2=$devId2&token=$tk&JsHttpRequest=1-xml", h, MAG_UA) } catch (_: Exception) {}
                val session = StalkerAuthSession(ep, origin, h, tk)
                stalkerCache[cacheKey] = session
                return session
              }
            }
          }
        } catch (_: Exception) {}
      }
    }
    return StalkerAuthSession("$rootWithSub/portal.php", origin, mapOf("Cookie" to "mac=$cleanMac; stb_lang=en; timezone=Europe/Paris", "X-User-Agent" to "Model: MAG254; Link: WiFi"), "")
  }

  private fun parseStalkerArray(rawBody: String): JSONArray {
    val clean = cleanJsonBody(rawBody)
    if (clean.isEmpty()) return JSONArray()
    return try {
      if (clean.startsWith("[")) return JSONArray(clean)
      val root = JSONObject(clean)
      val js = root.opt("js") ?: root.opt("data") ?: return JSONArray()
      when (js) {
        is JSONArray -> js
        is JSONObject -> js.optJSONArray("data") ?: js.optJSONArray("channels") ?: JSONArray()
        else -> JSONArray()
      }
    } catch (_: Exception) { JSONArray() }
  }

  private fun normalizeStalkerLogo(logo: String, origin: String): String {
    val l = logo.trim()
    if (l.isEmpty() || l == "null") return ""
    if (l.startsWith("http", true)) return l
    return if (l.startsWith("/")) "$origin$l" else "$origin/stalker_portal/misc/logos/320/$l"
  }

  // OMIGA_FAST_03: read the live array without building a full JSON object tree.
  private fun omigaRows03(r: android.util.JsonReader, groups: Map<String,String>,
                          origin: String, pl: PlaylistConfig, emit10:(List<StreamChannel>)->Unit = {}): ArrayList<StreamChannel> {
    val rows = ArrayList<StreamChannel>(2048)
    r.beginArray()
    var pos = 0
    while (r.hasNext()) {
      val i = pos++
      if (r.peek() != android.util.JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
      var id: String? = null
      var number: Int? = null
      var title: String? = null
      var genre = ""
      var logo = ""
      var cmd = ""
      var link = ""
      r.beginObject()
      while (r.hasNext()) {
        val key = r.nextName()
        when (key) {
          "id", "number", "name", "tv_genre_id", "logo", "cmd", "url" -> {
            if (r.peek() == android.util.JsonToken.NULL) { r.nextNull(); continue }
            val value = r.nextString()
            when (key) {
              "id" -> id = value
              "number" -> number = value.toIntOrNull() ?: value.toDoubleOrNull()?.toInt()
              "name" -> title = value
              "tv_genre_id" -> genre = value
              "logo" -> logo = value
              "cmd" -> cmd = value
              "url" -> link = value
              else -> Unit
            }
          }
          else -> r.skipValue()
        }
      }
      r.endObject()
      val stream = cmd.ifEmpty { link }
      if (stream.isEmpty()) continue
      val grp = groups[genre] ?: "General TV"
      rows.add(StreamChannel(id ?: i.toString(), number ?: (i+1), title ?: "CH ${i+1}",
          normalizeStalkerLogo(logo,origin), grp, stream, "Live Broadcast HD", grp,
          isStalkerCmd = true, playlist = pl))
      if(step14(rows.size))emit10(rows)
    }
    r.endArray()
    return rows
  }

  private fun omigaBody03(r: android.util.JsonReader, groups: Map<String,String>,
                          origin: String, pl: PlaylistConfig, nested: Boolean, emit10:(List<StreamChannel>)->Unit = {}): ArrayList<StreamChannel>? {
    if (r.peek() == android.util.JsonToken.BEGIN_ARRAY) return omigaRows03(r, groups, origin, pl, emit10)
    if (r.peek() != android.util.JsonToken.BEGIN_OBJECT) return null
    r.beginObject()
    var result: ArrayList<StreamChannel>? = null
    while (r.hasNext()) {
      val key = r.nextName()
      if (key == "data" || key == (if (nested) "channels" else "js")) {
        if (result != null) return null
        result = if (nested) omigaRows03(r, groups, origin, pl, emit10)
                 else omigaBody03(r, groups, origin, pl, true, emit10) ?: return null
      } else r.skipValue()
    }
    r.endObject()
    return result
  }

  private fun omigaRead03(body: String, groups: Map<String,String>, origin: String,
                          pl: PlaylistConfig, emit10:(List<StreamChannel>)->Unit = {}): ArrayList<StreamChannel>? {
    return try {
      android.util.JsonReader(java.io.StringReader(cleanJsonBody(body))).use { reader ->
        val rows = omigaBody03(reader, groups, origin, pl, false, emit10)
        if (reader.peek() == android.util.JsonToken.END_DOCUMENT) rows else null
      }
    } catch (_: Exception) { null }
  }

  // OMIGA_PIPE04: parse while reading. Retain wire bytes only for same-response fallback.
  private fun omigaPipe04(url: String, headers: Map<String,String>, ua: String,
                          groups: Map<String,String>, origin: String, pl: PlaylistConfig,
                          probe: OmigaProbe02, emit10:(List<StreamChannel>)->Unit = {}): Pair<ArrayList<StreamChannel>?, String> {
    val rb = Request.Builder().url(url).header("User-Agent", ua).header("Accept-Encoding", "gzip")
    headers.forEach { (k,v) -> rb.header(k,v) }
    client.newCall(rb.build()).execute().use { resp ->
      val body = resp.body ?: return Pair(null, "")
      val gz = resp.header("Content-Encoding", "")?.contains("gzip", true) == true
      fun decoded04(input: java.io.InputStream): java.io.Reader {
        val plain = if (gz) java.util.zip.GZIPInputStream(input, 16384) else input
        return java.io.BufferedReader(java.io.InputStreamReader(plain, Charsets.UTF_8), 16384)
      }
      if (resp.isSuccessful) {
        val rows = try {
          // peek() preserves the original source for TEST 03, including gzip bytes.
          android.util.JsonReader(decoded04(body.source().peek().inputStream())).use { r ->
            r.peek()
            probe.mark("T")
            val batch = omigaBody03(r, groups, origin, pl, false, emit10)
            if (r.peek() == android.util.JsonToken.END_DOCUMENT) batch else null
          }
        } catch (_: Exception) { null }
        if (!rows.isNullOrEmpty()) return Pair(rows, "")
      }
      return Pair(null, decoded04(body.byteStream()).use { it.readText() })
    }
  }

  // OMIGA_TIMING_02: only aggregate timings, never store a URL, token or MAC.
  private class OmigaProbe02 {
    private var last = android.os.SystemClock.elapsedRealtime()
    private val parts = StringBuilder()
    fun mark(label: String) {
      val now = android.os.SystemClock.elapsedRealtime()
      parts.append(label).append((now - last) / 100L).append(' ')
      last = now
    }
    fun summary() = parts.toString().trim()
  }

  @Volatile private var omigaReport02:
      Pair<java.lang.ref.WeakReference<List<StreamChannel>>, String>? = null

  fun omigaTiming02(items: List<StreamChannel>): String? {
    val report = omigaReport02 ?: return null
    return if (report.first.get() === items) report.second else null
  }

  private fun fetchStalkerUniversal(pl: PlaylistConfig, mode: ContentMode, probe02: OmigaProbe02 = OmigaProbe02(), emit10:(List<StreamChannel>)->Unit = {}): List<StreamChannel> {
    var sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress, false)
    if (sess.token.isEmpty()) sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress, true)
    val ep = sess.endpoint; val h = sess.headers; val origin = sess.baseOrigin; val tk = sess.token

    if (mode == ContentMode.MOVIES || mode == ContentMode.SERIES) {
      val typeParam = if (mode == ContentMode.SERIES) "series" else "vod"
      val catMap = HashMap<String, String>()
      try {
        val cArr = parseStalkerArray(httpGet("$ep?type=$typeParam&action=get_categories&token=$tk&JsHttpRequest=1-xml", h, MAG_UA))
        for (i in 0 until cArr.length()) {
          val o = cArr.getJSONObject(i); val id = o.optString("id")
          if (id.isNotEmpty() && id != "*") catMap[id] = o.optString("title", "VOD")
        }
      } catch (_: Exception) {}
      val out = mutableListOf<StreamChannel>()
      for (page in 1..6) {
        try {
          val dArr = parseStalkerArray(httpGet("$ep?type=$typeParam&action=get_ordered_list&category=*&p=$page&sortby=added&token=$tk&JsHttpRequest=1-xml", h, MAG_UA))
          if (dArr.length() == 0) break
          for (i in 0 until dArr.length()) {
            val v = dArr.getJSONObject(i)
            val grp = catMap[v.optString("category_id")] ?: "Stalker VOD"
            val pic = normalizeStalkerLogo(v.optString("screenshot_uri").ifEmpty { v.optString("pic") }, origin)
            val cmd = v.optString("cmd").ifEmpty { "movie ${v.optString("id")}" }
            out.add(StreamChannel(v.optString("id", "${out.size}"), out.size + 1, v.optString("name", v.optString("o_name", "VOD")), pic, grp, cmd, "4K VOD", grp, isStalkerCmd = true, playlist = pl))
          }
          if(out.isNotEmpty())emit10(out)
        } catch (_: Exception) { break }
      }
      return out
    }

    probe02.mark("S")
    val genreMap = LinkedHashMap<String, String>()
    try {
      val gArr = parseStalkerArray(httpGet("$ep?type=itv&action=get_genres&token=$tk&JsHttpRequest=1-xml", h, MAG_UA))
      for (i in 0 until gArr.length()) {
        val g = gArr.getJSONObject(i); val gid = g.optString("id"); val gTitle = g.optString("title", "Channels")
        if (gid.isNotEmpty() && gid != "*" && !gTitle.equals("All", true)) genreMap[gid] = gTitle
      }
    } catch (_: Exception) {}

    probe02.mark("G")
    val out = ArrayList<StreamChannel>()
    var fastPath03 = false
    var piped04 = false
    try {
      val (batch04, rawAll) = omigaPipe04("$ep?type=itv&action=get_all_channels&force_ch_link_check=0&token=$tk&JsHttpRequest=1-xml", h, MAG_UA, genreMap, origin, pl, probe02, emit10)
      if (batch04 != null) {
        out.addAll(batch04)
        piped04 = true
      } else {
        if (rawAll.contains("Authorization failed", true)) {
          sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress, true)
        }
        val rows03 = omigaRead03(rawAll, genreMap, origin, pl, emit10)
        if (rows03 != null) {
          out.addAll(rows03)
          fastPath03 = true
        } else {
          val data = parseStalkerArray(rawAll)
          for (i in 0 until data.length()) {
            val c = data.getJSONObject(i)
            val grp = genreMap[c.optString("tv_genre_id")] ?: "General TV"
            val cmd = c.optString("cmd").ifEmpty { c.optString("url") }
            val logo = normalizeStalkerLogo(c.optString("logo"), origin)
            if (cmd.isNotEmpty()) out.add(StreamChannel(c.optString("id", "$i"), c.optInt("number", i + 1), c.optString("name", "CH ${i + 1}"), logo, grp, cmd, "Live Broadcast HD", grp, isStalkerCmd = true, playlist = pl))
              if(step14(out.size))emit10(out)
          }
        }
      }
    } catch (_: Exception) {}

    // جلب حسب كل باقة أو بالصفحات للبوابات الحديثة المقيدة!
    probe02.mark(if (piped04) "Q" else if (fastPath03) "R" else "L")
    if (out.isEmpty()) {
      val gTargets = if (genreMap.isNotEmpty()) genreMap.entries.take(15).map { it.key to it.value } else listOf("*" to "Live TV")
      for ((gid, gName) in gTargets) {
        for (page in 1..4) {
          try {
            val pArr = parseStalkerArray(httpGet("$ep?type=itv&action=get_ordered_list&genre=${URLEncoder.encode(gid,"UTF-8")}&force_ch_link_check=0&p=$page&token=${sess.token}&JsHttpRequest=1-xml", sess.headers, MAG_UA))
            if (pArr.length() == 0) break
            for (i in 0 until pArr.length()) {
              val c = pArr.getJSONObject(i)
              val cmd = c.optString("cmd").ifEmpty { c.optString("url") }
              val logo = normalizeStalkerLogo(c.optString("logo"), origin)
              if (cmd.isNotEmpty()) out.add(StreamChannel(c.optString("id", "${out.size}"), c.optInt("number", out.size + 1), c.optString("name", "CH ${out.size + 1}"), logo, gName, cmd, "Live Broadcast HD", gName, isStalkerCmd = true, playlist = pl))
            }
            if(out.isNotEmpty())emit10(out)
          } catch (_: Exception) { break }
        }
      }
    }
    probe02.mark("B")
    return out
  }

  suspend fun refreshHaramLiveStreamsFromDirectory() = withContext(Dispatchers.IO) {
    try {
      val raw = httpGet("https://iptv-org.github.io/api/streams.json")
      val arr = JSONArray(raw)
      val makkah = mutableListOf<String>()
      val madinah = mutableListOf<String>()
      for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val ch = o.optString("channel")
        val u = o.optString("url")
        if (u.endsWith(".m3u8")) {
          if (ch.contains("AlQuranAlKareem", true) || ch.contains("SaudiQuran", true)) makkah.add(u)
          if (ch.contains("AlSunnahAlNabawiyah", true) || ch.contains("SaudiSunnah", true)) madinah.add(u)
        }
      }
      if (makkah.isNotEmpty()) QuranLibrary.MAKKAH_URLS = (QuranLibrary.MAKKAH_URLS + makkah).distinct()
      if (madinah.isNotEmpty()) QuranLibrary.MADINAH_URLS = (QuranLibrary.MADINAH_URLS + madinah).distinct()
    } catch (_: Exception) {}
  }

  suspend fun fetchTrendingHeroBackdrops(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
    try {
      val metas = JSONObject(httpGet("https://v3-cinemeta.strem.io/catalog/movie/top.json")).optJSONArray("metas") ?: return@withContext emptyList()
      val out = mutableListOf<Pair<String, String>>()
      for (i in 0 until minOf(metas.length(), 15)) {
        val m = metas.getJSONObject(i)
        val bg = m.optString("background").replace("/medium/", "/large/").replace("/medium/", "/large/")
        val name = m.optString("name")
        if (bg.startsWith("http")) out.add("$name • Trending 4K Cinema" to bg)
      }
      out
    } catch (_: Exception) { emptyList() }
  }

  fun accept14(headers14:Map<String,String>){lastPlaybackHeaders=headers14}
  suspend fun resolvePlayableUrl(ch: StreamChannel): String {
    val pair14=resolveStart14(ch)
    lastPlaybackHeaders=pair14.second
    return pair14.first
  }
  suspend fun resolveStart14(ch:StreamChannel):Pair<String,Map<String,String>> = withContext(Dispatchers.IO){
    var localHeaders14:Map<String,String> = emptyMap()
    val value14=run address14@{
    localHeaders14 = emptyMap()
    if (ch.id == "q_makkah" || ch.id == "quran_makkah_live") {
      QuranLibrary.MAKKAH_URLS = (listOf("https://win.holol.com/live/quran/playlist.m3u8") + QuranLibrary.MAKKAH_URLS).distinct()
      return@address14 QuranLibrary.MAKKAH_URLS.first()
    }
    if (ch.id == "q_madinah" || ch.id == "sunnah_madinah_live") {
      QuranLibrary.MADINAH_URLS = (listOf("https://win.holol.com/live/sunnah/playlist.m3u8") + QuranLibrary.MADINAH_URLS).distinct()
      return@address14 QuranLibrary.MADINAH_URLS.first()
    }
    val pl = ch.playlist ?: return@address14 ch.streamUrl
    try {
      if (ch.isStalkerCmd) {
        var sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress, false)
        localHeaders14 = mapOf("User-Agent" to MAG_UA, "Cookie" to (sess.headers["Cookie"] ?: ""))
        var rawCmd = ch.streamUrl.trim()

        if (rawCmd.startsWith("http", true) && !rawCmd.contains("localhost") && !rawCmd.contains("127.0.0.1") && !rawCmd.contains("/ch/")) {
          return@address14 rawCmd
        }

        val isVod = ch.epgNow.contains("VOD", true)
        val t = if (isVod) "vod" else "itv"
        var res = cleanJsonBody(httpGet("${sess.endpoint}?type=$t&action=create_link&cmd=${URLEncoder.encode(rawCmd, "UTF-8")}&series=&forced_storage=undefined&disable_ad=0&download=0&force_ch_link_check=0&token=${sess.token}&JsHttpRequest=1-xml", sess.headers, MAG_UA))
        if (res.contains("Authorization failed", true) || !res.contains("cmd")) {
          sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress, true)
          localHeaders14 = mapOf("User-Agent" to MAG_UA, "Cookie" to (sess.headers["Cookie"] ?: ""))
          res = cleanJsonBody(httpGet("${sess.endpoint}?type=$t&action=create_link&cmd=${URLEncoder.encode(rawCmd, "UTF-8")}&token=${sess.token}&JsHttpRequest=1-xml", sess.headers, MAG_UA))
        }
        var lnk = JSONObject(res).optJSONObject("js")?.optString("cmd", rawCmd) ?: rawCmd
        if (lnk.contains("http", true)) lnk = lnk.substring(lnk.indexOf("http", ignoreCase = true)).trim()
        else if (lnk.contains(" ")) lnk = lnk.substringAfterLast(" ").trim()
        if (lnk.startsWith("/")) lnk = "${sess.baseOrigin}$lnk"
        if (lnk.contains("://localhost")) lnk = lnk.replace("http://localhost", sess.baseOrigin).replace("https://localhost", sess.baseOrigin)
        val rawHttp = Regex("https?://\\S+").find(rawCmd)?.value
        val emptyStream = Regex("[?&]stream=(&|\$)").containsMatchIn(lnk)
        if (rawHttp != null && (emptyStream || !lnk.startsWith("http", true))) return@address14 rawHttp
        return@address14 lnk
      }
    } catch (_: Exception) {}
    Regex("https?://\\S+").find(ch.streamUrl)?.value ?: ch.streamUrl
    }
    Pair(value14,localHeaders14)
  }

  // =========================================================================
  // بقية المحركات: القرآن + Xtream + M3U + المنصات الـ 6 السريعة + الترجمة
  // =========================================================================
  suspend fun fetchSurahAyahsWithPages(surahNum: Int): List<AyahPageItem> = withContext(Dispatchers.IO) {
    val defPg = QuranLibrary.SURAH_START_PAGE[(surahNum - 1).coerceIn(0, 113)]
    try {
      val body = httpGet("https://api.alquran.cloud/v1/surah/$surahNum/quran-uthmani")
      val arr = JSONObject(body).getJSONObject("data").getJSONArray("ayahs")
      (0 until arr.length()).map { i -> val o = arr.getJSONObject(i); AyahPageItem("${o.optString("text")} ﴿${o.optInt("numberInSurah")}﴾", o.optInt("page", defPg)) }
    } catch (_: Exception) { listOf(AyahPageItem("بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ", defPg)) }
  }

  private fun normalizeXtreamPl(pl: PlaylistConfig): PlaylistConfig {
    var raw = pl.serverUrl.trim(); if (!raw.startsWith("http")) raw = "http://$raw"
    if (raw.contains("get.php") && raw.contains("username=")) {
      try {
        val u = Uri.parse(raw); val usr = u.getQueryParameter("username") ?: ""; val pwd = u.getQueryParameter("password") ?: ""
        if (usr.isNotEmpty()) return pl.copy(type = "xtream", serverUrl = "${u.scheme}://${u.authority}", username = usr, password = pwd)
      } catch (_: Exception) {}
    }
    return pl
  }

  private fun formatExpiryDate(rawValue: String): String? {
    val raw = rawValue.trim().trim('"', '\'')
    if (raw.isEmpty() || raw.equals("null", true) || raw.equals("none", true) || raw == "0000-00-00") return null
    raw.toLongOrNull()?.let { epoch ->
      if (epoch <= 0L) return "غير محدد"
      val millis = if (epoch > 100_000_000_000L) epoch else epoch * 1000L
      return SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(millis))
    }
    val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd HH:mm:ss", "dd-MM-yyyy HH:mm:ss", "dd/MM/yyyy HH:mm:ss", "MM/dd/yyyy HH:mm:ss", "yyyy-MM-dd", "dd/MM/yyyy", "MM/dd/yyyy", "dd-MM-yyyy")
    for (pattern in patterns) try {
      val f = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
      val date = f.parse(raw)
      if (date != null) return SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(date)
    } catch (_: Exception) {}
    return raw.takeIf { it.length <= 40 }
  }

  private fun findStalkerExpiry(value: Any?, depth: Int = 0): String? {
    if (depth > 6) return null
    if (value is JSONObject) {
      val keys = value.keys().asSequence().toList()
      val priority = listOf("expirebillingdate", "expdate", "expiredate", "expirydate", "expirationdate", "validuntil", "enddate", "expiresat", "expiration", "expires", "expire", "expiry", "exp")
      for (wanted in priority) {
        val key = keys.firstOrNull { it.lowercase().replace(Regex("[^a-z]"), "") == wanted } ?: continue
        formatExpiryDate(value.optString(key))?.let { return it }
      }
      for (key in keys) findStalkerExpiry(value.opt(key), depth + 1)?.let { return it }
    } else if (value is JSONArray) {
      for (i in 0 until value.length()) findStalkerExpiry(value.opt(i), depth + 1)?.let { return it }
    }
    return null
  }

  private fun readM3uExpiry(pl: PlaylistConfig): String? {
    try {
      val uri = Uri.parse(pl.serverUrl)
      val queryKeys = setOf("exp", "exp_date", "expire", "expire_date", "expiredate", "expiry", "expires", "expires_at", "expiration", "expiration_date", "end_date", "valid_until", "validto")
      for (key in uri.queryParameterNames) {
        if (key.lowercase() in queryKeys) uri.getQueryParameter(key)?.let { formatExpiryDate(it)?.let { date -> return date } }
      }
      val req = Request.Builder().url(pl.serverUrl).header("User-Agent", "VLC/3.0.20 LibVLC/3.0.20").header("Range", "bytes=0-16383").get().build()
      client.newCall(req).execute().use { resp ->
        val headerNames = listOf("X-Expire", "X-Expire-Date", "X-Expiry-Date", "X-Expiration-Date", "X-Subscription-Expiry", "X-Subscription-Expires", "X-Account-Expires", "X-Plan-Expiry")
        for (key in headerNames) resp.header(key)?.let { formatExpiryDate(it)?.let { date -> return date } }
        val input = resp.body?.byteStream() ?: return null
        val buffer = ByteArray(16 * 1024)
        var size = 0
        while (size < buffer.size) {
          val n = input.read(buffer, size, buffer.size - size)
          if (n <= 0) break
          size += n
        }
        val head = String(buffer, 0, size, Charsets.UTF_8)
        val match = Regex("""(?i)(?:exp(?:[_-]?date)?|expire(?:s|[_-]?date)?|expiry|expiration(?:[_-]?date)?|valid[_-]?(?:until|to)|end[_-]?date)\s*[=:]\s*["']?([^\s,;"'<>#]+)""").find(head)
        match?.groupValues?.getOrNull(1)?.let { formatExpiryDate(it)?.let { date -> return date } }
      }
    } catch (_: Exception) {}
    return null
  }

  private fun fetchXtreamExpiry(pl: PlaylistConfig): String? {
    if (pl.username.isBlank() || pl.serverUrl.isBlank()) return null
    val host = pl.serverUrl.trim().let { if (it.startsWith("http", true)) it.trimEnd('/') else "http://$it".trimEnd('/') }
    val u = URLEncoder.encode(pl.username, "UTF-8")
    val p = URLEncoder.encode(pl.password, "UTF-8")
    val info = JSONObject(httpGet("$host/player_api.php?username=$u&password=$p")).optJSONObject("user_info") ?: return null
    val raw = info.optString("exp_date").trim()
    return formatExpiryDate(raw) ?: if (raw.isEmpty() || raw.equals("null", true)) "غير محدد" else null
  }

  private fun fetchStalkerExpiry(pl: PlaylistConfig): String? {
    val cleanMac = pl.macAddress.trim().uppercase().replace("-", ":").replace(Regex("[^0-9A-F:]"), "").ifEmpty { "00:1A:79:44:55:66" }
    val sessionKey = "${pl.serverUrl.trim()}|$cleanMac"
    val sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress, false)
    if (sess.token.isBlank()) return null
    val body = stalkerProfileCache[sessionKey] ?: run {
      val sn = SecurityVault.sha256("SN_$cleanMac").uppercase().take(13)
      val devId = SecurityVault.sha256("DEV1_$cleanMac").uppercase()
      val devId2 = SecurityVault.sha256("DEV2_$cleanMac").uppercase()
      val sig = SecurityVault.sha256("$sn$cleanMac").uppercase()
      val metrics = URLEncoder.encode("""{"mac":"$cleanMac","sn":"$sn","model":"MAG254","type":"STB","uid":"$devId","random":""}""", "UTF-8")
      httpGet("${sess.endpoint}?type=stb&action=get_profile&hd=1&ver=ImageDescription%3A%200.2.18-r23-254&num_banks=2&sn=$sn&stb_type=MAG254&client_type=STB&image_version=218&video_out=hdmi&device_id=$devId&device_id2=$devId2&signature=$sig&auth_second_step=1&hw_version=2.6-IB-00&not_valid_token=0&metrics=$metrics&token=${URLEncoder.encode(sess.token, "UTF-8")}&JsHttpRequest=1-xml", sess.headers, MAG_UA)
        .also { stalkerProfileCache[sessionKey] = it }
    }
    val json = try { JSONObject(cleanJsonBody(body)) } catch (_: Exception) { return null }
    return findStalkerExpiry(json.opt("js") ?: json)
  }

  suspend fun getPlaylistExpiry(plInput: PlaylistConfig?): String? = withContext(Dispatchers.IO) {
    val input = plInput ?: return@withContext null
    val pl = normalizeXtreamPl(input)
    val type = pl.type.lowercase()
    val cacheKey = "$type|${pl.serverUrl.trimEnd('/')}|${pl.username}|${pl.macAddress}"
    expiryCache[cacheKey]?.let { return@withContext it }
    val expiry = try {
      when (type) {
        "xtream", "xc" -> fetchXtreamExpiry(pl)
        "stalker" -> fetchStalkerExpiry(pl)
        "m3u" -> readM3uExpiry(pl)
        else -> null
      }
    } catch (_: Exception) { null }
    val display = expiry ?: when (type) {
      "m3u" -> "لا يقدمه رابط M3U"
      "stalker" -> "لا تقدمه بوابة Stalker"
      else -> "غير متاح من المزود"
    }
    if (expiry != null) expiryCache[cacheKey] = display
    display
  }

  suspend fun fetchMediaDetails(ch: StreamChannel): SeriesDetailMeta = withContext(Dispatchers.IO) {
    if (ch.streamUrl.startsWith("ia://")) return@withContext LegalCinemaProvider.resolveArchiveItem(ch)
    val pl = ch.playlist?.let { normalizeXtreamPl(it) }
    if (!ch.isSeriesItem) {
      var finalUrl = ch.streamUrl
      var plot = "متوفر بجودة فائقة الوضوح 4K/FHD مع دعم تبديل الصوت (الفرنسية / الإنجليزية / العربية) والترجمة الفورية (العربية / الفرنسية / الإنجليزية)."
      var genre = ch.groupName; var rating = "★ 8.9"; var backdrop = ch.logo
      if (pl != null && pl.type.lowercase() == "xtream" && !ch.id.startsWith("lic_")) {
        try {
          val host = pl.serverUrl.trim().let { if (!it.startsWith("http")) "http://$it" else it }.trimEnd('/')
          val res = JSONObject(httpGet("$host/player_api.php?username=${URLEncoder.encode(pl.username,"UTF-8")}&password=${URLEncoder.encode(pl.password,"UTF-8")}&action=get_vod_info&vod_id=${ch.id}"))
          val inf = res.optJSONObject("info")
          if (inf != null) {
            plot = inf.optString("plot", inf.optString("description", plot)).takeIf { it.isNotEmpty() && it != "null" } ?: plot
            genre = inf.optString("genre", genre).takeIf { it.isNotEmpty() && it != "null" } ?: genre
            rating = "★ " + (inf.optString("rating", "8.8").takeIf { it.isNotEmpty() && it != "null" } ?: "8.8")
            backdrop = inf.optJSONArray("backdrop_path")?.optString(0)?.takeIf { it.isNotEmpty() } ?: inf.optString("movie_image", backdrop)
          }
          val ext = res.optJSONObject("movie_data")?.optString("container_extension")?.takeIf { it.isNotEmpty() && it != "null" }
          if (ext != null && ch.id.isNotEmpty()) finalUrl = "$host/movie/${pl.username}/${pl.password}/${ch.id}.$ext"
        } catch (_: Exception) {}
      }
      return@withContext SeriesDetailMeta(ch.name, plot, genre, rating, backdrop, mapOf("1" to listOf(EpisodeUiItem("1", 1, ch.name, backdrop.ifEmpty { ch.logo }, finalUrl))))
    }
    if (pl == null) return@withContext SeriesDetailMeta(ch.name, ch.groupName, "Series", "★ 8.6", ch.logo, emptyMap())
    try {
      val host = pl.serverUrl.trim().let { if (!it.startsWith("http")) "http://$it" else it }.trimEnd('/')
      val u = URLEncoder.encode(pl.username, "UTF-8"); val p = URLEncoder.encode(pl.password, "UTF-8")
      val root = JSONObject(httpGet("$host/player_api.php?username=$u&password=$p&action=get_series_info&series_id=${ch.streamUrl}"))
      val info = root.optJSONObject("info") ?: JSONObject()
      val plot = info.optString("plot", "متاح بجميع المواسم والحلقات مع الترجمة والمسارات الصوتية.").ifEmpty { ch.groupName }
      val genre = info.optString("genre", ch.groupName).ifEmpty { "Drama" }
      val rating = "★ " + info.optString("rating", "8.7").ifEmpty { "8.7" }
      val backdrop = info.optJSONArray("backdrop_path")?.optString(0)?.takeIf { it.isNotEmpty() } ?: info.optString("cover", ch.logo)

      val seasonsMap = linkedMapOf<String, List<EpisodeUiItem>>()
      val epsObj = root.optJSONObject("episodes") ?: JSONObject()
      for (sKey in epsObj.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 99 }) {
        val arr = epsObj.getJSONArray(sKey)
        val list = (0 until arr.length()).map { i ->
          val e = arr.getJSONObject(i); val id = e.optString("id"); val ext = e.optString("container_extension", "mp4").takeIf { it.isNotEmpty() && it != "null" } ?: "mp4"
          val thumb = e.optJSONObject("info")?.optString("movie_image")?.takeIf { it.isNotEmpty() } ?: ""
          EpisodeUiItem(sKey, e.optInt("episode_num", i + 1), e.optString("title", "Episode ${i + 1}"), thumb, "$host/series/${pl.username}/${pl.password}/$id.$ext")
        }
        if (list.isNotEmpty()) seasonsMap[sKey] = list
      }
      SeriesDetailMeta(ch.name, plot, genre, rating, backdrop, seasonsMap)
    } catch (_: Exception) { SeriesDetailMeta(ch.name, ch.groupName, "Series", "★ 8.6", ch.logo, emptyMap()) }
  }

  private fun fetchPortalActivationSnapshot(app: Context, topic: String): JSONObject? {
    val request = Request.Builder()
      .url("https://kvdb.io/omiga_pro_v5_2kh1z/$topic")
      .header("User-Agent", "OMIGA-Device-Sync")
      .get()
      .build()
    return client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
      .newCall(request).execute().use { response ->
        if (response.code == 404 || response.code == 204) return@use null
        if (!response.isSuccessful) throw IOException("Portal snapshot HTTP ${response.code}")
        val raw = response.body?.string().orEmpty()
        if (raw.isBlank()) return@use null
        val record = JSONObject(raw)
        val encrypted = record.optString("message").trim()
        if (encrypted.isNotEmpty()) SecurityVault.decryptCloudRelayMsg(app, encrypted)
        else record.takeIf { it.has("playlists") }
      }
  }

  private fun importPortalPlaylists(
    existing: List<PlaylistConfig>,
    items: JSONArray
  ): List<PlaylistConfig>? {
    val oldPinHashes = existing.filter { it.id.startsWith("pl_") && it.pinHash.isNotEmpty() }
      .associate { listOf(it.type.lowercase(), it.serverUrl, it.username, it.password, it.macAddress) to it.pinHash }
    val imported = ArrayList<PlaylistConfig>()
    for (i in 0 until items.length()) {
      val item = items.optJSONObject(i) ?: return null
      fun value(vararg keys: String): String = keys.asSequence()
        .map { item.optString(it).trim() }
        .firstOrNull { it.isNotEmpty() && it != "null" }.orEmpty()
      val rawType = value("type").ifEmpty { "m3u" }.lowercase()
      val type = when (rawType) {
        "xc", "xstream", "xtream_codes", "xtream codes" -> "xtream"
        "stalker_portal", "stalker portal" -> "stalker"
        "m3u8", "playlist" -> "m3u"
        else -> rawType
      }
      var url = value("url", "serverUrl", "host", "server")
      if (url.isNotEmpty() && !url.startsWith("http", true)) url = "http://$url"
      val user = value("user", "username")
      val pass = value("pass", "password")
      val mac = value("mac", "smac", "macAddress")
      val valid = url.isNotEmpty() && when (type) {
        "xtream" -> user.isNotEmpty() && pass.isNotEmpty()
        "stalker" -> mac.isNotEmpty()
        "m3u" -> true
        else -> false
      }
      if (!valid) continue
      val identity = listOf(type.lowercase(), url, user, pass, mac)
      val pin = value("pin", "pin_hash", "pinHash")
      val pinHash = when {
        pin.matches(Regex("\\d{4}")) -> SecurityVault.sha256(pin)
        pin.matches(Regex("(?i)[0-9a-f]{64}")) -> pin.lowercase()
        else -> oldPinHashes[identity].orEmpty()
      }
      val stableId = SecurityVault.sha256(identity.joinToString("|")).take(16)
      imported.add(PlaylistConfig(
        "pl_snapshot_${stableId}_$i",
        value("name").ifEmpty { "OMIGA VIP" }, type, url, user, pass, mac,
        pinHash = pinHash
      ))
    }
    if (items.length() > 0 && imported.isEmpty()) return null
    return imported.distinctBy { listOf(it.type, it.serverUrl, it.username, it.password, it.macAddress) }
  }

  private fun remoteIdentityKey(p: PlaylistConfig): String =
    listOf(p.type.lowercase(), p.serverUrl, p.username, p.password, p.macAddress).joinToString("|")

  private fun remoteSyncCanonical(items: List<PlaylistConfig>): String {
    val playlists = JSONArray()
    items.forEach { playlist ->
      val type = when (playlist.type.lowercase()) {
        "xtream", "xc" -> "xc"
        "stalker", "stalker_portal" -> "stalker"
        else -> "m3u"
      }
      playlists.put(JSONObject().apply {
        put("type", type)
        put("name", playlist.name)
        put("url", playlist.serverUrl)
        put("user", playlist.username)
        put("pass", playlist.password)
        put("mac", playlist.macAddress)
        if (playlist.pinHash.isNotBlank()) put("pin", playlist.pinHash.lowercase())
      })
    }
    return JSONObject().put("playlists", playlists).toString()
  }

  fun syncRemoteActivationsToPortal(ctx: Context, forceLocalState: Boolean = false) {
    val app = ctx.applicationContext
    app.getSharedPreferences("omiga_portal_sync", Context.MODE_PRIVATE).edit().putBoolean("sync_pending", true).apply()
    omigaScope.launch {
      portalSyncMutex.withLock {
        val prefs = app.getSharedPreferences("omiga_portal_sync", Context.MODE_PRIVATE)
        try {
          val topic = SecurityVault.getGlobalCloudTopic(app)
          var allPlaylists = SecurityVault.getPlaylists(app)
          var remote = allPlaylists.filter { it.id.startsWith("pl_") }
          var restoredFromPortal = false
          val initialized = prefs.getBoolean("initialized", false)

          // A new install may have an empty local vault while this device already has a
          // remote list. Load the per-device snapshot before publishing anything, so an
          // empty first-run state can never erase the phone's saved list.
          if (!initialized && remote.isEmpty() && !forceLocalState) {
            val snapshot = fetchPortalActivationSnapshot(app, topic)
            if (snapshot == null) {
              prefs.edit().putBoolean("sync_pending", false).apply()
              return@withLock
            }
            val items = snapshot.optJSONArray("playlists") ?: throw IOException("Portal snapshot has no playlist list")
            val imported = importPortalPlaylists(allPlaylists, items)
              ?: throw IOException("Portal snapshot contains invalid playlists")
            val manual = allPlaylists.filterNot { it.id.startsWith("pl_") }
            allPlaylists = manual + imported
            SecurityVault.savePlaylists(app, allPlaylists)
            remote = imported
            prefs.edit().putBoolean("initialized", true).apply()
            restoredFromPortal = true
          }

          // No local list and no stored device snapshot yet: wait for the first phone
          // activation instead of publishing [] and overwriting an uninitialized device.
          // Explicit TV edits/deletions are authoritative, including deleting the last item.
          if (forceLocalState) prefs.edit().putBoolean("initialized", true).apply()
          if (!prefs.getBoolean("initialized", false) && remote.isEmpty()) {
            prefs.edit().putBoolean("sync_pending", false).apply()
            return@withLock
          }
          if (remote.isNotEmpty()) prefs.edit().putBoolean("initialized", true).apply()

          val playlists = JSONArray()
          remote.forEach { playlist ->
            val type = when (playlist.type.lowercase()) {
              "xtream", "xc" -> "xc"
              "stalker", "stalker_portal" -> "stalker"
              else -> "m3u"
            }
            playlists.put(JSONObject().apply {
              put("type", type)
              put("name", playlist.name)
              put("url", playlist.serverUrl)
              put("user", playlist.username)
              put("pass", playlist.password)
              put("mac", playlist.macAddress)
              if (playlist.pinHash.isNotBlank()) put("pin", playlist.pinHash.lowercase())
            })
          }
          val canonical = remoteSyncCanonical(remote)
          val fingerprint = SecurityVault.sha256(canonical)
          if (restoredFromPortal) {
            prefs.edit().putString("fingerprint", fingerprint).putInt("retry_attempt", 0).putBoolean("sync_pending", false).apply()
            return@withLock
          }
          if (fingerprint == prefs.getString("fingerprint", "")) {
            prefs.edit().putBoolean("sync_pending", false).apply()
            return@withLock
          }
          val payload = JSONObject()
            .put("action", "device_state")
            .put("updated_at", System.currentTimeMillis())
            .put("playlists", playlists)
          val encMsg = SecurityVault.encryptCloudRelayMsg(app, payload)
          var response = false
          val attemptDelays = longArrayOf(0L, 700L, 1600L)
          for (attemptIdx in attemptDelays.indices) {
            if (attemptDelays[attemptIdx] > 0L) delay(attemptDelays[attemptIdx])
            val record = JSONObject()
              .put("id", "device_${System.currentTimeMillis()}")
              .put("time", System.currentTimeMillis() / 1000L)
              .put("event", "message")
              .put("topic", topic)
              .put("message", encMsg)
            val requestBody = record.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
              .url("https://kvdb.io/omiga_pro_v5_2kh1z/$topic")
              .header("User-Agent", "OMIGA-Device-Sync")
              .put(requestBody)
              .build()
            response = try {
              client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
                .newCall(request).execute().use { it.isSuccessful }
            } catch (_: Exception) { false }
            if (response) break
          }
          try {
            val ntfyBody = JSONObject().put("topic", topic).put("message", encMsg).toString()
              .toRequestBody("application/json; charset=utf-8".toMediaType())
            client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
              .newCall(Request.Builder().url("https://ntfy.envs.net/").header("User-Agent", "OMIGA-Device-Sync").post(ntfyBody).build())
              .execute().use { }
          } catch (_: Exception) { }
          if (response) {
            prefs.edit().putString("fingerprint", fingerprint).putInt("retry_attempt", 0).putBoolean("sync_pending", false).apply()
          } else {
            schedulePortalSyncRetry(app, prefs)
          }
        } catch (_: Exception) {
          schedulePortalSyncRetry(app, prefs)
        }
      }
    }
  }

  private fun schedulePortalSyncRetry(ctx: Context, prefs: android.content.SharedPreferences) {
    val attempt = prefs.getInt("retry_attempt", 0)
    val delays = longArrayOf(5000L, 15000L, 60000L, 120000L)
    prefs.edit().putInt("retry_attempt", attempt + 1).apply()
    omigaScope.launch {
      delay(delays[minOf(attempt, delays.lastIndex)])
      syncRemoteActivationsToPortal(ctx)
    }
  }

  suspend fun checkGlobalCloudActivation(ctx: Context): Boolean = withContext(Dispatchers.IO) {
    try {
      val topic = SecurityVault.getGlobalCloudTopic(ctx)
      var activated = false
      // KVDB is the durable per-device snapshot shared with the portal. The ntfy poll below
      // (since=15m) is only a fast path while this screen is open; reconcile from KVDB on
      // every check so portal additions/deletions made while this device was off still apply.
      // Manual playlists (id not starting with pl_) are never replaced or published here.
      try {
        val snapshot = fetchPortalActivationSnapshot(ctx, topic)
        val items = snapshot?.optJSONArray("playlists")
        if (snapshot != null && items != null) {
          val existingNow = SecurityVault.getPlaylists(ctx)
          val localRemoteNow = existingNow.filter { it.id.startsWith("pl_") }
          val importedNow = importPortalPlaylists(existingNow, items)
          if (importedNow != null) {
            val importedCanon = remoteSyncCanonical(importedNow)
            val localCanon = remoteSyncCanonical(localRemoteNow)
            val syncPrefs = ctx.getSharedPreferences("omiga_portal_sync", Context.MODE_PRIVATE)
            val storedFp = syncPrefs.getString("fingerprint", "") ?: ""
            val hasUnpublishedLocal = (storedFp.isNotEmpty() && storedFp != SecurityVault.sha256(localCanon)) || syncPrefs.getBoolean("sync_pending", false)
            val snapUpdated = snapshot.optLong("updated_at", 0L)
            val lastApplied = syncPrefs.getLong("last_applied_updated_at", 0L)
            if (importedCanon != localCanon && !hasUnpublishedLocal && snapUpdated >= lastApplied) {
              val prevActive = if (existingNow.isEmpty()) null else existingNow[
                SecurityVault.getActiveIndex(ctx).coerceIn(0, existingNow.lastIndex)
              ]
              val manualNow = existingNow.filterNot { it.id.startsWith("pl_") }
              val mergedNow = manualNow + importedNow
              SecurityVault.savePlaylists(ctx, mergedNow)
              val prevKey = prevActive?.let { remoteIdentityKey(it) } ?: ""
              val newActive = mergedNow.indexOfFirst { remoteIdentityKey(it) == prevKey }
              val existingRemoteKeys = localRemoteNow.map { remoteIdentityKey(it) }.toSet()
              val addedNow = importedNow.firstOrNull { remoteIdentityKey(it) !in existingRemoteKeys }
              val addedIndex = if (addedNow == null) -1 else mergedNow.indexOfFirst { remoteIdentityKey(it) == remoteIdentityKey(addedNow) }
              SecurityVault.setActiveIndex(
                ctx,
                if (mergedNow.isEmpty()) 0
                else if (addedIndex >= 0) addedIndex
                else if (newActive >= 0) newActive
                else SecurityVault.getActiveIndex(ctx).coerceIn(0, mergedNow.lastIndex)
              )
              syncPrefs.edit()
                .putBoolean("initialized", true)
                .putString("fingerprint", SecurityVault.sha256(importedCanon))
                .putLong("last_applied_updated_at", snapUpdated)
                .apply()
              clearAllCache()
              activated = true
            } else if (importedCanon == localCanon && storedFp.isEmpty()) {
              syncPrefs.edit()
                .putBoolean("initialized", true)
                .putString("fingerprint", SecurityVault.sha256(localCanon))
                .apply()
            }
          }
        }
      } catch (_: Exception) { }
      // البوابة تنشر عبر ntfy.envs.net فقط؛ فحصه مباشرةً يتجنب تأخير مضاعف من خوادم غير مشتركة.
      val body = try {
        httpGet("https://ntfy.envs.net/$topic/json?poll=1&since=15m")
      } catch (_: Exception) {
        return@withContext activated
      }
      if (body.isNotBlank())
      body.lineSequence().forEach { line ->
        if (line.isNotBlank()) {
          val ev = JSONObject(line)
          if (ev.optString("event") == "message") {
            val msgId = ev.optString("id")
            val prefsRelay = ctx.getSharedPreferences("omiga_relay_ids", android.content.Context.MODE_PRIVATE)
            val processedIds = (prefsRelay.getStringSet("ids", null) ?: emptySet<String>()).toMutableSet()
            if (!processedIds.contains(msgId)) {
              val dec = SecurityVault.decryptCloudRelayMsg(ctx, ev.optString("message"))
              if (dec != null && dec.optString("action") == "device_state") {
                processedIds.add(msgId); prefsRelay.edit().putStringSet("ids", processedIds).apply()
              } else if (dec != null) {
                fun cloudValue(o: org.json.JSONObject, vararg keys: String): String {
                                                            for (key in keys) {
                                                                val value = o.optString(key).trim()
                                                                if (value.isNotEmpty()) return value
                                                            }
                                                            return ""
                                                        }
                                                        val _arr = dec.optJSONArray("playlists")
                                                        val _items = ArrayList<org.json.JSONObject>()
                                                        if (_arr != null) {
                                                            for (_i in 0 until _arr.length()) _items.add(_arr.getJSONObject(_i))
                                                        } else if (dec.optString("url").isNotEmpty() || dec.optString("serverUrl").isNotEmpty() || dec.optString("host").isNotEmpty()) {
                                                            _items.add(dec)
                                                        }
                                                        val hasAuthoritativeList = _arr != null || _items.isNotEmpty()
                                                        if (hasAuthoritativeList) {
                                                            val existing = SecurityVault.getPlaylists(ctx)
                                                            val manual = existing.filterNot { it.id.startsWith("pl_") }
                                                            val oldPinHashes = existing.filter { it.id.startsWith("pl_") && it.pinHash.isNotEmpty() }
                                                              .associate { listOf(it.type.lowercase(), it.serverUrl, it.username, it.password, it.macAddress) to it.pinHash }
                                                            val remote = ArrayList<PlaylistConfig>()
                                                            for ((_k, _it) in _items.withIndex()) {
                                                                val pin = cloudValue(_it, "pin", "pinHash", "pin_hash").trim()
                                                                var type = cloudValue(_it, "type").ifEmpty { "m3u" }.lowercase()
                                                                type = when (type) {
                                                                    "xc", "xstream", "xtream_codes", "xtream codes" -> "xtream"
                                                                    "m3u8", "playlist" -> "m3u"
                                                                    "stalker_portal", "stalker portal" -> "stalker"
                                                                    else -> type
                                                                }
                                                                var url = cloudValue(_it, "url", "serverUrl", "host", "server")
                                                                if (url.isNotEmpty() && !url.startsWith("http")) url = "http://$url"
                                                                val user = cloudValue(_it, "user", "username")
                                                                val pass = cloudValue(_it, "pass", "password")
                                                                val macAddress = cloudValue(_it, "mac", "smac", "macAddress")
                                                                val valid = url.isNotEmpty() && when (type) {
                                                                    "xtream" -> user.isNotEmpty() && pass.isNotEmpty()
                                                                    "stalker" -> macAddress.isNotEmpty()
                                                                    "m3u" -> true
                                                                    else -> false
                                                                }
                                                                if (!valid) continue
                                                                val pinIdentity = listOf(type.lowercase(), url, user, pass, macAddress)
                                                                val pinHash = when { pin.matches(Regex("\\d{4}")) -> SecurityVault.sha256(pin); pin.matches(Regex("(?i)[0-9a-f]{64}")) -> pin.lowercase(); else -> oldPinHashes[pinIdentity].orEmpty() }
                                                                remote.add(PlaylistConfig("pl_${msgId}_$_k", cloudValue(_it, "name").ifEmpty { "OMIGA VIP" }, type, url, user, pass, macAddress, pinHash = pinHash))
                                                            }
                                                            val uniqueRemote = remote.distinctBy { listOf(it.type, it.serverUrl, it.username, it.password, it.macAddress) }
                                                            val merged = (manual + uniqueRemote).toMutableList()
                                                            SecurityVault.savePlaylists(ctx, merged)
                                                            ctx.getSharedPreferences("omiga_portal_sync", Context.MODE_PRIVATE)
                                                              .edit().putBoolean("initialized", true).putLong("last_applied_updated_at", maxOf(ctx.getSharedPreferences("omiga_portal_sync", Context.MODE_PRIVATE).getLong("last_applied_updated_at", 0L), dec.optLong("updated_at", 0L))).apply()
                                                            syncRemoteActivationsToPortal(ctx)
                                                            if (merged.isNotEmpty()) {
                                                                val existingKeys = existing.map { listOf(it.type.lowercase(), it.serverUrl, it.username, it.password, it.macAddress) }.toSet()
                                                                val addedPos = uniqueRemote.indexOfFirst { listOf(it.type.lowercase(), it.serverUrl, it.username, it.password, it.macAddress) !in existingKeys }
                                                                val prevPl = if (existing.isEmpty()) null else existing[SecurityVault.getActiveIndex(ctx).coerceIn(0, existing.lastIndex)]
                                                                val prevKey = prevPl?.let { listOf(it.type.lowercase(), it.serverUrl, it.username, it.password, it.macAddress) }
                                                                val prevPos = if (prevKey == null) -1 else merged.indexOfFirst { listOf(it.type.lowercase(), it.serverUrl, it.username, it.password, it.macAddress) == prevKey }
                                                                val active = when {
                                                                    addedPos >= 0 -> manual.size + addedPos
                                                                    prevPos >= 0 -> prevPos
                                                                    else -> SecurityVault.getActiveIndex(ctx).coerceIn(0, merged.lastIndex)
                                                                }
                                                                SecurityVault.setActiveIndex(ctx, active)
                                                            } else {
                                                                SecurityVault.setActiveIndex(ctx, 0)
                                                            }
                                                            clearAllCache()
                                                            if (merged.map { listOf(it.type.lowercase(), it.name, it.serverUrl, it.username, it.password, it.macAddress, it.pinHash.lowercase()) }.toSet() != existing.map { listOf(it.type.lowercase(), it.name, it.serverUrl, it.username, it.password, it.macAddress, it.pinHash.lowercase()) }.toSet()) activated = true
                                                            // Mark even empty-list updates processed, otherwise the delete repeats on every poll.
                  processedIds.add(msgId); prefsRelay.edit().putStringSet("ids", processedIds).apply()
                }
              }
            }
          }
        }
      }
      activated
    } catch (_: Exception) { false }
  }

  // OMIGA-TURBO-V35: in-flight de-dup + background prefetch during intro/home
  suspend fun fetchStreams(plInput: PlaylistConfig?, mode: ContentMode, forceRefresh: Boolean = false, preview09: (suspend (List<StreamChannel>)->Unit)? = null): List<StreamChannel> = withContext(Dispatchers.IO) {
    if (mode == ContentMode.QURAN) return@withContext QuranLibrary.buildAllQuranStreams()
    val pl = resolveEffectiveVodPlaylist(plInput) ?: return@withContext emptyList()
    val cacheKey = "${pl.id}_${pl.serverUrl}_${pl.macAddress}_${mode.name}"
    val job = synchronized(omigaInflight) {
      if (!forceRefresh) memCache[cacheKey]?.let { if (it.isNotEmpty()) return@withContext it }
      val running = if (forceRefresh) null else omigaInflight[cacheKey]
      running ?: omigaScope.async(start = CoroutineStart.LAZY) {
          val probe02 = OmigaProbe02()
          val owner09=coroutineContext[kotlinx.coroutines.Job]
          var cursor14=0
          var raw14:List<StreamChannel>?=null
          val clean14=ArrayList<StreamChannel>()
          val previewJob09:(List<StreamChannel>)->Unit={ items14 ->
            if(owner09!=null && (mode==ContentMode.LIVE || mode==ContentMode.MOVIES || mode==ContentMode.SERIES)){
              if(raw14!==items14 || items14.size<cursor14){
                clean14.clear();cursor14=0;raw14=items14
              }
              if(items14.size>cursor14){
                val added14=FamilyShield.filterCleanStreams(items14.subList(cursor14,items14.size).toList())
                cursor14=items14.size
                if(added14.isNotEmpty()){
                  clean14.addAll(added14)
                  val page14=clean14.toList()
                  synchronized(omigaInflight){
                    if(omigaInflight[cacheKey]===owner09)previews10[owner09]=page14
                  }
                }
              }
            }
          }
          val rawFetched = try {
            when (pl.type.lowercase()) {
              "xtream" -> fetchXtream(pl, mode, previewJob09)
              "stalker" -> fetchStalkerUniversal(pl, mode, probe02, previewJob09)
              else -> fetchM3uStreamed(pl, mode, previewJob09)
            }
          } catch (_: Exception) { emptyList() }
          val fetched = FamilyShield.filterCleanStreams(rawFetched)
          probe02.mark("F")
          val thisJob = coroutineContext[kotlinx.coroutines.Job]
          synchronized(omigaInflight) {
            if (omigaInflight[cacheKey] === thisJob) {
              if (fetched.isNotEmpty()) memCache[cacheKey] = fetched
              if (mode == ContentMode.LIVE && pl.type.equals("stalker", true)) {
                omigaReport02 = Pair(java.lang.ref.WeakReference<List<StreamChannel>>(fetched), probe02.summary())
              }
            }
          }
          fetched
      }.also { task ->
        omigaInflight[cacheKey] = task
        task.invokeOnCompletion {
          synchronized(omigaInflight) {
            if (omigaInflight[cacheKey] === task) omigaInflight.remove(cacheKey)
            previews10.remove(task)
          }
        }
      }
    }
    job.start()
    if(preview09!=null && (mode==ContentMode.LIVE || mode==ContentMode.MOVIES || mode==ContentMode.SERIES)){
      var seen14:List<StreamChannel>?=null
      while(!job.isCompleted){
        val peek14=previews10[job]
        if(peek14!=null && peek14!==seen14){
          withContext(Dispatchers.Main){
            if(previews10[job]===peek14 && !job.isCompleted){preview09(peek14);seen14=peek14}
          }
          kotlinx.coroutines.delay(240L)
        }else kotlinx.coroutines.delay(70L)
      }
    }
    job.await()
  }

  fun prefetch(pl: PlaylistConfig?, mode: ContentMode = ContentMode.LIVE) {
    if (pl == null) return
    omigaScope.launch { try { fetchStreams(pl, mode) } catch (_: Throwable) {} }
  }

  fun prefetchActive(ctx: Context) {
    try {
      val pls = SecurityVault.getPlaylists(ctx)
      if (pls.isNotEmpty()) prefetch(pls[SecurityVault.getActiveIndex(ctx).coerceIn(0, pls.lastIndex)])
    } catch (_: Throwable) {}
  }

  private fun inferGroupFromName(name: String): String {
    val n = name.trim()
    for (sep in listOf(" | ", "|", " : ", ":", " - ", " – ", " — ")) {
      val idx = n.indexOf(sep)
      if (idx in 2..28) {
        val cand = n.substring(0, idx).trim().trim('[', ']', '(', ')')
        if (cand.length in 2..26 && !cand.all { it.isDigit() }) return cand
      }
    }
    if (n.startsWith("[") && n.contains("]")) {
      val cand = n.substringAfter("[").substringBefore("]").trim()
      if (cand.length in 2..26) return cand
    }
    val words = n.split(Regex("\\s+"))
    if (words.size >= 2 && words[0].length in 3..18 && !words[0].all { it.isDigit() }) return words[0]
    return "General"
  }

  private fun fetchXtream(plRaw: PlaylistConfig, mode: ContentMode, firstBatch09: (List<StreamChannel>)->Unit = {}): List<StreamChannel> {
    val pl = normalizeXtreamPl(plRaw)
    var host = pl.serverUrl.trim(); if (!host.startsWith("http")) host = "http://$host"; host = host.trimEnd('/')
    val u = URLEncoder.encode(pl.username, "UTF-8"); val p = URLEncoder.encode(pl.password, "UTF-8")
    val (cAct, sAct) = when (mode) { ContentMode.MOVIES -> "get_vod_categories" to "get_vod_streams"; ContentMode.SERIES -> "get_series_categories" to "get_series"; else -> "get_live_categories" to "get_live_streams" }
    // جلب الفئات والقنوات بشكل متوازي لتقليل زمن التفعيل
    val cats = LinkedHashMap<String, String>()
    val catsThread = Thread {
      try {
        val rawCats = httpGet("$host/player_api.php?username=$u&password=$p&action=$cAct")
        val ca = JSONArray(rawCats)
        for (i in 0 until ca.length()) {
          val o = ca.getJSONObject(i)
          val cid = o.optString("category_id").trim()
          val cname = o.optString("category_name", o.optString("name", "")).trim()
          if (cid.isNotEmpty() && cname.isNotEmpty()) synchronized(cats) { cats[cid] = cname }
        }
      } catch (_: Exception) {}
    }
    if(mode==ContentMode.LIVE || mode==ContentMode.MOVIES || mode==ContentMode.SERIES){
      catsThread.start()
      return try {
        readLive09("$host/player_api.php?username=$u&password=$p&action=$sAct","VLC/3.0.20 LibVLC/3.0.20",catsThread,setOf("category_id","category_name","container_extension","cover","group_title","name","series_id","stream_icon","stream_id"),firstBatch09){o,i->
      val name = o.optString("name", "Item ${i + 1}")
      val cid = o.optString("category_id").trim()
      val directCat = o.optString("category_name", o.optString("group_title", "")).trim()
      val grp = when {
        cats[cid]?.isNotBlank() == true -> cats[cid]!!
        directCat.isNotBlank() -> directCat
        else -> inferGroupFromName(name)
      }
      val logo = o.optString("stream_icon", o.optString("cover", ""))
        when (mode) {
        ContentMode.SERIES -> StreamChannel(o.optString("series_id"), i + 1, name, logo, grp, o.optString("series_id"), "Series", grp, isSeriesItem = true, playlist = pl)
        ContentMode.MOVIES -> { val sid = o.optString("stream_id"); val ext = o.optString("container_extension", "mp4").takeIf { it.isNotEmpty() && it != "null" } ?: "mp4"; StreamChannel(sid, i + 1, name, logo, grp, "$host/movie/${pl.username}/${pl.password}/$sid.$ext", "Movie 4K", grp, playlist = pl) }
        else -> { val sid = o.optString("stream_id"); StreamChannel(sid, i + 1, name, logo, grp, "$host/live/${pl.username}/${pl.password}/$sid.ts", "Live Broadcast HD", grp, playlist = pl) }
        }
        }
      }finally{catsThread.join()}
    }
    var saRef: JSONArray? = null
    val streamsThread = Thread {
      try { saRef = JSONArray(httpGet("$host/player_api.php?username=$u&password=$p&action=$sAct")) } catch (_: Exception) { saRef = JSONArray() }
    }
    catsThread.start(); streamsThread.start()
    catsThread.join(); streamsThread.join()
    val sa = saRef ?: JSONArray()
    return (0 until sa.length()).map { i ->
      val o = sa.getJSONObject(i)
      val name = o.optString("name", "Item ${i + 1}")
      val cid = o.optString("category_id").trim()
      val directCat = o.optString("category_name", o.optString("group_title", "")).trim()
      val grp = when {
        cats[cid]?.isNotBlank() == true -> cats[cid]!!
        directCat.isNotBlank() -> directCat
        else -> inferGroupFromName(name)
      }
      val logo = o.optString("stream_icon", o.optString("cover", ""))
      when (mode) {
        ContentMode.SERIES -> StreamChannel(o.optString("series_id"), i + 1, name, logo, grp, o.optString("series_id"), "Series", grp, isSeriesItem = true, playlist = pl)
        ContentMode.MOVIES -> { val sid = o.optString("stream_id"); val ext = o.optString("container_extension", "mp4").takeIf { it.isNotEmpty() && it != "null" } ?: "mp4"; StreamChannel(sid, i + 1, name, logo, grp, "$host/movie/${pl.username}/${pl.password}/$sid.$ext", "Movie 4K", grp, playlist = pl) }
        else -> { val sid = o.optString("stream_id"); StreamChannel(sid, i + 1, name, logo, grp, "$host/live/${pl.username}/${pl.password}/$sid.ts", "Live Broadcast HD", grp, playlist = pl) }
      }
    }
  }

  private fun fetchM3uStreamed(pl: PlaylistConfig, mode: ContentMode, firstBatch09: (List<StreamChannel>)->Unit = {}): List<StreamChannel> {
    val norm = normalizeXtreamPl(pl)
    if (norm.type == "xtream") {
      val fast = try { fetchXtream(norm, mode, firstBatch09) } catch (_: Exception) { emptyList<StreamChannel>() }
      if (fast.isNotEmpty()) return fast
    }
    var rawUrl = pl.serverUrl.trim(); if (!rawUrl.startsWith("http")) rawUrl = "http://$rawUrl"
    val req = Request.Builder().url(rawUrl).header("User-Agent", "VLC/3.0.20 LibVLC/3.0.20").header("Accept-Encoding", "gzip").build()
    val out = mutableListOf<StreamChannel>()
    client.newCall(req).execute().use { resp ->
      val body = resp.body ?: return emptyList()
      val raw = body.byteStream()
      val stream = if (resp.header("Content-Encoding", "")?.contains("gzip", true) == true)
        java.util.zip.GZIPInputStream(raw) else raw
      val br = BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 262144)
      var name = ""; var grp = "General"; var logo = ""; var idx = 1; var line = br.readLine()
      while (line != null && out.size < 35000) {
        val t = line.trim().removePrefix("\uFEFF")
        if (t.startsWith("#EXTINF", true)) {
          name = t.substringAfterLast(",", "Channel $idx").trim()
          val gIdx = t.indexOf("group-title=\"", ignoreCase = true)
          grp = if (gIdx != -1) t.substring(gIdx + 13).substringBefore("\"").ifEmpty { "General" } else "General"
          val lIdx = t.indexOf("tvg-logo=\"", ignoreCase = true)
          logo = if (lIdx != -1) t.substring(lIdx + 10).substringBefore("\"") else ""
        } else if (t.isNotEmpty() && !t.startsWith("#")) {
          val lw = t.lowercase()
          val vod = lw.endsWith(".mp4") || lw.endsWith(".mkv") || lw.contains("/movie/")
          val ser = lw.contains("/series/") || OMIGA_SE_RX.containsMatchIn(name)
          val ok = when (mode) { ContentMode.MOVIES -> vod && !ser; ContentMode.SERIES -> ser; else -> !vod && !ser }
          if (ok) out.add(StreamChannel("m_$idx", idx++, name.ifEmpty { "Channel $idx" }, logo, grp, t, if (vod) "Movie" else "Live HD", grp, playlist = pl))
          if(ok && (mode==ContentMode.LIVE || mode==ContentMode.MOVIES || mode==ContentMode.SERIES) && (step14(out.size)))firstBatch09(out)
          name = ""
        }
        line = br.readLine()
      }
    }
    return out
  }

  private fun brandMatchers(brand: String): Pair<List<String>, List<String>> = when (brand) {
    "CRUNCHY" -> listOf("crunchy", "crunchyroll", "كرانشي", "كرنشيرول", "anime", "انمي", "أنمي", "مانغا", "manga", "otaku", "spacetoon", "سبيستون") to 
                 listOf("anime", "انمي", "أنمي", "مانغا", "cartoon", "ياباني", "japan", "asia", "سبيس تون")
                 
    "SHAHID" -> listOf("shahid", "شاهد", "mbc", "vip", "watchit", "وايتش", "rotana", "روتانا") to 
                listOf("عربي", "مسلسلات عربية", "افلام عربية", "مسلسلات تركية", "افلام تركية", "تركي", "turk", "arabic", "ar:", "ar -", "رمضان", "ramadan", "مصري", "خليجي", "سوري", "لبناني", "مغربي", "تونسي", "شاهد", "مسرحيات", "مدبلج")
                
    "DISNEY" -> listOf("disney", "marvel", "pixar", "star wars", "ديزني", "مارفل", "بيكسار", "starwars", "national geographic", "ناشونال") to 
                listOf("اطفال", "أطفال", "kids", "family", "عائلي", "cartoon", "كرتون", "مدبلج للعربية", "animation", "رسوم", "انيميشن", "disney", "marvel", "pixar")
                
    "HBO" -> listOf("hbo", "max", "osn", "warner", "dc", "paramount", "showtime") to 
             listOf("horror", "رعب", "crime", "جريمة", "thriller", "غموض", "sci-fi", "خيال علمي", "documentary", "وثائقي", "وثائقية", "hbo", "history", "osn")
             
    "PRIME" -> listOf("prime", "amazon", "amz", "برايم", "امازون", "apple", "appletv") to 
               listOf("action", "اكشن", "أكشن", "4k", "uhd", "fhd", "قتال", "مغامرات", "adventure", "box office", "2026", "2025", "2024", "war", "حروب")
               
    "NETFLIX" -> listOf("netflix", "nf", "نتفلكس", "نتفليكس", "top10", "trending") to 
                 listOf("netflix", "top", "foreign", "اجنبي", "أجنبي", "english", "hollywood", "هوليوود", "افلام اجنبية", "مسلسلات اجنبية", "دراما", "drama", "en", "multi")
                 
    else -> listOf("netflix") to listOf("movie", "series")
  }

    private var cachedVaultJson: JSONObject? = null

  private fun loadCloudVault(): JSONObject {
    cachedVaultJson?.let { return it }
    return try {
      val enc = httpGet("https://bigmag1985mag-lang.github.io/omiga-activate/vod_vault.txt?t=${System.currentTimeMillis() / 60000}")
      val dec = SecurityVault.decryptServerPayload(enc.trim())
      val obj = if (dec.isNotEmpty()) JSONObject(dec) else JSONObject()
      cachedVaultJson = obj
      obj
    } catch (_: Exception) { JSONObject() }
  }

  private fun resolveEffectiveVodPlaylist(userPl: PlaylistConfig?): PlaylistConfig? {
    if (userPl != null) return normalizeXtreamPl(userPl)
    val vault = loadCloudVault()
    val srvs = vault.optJSONArray("servers")
    if (srvs != null && srvs.length() > 0) {
      val s = srvs.getJSONObject(0)
      val u = s.optString("url")
      if (u.isNotEmpty()) return normalizeXtreamPl(PlaylistConfig("cloud_master", "OMIGA CLOUD VOD", s.optString("type", "xtream"), u, s.optString("user"), s.optString("pass")))
    }
    return null
  }

  private fun cloudBrandItems(brand: String): List<StreamChannel> {
    val vault = loadCloudVault()
    val arr = vault.optJSONArray("items") ?: return openCinemaStreams(brand)
    val out = mutableListOf<StreamChannel>()
    for (i in 0 until arr.length()) {
      val o = arr.getJSONObject(i)
      if (o.optString("brand").equals(brand, true)) {
        out.add(StreamChannel(o.optString("id", "v_$i"), i + 1, o.optString("title"), o.optString("poster"), "$brand VIP", o.optString("url_main"), "Multi-Audio & Sub", o.optString("plot")))
      }
    }
    return (out + openCinemaStreams(brand)).distinctBy { it.streamUrl }
  }

  suspend fun fetchHubCategoriesFast(plRaw: PlaylistConfig?, brand: String, isSeries: Boolean): List<CategoryGroup> = withContext(Dispatchers.IO) {
    val out = mutableListOf<CategoryGroup>()
    val pl = resolveEffectiveVodPlaylist(plRaw)
    val (tier1, tier2) = brandMatchers(brand)

    if (pl != null && pl.type.lowercase() == "xtream") {
      try {
        val host = pl.serverUrl.trim().let { if (!it.startsWith("http")) "http://$it" else it }.trimEnd('/')
        val act = if (isSeries) "get_series_categories" else "get_vod_categories"
        val arr = JSONArray(httpGet("$host/player_api.php?username=${URLEncoder.encode(pl.username,"UTF-8")}&password=${URLEncoder.encode(pl.password,"UTF-8")}&action=$act"))
        val allCats = (0 until arr.length()).map { i -> val o = arr.getJSONObject(i); CategoryGroup(o.optString("category_id"), o.optString("category_name", "VIP"), i + 1) }
        val exact = allCats.filter { c -> tier1.any { k -> c.name.contains(k, true) } }
        val genre = allCats.filter { c -> !exact.contains(c) && tier2.any { k -> c.name.contains(k, true) } }
        out.addAll(exact); out.addAll(genre)
        // إضافة باقات السيرفر الأخرى تلقائياً لضمان امتلاء المنصة بمئات الأفلام والمسلسلات دائماً!
        val rest = allCats.filter { c -> !out.contains(c) }.take(20)
        out.addAll(rest)
      } catch (_: Exception) {}
    } else if (pl != null && pl.type.lowercase() == "stalker") {
      try {
        val sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress)
        val t = if (isSeries) "series" else "vod"
        val cArr = parseStalkerArray(httpGet("${sess.endpoint}?type=$t&action=get_categories&JsHttpRequest=1-xml", sess.headers, MAG_UA))
        val allCats = (0 until cArr.length()).mapNotNull { i ->
          val o = cArr.getJSONObject(i); val id = o.optString("id")
          if (id.isEmpty() || id == "*") null else CategoryGroup(id, o.optString("title", "VOD"), i + 1)
        }
        val matched = allCats.filter { c -> (tier1 + tier2).any { k -> c.name.contains(k, true) } }
        out.addAll(matched + allCats.filter { !matched.contains(it) }.take(20))
      } catch (_: Exception) {}
    } else if (pl != null) {
      // دعم كامل لقوائم M3U داخل المنصات الستة!
      try {
        val allM3u = fetchStreams(pl, if (isSeries) ContentMode.SERIES else ContentMode.MOVIES)
        val grpCounts = LinkedHashMap<String, Int>()
        allM3u.forEach { grpCounts[it.groupName] = (grpCounts[it.groupName] ?: 0) + 1 }
        val allGrps = grpCounts.map { (g, cnt) -> CategoryGroup("m3ugrp_$g", g, cnt) }
        val matched = allGrps.filter { c -> (tier1 + tier2).any { k -> c.name.contains(k, true) } }
        out.addAll(matched + allGrps.filter { !matched.contains(it) }.take(20))
      } catch (_: Exception) {}
    }
    out.add(CategoryGroup("lic_open", "🌟 مكتبة $brand السحابية الجاهزة", 10))
    out
  }

  suspend fun fetchHubItemsByCat(plRaw: PlaylistConfig?, brand: String, catId: String, catName: String, isSeries: Boolean): List<StreamChannel> = withContext(Dispatchers.IO) {
    if (catId == "lic_open") return@withContext cloudBrandItems(brand)
    val pl = resolveEffectiveVodPlaylist(plRaw) ?: return@withContext cloudBrandItems(brand)
    val cKey = "hub_${pl.id}_${isSeries}_$catId"
    memCache[cKey]?.let { if (it.isNotEmpty()) return@withContext it }

    val out = mutableListOf<StreamChannel>()
    try {
      if (catId.startsWith("m3ugrp_")) {
        val targetGrp = catId.removePrefix("m3ugrp_")
        val all = fetchStreams(pl, if (isSeries) ContentMode.SERIES else ContentMode.MOVIES)
        out.addAll(all.filter { it.groupName == targetGrp })
      } else if (pl.type.lowercase() == "xtream") {
        val host = pl.serverUrl.trim().let { if (!it.startsWith("http")) "http://$it" else it }.trimEnd('/')
        val act = if (isSeries) "get_series" else "get_vod_streams"
        val sa = JSONArray(httpGet("$host/player_api.php?username=${URLEncoder.encode(pl.username,"UTF-8")}&password=${URLEncoder.encode(pl.password,"UTF-8")}&action=$act&category_id=${URLEncoder.encode(catId,"UTF-8")}"))
        for (i in 0 until sa.length()) {
          val o = sa.getJSONObject(i); val name = o.optString("name", "Title ${i + 1}"); val logo = o.optString("stream_icon", o.optString("cover", ""))
          if (isSeries) {
            val sid = o.optString("series_id")
            out.add(StreamChannel(sid, i + 1, name, logo, catName, sid, "Series", catName, isSeriesItem = true, playlist = pl))
          } else {
            val sid = o.optString("stream_id"); val ext = o.optString("container_extension", "mp4").takeIf { it.isNotEmpty() && it != "null" } ?: "mp4"
            out.add(StreamChannel(sid, i + 1, name, logo, catName, "$host/movie/${pl.username}/${pl.password}/$sid.$ext", "4K VOD", catName, playlist = pl))
          }
        }
      } else if (pl.type.lowercase() == "stalker") {
        val sess = stalkerHandshakeUniversal(pl.serverUrl, pl.macAddress)
        val t = if (isSeries) "series" else "vod"
        val dArr = parseStalkerArray(httpGet("${sess.endpoint}?type=$t&action=get_ordered_list&category=${URLEncoder.encode(catId,"UTF-8")}&p=1&sortby=added&JsHttpRequest=1-xml", sess.headers, MAG_UA))
        for (i in 0 until dArr.length()) {
          val v = dArr.getJSONObject(i)
          val pic = normalizeStalkerLogo(v.optString("screenshot_uri").ifEmpty { v.optString("pic") }, sess.baseOrigin)
          out.add(StreamChannel(v.optString("id"), i + 1, v.optString("name", "VOD"), pic, catName, v.optString("cmd"), "4K VOD", catName, isStalkerCmd = true, playlist = pl))
        }
      }
    } catch (_: Exception) {}
    if (out.isNotEmpty()) memCache[cKey] = out
    FamilyShield.filterCleanStreams(out).ifEmpty { cloudBrandItems(brand) }
  }

  fun openCinemaStreams(brand: String): List<StreamChannel> = listOf(
    StreamChannel("lic_1", 1, "Sintel • Fantasy Dragon 4K (EN/FR/AR)", "https://upload.wikimedia.org/wikipedia/commons/thumb/8/8f/Sintel_poster.jpg/400px-Sintel_poster.jpg", "$brand 4K", "https://archive.org/download/Sintel/sintel-2048-surround_512kb.mp4"),
    StreamChannel("lic_2", 2, "Tears of Steel • Cyber Sci-Fi 4K", "https://upload.wikimedia.org/wikipedia/commons/thumb/7/70/Tears_of_Steel_poster.jpg/400px-Tears_of_Steel_poster.jpg", "$brand Sci-Fi", "https://archive.org/download/tears_of_steel_1080p/tears_of_steel_1080p.mp4"),
    StreamChannel("lic_3", 3, "Cosmos Laundromat • Adventure HD", "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c5/Cosmos_Laundromat_-_First_Cycle_-_Official_Poster.jpg/400px-Cosmos_Laundromat_-_First_Cycle_-_Official_Poster.jpg", "$brand Originals", "https://archive.org/download/CosmosLaundromatFirstCycle/Cosmos%20Laundromat%20-%20First%20Cycle%20%281080p%29.mp4"),
    StreamChannel("lic_4", 4, "Spring • Anime Fantasy HD", "https://upload.wikimedia.org/wikipedia/commons/thumb/0/07/Spring_-_Blender_Open_Movie-poster.jpg/400px-Spring_-_Blender_Open_Movie-poster.jpg", "$brand Anime", "https://archive.org/download/SpringBlenderOpenMovie/Spring%20-%20Blender%20Open_Movie-1080p.mp4"),
    StreamChannel("lic_5", 5, "Agent 327 • Action Spy HD", "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e0/Agent_327_-_Operation_Barbershop_-_poster.jpg/400px-Agent_327_-_Operation_Barbershop_-_poster.jpg", "$brand Action", "https://archive.org/download/Agent327OperationBarbershop/Agent%20327%20-%20Operation%20Barbershop.mp4"),
    StreamChannel("lic_6", 6, "Big Buck Bunny • Family Comedy HD", "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c5/Big_buck_bunny_poster_big.jpg/400px-Big_buck_bunny_poster_big.jpg", "$brand Family", "https://archive.org/download/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4")
  )

  suspend fun downloadRealSubtitle(ctx: Context, rawTitle: String, langCode: String): File? = withContext(Dispatchers.IO) {
    try {
      val clean = rawTitle.replace(Regex("""^.*•\s*"""), "").replace(Regex("""(?i)\b(4k|fhd|hd|uhd|ar|en|fr|vostfr|multi|bluray|web-dl)\b"""), "").replace(Regex("""[\(\[\{].*?[\)\]\}]"""), "").replace(Regex("""[|_:\-]+"""), " ").trim()
      val isEp = Regex("""(?i)s(\d{1,2})e(\d{1,2})""").find(rawTitle)
      val type = if (isEp != null) "series" else "movie"
      val metas = JSONObject(httpGet("https://v3-cinemeta.strem.io/catalog/$type/top/search=${URLEncoder.encode(clean.take(45), "UTF-8")}.json")).optJSONArray("metas") ?: return@withContext null
      if (metas.length() == 0) return@withContext null
      val imdbId = metas.getJSONObject(0).optString("imdb_id").ifEmpty { metas.getJSONObject(0).optString("id") }
      if (!imdbId.startsWith("tt")) return@withContext null
      var wyzieUrl = "https://sub.wyzie.ru/search?id=$imdbId&language=$langCode"
      if (isEp != null) wyzieUrl += "&season=${isEp.groupValues[1].toInt()}&episode=${isEp.groupValues[2].toInt()}"
      val subsArr = JSONArray(httpGet(wyzieUrl))
      if (subsArr.length() == 0) return@withContext null
      val subUrl = subsArr.getJSONObject(0).optString("url")
      val subText = httpGet(subUrl)
      if (subText.length < 30) return@withContext null
      val outFile = File(ctx.cacheDir, "omiga_live_sub_$langCode.${if (subUrl.contains(".vtt")) "vtt" else "srt"}")
      outFile.writeText(subText, Charsets.UTF_8)
      outFile
    } catch (_: Exception) { null }
  }

  fun getCloudItemExtras(streamId: String): org.json.JSONObject? {
    val arr = loadCloudVault().optJSONArray("items") ?: return null
    for (i in 0 until arr.length()) {
      val o = arr.getJSONObject(i)
      if (o.optString("id") == streamId) return o
    }
    return null
  }
}
