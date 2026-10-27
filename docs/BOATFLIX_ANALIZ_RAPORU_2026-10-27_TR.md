# BOATFLIX, BOAT-Source ve BOAT analiz raporu

Tarih: 27 Ekim 2026. Kapsam: `C:\Program Files\BOATFLIX` (kurulu uygulama), kaynak worktree `C:\Users\BoB-Opr-01\Documents\cloudstream\BOATFLIX-Interactive-Worktree` (= GitHub `main` @ 558f96d, 1.40 ön sürüm), `wGodfather/BOAT-Source` (ef10af2) ve `wGodfather/BOAT` (1e78fa4). Hiçbir dosya değiştirilmedi, derleme çalıştırılmadı. Daha önce yazılmış `BOATFLIX_OPTIMIZASYON_ARASTIRMASI_TR.md` ile çakışan konular burada yalnız kısaca anılır; bu rapor o belgede olmayan somut hata ve eksikleri öne çıkarır.

## Özet

Kod tabanı genel olarak disiplinli: Kotlin tarafında gömülü gizli anahtar yok, `TODO` yok, `GlobalScope` yok, 1.339 ortak test var. Asıl sorunlar üç yerde toplanıyor:

1. **Güncelleme ve anahtar zinciri kırık.** Depo private olduğu için uygulama içi güncelleme kontrolü her zaman 404 alıyor ve bunu "güncelsiniz" diye gösteriyor. CI'da TMDB anahtarı secret'ı yok; uygulama bu yüzden anahtarı public BOAT deposundaki `config.json`'dan okuyor. Sonuç: TMDB anahtarı public olmak zorunda, üstelik eklenti paketinde ikinci bir anahtar daha gömülü.
2. **Yayın hattı elle yönetiliyor.** Önceki sürüm numarası 5+ dosyada elle değiştiriliyor, Linux 1.33'te kalmış, 1.40 Windows test kanıtı Gradle cache'inden alınmış, README hâlâ 1.39'u gösteriyor.
3. **Yerel durum GitHub'dan ileride.** Worktree'de 20 dosyalık yayımlanmamış "kompakt torrent kartı" değişikliği var; kurulu uygulama bu değişiklikle elle yamalanmış ve 1,9 GB eski JAR taşıyor. BOAT yerel kopyaları da GitHub'ın bir commit gerisinde.

---

## Kritik

### K1. Uygulama içi güncelleme hiç çalışmıyor
- `composeApp/src/commonMain/kotlin/com/nuvio/app/features/updater/AppUpdaterRepository.kt:70` GitHub Releases API'sine kimliksiz istek atıyor. Depo private; bugün doğrulandı: `/releases/latest` → **404**.
- Satır 78 404'ü `NoChannelReleaseException`'a çeviriyor, `AppUpdater.kt:162` bunu "kanalda sürüm yok / güncelsiniz" mesajı olarak gösteriyor. Yani her kurulu Windows/Android BOATFLIX sonsuza kadar "güncel" diyor.
- Ayrıca `VersionUtils.kt:49-52` STABLE/BETA kanalları 3 parçalı semver istiyor; BOATFLIX etiketleri `1.40` biçiminde olduğu için yalnız ALL_RELEASES kanalı çalışabiliyor.
- **Öneri:** Karar gerekiyor. Seçenekler: (a) paketleri ayrı bir public "releases" deposuna koyup updater'ı oraya yönlendirmek, (b) depoyu public yapmak, (c) güncelleme kontrolünü kapatıp mesajı "elle indirin" yapmak. Hangisi olursa olsun 404/erişim hatası "güncelsiniz" olarak gösterilmemeli.

### K2. TMDB anahtarları public depoda ve uygulama onlara bağımlı
- `BOAT/config.json:13,37` aynı anahtar iki yerde; `config.json:14,38` kullanılmayan `tmdb_vidlink` anahtarı; `providers/boat.js` içinde aynı anahtar 2 kez ve **config.json'da hiç olmayan ikinci bir TMDB anahtarı** (`8476a7ab…`) 1 kez gömülü. Hepsi 29 Eylül'den beri public git geçmişinde.
- `BOATFLIX` tarafında `TmdbCatalogTransport.kt:34-35` anahtarı `$base/config.json` → `api_keys.tmdb` üzerinden GitHub Raw'dan çekiyor ve süreç ömrü boyunca cache'liyor (401'de yenileme yok).
- CI'da `NUVIO_DESKTOP_LOCAL_PROPERTIES_BASE64` secret'ı **tanımlı değil** (`gh secret list`: yalnız 4 Android imza secret'ı). `composeApp/build.gradle.kts:602-627` bu yüzden `TMDB_API_KEY=""`, Sentry DSN boş, Supabase boş ile derliyor. Uygulamanın kendi anahtarı olmadığı için public config.json tek kaynak.
- **Öneri:** TMDB anahtarını CI secret'ı olarak uygulamaya gömmek, public `config.json`'dan ve `boat.js`'ten çıkarmak, eski anahtarları TMDB panelinden yenilemek. TMDB anahtarları salt okunur olduğu için risk veri sızıntısı değil, kota tüketimi ve anahtar iptali; yine de tek public anahtar üzerinde durmak kırılgan.

### K3. Eklentide "host anahtar önceliği" yarım
- `src/boat-interactive.js:33-40` host anahtarını (`__get_tmdb_api_key`) doğru kullanıyor. Ancak `providers/boat.js`'in upstream kısmındaki üç ayrı anahtar çözücü (`Be()`, `k()`, `Pe()`) bu kancayı bilmiyor; upstream `getMeta` ve id çözümleme hâlâ gömülü anahtarı harcıyor, sonra eklenti aynı başlık için ikinci bir TMDB isteği atıyor.
- Test `tools/interactive.test.cjs:147-157` yalnız `getStreams` yolunu kontrol ettiği için geçiyor.

---

## Yüksek

### Y1. Önceki sürüm numarası CI'da elle değiştiriliyor
"1.39" şu dosyalarda sabit: `boatflix-android.yml:90-98`, `test-boatflix-android-upgrade.sh:5,43`, `test-boatflix-msi-upgrade.ps1:7,8,11,29,48`, `prepare-mobile-windows-release.py:60,83`, `boatflix-windows.yml:96`; dispatch workflow'larında daha da eski (`boatflix-mobile-qa.yml` 1.38/1.39, `boatflix-tv-qa.yml` 1.39, `boatflix-linux-qa.yml` 1.38, hiç var olmamış bir Linux 1.38'i bekliyor). Her sürümde unutulmaya açık. **Öneri:** önceki sürümü tek yerden (`gh release list` ile en son sürüm ya da bir `PREVIOUS_VERSION` girdisi) türetmek.

### Y2. 1.40 bypass workflow'u ile yayımlandı
Yayın koşusu 38638624020 `publish` adımında düştü (Windows `desktopTest` FROM-CACHE olduğu için fixture sonucu üretilmedi). Yeniden koşturmak yerine `boatflix-publish-1.40.yml` eklenip cache'ten gelen test çıktısı kabul edildi (`windows_episode_pack_cached=True`). `release-qa.init.gradle` artık bunu engelliyor; ama `boatflix-publish-1.36.yml` ve `-1.40.yml` hâlâ aktif ve push'ta tetiklenebilir. **Öneri:** ikisini silmek veya tek parametreli `workflow_dispatch`'e indirgemek.

### Y3. Linux 1.33'te kaldı, hat Linux'u çağırmıyor
`boatflix-release.yml:48-60` yalnız Windows ve Android'i çağırıyor; `boatflix-linux.yml` yalnız elle. README'nin "Linux 1.33" notu doğru ama Linux kullanıcıları 7 sürüm geride. **Öneri:** Linux'u yayın hattına almak ya da README'de Linux'u açıkça "desteklenmiyor" ilan etmek.

### Y4. Kaynak listeleme politikası çoğu kaynağı sessizce gizliyor
`StreamListingPolicy.kt:21-32`: torrent dışı her akış gizli; torrentlerde ≥1920 genişlik, ≥5 seed, ≥1 GiB şartı; seed etiketi yalnız adı "boat/torrentio/torrentsdb" içeren sağlayıcılarda okunuyor. Doğrulayıcı (`StreamSourceVerifier`) yalnız Windows'ta açık (`.android.kt:4` false), yani Android/TV'de boyutu bilinmeyen torrent hiç görünmüyor. Boş listede kullanıcıya neden gösterilmiyor. (Optimizasyon belgesi madde 1 ile örtüşür; buradaki ek tespit Android'de doğrulayıcının kapalı olması.)

### Y5. ffprobe komut satırında URL ve yetki başlıkları
`StreamSourceVerifier.desktop.kt:195-200` `-headers` ve `-i <url>` argümanlarını sürece veriyor; komut satırı yerel her süreçten okunabilir (Task Manager/WMI). `Authorization`/`Cookie` içeren `proxyHeaders` yerelde sızar. **Öneri:** hassas başlıkları probe öncesi çıkarmak ya da stdin üzerinden vermek.

### Y6. Windows updater indirdiği MSI'ı doğrulamadan çalıştırıyor
`AppUpdaterPlatform.desktop.kt:86-140` yalnız Content-Length karşılaştırıyor, sonra `msiexec /i`. SHA-256 veya imza kontrolü yok; oysa aynı dosya ffprobe için `.sha256` doğrulaması yapıyor (`StreamSourceVerifier.desktop.kt:60-82`). K1 çözülünce bu da gerekli olacak.

### Y7. İndirme kayıt haritasında eşzamanlılık hatası
`DownloadsRepository.kt:32` `activeHandles` UI thread'inden (`pauseDownload` 245, `cancelDownload` 298) ve indirici callback thread'inden (`onSuccess` 374, `onFailure` 397) kilitsiz değiştiriliyor. Satır 424 `activeHandles[id] = handle` `start()` döndükten sonra çalıştığı için senkron başarısız bir indirme önce silinip sonra eski handle ile geri ekleniyor. **Öneri:** Mutex veya tek thread'li dispatcher; handle'ı başlatmadan önce kaydetmek.

### Y8. Yayın paketlerinde Sentry ve kendi TMDB anahtarı yok
K2'nin devamı: secret eksik olduğu için Sentry kapalı derleniyor (`SentryInitializer.kt:55-56`), yani sahadaki çökmeler toplanmıyor. Ayrıca `desktopSentry/build.gradle.kts` org'u `nuviomedia` (upstream) olarak sabit; token eklenirse kaynak bağlamı upstream'in hesabına gider.

### Y9. Kurulu uygulama elle yamalı ve şişkin
`C:\Program Files\BOATFLIX\app` 2,2 GB; 10 adet ~214 MB `composeApp-desktop-*.jar`, yalnız `…-episode-compact.jar` classpath'te. Çalışan JAR, HEAD + yayımlanmamış 18 dosyadan derlenmiş. `BOATFLIX.cfg` `-Dboatflix.local.review=true` (pencere başlığı "Yerel önizleme") ve worktree'nin `build/` klasörüne işaret eden hata günlüğü yolu taşıyor; `build/` temizlenirse günlük sessizce kaybolur. Gelecek bir MSI bu 9 fazla JAR'ı silmez. "Çift kopya" kütüphane JAR'ları (lifecycle, savedstate…) incelendi: ikinci kopyalar yalnız META-INF içeriyor, sınıf çakışması yok, sadece şişkinlik. Çalışma zamanı hata günlüğü **boş** (uygulama 15 Ekim'den beri UI istisnası atmamış).

---

## Orta

### O1. Git hijyeni
- `.gitignore:31` `tools` ve `:35` `scripts/*` izlenen klasörleri yok sayıyor → bu klasörlere eklenen **yeni** dosyalar `git add` ile sessizce atlanır. `*.jks/*.keystore/__pycache__` kuralı yok.
- `AGENTS.md` `.gitignore`'da (satır 32) → iş akışı kuralları depoda değil, yalnız bu makinede.
- `MPVKit` submodule `.gitmodules`'ta var ama ağaçta gitlink yok (sarkık).
- Üç TorrServer ikilisi (Linux 61 MB, macOS 58+56 MB) LFS değil, düz blob; macOS hiç paketlenmiyor. Depo 100 MB'nin ana nedeni.
- GitHub'daki 5 `codex/*` ve `fix/*` dalı tamamen merge edilmiş, silinebilir. Açık PR/issue yok.
- `store.json` + `scripts/update-store-source.py` upstream Nuvio'nun AltStore manifesti; BOATFLIX için anlamsız.
- Worktree'deki yayımlanmamış değişiklik (12 değişik + 8 yeni dosya, +580 satır, 2 test dahil) gözden geçirildi; açık hata yok, ancak `StreamCard.kt:175-205` bölüm bağlamı varken `streamSubtitle`'ı (seed/dil) artık göstermiyor, bu bilgi kaybı. `EpisodeTorrentSourceContent.kt:159` `LaunchedEffect(Unit)` kartın her görünüşünde animasyonu tekrarlıyor.
- Yerel `BOAT-Interactive-Source` (62df7cd) ve `BOAT-Interactive-Publish` (f8acc6a) GitHub `main`'in bir commit gerisinde (ef10af2 / 1e78fa4, "BOAT 1.12.0", 20 Ekim). Bu commit başka bir ortamdan atılmış görünüyor.

### O2. Belgeler ve sürüm tutarsızlığı
- `README.md:10,20-25` 1.39'u gösteriyor, yayın 1.40. `FORK_TR.md:5` "güncel sürüm 1.36". `CONTRIBUTING.md` yalnız Windows'tan söz ediyor.
- Eklentide sürüm dizeleri: manifest/config 1.12.0, `boat.js:4` başlık "v1.10.3", `desktop/catalog-inventory.json` 1.10.9, README 1.11.0. Public `BOAT/README.md` **boş** (tek satır).
- Kök dizinde 6 sürüm doğrulama raporu + bir sohbet devir notu (`BOATFLIX_MOTION_HANDOFF_TR.md`). `docs/releases/<sürüm>/` altına taşınmalı. `RELEASE_NOTES_TR.md` her yayında üzerine yazıldığı için depoda değişiklik geçmişi yok.
- CI sürüm kuralı `^\d+\.\d{1,2}$` ve `VERSION_CODE = major*100+minor` → 1.40.1 gibi yama sürümü mümkün değil; `set-version.sh` ise 3 parçalı sürümü kabul ediyor (tutarsız).

### O3. Türkçe yerelleştirme açığı
`values/strings.xml` 2447 anahtar, `values-tr` 2164 → **283 eksik** (oynatma ayarları 21, özel tema 16, sunucu mesajları ~35, Trakt cihaz 4+4, güncelleme kanalı 8…). Bunlar Türkçe arayüzde İngilizce çıkıyor. Ayrıca BOATFLIX'e özgü kodda Türkçe sabit metinler var (23 dilde aynı görünür): `StreamSourceVerifier.desktop.kt:190` "Boyut bilinmiyor / ✓ Doğrulandı", `TorrentFileSelection.kt:72,90,98`, `P2pStreamingEngine.desktop.kt:284`, `DownloadsPlatformDownloader.desktop.kt:287`, `TmdbCatalogTransport.kt` tür etiketleri ve "Bölüm N". `GenreCatalogDefinitions.kt` yalnız tr/en.

### O4. Eklenti (boat.js) davranış hataları
- `src:139` sezon/bölüm sayısal **string** gelirse (`"2"`) sessizce `null` dönüyor; upstream `parseInt` kabul ediyordu.
- `src:223` tekilleştirme anahtarı `hash:fileIdx??0` → `fileIdx`'siz TPB+ sezon paketi, Torrentio'nun 0. dosyasıyla çakışıyor; `merge()` ilk gelenin `filename/fileIdx`'ini koruyor. Base32 ve hex infohash aynı torrent için ayrı kalıyor.
- `src:211-238` `__emit_streams` ile erken gönderilen akışlarda altyazı hiç yok; altyazı sonradan yalnız bellek nesnesine ekleniyor.
- `src:50-53` config indirme hatası negatif cache'lenmiyor → GitHub Raw takılırsa her `getStreams` 5 s bekliyor.
- Upstream `getMeta` config indirmesinde zaman aşımı yok (`boat.js:6:24805`); `getMeta` sonsuza kadar asılabilir.
- Upstream TMDB ayrıntı cache'i sınırsız ve TTL'siz (`boat.js:6:20158`).
- `urls.boat.subtitles_opensubtitles` override'ı `sources()`'ta uygulanmıyor; `getSubtitles` 5 s bütçeye takılıp 5-7 s süren altyazılar düşüyor.
- Sezon/bölüm için dosya adı doğrulaması yok; anime için mutlak numaralama ele alınmıyor; kalite ayrıştırması HDR/DV/x265 görmüyor.
- ~12 KB ölü HLS/vidrock/vixsrc/YTS kodu (AES anahtarıyla) hâlâ paketleniyor; `desktop/*.js` yardımcıları BOAT-only dağıtımda ölü.
- `config.json`'daki `cache.*`, `torrent_search.parallelProviders/torrentOnly`, `headers.*`, `urls.tmdb.*`, `urls.meta_resolvers.*` anahtarlarını kimse okumuyor (yanıltıcı yapılandırma).
- `meta/` (364 dosya) ve `catalog/` 30 Eylül'den beri güncellenmiyor; `meta/` id çözümlemede hâlâ ilk adım (GitHub Raw, 4 s). Posterler `wsrv.nl` proxy'sinden geçiyor (hem eklentide hem `TmdbCatalogTransport.kt:262`): üçüncü taraf tek arıza noktası.
- 3 özdeş 597 KB PNG (`assets/boat.png` = `logos/boat.png` = `logos/boat_v2.png`); `THIRD_PARTY_NOTICES.md` paket içinde bulunmayan `@noble/ciphers` ve `fflate`'i listeliyor.

### O5. Uygulama kodu (diğer)
- `P2pStreamingEngine.desktop.kt` ~522: çıkarılmış TorrServer ikilisi varsa yenilenmiyor → yükseltme sonrası eski motor çalışmaya devam eder. CWD'ye göreli `composeApp/build/native/…` adayları üretimde de deneniyor.
- Lease yarışı: `addTorrent` (70-74) / `dropTorrent` (83-90) ile `startStream` (126-130) arasında `currentHash` geç set ediliyor; ayrıntı çözücü aynı hash'i oynatma başlarken düşürebilir.
- `StreamSourceVerifier.desktop.kt:35,121` `Semaphore(2)` × 65 s zaman aşımı → N torrent için ~N/2×65 s "yükleniyor"; `contexts` haritası (37,102) sınırsız.
- `MetaDetailsScreen.kt:1282,1408,1763` `catch (_: Exception) {}` `CancellationException`'ı da yutuyor.
- 81 `runBlocking { getString() }` çağrısı, bazıları composable içinde (`DetailSeriesContent.kt:1497`).
- Android: `usesCleartextTraffic=true` + `network_security_config.xml:3` tüm alanlara düz HTTP; `127.0.0.1`'e `domain-config` ile daraltılmalı. Trakt token'ları düz `SharedPreferences`'ta.
- `DownloadsRepository.kt:633` dosya adı temizliği ASCII dışı her karakteri `_` yapıyor → "Kuzey_G_ney".
- Bağımlılıklar: `material3 1.12.0-alpha03`, `navigation3 1.2.0-alpha02`, `kmpalette 4.0.0-beta02` üretimde; Sentry 8.47 (Android) ve 8.52 (desktop) iki sürüm.
- 14 dosya 1500+ satır (`PlaybackSettingsPage.kt` 3549, `MetaDetailsScreen.kt` 2683…).

---

## Düşük
- TorrServer HTTP API loopback ama kimliksiz; yerel her süreç torrent ekleyebilir.
- `Redirect.NORMAL` ile özel başlıklar çapraz alan yönlendirmede ileri gidiyor (`DownloadsPlatformDownloader.desktop.kt:35`, `AppUpdaterPlatform.desktop.kt:31`).
- Açılış animasyonu her başlatmada, kapatma seçeneği yok (`App.kt:56,80`); uygulaması sağlam.
- `TorrentFileSelection.kt:90` aynı bölümün iki kesimi (1080p+2160p) varsa kaynağı tümden reddediyor.
- `.github/scripts/build-boatflix-local-android-qa.ps1` makineye özel yollar içeriyor (`../toolchains/jdk/…`, `emulator-5580`).
- `scripts/release-metadata.sh` ve `generate-release-notes.sh` upstream `Version.xcconfig`'i okuyor; CI kullanmıyor.
- `build/` altındaki `assemble_13x.py`, `monitor_139.py` yerel yayın araçları yalnız ignore edilen klasörde yaşıyor; temizlikte kaybolur.
- Actions sürümleri SHA yerine major tag'e sabit; `boatflix-windows.yml` gereksiz `contents: write`.
- CI test listeleri elle (`--tests` 36/19/9 glob); yeni test sınıfı eklenince listeye eklenmezse koşmuyor. PR tetikleyicisi yok, `main` korumasız.

---

## Önerilen uygulama sırası

**1. tur (küçük, hemen):** README/FORK_TR sürüm düzeltmesi; `.gitignore` `tools`/`scripts/*` satırlarını kaldırma; merge edilmiş dalları silme; `boatflix-publish-1.36/1.40.yml` kaldırma; yayımlanmamış kompakt kart değişikliğini commit'leme (StreamCard alt bilgi kaybı düzeltilerek); kurulu uygulamadaki 9 fazla JAR'ı temizleme; BOAT yerel kopyalarını GitHub ile eşitleme.

**2. tur (anahtar ve güncelleme):** TMDB anahtarını CI secret → uygulama içine alma, public config/boat.js'ten çıkarma, anahtarları yenileme; updater için dağıtım kararı (K1) ve 404'ü doğru mesaja çevirme; MSI SHA-256 doğrulaması; Sentry DSN'i secret olarak ekleme.

**3. tur (davranış):** Android'de doğrulayıcı/boş liste nedeni, `DownloadsRepository` kilidi, ffprobe başlık sızıntısı, TorrServer ikili yenileme, boat.js string sezon/bölüm + dedup + emit-altyazı düzeltmeleri, 283 Türkçe çeviri.

**4. tur (hat):** önceki sürümü otomatik türeten CI, Linux'u yayına alma, raporları `docs/releases/` altına taşıma, TorrServer ikililerini LFS'e alma.

## Sürüm artırma prosedürü (1.40 → 1.41, push istendiğinde)
1. `composeApp/Configuration/DesktopVersion.properties`: `VERSION_NAME=1.41`, `VERSION_CODE=141` (kural: kod = major×100+minor; ad `N.NN`). Ya da `bash scripts/set-version.sh --desktop 1.41 --desktop-code 141`.
2. Önceki sürüm referansları `1.39` → `1.40`: `boatflix-android.yml:90-98`, `test-boatflix-android-upgrade.sh:5,43`, `test-boatflix-msi-upgrade.ps1:7,8,11,29,48`, `prepare-mobile-windows-release.py:60,83`, `boatflix-windows.yml:96`. (1. tur sonrası bu adım otomatikleşir.)
3. `RELEASE_NOTES_TR.md` yeniden yazılır (yayın gövdesi olarak aynen kullanılır); `README.md` ve `FORK_TR.md` sürüm bağlantıları güncellenir.
4. `main`'e commit + push; `boatflix-release.yml` `DesktopVersion.properties` değişince tetiklenir, Windows MSI + 5 APK üretir, **ön sürüm** olarak yayınlar.
5. Kararlıya yükseltme elle: `gh release edit 1.41 --repo wGodfather/BOATFLIX --prerelease=false --latest`.
6. Linux istenirse `gh workflow run boatflix-linux.yml` + artefaktları elle yükleme + `SHA256SUMS.txt` yenileme.

## İstatistik
| Alan | Değer |
|---|---|
| commonMain / desktopMain / androidMain Kotlin dosyası | 684 / 136 / 134 |
| Test | commonTest 199 dosya, 1.339 `@Test`; desktopTest 36 / 129 |
| i18n | 23 dil; EN 2447 anahtar, TR 2164 (−283) |
| Kod kokusu | `runBlocking` 81, boş `catch` 7, `!!` 2, TODO 0 |
| GitHub | 0 açık PR/issue; 5 merge edilmiş dal; 1.40 ön sürüm, 1.37 kararlı |
| Depo boyutu | ~100 MB (175 MB TorrServer düz blob) |
| boat.js | 55,9 KB; 251 satır eklenti + 20 satır minified upstream; 16 test |
| Kurulu `app/` | 2,2 GB, 10 uygulama JAR'ı (1 aktif) |
