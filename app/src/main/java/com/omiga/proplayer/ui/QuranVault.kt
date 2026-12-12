package com.omiga.proplayer.ui

data class QuranReciter(
    val id: String,
    val name: String,
    val rewaya: String,
    val serverUrl: String,
    val photoUrl: String
)

object QuranVault {
    // 1. قنوات البث المباشر الرسمية من الحرمين الشريفين
    val liveMakkah = StreamChannel(
        id = "q_makkah",
        num = 1,
        name = "🕋 بث مباشر • قناة القرآن الكريم (مكة المكرمة)",
        logo = "https://i.imgur.com/eBkWd8m.png",
        groupName = "القرآن الكريم مباشر",
        streamUrl = "https://cdn-globecast.akamaized.net/live/eds/saudi_quran/hls_roku/index.m3u8",
        epgNow = "FHD Live",
        epgNext = ""
    )

    val liveMadinah = StreamChannel(
        id = "q_madinah",
        num = 2,
        name = "🕌 بث مباشر • قناة السنة النبوية (المدينة المنورة)",
        logo = "https://i.imgur.com/vHq4wHj.png",
        groupName = "القرآن الكريم مباشر",
        streamUrl = "https://cdn-globecast.akamaized.net/live/eds/saudi_sunnah/hls_roku/index.m3u8",
        epgNow = "FHD Live",
        epgNext = ""
    )

    // 2. قائمة أشهر 25 قارئاً في العالم الإسلامي
    val reciters = listOf(
        QuranReciter("afs", "مشاري راشد العفاسي", "حفص عن عاصم", "https://server8.mp3quran.net/afs/", "https://i.imgur.com/D4Icl2E.png"),
        QuranReciter("basit", "عبد الباسط عبد الصمد", "المصحف المجود", "https://server7.mp3quran.net/basit/Almusshaf-Al-Mojawwad/", "https://i.imgur.com/EdeHq4L.png"),
        QuranReciter("basit_m", "عبد الباسط عبد الصمد", "حفص عن عاصم (مرتل)", "https://server7.mp3quran.net/basit/", "https://i.imgur.com/EdeHq4L.png"),
        QuranReciter("minsh", "محمد صديق المنشاوي", "المصحف المجود", "https://server10.mp3quran.net/minsh/Almusshaf-Al-Mojawwad/", "https://i.imgur.com/9nO9G7V.png"),
        QuranReciter("minsh_m", "محمد صديق المنشاوي", "حفص عن عاصم (مرتل)", "https://server10.mp3quran.net/minsh/", "https://i.imgur.com/9nO9G7V.png"),
        QuranReciter("husr", "محمود خليل الحصري", "حفص عن عاصم", "https://server13.mp3quran.net/husr/", "https://i.imgur.com/a4fJqgA.png"),
        QuranReciter("muaiqly", "ماهر المعيقلي", "حفص عن عاصم", "https://server12.mp3quran.net/maher/", "https://i.imgur.com/oIAncQZ.png"),
        QuranReciter("sudais", "عبد الرحمن السديس", "حفص عن عاصم", "https://server11.mp3quran.net/sds/", "https://i.imgur.com/pZ2aE8V.png"),
        QuranReciter("shur", "سعود الشريم", "حفص عن عاصم", "https://server7.mp3quran.net/shur/", "https://i.imgur.com/S5XbK1p.png"),
        QuranReciter("dossari", "ياسر الدوسري", "حفص عن عاصم", "https://server11.mp3quran.net/yasser/", "https://i.imgur.com/xGv0j2e.png"),
        QuranReciter("ghamdi", "سعد الغامدي", "حفص عن عاصم", "https://server7.mp3quran.net/s_gmd/", "https://i.imgur.com/qLAnSOn.png"),
        QuranReciter("ajm", "أحمد بن علي العجمي", "حفص عن عاصم", "https://server10.mp3quran.net/ajm/", "https://i.imgur.com/n6tYp5r.png"),
        QuranReciter("qtm", "ناصر القطامي", "حفص عن عاصم", "https://server6.mp3quran.net/qtm/", "https://i.imgur.com/VXZSgIn.png"),
        QuranReciter("abkr", "إدريس أبكر", "حفص عن عاصم", "https://server6.mp3quran.net/abkr/", "https://i.imgur.com/e5kP8V9.png"),
        QuranReciter("jleel", "خالد الجليل", "حفص عن عاصم", "https://server10.mp3quran.net/jleel/", "https://i.imgur.com/kS94h8E.png"),
        QuranReciter("shatri", "أبو بكر الشاطري", "حفص عن عاصم", "https://server11.mp3quran.net/shatri/", "https://i.imgur.com/PZ8rR6X.png"),
        QuranReciter("balushi", "هزاع البلوشي", "حفص عن عاصم", "https://server11.mp3quran.net/hazza/", "https://i.imgur.com/8pAOx5p.png"),
        QuranReciter("ayyoub", "محمد أيوب", "حفص عن عاصم", "https://server8.mp3quran.net/ayyub/", "https://i.imgur.com/yF9Wp3a.png"),
        QuranReciter("abbad", "فارس عباد", "حفص عن عاصم", "https://server8.mp3quran.net/frs_a/", "https://i.imgur.com/pZ2aE8V.png"),
        QuranReciter("jaber", "علي جابر", "حفص عن عاصم", "https://server11.mp3quran.net/a_jbr/", "https://i.imgur.com/vHq4wHj.png"),
        QuranReciter("banna", "محمود علي البنا", "المصحف المجود", "https://server8.mp3quran.net/bna_mjwd/", "https://i.imgur.com/D4Icl2E.png"),
        QuranReciter("tablawi", "محمد محمود الطبلاوي", "حفص عن عاصم", "https://server12.mp3quran.net/tblwi/", "https://i.imgur.com/a4fJqgA.png"),
        QuranReciter("refai", "هاني الرفاعي", "حفص عن عاصم", "https://server8.mp3quran.net/rifai/", "https://i.imgur.com/oIAncQZ.png"),
        QuranReciter("luhaidan", "محمد اللحيدان", "حفص عن عاصم", "https://server8.mp3quran.net/lhdan/", "https://i.imgur.com/xGv0j2e.png"),
        QuranReciter("zahrani", "عبد العزيز الزهراني", "حفص عن عاصم", "https://server9.mp3quran.net/zhrani/", "https://i.imgur.com/VXZSgIn.png")
    )

    // أسماء الـ 114 سورة كاملة بالترتيب
    val surahs = listOf(
        "الفاتحة", "البقرة", "آل عمران", "النساء", "المائدة", "الأنعام", "الأعراف", "الأنفال", "التوبة", "يونس",
        "هود", "يوسف", "الرعد", "إبراهيم", "الحجر", "النحل", "الإسراء", "الكهف", "مريم", "طه",
        "الأنبياء", "الحج", "المؤمنون", "النور", "الفرقان", "الشعراء", "النمل", "القصص", "العنكبوت", "الروم",
        "لقمان", "السجدة", "الأحزاب", "سبأ", "فاطر", "يس", "الصافات", "ص", "الزمر", "غافر",
        "فصلت", "الشورى", "الزخرف", "الدخان", "الجاثية", "الأحقاف", "محمد", "الفتح", "الحجرات", "ق",
        "الذاريات", "الطور", "النجم", "القمر", "الرحمن", "الواقعة", "الحديد", "المجادلة", "الحشر", "الممتحنة",
        "الصف", "الجمعة", "المنافقون", "التغابن", "الطلاق", "التحريم", "الملك", "القلم", "الحاقة", "المعارج",
        "نوح", "الجن", "المزمل", "المدثر", "القيامة", "الإنسان", "المرسلات", "النبأ", "النازعات", "عبس",
        "التكوير", "الانفطار", "المطففين", "الانشقاق", "البروج", "الطارق", "الأعلى", "الغاشية", "الفجر", "البلد",
        "الشمس", "الليل", "الضحى", "الشرح", "التين", "العلق", "القدر", "البينة", "الزلزلة", "العاديات",
        "القارعة", "التكاثر", "العصر", "الهمزة", "الفيل", "قريش", "الماعون", "الكوثر", "الكافرون", "النصر",
        "المسد", "الإخلاص", "الفلق", "الناس"
    )

    // دالة لتوليد سور قارئ معين
    fun getSurahListForReciter(reciter: QuranReciter): List<StreamChannel> {
        val list = mutableListOf<StreamChannel>()
        // إضافة القنوات الحية أولاً في رأس القائمة
        list.add(liveMakkah)
        list.add(liveMadinah)
        
        surahs.forEachIndexed { index, name ->
            val numStr = (index + 1).toString().padStart(3, '0')
            val url = "${reciter.serverUrl}$numStr.mp3"
            list.add(
                StreamChannel(
                    id = "quran_${reciter.id}_$numStr",
                    num = index + 3,
                    name = "سورة $name - الشيخ ${reciter.name}",
                    logo = reciter.photoUrl,
                    groupName = reciter.name,
                    streamUrl = url,
                    epgNow = "MP3 Audio",
                    epgNext = ""
                )
            )
        }
        return list
    }
}
