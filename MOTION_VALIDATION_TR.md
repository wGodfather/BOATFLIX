# BOATFLIX 1.38 — açılış ve akıcılık doğrulaması

14 Ekim 2026. Uygulama deposu wGodfather/BOATFLIX private; eklenti depolarına bu geliştirmede değişiklik yapılmadı.

## Uygulama ve performans

2400 ms yerel siyah-altın BOATFLIX vektör açılışı, atlama ve azaltılmış hareket akışı eklendi. Uygulama aynı anda yüklenir; başlangıç görünürlüğü rememberSaveable ile korunur. Metin ölçümü, gradient ve yelken yolları boyuta bağlı önbellektedir; animasyon ilerlemesi yalnız draw/layer'da okunur.

Windows'un yüksek kaliteli bitmap resampling işlemi daha önce DrawScope.onDraw içinden senkron scalePixels çağırıyordu. Şimdi iki paralel background worker kullanır; ana çizim orijinal resimle devam eder, hazır sonuç draw invalidation gönderir. Önceki ölçü için bekleyen işler iptal edilir. Skiko varsayılan vsync ve kullanıcı renderer tercihleri korunur; yapay FPS property veya kalıcı sistem değişikliği eklenmedi.

Kart sheen efekti her çizimde outline/path/gradient oluşturuyordu. drawWithCache bu hazırlığı boyut/density/style değişikliklerine bağlar. Bu değişim görüntüyü sadeleştirmeden tekrar eden CPU/GC işini azaltır.

Android aynı fiziksel çözünürlükte desteklenen <=120 Hz pencere tercihini kullanır. Güç tasarrufunda <=60 Hz; pause/destroy'da eski tercih geri alınır. Çözünürlük veya global yenileme ayarı değiştirilmez; sistem desteklemediği moda zorlanmaz.

## Kontroller

Üretim kaynağı `780e344`; Windows ve Android paketleri aynı kaynaktan gelir. Final cihaz testi `832fcd6` yalnız test/rapor değişiklikleriyle aynı üretim kodunu kullanır.

- [Windows](https://github.com/wGodfather/BOATFLIX/actions/runs/38488137472): başarılı, 136 test; sıfır hata/başarısızlık/atlama. Intro otomatik bitiş ve atlama, animasyon sırasında üst ekranın yeniden oluşmaması, 24 redraw boyunca aynı kart outline'ının kullanılması ve resize'da yenilenmesi doğrulandı. Gerçek renderer PNG'si incelendi. 1.37 → 1.38 MSI yükseltmesi aynı UpgradeCode, tek uygulama ve korunan test verisiyle geçti.
- [Android derleme](https://github.com/wGodfather/BOATFLIX/actions/runs/38488139993): başarılı. 115 host testi ve mobil entegrasyon geçti; beş imzalı APK üretildi. Kimlik `com.wgodfather.boatflix`, kod138/sürüm1.38, hash ve sertifika doğrulaması yapıldı.
- [Final telefon/tablet/TV](https://github.com/wGodfather/BOATFLIX/actions/runs/38490206933): dört iş başarılı. Telefon7, tablet4, AndroidTV5 ve GoogleTV5 = 21 kontrol; sıfır hata/başarısızlık/atlama. Kişi kartı kimliği, intro/bitiş/skip, kitaplık, doğru farklı bölüm oynatma/indirme ve TV kumanda/launcher kontrolleri geçti. İmzalı APK iki TV hedefinde açıldı. Telefon 1.37 → 1.38 yükseltmesi aynı sertifika/UID/test verisini korudu.

İlk derlemedeki cache merkez hesabı, test API importları ve manuel test clock mount adımları düzeltildi. Görsel QA sonrasında metin shader'ı yerel koordinatlara taşındı, amblem net yelkenli olarak çizildi. Önceki kaynak/paketler final olarak yayımlanmadı.

### Normal Android pencere saati ölçümü

Compose test saatinden bağımsız ActivityScenario/Choreographer ile 120 kartlık sentetik listede kaydırma ölçüldü. FrameMetrics arka plan handler'ından toplandı, 700ms ısınmadan sonra kayıt alındı. Bütün emülatörlerin ekranı yaklaşık60Hz, GPU `swiftshader_indirect`, CI kaynakları sınırlı ve paket debug instrumentation'dır. Tam içerik sayfası veya Huawei donanımı benchmark'ı değildir.

| Hedef | Örnek | Toplam p50 ms | Toplam p95 ms | Çizim p50 ms | Swap p50 ms |
|---|---:|---:|---:|---:|---:|
| Telefon | 199 | 22.86 | 33.44 | 0.75 | 12.03 |
| Tablet | 43 | 553.50 | 661.81 | 6.12 | 137.82 |
| Android TV | 68 | 185.33 | 252.42 | 3.47 | 44.20 |
| Google TV | 85 | 136.63 | 185.45 | 2.35 | 36.76 |

**60/120 FPS hedefi bu ölçümlerle doğrulanmadı.** Örnekler 16.67ms/8.33ms bütçelerini aşıyor. Fiziksel MatePad bulunmadığından bu sonuçlar kullanıcı cihazına genellenemez; optimizasyonun orada sabit FPS sağladığı iddia edilmez. Kaynak incelemesi ve contract testleri tekrarlanan geometri hazırlığının ve Windows çizim thread'indeki resampling'in azaltıldığını doğrular; fiziksel FPS artışını tek başına kanıtlamaz.

Önceki Compose sanal test saatli tablet ölçümü (p50=218.87ms) ayrı klasörde korundu; bu veri normal-clock raporuyla FPS karşılaştırması için kullanılmadı. Ham final faz süreleri Release manifestine eklenir.

Bu nedenle **1.38 ön sürüm** olarak yayımlanır, son kararlı/latest yayın1.37 kalır. Kullanıcının MatePad 11.5 üzerinde denemesi ve gerçek akıcılık geri bildirimi olmadan performans hedefi tamamlandı sayılmaz.

FrameMetrics.TOTAL_DURATION kayıtları gerçek emülatör penceresindeki render maliyetidir; bütün uygulama gezinmesinin fiziksel cihaz FPS ölçümü değildir. Desktop cache contract testi tekrarlanan draw sırasında geometri hazırlığının tekrar etmediğini ve resize'da tekrarlandığını doğrular. FPS bütçeleri 60 Hz için 16.67 ms, 120 Hz için 8.33 ms; yalnız bunların altında örnek görmek her cihazda sabit FPS garantisi vermez.

Fiziksel test cihazı yok. Kullanıcının günlük PC'sine kurulum/ağ/güç/ekran değişikliği yapılmadı. İmzalı APK, MSI, hash ve kaynak kimlikleri Release manifestinde tutulur. 1.37 → 1.38 güncellemesinde veriler ve uygulama kimlikleri doğrulandı.

Kaynaklar: [Compose performans rehberi](https://developer.android.com/develop/ui/compose/performance/bestpractices), [pencere yenileme tercihi](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#preferredRefreshRate), [Skiko özellikleri](https://github.com/JetBrains/skiko/blob/master/skiko/src/jvmMain/kotlin/org/jetbrains/skiko/SkikoProperties.kt).
