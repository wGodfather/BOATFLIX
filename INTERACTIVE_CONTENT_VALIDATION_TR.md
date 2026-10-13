# BOATFLIX 1.37 / BOAT 1.11.0 doğrulaması

Kontroller 13 Ekim, yayın hazırlığı 14 Ekim 2026. Uygulama: `wGodfather/BOATFLIX` (private); eklenti geliştirme:
`wGodfather/BOAT-Source` (private); eklenti dağıtımı: `wGodfather/BOAT` (public).
Başlangıç uygulama kaynağı 1.36 `730aaae`; test edilen son uygulama kaynağı
`853be312ddfa1702cef672d7beed055f562e9958`. Eklenti kaynağı `62df7cd`,
dağıtım kaynağı `f8acc6a`. Sürüm 1.37, Android kodu 137; eklenti 1.11.0.

## Değişiklik

TMDB katalog aktarımında yalnız isim olarak taşınan oyunculara gerçek kimlik,
fotoğraf ve rol eklendi; yaratıcı ekip ayrı kartlarda gösterilir. İsimleri aynı
olan farklı kişiler ayrı kimliklerini korur. Kişi kartı mevcut biyografi ve
film/dizi filmografisi ekranını açar; bu açık kullanıcı isteği otomatik
zenginleştirme tercihi kapalıyken de çalışır. Yeni varsayılan zenginleştirme
açıktır; önceden açıkça kaydedilmiş kapalı tercih ve kişisel anahtar korunur.
Anahtar yoksa BOAT'ın mevcut açık TMDB yapılandırması kullanılır.

TMDB logosu, varsa başlık görseli olarak kullanılır; hata/yokluk halinde düz
başlık gösterilir. Sezon posterleri ayrı kartlara taşınır, bölüm görselleri
korunur. Hızlı içerik geçişinde önceki isteğin sonucu yeni sayfayı değiştiremez.

İçerik kaynak ekranı ve oynatıcı kaynak paneli yalnız torrent gösterir. HTTP/HLS
kaynakları pahalı liste doğrulamasına girmez. Eklenti üç torrent sağlayıcısını
paralel çalıştırır, hazır grupları QuickJS köprüsünden hemen iletir. Başarısız
veya bekleyen sağlayıcı diğer sonuçları silmez. Her sağlayıcının HTTP/JSON
beklemesi 5 saniyeyle sınırlıdır; bilinen IMDb kimliğinde gereksiz TMDB/Wikidata
sorguları yapılmaz. Orijinal torrent dosya indeksi/adı/boyutu korunur.
Mevcut bölüm seçimi, kalite/seed/boyut kontrolleri, indirme ve kullanıcı veri
konumları korunur. VPN kodu eklenmedi. Kullanıcının bilgisayarına paket kurulmadı.

## Sonuçlar

- BOAT Node/VM: 8 test; 0 hata/başarısızlık/atlama. Erken sonuç, zaman aşımı,
  tekrarlar, doğru dosya kimliği, sezon 0, yalnız torrent ve zengin metadata.
- Canlı, yalnız okunur Suits metadata kontrolü geçti: IMDb `tt1632701` gerçek
  TMDB `37680` kaydına çözüldü. 672 oyuncu, 547 fotoğraf/kimlik kaydı, 59
  yaratıcı ekip kaydı ve özel bölümler dahil 10 farklı sezon posteri alındı.
  İlk oyuncunun biyografisi, 23 film ve 10 dizi kredisi bulundu. Fotoğraf,
  logo ve iki farklı sezon posteri HTTP 200 döndü. Bu sayılar yayının kalıcı
  garantisi değildir; TMDB güncel verileridir. Biyografi metni rapora alınmadı.
- [Windows CI](https://github.com/wGodfather/BOATFLIX/actions/runs/38440288120): başarılı.
  134 test; 0 hata/başarısızlık/atlama. Gerçek BOAT dosyası QuickJS motorunda
  loopback fixture ile çalıştı; bekleyen sağlayıcıdan önce hazır torrentleri
  verdi. Native E08/E09 akış ve eşzamanlı indirme farklı SHA-256 değerlerini
  doğruladı. 1.36 → 1.37 MSI yükseltmesinde UpgradeCode, tek kayıtlı uygulama
  ve test veri sentinel'ı korundu.
- [Android derleme/host CI](https://github.com/wGodfather/BOATFLIX/actions/runs/38440296538): 115 host testi geçti; 0 hata/başarısızlık/atlama. Beş imzalı APK üretildi; paket kimliği `com.wgodfather.boatflix`, sürüm 1.37/kod 137 ve yerel hash eşleşmesi doğrulandı. Genel iş başarısızdır: runner diski emülatör userdata alanını oluşturmaya yetmedi (uygulama testi başlamadı).
- [Temiz telefon/tablet/TV CI](https://github.com/wGodfather/BOATFLIX/actions/runs/38447537423): dört iş başarılı. Telefon 5, tablet 2, Android TV 3 ve Google TV 3 kontrol; toplam 13, sıfır hata/başarısızlık/atlama. Oyuncu ve yönetmen tıklamaları doğru TMDB kimliğini/rolünü açtı. TV kumanda ve launcher kontrolleri ile iki farklı bölümün native oynatma/indirme testi geçti. İmzalı son APK iki TV hedefinde başarıyla açıldı. Telefonun 1.36 → 1.37 yükseltmesinde sertifika, paket UID'si ve test verileri korundu.
  İlk çalışmalarda yalnız CI disk alanı ve test modülünün eksik Compose bağımlılıkları giderildi. Son cihaz testi kaynağı `30b1cd9567de2ebf280d93d1d34bc1c3cacd072a`; uygulama üretim kaynakları paketlerin `853be31` kaynağıyla aynıdır. Hazır imzalı APKlar ayrı makinelerde kullanıldı; arayüz/native testleri debug instrumentation ile çalıştı.

Fiziksel telefon/tablet/TV bulunmadığından cihaz iddiası emülatörlerle sınırlıdır.
Peer, ağ ve gerçek içerik kullanılabilirliği her kaynağa göre değişir. Sezon
paketi testleri küçük sentetik dosyalar kullanır; gerçek dizi indirilmez.
Paket hash'leri `SHA256SUMS.txt`, kaynak/paket kimlikleri `RELEASE_MANIFEST.json`
ile aynı yayında yer alır. BOATFLIX reposu private kalır.

## Güncelleme

BOATFLIX 1.37'yi yükleyin ve uygulamadaki BOAT eklenti deposunu yenileyin;
eklenti sürümü 1.11.0 olmalıdır. Eklenti otomatik yenileme aralığı altı saattir.
Adres: `https://raw.githubusercontent.com/wGodfather/BOAT/main/manifest.json`.
