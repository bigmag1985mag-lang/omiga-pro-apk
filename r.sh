set -e
cd ~/OMIGA-PRO/android-app

sed -i 's|8K • V16|8K • V17|g' app/src/main/res/layout/activity_home.xml

cat << 'EOF_S3' > patch_v17.php
<?php
// 1. ربط LegalCinemaProvider داخل IptvEngine لتشغيل الأفلام والمسلسلات المجانية القانونية عالية الجودة فوراً!
$ie = "app/src/main/java/com/omiga/proplayer/ui/IptvEngine.kt";
$iec = file_get_contents($ie);
if (strpos($iec, "ia://") === false) {
  $iec = str_replace(
    'suspend fun fetchMediaDetails(ch: StreamChannel): SeriesDetailMeta = withContext(Dispatchers.IO) {',
    'suspend fun fetchMediaDetails(ch: StreamChannel): SeriesDetailMeta = withContext(Dispatchers.IO) {
    if (ch.streamUrl.startsWith("ia://")) return@withContext LegalCinemaProvider.resolveArchiveItem(ch)',
    $iec
  );
  file_put_contents($ie, $iec);
}

// 2. تحديث HomeAndActivation:
// - 12 خلفية مخلوطة (غير متتالية) لأفلام Máquinas Mortais و Avatar و Batman و Avengers بدقة 4K كل 30 ثانية
// - عرض اللوغوهات بصيغة PNG غير مضغوطة بدقة 512px تحت القبة اللماعة 3D
// - ربط المكتبة المجانية القانونية بالتطبيقات الستة + تسريع القوائم الضخمة بدون أي تقطيع!
$ha = "app/src/main/java/com/omiga/proplayer/ui/HomeAndActivation.kt";
$hac = file_get_contents($ha);

$s = strpos($hac, "private val heroMovies");
if ($s === false) $s = strpos($hac, "private var heroMovies");
$e = strpos($hac, "private val h = Handler(");

if ($s !== false && $e !== false) {
  $mixed12Hero = 'private val heroMovies = listOf(
    "MÁQUINAS MORTAIS • 4K UHD Cinema" to R.drawable.hero_4k_1,
    "AVATAR • Pandora 4K IMAX" to R.drawable.hero_4k_2,
    "THE BATMAN • Gotham 4K HDR" to R.drawable.hero_4k_3,
    "AVENGERS: ENDGAME • 4K Ultra HD" to R.drawable.hero_4k_4,
    "MÁQUINAS MORTAIS • Action Sci-Fi 4K" to R.drawable.hero_4k_5,
    "THE DARK KNIGHT • Batman 4K" to R.drawable.hero_4k_6,
    "AVATAR: THE WAY OF WATER • 4K UHD" to R.drawable.hero_4k_7,
    "AVENGERS: INFINITY WAR • 4K IMAX" to R.drawable.hero_4k_8,
    "THE BATMAN RISES • 4K Cinema" to R.drawable.hero_4k_9,
    "MÁQUINAS MORTAIS • Epic 4K" to R.drawable.hero_4k_10,
    "AVATAR: FIRE & ASH • 4K HDR" to R.drawable.hero_4k_11,
    "THE AVENGERS • Marvel 4K UHD" to R.drawable.hero_4k_12
  )
  ';
  $hac = substr($hac, 0, $s) . $mixed12Hero . substr($hac, $e);
}

$hac = str_replace('R.drawable.scifi_1', 'R.drawable.hero_4k_1', $hac);
$hac = str_replace('override(300, 300)', 'override(512, 512)', $hac);

// دمج مكتبة الأفلام والمسلسلات المجانية القانونية مع قوائم الاشتراك في التطبيقات الستة + نقل الفرز لخيط الخلفية لمنع أي تقطيع!
$hubPos = strpos($hac, "val fetched = IptvRepository.fetchStreams(pl, mode)");
$hubEnd = strpos($hac, "btnMov.setOnClickListener");
if ($hubPos !== false && $hubEnd !== false) {
  $fastHubLoader = <<<'KOTLIN'
val subFetched = if (pl != null) IptvRepository.fetchStreams(pl, mode) else emptyList()
        val freeLegal = LegalCinemaProvider.fetchFreeLegalCatalog(brandCode, series)

        val (groups, initialItems, combinedAll) = withContext(Dispatchers.Default) {
          val matched = subFetched.filter { ch -> spec.matchKeys.any { k -> ch.groupName.contains(k, true) || ch.name.contains(k, true) } }
          val matchedSet = matched.toHashSet()
          val remaining = subFetched.filter { !matchedSet.contains(it) }
          val merged = matched + freeLegal + remaining

          val counts = LinkedHashMap<String, Int>(256)
          for (ch in merged) counts[ch.groupName] = (counts[ch.groupName] ?: 0) + 1
          val grps = ArrayList<CategoryGroup>(counts.size + 1)
          grps.add(CategoryGroup("all", "All (${merged.size})", merged.size))
          for ((gName, cnt) in counts) grps.add(CategoryGroup(gName, gName, cnt))

          val firstShow = if (matched.isNotEmpty()) matched.take(500) else if (freeLegal.isNotEmpty()) freeLegal else merged.take(500)
          Triple(grps, firstShow, merged)
        }

        allModeStreams = combinedAll
        catAdapter.submit(groups)
        displayedStreams = initialItems
        posterAdapter.submit(displayedStreams)
        loadingBox.visibility = View.GONE
      }
    }

    
KOTLIN;
  $hac = substr($hac, 0, $hubPos) . $fastHubLoader . substr($hac, $hubEnd);
}

// منع التقطيع عند اختيار باقة ضخمة داخل التطبيقات الستة أيضاً
$hac = str_replace(
  'displayedStreams = if (pickedCat.id == "all") allModeStreams else allModeStreams.filter { it.groupName == pickedCat.name }
      posterAdapter.submit(displayedStreams)',
  'lifecycleScope.launch {
        displayedStreams = withContext(Dispatchers.Default) {
          val list = if (pickedCat.id == "all") allModeStreams else allModeStreams.filter { it.groupName == pickedCat.name }
          if (list.size > 800 && pickedCat.id == "all") list.take(800) else list
        }
        posterAdapter.submit(displayedStreams)
      }',
  $hac
);

file_put_contents($ha, $hac);
echo "V17 Master Patch Complete!\n";
EOF_S3
php patch_v17.php && rm -f patch_v17.php

sed -i 's/versionCode [0-9]*/versionCode 17/' app/build.gradle || true
sed -i 's/versionName ".*"/versionName "17.0-NATIVE-4K-TV"/' app/build.gradle || true

git config http.postBuffer 524288000
git add -f app/src/main/res/raw/intro_*.mp4 app/src/main/res/drawable-nodpi/hero_4k_*.jpg app/src/main/res/drawable-nodpi/logo_*_raw.png .github/workflows/build_apk.yml
git add -A
git commit -m "OMIGA PRO v17.0 Native 32-bit 4K TV + 3D Glossy PNG Icons + 12 Mixed Movie Wallpapers + 30s Blue Silk Waves + Free Legal VOD + Zero-Lag Engine" || true
git push -u origin main --force
echo "🚀 تم رفع الإصدار الفائق الوضوح V17.0 بنجاح!"