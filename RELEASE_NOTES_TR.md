# BOATFLIX 1.37 — İnteraktif içerik ve torrent kaynakları

- Oyuncu ve yönetmen kartlarına TMDB fotoğrafı, rolü ve kişi kimliği gelir. Kartlar biyografi ve film/dizi filmografisini açar; filmografideki bir içeriğe geçilebilir.
- Aynı isimdeki farklı kişiler kimlikleriyle ayrılır. Otomatik zenginleştirme tercihi korunur; kişi kartına yapılan açık tıklama profil bilgilerini isteyebilir.
- İçerik başlığı, varsa TMDB'deki orijinal logo görseliyle gösterilir. Görsel yoksa veya yüklenemezse okunabilir başlık kullanılır.
- Sezonların ayrı kapakları sezon kartlarında gösterilir. Bölüm küçük resimleri korunur.
- “Diğer kaynaklar” kaldırıldı. İçerik kaynak ekranında ve oynatıcıdaki kaynak panelinde yalnız torrent kaynakları gösterilir.
- BOAT 1.11.0 Torrentio, TorrentsDB ve ThePirateBay+ isteklerini paralel çalıştırır; hazır sonuçları diğer sağlayıcıları beklemeden iletir. Bilinen IMDb kimliğinde ek TMDB/Wikidata kimlik sorguları ve HLS servis çağrıları yapılmaz.
- Doğru sezon/bölüm dosyası seçimi, indirme kimliği, mevcut kaynak kontrolleri ve kullanıcı verilerinin konumu korunur. Bu güncelleme VPN eklemez.

## Kurulum

| Cihaz | Dosya |
|---|---|
| Windows x64 | `BOATFLIX-Windows-x64-1.37.msi` |
| Android telefon / tablet | `BOATFLIX-Android-universal-1.37.apk` |
| Android TV / Google TV | `BOATFLIX-Android-universal-1.37.apk` |

Android için `arm64-v8a`, `armeabi-v7a`, `x86` ve `x86_64` paketleri de bulunur.
Güncellemeden sonra uygulamada **BOAT eklenti deposunu yenileyin**; eklenti sürümü **1.11.0** olmalıdır.
Eklenti adresi: `https://raw.githubusercontent.com/wGodfather/BOAT/main/manifest.json`.

`QA_REPORT.md` doğrulama sonuçlarını, `RELEASE_MANIFEST.json` kaynak ve paket kimliklerini, `SHA256SUMS.txt` dosya bütünlüğünü içerir.
Kaynak bulunma/oynatma süresi sağlayıcı ve peer durumuna da bağlıdır. Biyografi/görseller TMDB'de mevcut oldukları ölçüde gösterilir.
Fiziksel telefon/TV testleri yapılmadı; cihaz arayüzü kontrolleri emülatörlerde çalıştırıldı.
NuvioDesktop tabanlıdır; GPL-3.0 ve üst proje atıfları korunur.
