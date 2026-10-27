# BOATFLIX 1.41 — Daha güçlü torrent akışı, dil bilgisi ve indirme düzeltmeleri (ön sürüm)

## Torrent akışı
- **Windows:** TorrServer artık uygulamanın yazdığı ayarlarla başlar. Ayarlardaki "Torrent önbellek boyutu" (2/5/10 GB) Windows'ta da geçerlidir ve disk önbelleği olarak kullanılır; "Kalıcı önbellek yok" seçeneğinde 256 MB bellek önbelleği kullanılır (önceden sabit 64 MB idi). Torrent başına eş bağlantı sınırı 25'ten 100'e çıkarıldı. Önbelleği temizle artık disk önbelleğini de siler.
- **Android / Android TV / Google TV:** motorun bellek içi parça önbelleği 64 MB'tan 256 MB'a çıkarıldı (düşük bellekli cihazlarda 128 MB). Oynatıcının ileri tamponu 70 saniyeden 120 saniyeye çıkarıldı (düşük bellekli cihazlarda 70 saniye kalır). Varsayılan torrent profili "Hızlı" oldu; daha önce profil seçtiyseniz seçiminiz korunur.
- Kaynak kartlarındaki "👤" sayısı indeksleyicinin bildirdiği seed sayısıdır, bağlanan eş sayısı değildir. Gerçek değerler oynatıcı istatistik katmanında görünür.
- Windows'ta `%APPDATA%\BOATFLIX\logs\playback.log` ve `torrserver.log` dosyaları oynatma donmalarının nedenini (ağ mı, çözücü mü) ayırt etmek için tutulur.

## Kaynaklar ve dosya ayrıntıları
- Bölüm kaynak kartları sadeleştirildi: bölüm, torrent adı, kısa özet ve sağlayıcı satırı (seed/dil). Dosya ayrıntıları istek üzerine yüklenir.
- Dosya ayrıntılarında ses ve altyazı dilleri gösterilir. Windows'ta gerçek akış dilleri okunur; diğer platformlarda ve okunamayan kaynaklarda sürüm adından çıkarım yapılır ve "(başlıktan)" notu eklenir.
- Tek sağlayıcı sonuç verdiğinde sağlayıcı filtre sekmeleri gizlenir.

## İndirmeler
- İndirme paneli yeniden tasarlandı: halka, tek satır hız, kısaltılmış kalan süre, duraklat/iptal düğmeleri.
- Duraklat/devam ettir düzeltildi: önceki sürümde duraklatma anında etkili olmuyor, devam ettirince ikinci bir yazıcı açılıyor ve ilerleme sıfırda kalıyordu.
- Doğrulama sırasında yetkilendirme başlıkları ffprobe komut satırına verilmez.

## Eklenti ve anahtarlar
- Uygulama TMDB anahtarını kendi içinde taşır; eklenti ve public BOAT deposu anahtar içermez. Eklenti deposunu yeniledikten sonra B.O.A.T 1.12.1 kullanılır. Bu sürümden önceki uygulamalar, public eklenti yapılandırmasından anahtar okuyamayacağı için TMDB kataloglarını kaybedebilir; 1.41'e güncelleyin.
- Güncelleme denetimi kaynağa erişilemediğinde artık "güncelsiniz" yerine açık bir hata gösterir.

## Diğer
- Türkçe arayüzde sabit kodlanmış hata metinleri kaynak dizesine taşındı; kaçış hatası nedeniyle görünen fazla ters eğik çizgiler kaldırıldı.
- İndirme kayıtları, Trakt yorum sayfalaması ve animasyonlu kart döngüsündeki eşzamanlılık hataları düzeltildi.

## Kurulum
Windows: `BOATFLIX-Windows-x64-1.41.msi` dosyasını uygulama kapalıyken mevcut kurulumun üzerine kurun.

Android telefon/tablet ve Android TV/Google TV: `BOATFLIX-Android-universal-1.41.apk` dosyasını mevcut uygulamanın üzerine kurun; modern cihazlar için `arm64-v8a` seçeneği de vardır.

Ayarlar, kitaplık ve indirme kayıtları korunur. Güncellemeden sonra BOAT eklenti deposunu yenileyin.
