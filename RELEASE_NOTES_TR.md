# BOATFLIX 1.42 — Android TV / Google TV kumanda desteği (ön sürüm)

## Kumanda ile kullanım
- Uygulama artık Android TV ve Google TV kumandasıyla baştan sona kullanılabilir. Seçili öğe beyaz çerçeve ve hafif büyütmeyle belirgin şekilde gösterilir; üst menüde seçili sekme de çerçevelenir.
- Tablet/TV düzeninde sekmeler iki kez görünüyordu; görünmeyen ikinci sekme çubuğu kaldırıldı.
- Üst menüden aşağı basınca odak sayfanın içeriğine geçer. Ana sayfada, ayrıntı sayfasında, kataloglarda, kişi ve koleksiyon sayfalarında geri düğmesinden içeriğe inilemeyen hata düzeltildi. Gizli sekmeler artık odak alamaz.
- Ana sayfadaki büyük tanıtım alanında Tamam ayrıntıları açar, sol/sağ tuşları sonraki ve önceki içeriğe geçer.
- Ayrıntı sayfası Oynat düğmesi seçili olarak açılır; kaynak listesi ilk kaynak seçili açılır. Pencereler, alt menüler ve ayar alt sayfaları açıldığında ilk düğme seçilidir, böylece ilk Tamam tuşu çalışır.
- Metin alanları (giriş, arama, eklenti adresi, API anahtarları) kumandayı kilitlemez: alan seçilince klavye açılmaz, Tamam ile yazmaya başlanır, yukarı/aşağı ile alandan çıkılır.
- Sürükleyerek sıralanan listelere (ana sayfa katalogları, ayrıntı bölümleri, koleksiyonlar) TV'de yukarı/aşağı düğmeleri eklendi. Kart içindeki indirme ve duraklatma düğmelerine kumandayla ulaşılabilir.

## Oynatıcı
- Kontroller gizliyken Tamam veya yukarı/aşağı kontrolleri gösterir; sol/sağ 10 saniye geri/ileri sarar. Geri tuşu önce kontrolleri gizler, ikinci basışta oynatıcıdan çıkar.
- İlerleme çubuğu yukarı/aşağı tuşlarını artık yutmaz. Altyazı, ses, kaynak ve bölüm menüleri açıldığında ilk seçenek seçilidir. Kumandanın oynat/duraklat tuşları oynatma durumunu doğru günceller. TV'de kilit düğmesi gizlendi.
- Not: Oynatıcı içi kumanda davranışı emülatörde uçtan uca denenmedi; ilk geri bildiriminiz bu yüzden önemli.

## Kurulum
Windows: `BOATFLIX-Windows-x64-1.42.msi` dosyasını uygulama kapalıyken mevcut kurulumun üzerine kurun.

Android telefon/tablet ve Android TV/Google TV: `BOATFLIX-Android-universal-1.42.apk` dosyasını mevcut uygulamanın üzerine kurun; modern cihazlar için `arm64-v8a` seçeneği de vardır.

Ayarlar, kitaplık ve indirme kayıtları korunur. Telefon, tablet ve Windows davranışı değişmedi.
