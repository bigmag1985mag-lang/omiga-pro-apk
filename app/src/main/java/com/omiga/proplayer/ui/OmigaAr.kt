package com.omiga.proplayer.ui

object OmigaAr {
    const val city = "عين عباسة"
    const val region = "سطيف"
    const val country = "الجزائر"
    const val cityLine = "عين عباسة، سطيف، الجزائر"
    const val title = "القرآن والأذكار"
    const val hafsNote = "هذه التلاوات برواية حفص عن عاصم، وليست القراءات العشر"
    const val photoNote = "صور القراء غير مضمنة"
    const val iReaders = "ق"
    const val tReaders = "القراء"
    const val iAdhkar = "ذكر"
    const val tAdhkar = "الأذكار"
    const val iTasbih = "سبح"
    const val tTasbih = "التسبيح"
    const val iIstighfar = "غفر"
    const val tIstighfar = "الاستغفار"
    const val iNames = "الله"
    const val tNames = "الأسماء"
    const val iPrayer = "وقت"
    const val tPrayer = "المواقيت"
    const val iSaver = "ليل"
    const val tSaver = "شاشة الأدعية"
    const val famous = "أشهر القراء"
    const val hafsShort = "حفص عن عاصم"
    const val prev = "السابقة"
    const val nextB = "التالية"
    const val play = "تشغيل"
    const val stopped = "متوقف"
    const val reset = "تصفير"
    const val tasbihDo = "تسبيح"
    const val istighfarDo = "استغفار"
    const val istighfarPhrase = "أستغفر الله العظيم وأتوب إليه"
    const val loading = "جاري التحميل"
    const val netFail = "تعذر الاتصال"
    const val openMushaf = "جاري فتح المصحف"
    const val audioFail = "تعذر تشغيل الصوت"
    const val surahEnd = "انتهت السورة"
    const val chooseSurah = "اختر السورة"
    const val ayah = "الآية"
    const val ofWord = "من"
    const val resume = "متابعة"
    const val refresh = "تحديث"
    const val prayerTitle = "المواقيت"
    const val estimate = "أوقات تقديرية حسب طريقة الجزائر. راجع مسجد عين عباسة قبل الاعتماد عليها"
    const val fallback = "تعذر تحديد عين عباسة، عرضت مواقيت سطيف"
    const val methodLabel = "طريقة الجزائر"
    const val allah = "الله"
    const val asmaTitle = "الأسماء الحسنى"
    const val nasheedNote = "asma_nasheed.mp3"
    const val hijriSuffix = "هـ"
    const val fajr = "الفجر"
    const val sunrise = "الشروق"
    const val dhuhr = "الظهر"
    const val asr = "العصر"
    const val maghrib = "المغرب"
    const val isha = "العشاء"
    const val kursiTitle = "آية الكرسي"
    const val duaTitle = "ربنا آتنا"
    val phrases = listOf("سبحان الله", "الحمد لله", "الله أكبر")
    val hijriMonths = listOf("محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى", "جمادى الآخرة", "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة")
    val duas = listOf("سبحان الله وبحمده، سبحان الله العظيم" to "ذكر", "لا إله إلا الله وحده لا شريك له، له الملك وله الحمد، وهو على كل شيء قدير" to "ذكر", "أستغفر الله العظيم وأتوب إليه" to "ذكر", "اللهم صل وسلم على نبينا محمد" to "ذكر", "ربنا آتنا في الدنيا حسنة وفي الآخرة حسنة وقنا عذاب النار" to "البقرة 201", "اللهم إنك عفو تحب العفو فاعف عني" to "دعاء", "لا حول ولا قوة إلا بالله" to "ذكر", "حسبي الله لا إله إلا هو عليه توكلت وهو رب العرش العظيم" to "التوبة 129")
    val adhkar = listOf("أذكار الصباح" to "أصبحنا وأصبح الملك لله، والحمد لله، لا إله إلا الله وحده لا شريك له، له الملك وله الحمد، وهو على كل شيء قدير", "أذكار المساء" to "أمسينا وأمسى الملك لله، والحمد لله، لا إله إلا الله وحده لا شريك له، له الملك وله الحمد، وهو على كل شيء قدير", "بعد الصلاة" to "أستغفر الله 3 مرات، ثم سبحان الله 33، والحمد لله 33، والله أكبر 34")
    fun prayerName(key: String) = when (key) {
        "Fajr" -> fajr
        "Sunrise" -> sunrise
        "Dhuhr" -> dhuhr
        "Asr" -> asr
        "Maghrib" -> maghrib
        "Isha" -> isha
        else -> key
    }
}

