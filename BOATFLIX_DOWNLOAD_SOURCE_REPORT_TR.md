# BOATFLIX — Reacher sezon paketi ve indirme görünümü

14 Ekim 2026. Çalışma BOATFLIX uygulamasının izole checkout'unda yapıldı. BOAT/BOAT-Source sağlayıcılarına ve Nuvio/VPN checkout'larına değişiklik yapılmadı.

## Reacher örneğinin kesin sonucu

Bu örnekte bütün sezon kaydedilmemiş. İndirilen dosya S03E06 — **Smoke on the Water / Sudaki Duman**. Yaklaşık 9,7 GB, seçilen bölüm dosyasının boyutu.

Kullanıcının mevcut indirme kaydı, torrent seçim işareti ve tamamlanan dosyanın başlığı salt okunur incelendi. Bölüm yeniden indirilmedi; mevcut dosya ve kullanıcı verileri değiştirilmedi.

| Kanıt | Değer |
|---|---|
| Bölüm kimliği | Reacher, sezon 3, bölüm 6 |
| Sağlayıcının dosya adı | `Reacher.S03E06.MULTI.2160p.WEB-DL.HDR.H265-AOC.mkv` |
| Sağlayıcı indeksi / TorrServer dosya kimliği | 6 (sıfır tabanlı) / 7 (bir tabanlı) |
| Kayıt ve tamamlanan dosya boyutu | 10.412.708.141 bayt |
| Dosyanın iç başlığı | `Smoke on the Water` |
| Dosya süresi | 2.898,208 saniye = 48 dakika 18 saniye |
| Ana görüntü | HEVC, 3840×1920 |
| Ses / altyazı parçaları | 24 ses, 32 altyazı |

Uygulamadaki GB etiketi 1024 tabanlı hesaplanıyor: bu dosya yaklaşık 9,697 GiB; ondalık gösterimde yaklaşık 10,413 GB. Eski kitaplık gösterimi aşağı yuvarlayarak 9,6 yazıyordu. Yeni ortak biçimlendirici en yakın onda bire yuvarlar.

`Reacher.S03...` başlığı torrent paketinin/sürümünün adıdır. Başlıktaki sezon ifadesi veya yanındaki boyut, tek başına bütün sezonun indirildiğini kanıtlamaz. Bu kaynakta 9,7 GB görünen boyut gerçekten seçilen 4K bölüm dosyasına aittir. Farklı, daha küçük bir kaynak seçilmedikçe aynı dosya 1,5 GB'a dönüşmez. Ses/altyazı parçaları da bu dosyanın içinde aktarılır; uygulama indirme sırasında yeniden kodlama veya ses parçası ayıklama yapmaz.

## Oynatma ve indirme nasıl seçiyor?

- Ortak `TorrentFileSelection.kt`, sezon/bölüm kimliğini dosya adına eşleştirir. Çelişen eski `fileIdx`/dosya adı ipuçları doğru bölümün önüne geçmez. Güvenilir eşleşme bulunmayan çok dosyalı paketler hata verir.
- Windows oynatma ve indirme aynı seçimi kullanır. TorrServer'a `/stream?...&index=<seçilen dosya>&play` adresi gönderilir. İndirme bu HTTP dosyasının baytlarını tek hedef dosyaya yazar. Sezon klasörünün tamamını arşiv olarak kaydetmez. İzlemede dosya yerel HTTP rota üzerinden tamponlanır; başlamak için bütün bölümün indirilmesini bekleme koşulu yoktur.
- Android oynatma ve bağımsız indirme oturumu `prepareEpisodeAwareStream` üzerinden seçilen dosyaya rota oluşturur. Paket içindeki seçilen dosya boyutu, HTTP yanıtı ve tamamlanan dosya boyutuyla karşılaştırılır.
- Paket içindeki seçilen dosya örneğin 1,5 GB ise hedef indirme o dosyadır; paket toplamı 9,7 GB olsa da hedef dosya toplamı 1,5 GB olmalıdır. Torrent metadata'sı, önbellek ve dosya sınırlarını paylaşan parçalar ek trafik oluşturabilir; ağ trafiği ile kaydedilen dosya baytları aynı ölçü değildir.
- Android'de kullanılan `lib-nuvio-engine-android-0.1.2.aar` sürümünün yayımlanmış motor kaynağı, diğer dosyalara `dont_download`, seçilen dosyaya indirme önceliği verir. Bu destekleyici kaynak, fiziksel ağ yakalamasının yerine geçmez. [Motorun v0.1.2 dosya öncelikleri](https://github.com/NuvioMedia/nuvio-engine/blob/v0.1.2/src/torrent/libtorrent_backend.cpp).

Bir sezon tek büyük video dosyasına birleştirilmişse uygulama onun içinden otomatik bölüm kesemez. Birden çok bölümü açıkça içeren dosyalar bölüm/zaman bilgisi olmadan güvenilir seçilemez. Böyle bir kaynağı ayrı bölüm dosyaları içeren paketle değiştirmek veya ayrıca chapter/zaman seçimi geliştirmek gerekir. Bu sınırlama, incelenen Reacher dosyasında görülmedi.

## Bulunan arayüz hatası ve yapılan düzeltme

Kaynak listesindeki `existingDownload` yalnız içerik/sezon/bölüm üzerinden bulunuyordu. Aynı durum bütün `StreamCard` satırlarına verilince her satır aynı indirme çarkını gösteriyordu. Alt kaynakların ayrıca indirilmesine neden olan bir kuyruk mekanizması bulunmadı; yanlış olan gösterimdi.

1. İndirmeye eklenti + torrent hash + dosya indeksi/adı üzerinden kalıcı kaynak kimliği eklendi. Hazırlık durumu da seçilen kaynağa bağlandı. Kaynak başlığı veya eş sayısı değişse de doğru eşleşme korunur. Eski kayıtlar kendi kaynak/dosya alanlarıyla eşleştirilir; bütün bölüm kaynaklarına yayılmaz.
2. Yalnız seçilen satırda büyük, yüzdeli ilerleme halkası gösterilir. Diğer satırlar normal indirme simgesini korur. Aynı içerik zaten indirilirken başka kaynak düğmesi mevcut dosyayı değiştirmez. Halka üzerindeki dokunma oynatmayı başlatmaz.
3. Hız, bu hedef dosyaya yazılan bayt farkından ölçülür. Kalan süre kalan bayt/hız üzerinden tahmin edilir. İlk örnek, yeniden başlatma, duraklama, bilinmeyen boyut veya bayat hız için uydurma ETA üretilmez. Eski hız diskten geri yüklenmez.
4. Kitaplık → İndirilenler'e durum özeti, büyük ilerleme halkası, alınan/toplam/kalan bayt, hız, kalan süre, kaynak/sürüm, eklenti, gerçek seçilen torrent dosyası, hedef dosya adı ve varsa ayrı paket toplamı eklendi. Duraklat/devam et/yeniden dene/oynat/sil kontrolleri korunur. Ayrıntılar genişletilebilir; dizi grupları toplam dosya boyutunu da gösterir.
5. Windows ve Android yeni indirmelerde gerçek seçilmiş dosya bilgisini motordan saklar. Paket toplamı ilerleme paydası olarak kullanılmaz. Windows'a da seçilen dosyadan farklı boyuttaki yanıtı reddeden kontrol eklendi; her iki platformda fazla/eksik baytla başarılı tamamlanma engellenir.

Oynatıcıdaki torrent genel sayaçlarının dosya boyutundan ayrı yorumlanması gerekir; bunlar aynı hash altında başka oturum/önbellek verilerini de kapsayabilir. Bu rapor mevcut Reacher dosyasının seçimini ve indirme arayüzünü doğrular; bütün kaynaklar için tam ağ trafiği ölçümü yapıldığı iddia edilmez.

## İlk yerel doğrulama (1.38 temelindeki geliştirme)

Hedefli 29 kontrol geçti; başarısızlık veya atlama yok:

- Kaynak kimliği, eski kayıtlar, hız/ETA, kaynak düğmeleri, torrent dosya seçimi ve Android transferi: 26 host testi.
- Gerçek Android emülatöründe telefon ve tablet: 2 arayüz kontrolü. İlerleme, hız, kaynak ayrıntıları ve duraklat düğmesinin doğrudan tıklanması doğrulandı. Son ekran görüntüleri incelendi; özet kartının kontrastı düzeltildi.
- Üretilmiş küçük torrent paketi: 1 yerel native entegrasyon kontrolü. E08/E09 oynatma ve indirme farklı beklenen SHA-256 değerleriyle eşleşti; seçilen dosya adı ve dosya toplamı paket toplamından ayrı korundu.
- Windows kaynak derlemesi başarılı. Android debug uygulama ve instrumentation paketi başarıyla oluşturuldu. Yeni Windows MSI / imzalı dağıtım APK'sı yayımlanmadı.

Ham kayıtlar `build/local-android-qa/download-details-validation-final.log`, `download-details-visual-fix-build.log`, `download-details-final/` altında korunuyor. Bunlar sentetik dosyalarla işlev kontrolüdür; fiziksel cihaz FPS veya yeni bir stable Release doğrulaması değildir. Geliştirme 1.38 temelindeki BOATFLIX kaynağındadır; yayımlanmış 1.38 paketleri değiştirilmemiştir. Kullanıcının günlük Windows uygulamasına yeni MSI kurulmadı.


## 1.39 paket teslimi

Bu ilk yerel incelemenin ardından 1.39 / 139 paketleri oluşturuldu. Windows, telefon, tablet, Android TV ve Google TV için son 282 kontrol ve 1.38 yükseltme sonuçları [yayın doğrulama raporunda](BOATFLIX_DOWNLOAD_RELEASE_VALIDATION_TR.md) kayıtlıdır. Yayımlanmış 1.38 dosyaları korunur; yeni özellikler 1.39 paketlerinde bulunur.
