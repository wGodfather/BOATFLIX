# BOATFLIX 1.39 indirme güncellemesi — yayın doğrulaması

Yeni sürüm kaynağa özel indirme halkası, hız/kalan süre ve ayrıntılı Kitaplık → İndirilenler ekranını içerir.

Uygulama kaynak commiti: `4f4596713bd6e0672c2e80d6855b4e06f7ec9bea`. Sonraki CI düzeltmesi `42b7691`, yalnız rapor toplama ve testlerin ayrılmasını değiştirir; uygulama kaynakları, yapılandırma ve sürüm dosyaları aynı kalmıştır. Windows MSI sürümü 1.39.0, Android versionName 1.39 / versionCode 139.

## Son doğrulama sonuçları

Toplam 282 kontrol geçti: sıfır hata, başarısızlık ve atlama.

| Kapsam | Kontrol |
|---|---:|
| Windows kaynak, saklama, indirme ve native torrent paket seçimi | 141 |
| Android host: kaynak kimliği, hız/ETA, eski kayıtlar, transfer ve düğmeler | 121 |
| Android telefon emülatörü | 7 |
| Android tablet emülatörü | 3 |
| Android TV emülatörü: kumanda/arayüz ve native paket seçimi | 5 |
| Google TV emülatörü: kumanda/arayüz ve native paket seçimi | 5 |

- Windows 1.38 → 1.39: aynı UpgradeCode, tek kayıtlı kurulum, uygulamanın veri klasöründeki kontrol dosyası korundu. MSI boyut/sağlama değeri ve ProductName/ProductVersion ayrıca yerelde okundu.
- Android 1.38 → 1.39: aynı imza, paket UID'si ve veri kontrol dosyası korundu. Beş APK'nın sağlama değerleri, paket adı, versionCode/versionName ve ortak imza sertifikası doğrulandı; sertifika 1.38 ile aynı.
- Telefon/tablet/TV'de yeni indirme ayrıntıları ve doğrudan duraklat düğmesi kontrol edildi. Üretilmiş E08/E09 dosyaları için oynatma ve indirme farklı beklenen SHA-256 değerleriyle eşleşti. Windows'ta seçilmiş dosya adı, indeks, dosya toplamı ve daha büyük paket toplamı da doğrulandı.
- Android TV ve Google TV'de imzalı 1.39 APK'sının gerçek LEANBACK launcher'ı açıldı; kumanda ve çökme kontrolleri geçti.

[Windows derleme, test ve MSI yükseltmesi](https://github.com/wGodfather/BOATFLIX/actions/runs/38566861059)

[Android derleme, imza, telefon/tablet ve yükseltme kontrolleri](https://github.com/wGodfather/BOATFLIX/actions/runs/38566865734)

[Bağımsız son Android TV / Google TV kontrolleri](https://github.com/wGodfather/BOATFLIX/actions/runs/38572821042)

Android ana koşusunun genel sonucu **failure** olarak kaldı: derleme/imza, 121 host testi, 7 telefon testi, 3 tablet testi ve yükseltme geçti; tablet ekranlarını alma komutu emülatör kapandıktan sonra çalıştığı için `device offline` hatası verdi. Bu raporlama yerleşimi düzeltildi. Daha önce geçen uygulama testleri başarısız sayılmadı veya tekrar edilmiş gibi gösterilmedi; atlanan TV kontrolleri aynı uygulama kodu ve aynı imzalı APK'larla ayrı koşuda tamamlandı.

## Paketler ve kapsam

Windows x64 MSI ve beş imzalı Android APK (universal, arm64-v8a, armeabi-v7a, x86, x86_64) hazırlandı. Kaynak commit'i, paket SHA-256 değerleri ve test sayıları `RELEASE_MANIFEST.json` / `SHA256SUMS.txt` içinde bulunur. BOAT eklentisi 1.11.0 değişmedi; VPN eklenmedi.

Bu yayın ön sürümdür. 1.38'deki açılış/çizim değişiklikleri korunur; fiziksel MatePad 11.5 üzerinde 60/120 FPS doğrulanmadı. Bu çalışma yeni FPS ölçümü yapmadı. Fiziksel telefon/TV testi yoktur; son kararlı sürüm 1.37 kalır. Kullanıcının günlük Windows uygulamasına otomatik MSI kurulmadı ve kullanıcı indirmeleri QA için tekrar indirilmedi. Test medyası ve indirme verisi üretildi; gerçek Reacher dosyası yalnız önceki salt okunur incelemede kullanıldı.
