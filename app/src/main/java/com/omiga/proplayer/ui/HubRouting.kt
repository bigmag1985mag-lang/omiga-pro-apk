package com.omiga.proplayer.ui

// ================================================================================
// فرز محتوى قوائم التفعيلات على الأيقونات الست
//   الأنمي (أفلام ومسلسلات)                 → CRUNCHY
//   المحتوى العربي والتركي (أفلام ومسلسلات) → SHAHID
//   الباقي                                → NETFLIX / PRIME / DISNEY / HBO
//     (بالكلمات المفتاحية أولًا، وما لا تُصنِّفه الكلمات يُقسم بالتساوي على الأربع)
// ================================================================================
internal object HubRouting {

  private val animeKeys = listOf(
    "انمي", "انيميشن", "كرنشي", "كرانشي", "مانغا",
    "anime", "animation", "animax", "wakanim", "crunchy", "manga"
  )

  private val shahidKeys = listOf(
    "عرب", "مصري", "مصر", "سعودي", "خليج", "سوري", "لبناني", "عراقي", "اردن", "مغربي", "جزائر",
    "تونس", "سودان", "يمني", "كويتي", "امارات", "قطري", "بحريني", "فلسطي", "مدبلج", "دبلج", "ترك",
    "رمضان", "شاهد",
    "arab", "arabic", "egypt", "turkish", "shahid", "mbc", "dizi"
  )

  private val brandKeys = linkedMapOf(
    "NETFLIX" to listOf("netflix", "نتفليكس", "نتفلكس"),
    "PRIME" to listOf("prime", "amazon", "برايم", "امازون"),
    "DISNEY" to listOf("disney", "marvel", "pixar", "star wars", "ديزني", "مارفل", "بيكسار", "اطفال", "عائلي", "kids", "cartoon"),
    "HBO" to listOf("hbo", "osn", "warner", "paramount", "home box", "باراماونت", "اتش بي او")
  )

  private val four = listOf("NETFLIX", "PRIME", "DISNEY", "HBO")

  private fun norm(s: String): String = s.lowercase()
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
    .replace('ة', 'ه').replace('ى', 'ي').replace("ـ", "")

  // مطابقة الكلمة المفتاحية • نسخة خالية من اللامبدات لتفادي التباس التركيب
  private class KeyMatcher(private val re: Regex?, private val word: String?) {
    fun hit(text: String): Boolean = if (re != null) re.containsMatchIn(text) else text.contains(word!!)
  }

  // الكلمات اللاتينية تُطابق من بداية الكلمة حتى لا تختلط بأواخر الكلمات (مثل nf داخل info)
  private fun compile(keys: List<String>): List<KeyMatcher> = keys.map { raw ->
    val k = norm(raw)
    if (k.all { it.code < 128 }) {
      KeyMatcher(Regex("(?<![a-z0-9])" + Regex.escape(k)), null)
    } else {
      KeyMatcher(null, k)
    }
  }

  private val animeHit = compile(animeKeys)
  private val shahidHit = compile(shahidKeys)
  private val brandHit: List<Pair<String, List<KeyMatcher>>> =
    brandKeys.map { entry -> entry.key to compile(entry.value) }

  /** العلامة التي ينتمي إليها العنصر • "" = غير مصنَّف */
  fun brandOf(ch: StreamChannel): String {
    val text = norm("${ch.name} ${ch.groupName}")
    if (animeHit.any { it.hit(text) }) return "CRUNCHY"
    if (shahidHit.any { it.hit(text) }) return "SHAHID"
    for ((brand, tests) in brandHit) if (tests.any { it.hit(text) }) return brand
    return ""
  }

  /** شريحة هذه المنصة من قائمة التفعيلات • تحديد فريد لكل عنصر */
  fun slice(all: List<StreamChannel>, brand: String): List<StreamChannel> {
    val mine = ArrayList<StreamChannel>(all.size / 4 + 8)
    val rest = ArrayList<StreamChannel>()
    for (ch in all) {
      val owner = brandOf(ch)
      if (owner == brand) mine.add(ch) else if (owner.isEmpty()) rest.add(ch)
    }
    if (brand !in four) return mine
    val slot = four.indexOf(brand)
    for (i in rest.indices) if (i % four.size == slot) mine.add(rest[i])
    return mine
  }
}
