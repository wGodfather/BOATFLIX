# BOATFLIX geliştirme ve optimizasyon araştırması

15 Ekim 2026. İnceleme Windows x64, Android telefon/tablet, Android TV ve Google TV kapsamındadır. Uygulama deposu `wGodfather/BOATFLIX`, özel geliştirme deposu `wGodfather/BOAT-Source`, eklenti dağıtımı `wGodfather/BOAT` olarak doğrulandı. BOATFLIX ve BOAT-Source private; BOAT public. VPN çalışması kapsam dışıdır.

Uygulama tabanı `558f96dd791fae2e835b9f57ffa2105350ca0ae7` ve yayımlanmamış yerel bölüm/paket kartı değişiklikleridir. GitHub main aynı committe; son ön sürüm 1.40, son kararlı 1.37. BOAT-Source yerel HEAD `62df7cd`. Bu araştırmada uygulama, eklenti, kurulum, ağ ayarları veya GitHub yapılandırması değiştirilmedi; test/derleme başlatılmadı. Kod incelemesi, mevcut doğrulama raporları, salt okunur GitHub sorguları ve resmî belgeler kullanıldı.

**Ana değerlendirme:** En yüksek getiriyi kaynak seçimi, Android yayın optimizasyonu, bellek/depolama bütçesi ve güvenilir güncelleme akışı sağlayabilir. Birden fazla torrent motoru çalıştırmak veya bütün önbellekleri büyütmek cihaz kaynaklarını da tüketir. Önce mevcut işin ölçülmesi, gereksiz işin azaltılması ve kullanıcıya uygun kaynağın önerilmesi gerekir.

Öncelik P1: yakın geliştirme turu; P2: sonraki iyileştirme. Maliyet S: yerel ve sınırlı değişiklik; M: birkaç bileşen ve entegrasyon testi; L: motor/cihaz/yayın altyapısına yayılan çalışma. Bunlar süre taahhüdü değildir. Aşağıdaki kabul ölçütleri önerilen hedeflerdir; mevcut ölçüm sonuçları olarak okunmamalıdır.

| Öncelik | İş | Kanıt durumu | Maliyet | Beklenen yarar |
|---|---|---|---|---|
| P1 | Bağlantı ve cihaza uygun kaynak sıralaması | Sabit filtre ve büyük dosya önceliği kodda doğrulandı | M | Büyük film kaynaklarında daha doğru seçim |
| P1 | Android R8 ve kaynak küçültmeyi güvenle etkinleştirme | Normal yayın komutu optimizasyonu kapatıyor | M | Daha küçük APK ve çalıştırma optimizasyonu |
| P1 | Özel depoya uygun güncelleme dağıtımı | Kimliksiz API isteği 404; yetkili sorgu 1.37 döndürdü | M | Uygulama içinden çalışan güncelleme |
| P1 | Yayın paketinden performans ölçümü ve Baseline Profile | Frame testleri var; uygulamaya özel benchmark/profile modülü bulunamadı | M | Gerçek takılmanın ölçülmesi ve azaltılması |
| P1 | Ortak indirme, disk ve oynatma bütçesi | Oturumlar ayrı; uygulama seviyesinde ortak kapasite sınırı bulunamadı | L | TV depolamasının dolması ve kaynak çekişmesinin azaltılması |
| P1 | Paket bütünlüğü ve kurulu uygulama testi | Yerel paket kontrolleri var; aynı kontroller yayın hattında tam yok | M | Paket kaynaklı masaüstü çökmelerinin yakalanması |
| P2 | Sınırlı, eşzamanlılığa güvenli metadata önbelleği | Birçok global map için kapasite/TTL/senkronizasyon bulunamadı | M | Uzun oturumlarda daha kontrollü bellek ve daha az tekrar istek |
| P2 | Cihaza göre oynatma hazırlığı ve tampon | Android LoadControl sabit zaman değerleri kullanıyor | L | Ağ dalgalanmasında daha bilinçli başlatma |
| P2 | Sağlayıcı sağlık bilgisi ve hata ayrımı | Paralel arama zaten var; sağlayıcı bazlı geçmiş sağlık politikası yok | M | Daha anlaşılır ve öngörülebilir kaynak araması |
| P2 | PR kontrolleri ve bağımlılık bütünlüğü | PR tetikleyicisi, dal koruması ve Gradle verification metadata bulunamadı | M | Hataların yayın öncesinde daha erken yakalanması |
| P2 | HTTPS kapsamını daraltma ve güvenilir güncelleme doğrulaması | Genel cleartext izni ve uygulama içi imza/hash kontrolü eksikliği görüldü | M/L | Ağ ve dağıtım güveninin güçlendirilmesi |
| P2 | Sürüm ve depo belgelerini otomatik güncelleme | README 1.39'a yönlendiriyor; yayın 1.40 | S | Yanlış paket/sürüm seçiminin azaltılması |

**1. Kaynak seçimi doğrudan kullanıcı deneyimini etkiliyor.** `StreamListingPolicy` en az 5 seed, en az 1 GiB ve en az 1080p şartı uyguluyor. Seed bilgisi olmayan kaynaklar da bu filtrede eleniyor. Liste önce dosya boyutuna göre büyükten küçüğe sıralanıyor. Bu kurallar tasarım tercihi; her cihaz/bağlantı için uygun oldukları kanıtlanmış değil. Özellikle kısa bölümler ve düşük bant genişliğinde küçük, oynatılabilir kaynakları gizleyebilir.

Öneri: “Otomatik / Veri tasarrufu / Dengeli / En yüksek kalite” profilleri; çözünürlük, codec desteği, gerçek seçilen dosya boyutu, süre ve ölçülen hızla sıralama. Paket boyutu bölüm boyutu yerine kullanılamaz; bilinmeyen hız/boyut açıkça bilinmiyor kalmalı. Ölçüm yapılmadan seed sayısından hız garantisi üretilmemeli. Kaynak değişimi farklı kurgu/sürüm olasılığı nedeniyle kullanıcı onayıyla ve zaman konumu kontrol edilerek yapılmalı.

Kabul: Sentetik aynı-bölüm kaynaklarında uygun küçük kaynak görünür; 720p isteği sabit 1080p filtresine takılmaz; bilinmeyen seed sayısı tek başına kaynağı kaybettirmez; “En yüksek kalite” tercihinde kullanıcı büyük dosyayı yine seçebilir. Sürekli veri hızı gerekli ortalamanın altındaysa uygulama kesintisiz oynatma vaadi vermez.

Kanıt: [StreamListingPolicy.kt:9](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamListingPolicy.kt:9), aynı dosyada `beforeVerification`, `isVisible` ve `sortedForSourceListing`.

**2. Android yayınında R8 kapalı.** Gradle release tanımı varsayılan olarak kod/kaynak küçültmesini açıyor; ancak normal Android yayın workflowu `-PreleaseMinifyEnabled=false` geçiriyor. Bu komutla üretilen paketlerde bu optimizasyonlar devre dışı kalır. Son yayımlanan APK'nın küçülme oranı bu araştırmada ölçülmedi.

Öneri: R8 açık bir aday paket üretmek; JNI, QuickJS, serialization, medya decoder ve reflection girişlerini gerekli keep kurallarıyla doğrulamak. Profile üretmek için kullanılan ayrı benchmark varyantını optimize edilmiş son release varyantıyla karıştırmamak. Tüm bağımlılıkları topluca yükseltmek yerine ölçülmüş ve geri alınabilir adımlar kullanmak.

Kabul: Aynı sertifika/uygulama kimliğiyle yükseltme; eklenti çalıştırma, oynatıcı, torrent seçimi, Trakt ve arka plan indirmeleri R8 açık pakette geçer. APK boyutu ve açılış/bellek değerleri aynı kaynak ve cihazda önce/sonra raporlanır. Kazanç yüzdesi şimdiden vaat edilmez.

Kanıt: [androidApp/build.gradle.kts:124](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/androidApp/build.gradle.kts:124), [boatflix-android.yml:72](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/.github/workflows/boatflix-android.yml:72). Yöntem: [Android Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/overview).

**3. Private depo ile mevcut güncelleme yolu uyuşmuyor.** Updater GitHub Releases API'sine yalnız Accept/User-Agent başlıkları gönderiyor. 15 Ekim 2026 20:43 İstanbul saatinde kimliksiz `BOATFLIX/releases/latest` isteği 404 döndü; mevcut yetkili CLI sorgusu aynı endpointten kararlı 1.37'yi okudu. Tarayıcıda GitHub'a giriş yapmış olmak, uygulamanın HTTP isteğini yetkili yapmaz. Kod 404'ü “kanalda sürüm yok” olarak yorumluyor.

Öneri: Kaynak kodunu private tutarak ayrı bir paket dağıtım kanalı kurmak veya kullanıcıya ait yetkilendirmeyi desteklemek. APK/MSI içine ortak GitHub PAT/secret gömülmemeli. Paketlerin erişim politikası ayrıca seçilmeli; bu araştırma hiçbir depoyu açmayı önermiş/onaylamış sayılmaz. Erişim hatası, sürüm bulunmaması, bağlantı kesilmesi ve rate limit farklı kullanıcı mesajlarına ayrılmalı.

Kabul: GitHub oturumu olmayan temiz telefon/TV/Windows ortamında seçilen dağıtım politikasına uygun sürüm kontrolü ve indirme çalışır; uygulama sahibine ait ortak bir token pakette bulunmaz; yetkisiz kullanıcıya yalnız doğru erişim mesajı gösterilir.

Kanıt: [AppUpdaterRepository.kt:66](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/commonMain/kotlin/com/nuvio/app/features/updater/AppUpdaterRepository.kt:66), [AppUpdaterPlatform.desktop.kt:55](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/desktopMain/kotlin/com/nuvio/app/features/updater/AppUpdaterPlatform.desktop.kt:55). Referans: [GitHub Releases API](https://docs.github.com/en/rest/releases/releases#get-the-latest-release).

**4. 120 Hz tercihi var; fiziksel 120 FPS doğrulaması yok.** Android yenileme kontrolü zaten desteklenen aynı çözünürlükte 120 Hz'e kadar tercih yapıyor ve güç tasarrufunda 60 Hz sınırı uyguluyor. Kart çizim önbelleği, Windows arka plan resampling ve görünür ekranı izleyen lifecycle toplamaları da mevcut. Bunları yeniden eklemek yerine gerçek ana sayfa, arama, detay, kaynak ve İndirilenler geçişlerinin izini ölçmek gerekir.

`MOTION_VALIDATION_TR.md` emülatör/SwiftShader/debug ölçümlerinin 60/120 FPS hedefini doğrulamadığını açıkça söylüyor. Bu değerler Huawei MatePad veya fiziksel TV performansı olarak kullanılamaz. Uygulamaya özel Macrobenchmark/Baseline Profile modülü bulunamadı; bu, bağımlılıkların kendi profillerinin hiç olmadığı anlamına gelmez.

Öneri: Release'e yakın ayrı bir benchmark hedefi; soğuk/sıcak açılış, hazır katalogda kaydırma, kişi ekranı ve indirilenler güncellemesi için sabit kullanıcı yolculukları. Sistem izi, FrameTimingMetric, recomposition ve native/graphics bellek birlikte incelenmeli. Baseline/Startup Profile oluşturulmalı. Düşük RAM cihazda daha küçük görsel çözümü, daha az animasyon ve düşük görsel ön yükleme bütçesi uygulanmalı. `isLowRamDevice()` ve bellek baskısı kullanılmalı; tüm cihazlara sabit cache büyütülmemeli.

Kabul: Önce aynı fiziksel cihazda temel ölçüm; sonra p50/p95 kare aşımı, takılan kare oranı, açılış ve bellek karşılaştırması. 60 Hz arayüz için 16,67 ms, 120 Hz için 8,33 ms kare bütçesi hedeflenir; cihazlar için ayrı sonuç verilir. Film içeriğinin doğal 24/25/30 FPS değeri arayüz akıcılığıyla karıştırılmaz.

Kanıt: [UiRefreshRateController.kt:38](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/UiRefreshRateController.kt:38), [MOTION_VALIDATION_TR.md](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/MOTION_VALIDATION_TR.md), [NuvioApplication.kt:24](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/androidMain/kotlin/com/nuvio/app/NuvioApplication.kt:24). Rehberler: [Compose](https://developer.android.com/develop/ui/compose/performance/bestpractices), [Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview), [TV belleği](https://developer.android.com/training/tv/playback/memory).

**5. İndirme ve oynatma ortak kaynak bütçesi kullanmalı.** Android indirmelerinde her oturum kendi engine'ini oluşturuyor ve kullanıcının 2/5/10 GiB cache kapasitesini alıyor. Oynatma motoru ayrı. Ayrı oturum sahipliği, oynatıcı kapanınca indirmeyi bozmamak için değerli ve korunmalı. Ancak indirmeler arasında kilit dosya bazında; incelenen uygulama yolunda tüm oturumları kapsayan indirme sayısı, disk rezervasyonu ve oynatma önceliği bulunamadı. İşletim sistemi/native motor kendi sınırlarını uygulayabilir; uygulama düzeyinde toplam tüketim garantisi buradan çıkmaz.

Öneri: TV için örneğin bir aktif indirme ve kuyruk; oynatma sırasında arka plan işine daha küçük bütçe; boş alan ve kısmi dosyalar hesaba katılarak toplam disk sınırı. Yalnız uygulamanın sahipsiz geçici cache'i temizlenmeli. Tamamlanan veya duraklatılmış kullanıcı indirmeleri kendiliğinden silinmemeli. Düşük alan hatası anlaşılır gösterilmeli; cache kapasitesi RAM tamponuyla karıştırılmamalı.

Kabul: Birden fazla kuyruk işi ve aynı anda oynatma; pause/resume, süreç ölümü, yeniden başlatma, disk dolması ve ağ değişimi senaryoları. Toplam cache/disk kullanımı ayrılan bütçede kalır. Ayrı motor sahipliği ve kısmi dosyanın torrent/dosya/bölüm kimliği korunur.

Kanıt: [AndroidTorrentDownload.kt:41](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/androidMain/kotlin/com/nuvio/app/features/downloads/AndroidTorrentDownload.kt:41), [AndroidDownloadScheduler.kt:139](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/androidMain/kotlin/com/nuvio/app/features/downloads/AndroidDownloadScheduler.kt:139), [P2pStreaming.kt:22](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/commonMain/kotlin/com/nuvio/app/features/p2p/P2pStreaming.kt:22).

**6. Paket testi ile kaynak testi birbirini tamamlamalı.** Windows CI kaynak sınıflarıyla test çalıştırıyor; MSI yükseltmesinde UpgradeCode, kayıtlı tek uygulama ve test verisi korunumu kontrol ediliyor. Yerel inceleme paketlerinde ayrıca tam Gradle JAR eşitliği, bütün uygulama sınıflarının yüklenmesi ve doğrudan kurulacak JAR ile UI testleri yapıldı. Bu ek kontroller `build/local-review-*` altında ve normal yayın hattının zorunlu kapısı değil. Geçmiş uzun Windows dosya yolu kaynaklı eksik sınıf olayı bunun somut gerekçesi.

Öneri: Tam JAR girdilerinden paketleme, sınıf/kaynak eşitliği ve paket sınıf yükleme denetimini repo scriptine taşımak. Geçici runner'da gerçekten kurulan uygulamayı açıp detay/fragman, kaynak/indirme düğmesi, Trakt ve bölüm seçimi için smoke testi yapmak. Android'de son R8 açık ve imzalı APK'yı ayrıca doğrulamak. Mevcut controlled torrent fixture, yükseltme ve sertifika testlerini korumak.

Kabul: Kaynak testi geçip pakette sınıf eksikse yayın durur. “Test cache'ten geldi” ile “yeniden çalıştı” ayrımı raporda korunur. Bütün platformlar için stable iddiasında telefon/tablet ve TV/Google TV kapıları ayrı tamamlanır. Ana yayın şu anda `run_tv_qa: false` geçiriyor; ayrı TV workflowu var. Ön sürüm sınırları korunmalı.

Kanıt: [boatflix-windows.yml:79](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/.github/workflows/boatflix-windows.yml:79), [test-boatflix-msi-upgrade.ps1:36](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/.github/scripts/test-boatflix-msi-upgrade.ps1:36), [boatflix-release.yml:58](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/.github/workflows/boatflix-release.yml:58), yerel `build/local-review-episode-compact` kayıtları.

**7. Metadata cache'leri sınırlı ve eşzamanlılığa güvenli olmalı.** `TmdbMetadataService` kişi, sezon/bölüm, öneri ve kurum verilerini global mutable map'lerde saklıyor. İncelenen çoğu map'te kapasite/TTL/Mutex yok; backdrop cache'inde 256 sınırı ve Mutex zaten var. Bu durum uzun gezinmelerde bellek büyümesi ve eşzamanlı tekrarlı istek riski taşır; sahada OOM oluştuğu bu araştırmayla kanıtlanmadı.

Öneri: Boyutu sınırlı LRU/TTL, profil/dil bağımlı anahtarlar, aynı isteği bir kez çalıştıran paylaşım ve iptal güvenliği. Yavaş istekte önce mevcut cache gösterilip gerektiğinde arka planda yenilenebilir. Uygulama/eklenti zenginleştirmesinin aynı veriyi gereksiz tekrar çekip çekmediği HTTP sayımıyla ölçülmeli. Eklenti zaten `append_to_response` kullanıyor; bunu yokmuş gibi tekrar eklemek gerekmiyor. Kişi ayrıntısında kişi ve combined_credits isteği birleştirme adayıdır. 429 için bekleme/backoff ve hata ayrımı eklenmeli.

Ek doğrulanmış mantık sorunu: entity rail cache yalnız `items` saklıyor; cache okurken `hasMore = cached.isNotEmpty()` üretiyor. Son dolu sayfanın gerçek `hasMore=false` bilgisi geri dönüşte kaybolabilir. Tam sayfa sonucunu saklamak bu gereksiz sonraki sayfa isteğini önler.

Kabul: Yüzlerce farklı içeriğe gidip gelmede cache üst sınıra ulaşınca sabitlenir; aynı anahtara eşzamanlı istek bir kez yapılır; Türkçe/İngilizce ve profil değişimi doğru sonuç verir; son sayfaya dönüş yeni sayfa varmış gibi davranmaz. TMDB 429/çevrimdışı testleri yapılır.

Kanıt: [TmdbMetadataService.kt:37](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/commonMain/kotlin/com/nuvio/app/features/tmdb/TmdbMetadataService.kt:37), aynı dosyada 114, 255, 508 ve 592. Referanslar: [TMDB append](https://developer.themoviedb.org/docs/append-to-response), [TMDB hız sınırı](https://developer.themoviedb.org/docs/rate-limiting).

**8. Tampon yönetimi ağ ve cihazla birlikte ölçülmeli.** Android oynatıcı 30 saniyelik geri tampon ve 70 saniyelik azami ileri tampon tanımlıyor; başlangıç ve yeniden başlama için Media3 varsayılanları kullanılıyor. Bu katmanda sürdürülebilir kaynak hızı/film bitrate'ine göre özel başlangıç kararı görülmedi. Bu, torrent motorunda hiç read-ahead olmadığı anlamına gelmez. Native Android motoru AAR içinde; gerçek parça önceliği ve disk scheduler davranışı bu kaynak incelemesiyle doğrulanamaz.

Öneri: RAM içindeki decoder/player tamponuyla disk üzerindeki torrent tamponunu ayrı bütçelemek. Hazır oynatılabilir saniye, hızın dalgalanması, seek sonrası bekleme ve cihaz belleği üzerinden başlatma/rebuffer kararı. Ağ yetişmiyorsa küçük kaynağa geçiş veya önceden indirme önerisi. Libtorrent'in zaman öncelikli parça yaklaşımı referanstır; BOATFLIX native motorunun bunu zaten uygulayıp uygulamadığı kontrollü peer testiyle ölçülmelidir.

Kabul: Kontrollü hız/dalgalanma, yavaş kritik parça, seek ve peer kaybı senaryoları; ilk görüntü süresi, 30 dakikadaki bekleme süresi ve bellek karşılaştırması. 60 GB/2 saat yaklaşık 67 Mbps, 100 GB/2 saat yaklaşık 111 Mbps ortalama gerektirir (ondalık GB, ek protokol yükü hariç). Sürekli yetersiz bağlantıyı büyütülmüş tamponla çözülmüş saymamak gerekir.

Kanıt: [PlayerEngine.android.kt:391](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/PlayerEngine.android.kt:391). Referans: [Libtorrent streaming](https://www.libtorrent.org/streaming.html), [Android TV bellek rehberi](https://developer.android.com/training/tv/playback/memory).

**9. Kaynak araması zaten üç sağlayıcıya paralel gidiyor.** BOAT eklentisi `Promise.allSettled` ile Torrentio/TorrentsDB/ThePirateBay+ çağrılarını birlikte çalıştırıyor, hazır sonuçları `__emit_streams` ile erken gönderiyor, zaman aşımı ve tekrar eleme uyguluyor. Metadata için beş dakika/64 kayıt sınırı da var. Sınırsız yeni arama motorları eklemek yerine bu akışın darboğazları ölçülmeli.

Öneri: Sağlayıcı başına ilk sonuç/toplam süre, hata türü ve kısa süreli başarısızlık beklemesi. Sağlıklı sağlayıcıdan gelen sonuç beklemeden gösterilmeye devam etmeli. “Sonuç yok”, “sağlayıcı yanıt vermedi” ve “bilgi doğrulanıyor” ayrılmalı. Başarısızlığı boş sonuç diye uzun süre saklamamak; değişen config için kontrollü yenileme eklemek. BOAT-Source → BOAT dağıtımında kaynak commit'i, eklenti sürümü ve dosya hash'i eşleşmeli.

Kabul: Bir sağlayıcı beş saniye takıldığında hızlı sağlayıcının kartı beklemez; yavaş sağlayıcıya sonsuz tekrar yapılmaz; iptal edilmiş eski arama yeni bölüme sonuç yazmaz. Mevcut arama debounce/iptal ve kişi aramasının requestId koruması korunur.

Kanıt: [boat-interactive.js:138](C:/Users/BoB-Opr-01/Documents/cloudstream/BOAT-Interactive-Source/src/boat-interactive.js:138), aynı dosyada 12, 63, 95 ve 148; [SearchScreen.kt:173](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchScreen.kt:173).

**10. Repo korumaları yayın akışını sadeleştirebilir.** İncelenen workflowlarda PR tetikleyicisi yok; main API sorgusunda `protected=false`. CI'da kapsamlı seçilmiş test listeleri var ama yeni testler bu listelere eklenmezse otomatik kapsanmayabilir. Gradle build/configuration cache zaten açık; normal workflowlar bazı uyumluluk gerekçeleriyle configuration cache'i kapatıyor. Dolayısıyla “cache açalım” tek başına yeni öneri değildir.

Öneri: PR'da hızlı ortak birim testleri ve derleme; ayrı platform entegrasyon işleri; gecelik veya yayın öncesi daha geniş matris. Doğru testlerin zorunlu hale getirilmesi, workflow tekrarlarının ortak parçalara alınması ve test listesinin sahipliğinin belirlenmesi. Gradle dependency verification, yerel AAR/native bileşenler için sürüm/hash/lisans envanteri, SBOM ve Actions sürümlerini doğrulanmış commit SHA'larına sabitleme. Yayın işi dışındaki token izinlerini daraltma. Ayrı kaynak ve paket provenansını mevcut manifestin üstüne ekleme. Bu araştırmada CVE taraması yapılmadı.

Kabul: Yeni eklenen ilgili test PR'da otomatik koşar; bağımlılık hash'i değişince işlem durur; native decoder/engine sürümleri hangi pakete girdiğiyle izlenir; yalnız yetkili yayın işi Release yazabilir. Mevcut APK imza, SHA-256 ve veri koruyan yükseltme kontrolleri kaldırılmaz.

Kanıt: [.github/workflows/boatflix-windows.yml](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/.github/workflows/boatflix-windows.yml), [gradle.properties](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/gradle.properties), `composeApp/libs`, 15 Ekim main/visibility API sorguları. Rehberler: [Gradle dependency verification](https://docs.gradle.org/current/userguide/dependency_verification.html), [GitHub Actions güvenliği](https://docs.github.com/en/actions/reference/security/secure-use), [artifact provenansı](https://docs.github.com/en/actions/how-tos/secure-your-work/use-artifact-attestations/use-artifact-attestations).

**11. Ağ ve paket güvenini dar kapsamda iyileştirme.** Android Network Security Config bütün alan adları için cleartext trafiğe izin veriyor. Torrent motorunun localhost HTTP yolu korunmalı; hesap, metadata ve güncelleme gibi güvenilen dış hizmetler için HTTPS politikası ayrı olmalı. Kullanıcının eklediği meşru LAN/HTTP kaynaklarını genel bir kapatmayla bozmamak gerekir.

Windows updater indirme sonunda Content-Length karşılaştırıyor; incelenen indirme/kurulum yolunda beklenen SHA-256 veya yayıncı imzası kontrolü yok. Android kurulum yöneticisinin mevcut uygulamaya yükseltmede imza kontrolü vardır; bu uygulama içi manifest/hash kontrolünün yerine geçen bir Windows koruması değildir. Release'te SHA256SUMS bulunması uygulamanın bunu kendiliğinden doğruladığı anlamına gelmez.

Öneri: HTTPS ve kapsamlı alan politikası; doğrulanmış manifest/hash, paket kimliği/sürümü, APK imzası ve mümkün olduğunda güvenilir MSI yayıncı imzası. Windows kod imzalama sertifikasının mevcut olmadığı önceki konuşmada bildirildi; burada varmış gibi kabul edilmez. Hash dosyasının aynı kanaldan gelmesi tek başına yayıncı kimliğini kanıtlamaz; imzalı manifest veya doğrulanabilir provenans ayrıca tasarlanmalı. Eklenti indirme ve güncelleme için de sürüm/hash kaydı tutulmalı. URL/token/path içerebilen hata metinleri, mevcut query temizliğini koruyarak gözden geçirilmeli.

Kabul: Bozuk/yanlış sürümlü paket kurulumdan önce reddedilir; eski imzalı APK veriyi koruyarak yükselir; localhost torrent çalışır; hesap ve güncelleme isteklerinde düz HTTP kabul edilmez. Bunlar sertleştirme önerileridir; bu araştırma bir uzaktan kod çalıştırma veya token sızıntısı olayı kanıtlamadı.

Kanıt: [network_security_config.xml:3](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/androidMain/res/xml/network_security_config.xml:3), [AppUpdaterPlatform.desktop.kt:86](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/composeApp/src/desktopMain/kotlin/com/nuvio/app/features/updater/AppUpdaterPlatform.desktop.kt:86). Referans: [Android Network Security Config](https://developer.android.com/privacy-and-security/security-config).

**12. Belgeler ve teşhis ekranı kullanıcı yükünü azaltabilir.** README halen 1.39 indirmelerine yönlendiriyor; güncel ön sürüm 1.40. Kararlı 1.37 bilgisinin kendisi doğru. Yeni yayınlarda sürüm, dosya mimarisi, desteklenen/test edilen platform ve eklenti sürümü tek manifestten üretilmeli. Kullanıcıya Nuvio/BOATFLIX, BOAT-Source/BOAT ve preview/stable ayrımı açık gösterilmeli.

Ürün önerisi: Ayarlarda kolay okunur “Oynatma kontrolü” ekranı: cihaz/codec desteği, gerçek kaynak hızı, hazır görüntü süresi, boş alan, etkin indirme sayısı ve somut öneri. Aktif torrent katılımcılarına gereksiz test yapılmamalı; başka torrentleri ölçmek ağ bağlantısı oluşturur. Kullanıcı isterse özel bilgi temizlenmiş teşhis paketi üretilebilir; otomatik paylaşım yapılmamalı. TV için kumandada odak geri dönüşü, okunur altyazı, sonraki bölüm ve düşük alan mesajları ürün geliştirme adaylarıdır; bu alanların hepsinde hata bulunduğu iddia edilmez.

Kanıt: [README.md:10](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/README.md:10), [CONTRIBUTING.md](C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree/CONTRIBUTING.md), güncel Release API kayıtları.

Önerilen uygulama sırası dört küçük turdur. **İlk tur:** uygun kaynak sıralaması, private güncelleme akışı için karar, R8 açık adayın doğrulanması ve README tutarlılığı. **İkinci tur:** release performans tabanı, Baseline Profile, sınırlı metadata cache'i ve düşük RAM profili. **Üçüncü tur:** ortak indirme/disk bütçesi, kontrollü peer ile tampon ölçümü ve oynatma kontrolü ekranı. **Dördüncü tur:** PR/yayın kapıları, bütünlük/provenans ve BOAT dağıtım otomasyonu. Her tur önce yerel önizleme ve kullanıcı denemesiyle tamamlanmalı; onaylanan kapsam daha sonra GitHub'a gönderilmeli.

Başarı yalnız “daha hızlı görünüyor” diye değerlendirilmemeli. Aynı cihaz/ağ/içerik sınıfında ilk kaynak süresi, ilk görüntü süresi, bekleme oranı, kare aşımı, en yüksek RAM/graphics kullanımı, toplam disk alanı, APK boyutu ve yükseltmede veri korunumundan oluşan küçük bir önce/sonra tablosu tutulmalı. Fiziksel MatePad ve TV erişimi halen yok; emülatör fonksiyon testi bu cihazlarda stable performans kabulü yerine geçirilmemeli.
