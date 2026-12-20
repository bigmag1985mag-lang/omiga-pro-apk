package com.omiga.proplayer.ui

import kotlinx.coroutines.*

// ================================================================================
// فرز نسخ القنوات في الخلفية إلى الأقسام الستة الجديدة
// (الرياضة / أفلام ومسلسلات المنصات / الأطفال / الأخبار / الوثائقيات / الدينية)
// - يبدأ فقط بعد ظهور جميع القنوات في البث المباشر ولا يمس قائمة البث المباشر إطلاقاً (نسخ للعرض فقط)
// - يعيد استخدام ذاكرة IptvRepository نفسها: لا تحميل مزدوج ولا أي تأثير على سرعة التفعيل
// ================================================================================
internal object CategoryVault {
  data class Rail(val title: String, val kind: String, val items: List<StreamChannel>)
  data class CategorySet(val key: String, val sports: List<Rail>, val platforms: List<Rail>, val kids: List<Rail>, val news: List<Rail>, val docs: List<Rail>, val religious: List<Rail>)

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  @Volatile private var cached: CategorySet? = null
  private var deferred: Deferred<CategorySet>? = null
  private var deferredKey = ""
  private val lock = Any()

  fun keyOf(pl: PlaylistConfig?): String = if (pl == null) "" else "${pl.id}|${pl.serverUrl}|${pl.macAddress}"

  /** مهمة فرز واحدة مشتركة • إن كانت جارية أعيدت نفسها بلا تكرار ولا تحميل مزدوج */
  fun ensureAsync(pl: PlaylistConfig?, liveLoaded: List<StreamChannel>? = null): Deferred<CategorySet> {
    synchronized(lock) {
      val k = keyOf(pl)
      val c = cached
      if (c != null && c.key == k) return CompletableDeferred(c)
      val d = deferred
      if (d != null && deferredKey == k && d.isActive) return d
      val nd = scope.async { build(pl, k, liveLoaded?.toList()) }
      deferred = nd; deferredKey = k
      return nd
    }
  }

  private suspend fun build(pl: PlaylistConfig?, key: String, liveLoaded: List<StreamChannel>?): CategorySet {
    val emptySet = CategorySet(key, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    if (pl == null) return emptySet
    return try {
      val live = liveLoaded ?: IptvRepository.fetchStreams(pl, ContentMode.LIVE)
      val movies = IptvRepository.fetchStreams(pl, ContentMode.MOVIES)
      val series = IptvRepository.fetchStreams(pl, ContentMode.SERIES)
      val set = sortAll(live, movies + series, key)
      synchronized(lock) { cached = set }
      set
    } catch (_: Throwable) { emptySet }
  }

  // ---------- تطبيع النصوص ومطابقة الكلمات المفتاحية (نفس أسلوب HubRouting) ----------
  private fun norm(s: String): String = s.lowercase()
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
    .replace('ة', 'ه').replace('ى', 'ي').replace("ـ", "")

  private val AR_RX = Regex("[\u0600-\u06FF]")
  private val NUM_RX = Regex("\\d{1,3}")

  private fun oneRx(keys: List<String>): Regex {
    val parts = keys.map { raw ->
      val k = norm(raw)
      if (k.all { it.code < 128 }) "(?<![a-z0-9])" + Regex.escape(k) else Regex.escape(k)
    }
    return Regex(parts.joinToString("|"))
  }

  private fun numIn(s: String): Int? = NUM_RX.find(s)?.value?.toIntOrNull()

  // ---------- الكلمات المفتاحية لكل قسم ----------
  private val sportKeys = listOf("sport","sptv","bein","ssc","espn","dazn","eurosport","euro sport","sky sport","bt sport","tnt sport","premier sport","canal sport","canal+ sport","super sport","supersport","setanta","arena sport","eleven sport","ziggo","viaplay","foot","wwe","ufc","nba","nfl","mlb","nhl","boxing","fight","ad sports","abu dhabi sport","dubai sport","kuwait sport","رياض","مباريات","سبورت","الكورة")
  private val docsKeys = listOf("documentary","docu","nat geo","natgeo","national geographic","discovery","animal planet","bbc earth","history","smithsonian","viasat","ushuaia","planete","science","wild","nature","belgesel","وثائق","طبيعه","اكتشاف","جغرافيا","الحيوان","عالم الحيوان")
  private val kidsKeys = listOf("kids","kid","child","children","cartoon","cartoonito","nick","nickelodeon","nick jr","nicktoons","disney jr","disney channel","baby","babytv","baraem","ajyal","spacetoon","toyor","طيور","جنى","كراميش","karamish","كرتون","كارتون","اطفال","طفل","عائلي","boomerang","boing","gulli","teletoon","minika","junior","anime","tipsy","cocuk","çocuk")
  private val newsKeys = listOf("news","خبر","اخبار","bbc","cnn","aljazeera","al jazeera","jazeera","الجزيره","العربيه","alarabiya","al arabiya","الحدث","hadath","france 24","france24","euronews","deutsche welle","trt","bloom","msnbc","fox news","sharqiya","الشرقيه","الرشيد","القدس")
  private val relKeys = listOf("quran","koran","kuran","قران","islam","اسلام","مسلم","muslim","sunna","sunnah","sonna","السنه","سنه","مسجد","mosque","makka","makkah","مكه","madina","madinah","المدينه","حرم","الحرم","haramain","نبوي","nabawi","iqra","اقرا","rahma","رحمه","الرساله","resalah","دعاء","اذكار","الحج","hajj","عمرة","umrah","تلاوه","tilawa")

  private val sportRx = oneRx(sportKeys)
  private val docsRx = oneRx(docsKeys)
  private val kidsRx = oneRx(kidsKeys)
  private val newsRx = oneRx(newsKeys)
  private val relRx = oneRx(relKeys)

  // ترتيب باقات الرياضة: عربية → فرنسية → إنجليزية → باقي الدول
  private val frRx = oneRx(listOf("canal","sfr","rmc","equipe","foot","fr","france"))
  private val enRx = oneRx(listOf("sky","espn","dazn","eurosport","euro sport","bt sport","tnt sport","premier","setanta","uk","usa","ireland", "english"))
  private val arSportRx = oneRx(listOf("bein","dubai","abu dhabi","abudhabi","kuwait","qatar","saudi","ksa","oman","iraq","jordan","moroc","tunisia","algeria","egypt","yemen","libya","sudan","bahrain","palestine","syria"))

  private fun sportTier(g: String): Int {
    val t = norm(g)
    return when {
      frRx.containsMatchIn(t) -> 1
      enRx.containsMatchIn(t) -> 2
      AR_RX.containsMatchIn(g) || arSportRx.containsMatchIn(t) -> 0
      else -> 3
    }
  }

  // ---------- بناء الباقات الأفقية ----------
  private fun fillRails(items: List<StreamChannel>?, out: MutableList<Rail>, kind: String, tiers: Boolean) {
    if (items.isNullOrEmpty()) return
    val m = LinkedHashMap<String, MutableList<StreamChannel>>(32)
    for (c in items) m.getOrPut(c.groupName.ifBlank { "قنوات متنوعة" }) { ArrayList() }.add(c)
    val entries: List<MutableMap.MutableEntry<String, MutableList<StreamChannel>>> =
      if (tiers) m.entries.sortedWith(compareBy({ sportTier(it.key) }, { if (norm(it.key).contains("bein")) 0 else 1 }, { it.key }))
      else m.entries.sortedWith(compareBy({ if (AR_RX.containsMatchIn(it.key)) 0 else 1 }, { it.key }))
    for ((g, list) in entries) {
      val sorted = if (tiers) list.sortedBy { numIn(it.name) ?: 9999 } else list
      out.add(Rail(g, kind, sorted.take(120)))
    }
  }

  private fun fillRailsVod(items: List<StreamChannel>, out: MutableList<Rail>) {
    if (items.isEmpty()) return
    val m = LinkedHashMap<String, MutableList<StreamChannel>>(32)
    for (c in items) m.getOrPut(c.groupName.ifBlank { "أخرى" }) { ArrayList() }.add(c)
    val entries = m.entries.sortedWith(compareBy({ if (AR_RX.containsMatchIn(it.key)) 0 else 1 }, { it.key }))
    for ((g, list) in entries) out.add(Rail(g, "MOVIES", list.take(80)))
  }

  private fun sortAll(live: List<StreamChannel>, vod: List<StreamChannel>, key: String): CategorySet {
    val sportRails = ArrayList<Rail>(); val kidsRails = ArrayList<Rail>()
    val newsRails = ArrayList<Rail>(); val docsRails = ArrayList<Rail>(); val relRails = ArrayList<Rail>()

    // 1) قنوات البث المباشر: تصنيف حصري بأولوية (رياضة → وثائقيات → أطفال → أخبار → دينية)
    val buckets = HashMap<String, MutableList<StreamChannel>>(16)
    for (ch in live) {
      val t = norm("${ch.name} ${ch.groupName}")
      val cat = when {
        sportRx.containsMatchIn(t) -> "SPORTS"
        docsRx.containsMatchIn(t) -> "DOCS"
        kidsRx.containsMatchIn(t) -> "KIDS"
        newsRx.containsMatchIn(t) -> "NEWS"
        relRx.containsMatchIn(t) -> "RELIGIOUS"
        else -> ""
      }
      if (cat.isNotEmpty()) buckets.getOrPut(cat) { ArrayList() }.add(ch)
    }
    fillRails(buckets["SPORTS"], sportRails, "LIVE", tiers = true)
    fillRails(buckets["KIDS"], kidsRails, "LIVE", tiers = false)
    fillRails(buckets["NEWS"], newsRails, "LIVE", tiers = false)
    fillRails(buckets["DOCS"], docsRails, "LIVE", tiers = false)
    fillRails(buckets["RELIGIOUS"], relRails, "LIVE", tiers = false)

    // 2) الأفلام والمسلسلات: منصات (Netflix/شاهد/Crunchyroll/Disney+/HBO/Prime) + نسخ للأطفال والوثائقيات
    val platMap = LinkedHashMap<String, MutableList<StreamChannel>>(8)
    val vodKids = ArrayList<StreamChannel>(); val vodDocs = ArrayList<StreamChannel>()
    for (ch in vod) {
      val t = norm("${ch.name} ${ch.groupName}")
      val brand = HubRouting.brandOf(ch)
      platMap.getOrPut(if (brand.isEmpty()) "OTHER" else brand) { ArrayList() }.add(ch)
      if (kidsRx.containsMatchIn(t)) vodKids.add(ch)
      if (docsRx.containsMatchIn(t)) vodDocs.add(ch)
    }
    val platTitles = linkedMapOf("NETFLIX" to "Netflix", "SHAHID" to "شاهد • Shahid VIP", "CRUNCHY" to "Crunchyroll", "DISNEY" to "Disney+", "HBO" to "HBO Max", "PRIME" to "Prime Video", "OTHER" to "أفلام ومسلسلات أخرى")
    val platRails = ArrayList<Rail>()
    for ((b, title) in platTitles) platMap[b]?.let { if (it.isNotEmpty()) platRails.add(Rail(title, "MOVIES", it.take(80))) }

    fillRailsVod(vodKids, kidsRails)
    fillRailsVod(vodDocs, docsRails)
    return CategorySet(key, sportRails, platRails, kidsRails, newsRails, docsRails, relRails)
  }
}
