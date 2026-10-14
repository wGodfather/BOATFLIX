# BOATFLIX 1.38 — Marka açılışı ve akıcılık (deneme sürümü)

- BOATFLIX yazısı siyah-altın bir açılış animasyonuyla belirir: ince yelken çizgileri, altın ışık geçişi ve yumuşak kapanış. Açılış 2,4 saniyedir; dokunma, Enter/Space/Escape, TV merkez tuşu veya geri ile atlanabilir.
- Açılış sırasında uygulama arka planda yüklenir. Ekran geçişlerinde tekrar oynatılmaz. Sistem animasyonları kapalıysa kısa, sabit marka görünümü kullanılır.
- Windows'ta kapakların yüksek kaliteli yeniden boyutlandırması çizim thread'inden sınırlı arka plan işlerine taşındı. İlk kare orijinal resmi gösterir; yüksek kaliteli sonuç hazır olduğunda çizim yenilenir.
- Kartların ışık/derinlik efektleri aynı şekil ve gradient'i her karede yeniden hazırlamaz. Boyut, yoğunluk veya stil değişince önbellek yenilenir. Açılış ilerlemesi de ekran ağacını her karede yeniden oluşturmaz.
- Android'de mevcut çözünürlükte desteklenen en yüksek 120 Hz'e kadar yenileme tercih edilir. Güç tasarrufunda üst sınır 60 Hz olur; arka plana geçerken önceki pencere tercihi geri alınır. İşletim sistemi ve donanım son kararı verir; kalıcı ekran ayarı değiştirilmez.
- TMDB oyuncu/yönetmen profilleri, logo/sezon kapakları, torrent araması, doğru bölüm seçimi ve indirmeler korunur. Kullanıcı verilerinin yeri, Android imzası ve Windows yükseltme kimliği aynıdır.

**Bu bir ön sürümdür.** İşlev ve yükseltme kontrolleri geçti; yazılım GPU kullanan emülatörlerde 60/120 FPS bütçeleri karşılanmadı. Fiziksel MatePad 11.5 üzerinde sabit FPS doğrulanmadı. Son kararlı yayın 1.37 olarak kalır.

## Kurulum

Windows x64: `BOATFLIX-Windows-x64-1.38.msi`.
Android telefon/tablet ve Android TV/Google TV: `BOATFLIX-Android-universal-1.38.apk`.
Mimariye özel `arm64-v8a`, `armeabi-v7a`, `x86` ve `x86_64` APK'ları da bulunur.

Bu sürüm BOAT eklentisine yeni bir değişiklik getirmez; 1.11.0 güncel sürümdür.
`QA_REPORT.md`, `RELEASE_MANIFEST.json`, `SHA256SUMS.txt` ve lisans dosyası yayına dahildir.
60/120 FPS her cihazda garanti edilmez: ekran yenilemesi, GPU/CPU, renderer ve güç koşulları sonucu etkiler. Fiziksel telefon/TV bulunmadığından arayüz ve kare süresi kontrolleri emülatörlerde yapılır; ölçüm kapsamı QA raporunda açıklanır.
