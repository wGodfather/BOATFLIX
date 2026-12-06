# BOATFLIX 1.47 — Kaynak seçimi, indirme sırası, uyku zamanlayıcı ve şifreli anahtarlar

## Oynatma ve kaynaklar
- Oynatma hatası ekranında artık "Geri dön"ün yanında "Tekrar dene" ve "Başka kaynak dene" düğmeleri var. İkisi de kaldığınız yeri korur: oynatma başlamışsa geldiği yerden, hiç başlamamışsa devam edeceği yerden sürer. Bu düğmeler bilgisayardaki oynatıcıda da vardır.
- Windows'ta oynatılamayan bir dosya artık sonsuza kadar yükleniyor görünmez; oynatma hatası ekranı açılır.
- Kaynaklar tek bir düzene göre sıralanır; kaynak listesi ve otomatik oynatma aynı sırayı kullanır: önce torrentler, sonra çözünürlük, seed durumu, tercih ettiğiniz dil ve tahmini kalite.
- Kaynak eleme sınırları artık ayarlardan değiştirilebilir (Kaynak seçimi bölümü): en düşük çözünürlük, en küçük dosya boyutu ve en az seed sayısı. Varsayılanlar önceki sürümdekiyle aynıdır. İsterseniz torrent olmayan (doğrudan ve debrid) kaynakları da listeletebilir (varsayılan kapalı) ve otomatik oynatmanın belirli bir boyuttan büyük dosyaları atlamasını sağlayabilirsiniz.
- Bir yapımın bütün kaynakları bu sınırlara takıldığında liste artık boş görünmez: kaç kaynağın neden elendiği yazılır ve "Yine de göster" ile çözünürlük, boyut veya seed sınırına takılan kaynaklar o istek için listelenir. Otomatik oynatma bu kaynakları kullanmaz.
- Sonraki bölümün otomatik oynatılmasında da aynı eleme kuralları uygulanır.
- Torrent oynarken diğer eşlere gönderim için bir ayar eklendi (varsayılan açık). Bilgisayarda bu ayar daha önce hiç kapatılamıyordu.
- Bilgisayarda son doğrulanan üç torrent üç dakika boyunca hazır tutulur; aynı kaynağa geri döndüğünüzde torrent baştan eklenmez.
- Android'de torrent motoru oynatıcı kapandıktan sonra üç dakika açık kalır; hemen başka bir bölüm başlatırsanız motor yeniden kurulmaz. Uygulamadan tamamen çıkınca motor hemen kapanır.

## Oynatıcı
- Uyku zamanlayıcı: oynatıcıdaki düğmeyle Kapalı, 15, 30, 45, 60 dakika ve "bölüm sonu" arasında geçiş yapabilirsiniz.
- Seçtiğiniz oynatma hızı oturum boyunca korunur (sonraki bölüm, kaynak değiştirme, tekrar deneme). Hız seçeneklerine 0,5x ve 0,75x eklendi.
- TV kumandasında veya bilgisayarda sol/sağ tuşu basılı tutulduğunda ileri/geri sarma adımı 10 saniyeden 20 ve 30 saniyeye çıkar. Kumandanın ileri sar, geri sar, oynat, duraklat ve durdur tuşları da artık çalışır.
- "Ayrıntılı istatistikler" katmanı açılıp kapatılabilir: oynatıcının bildirdiği arabellek, atlanan kare ve torrent bilgilerini gösterir.
- Android: oynatıcı artık sesi diğer uygulamalarla düzgün paylaşır; telefon çaldığında veya başka bir uygulama ses çaldığında üst üste ses gelmez. Kulaklık çıkarıldığında oynatma duraklar, sesi hoparlörden vermeye devam etmez.
- Bilgisayar: "Harici oynatıcıda aç" artık tarayıcıyı değil, bilgisayarda kurulu bir oynatıcıyı (VLC, mpv, MPC-HC, MPC-BE veya PotPlayer) açar. Hiçbiri yoksa sistemin varsayılan uygulaması kullanılır.

## İndirmeler
- Türkçe karakterli yapım adları indirme dosya adlarında artık korunur; yalnızca dosya sisteminin kabul etmediği karakterler çıkarılır.
- Yalnızca bilgisayarda: İndirme sırası. Aynı anda en fazla belirli sayıda indirme çalışır (varsayılan 2, 1–4 arası seçilebilir); diğerleri görünen bir sırada bekler ve sıra uygulama yeniden açıldığında korunur.
- Yalnızca bilgisayarda: "Sezonu indir". Birden çok bölüm içeren bir torrentten, sezonun kalan bölümleri tek seferde sıraya eklenebilir.
- Yalnızca bilgisayarda: İndirme klasörü seçilebilir. Yeni seçilen klasör yalnızca yeni indirmeler için geçerlidir; mevcut indirmeler yerinde kalır.
- Yalnızca bilgisayarda: Uygulama kapatıldığı için yarıda kalan indirmeler bir sonraki açılışta kendiliğinden devam eder (duraklattıklarınız duraklatılmış kalır). Üç dakika boyunca hiç veri gelmeyen bir indirme açık bir mesajla durdurulur ve artan aralıklarla yeniden denenir.

## Ana sayfa, arama ve kitaplık
- Ana sayfada her katalog, yüklenir yüklenmez gösterilir; ilk ekran artık en yavaş kataloğu beklemez.
- Uygulama açılırken bir önceki oturumda yüklenen satırlar hemen gösterilir, kataloglar arkada yenilenir.
- Kitaplık ekranının üst kısmından açılan yeni "Takvim" sayfası, takip ettiğiniz ve izlemekte olduğunuz dizilerin son 7 günde yayınlanan ve önümüzdeki 30 günde yayınlanacak bölümlerini günlere göre listeler.
- Arama geçmişine artık yazarken her duraklama değil, yalnızca sonuç açtığınız veya arama tuşuna bastığınız aramalar kaydedilir.
- Ayarlar içinde arama, Türkçe karakterler olmadan yazılan kelimeleri de bulur (ör. "altyazi", "izleme").

## TV
- Android TV / Google TV: "İzlemeye devam et" listenizdeki en son on yapım, TV'nin ana ekranındaki sistem "Watch Next" (sıradakiler) satırında gösterilir. Satırdaki bir yapımı seçmek onu doğrudan BOATFLIX'te açar.

## Hesaplar ve eşitleme
- İzleme ilerlemesi, izlendi işaretleri ve silmeler o an hesap sunucusuna ulaşamazsa kaybolmaz; bir sonraki başarılı eşitlemede yeniden gönderilir. Sildiğiniz bir kayıt bir sonraki eşitlemede geri gelmez.
- Trakt, Simkl veya MDBList kaynakken kaldırdığınız bir izlendi kaydı, servis silmeyi onaylayana kadar gizli kalır ve silme yeniden denenir.
- Trakt oturumu reddedildiğinde uygulama oturumu bir kez yenilemeyi dener; olmazsa hesabın yeniden bağlanması gerektiğini gösterir. Yalnızca bağlantı sorunu varsa oturum korunur. Trakt'ın istek sınırına takılınca kısa bir süre beklenip yeniden denenir.

## Ayarlar ve güvenlik
- Windows ve Android: Debrid, TMDB ve MDBList anahtarları cihazda şifreli saklanır (Trakt oturumu gibi). Windows'ta Simkl ve MDBList oturumları da şifrelenir. Mevcut anahtarlarınız ilk kullanımda kendiliğinden dönüştürülür; yeniden girmeniz gerekmez.
- Ayarları yedekle / geri yükle: Bu profilin ayarlarını bir dosyaya kaydedip daha sonra geri yükleyebilirsiniz. Yedeğe hesaplar, anahtarlar, izleme geçmişi ve kitaplık dahil edilmez. Geri yüklemeden önce dosyanın tamamı denetlenir; sorunlu bir dosyada hiçbir ayar değişmez.
- Android: Mobil veride veya ölçümlü bir Wi-Fi ağında diğer eşlere gönderim kapalı tutulur ve torrent başlamadan önce, uygulama her açıldığında bir kez onay istenir. İkisi de ayarlardan kapatılabilir.
- Uygulama kayıtlarından magnet bağlantıları, adres ayrıntıları, IP adresleri ve kullanıcı klasörünüzün yolu çıkarılır.
- Yalnızca bilgisayarda: Gelişmiş ayarlardaki "Tanılamayı dışa aktar" uygulama kayıtlarını, destek için paylaşabileceğiniz bir zip dosyası olarak kaydeder.
- Giriş ekranındaki şifreyi göster/gizle düğmesi ve PIN ekranındaki silme tuşu artık ekran okuyucular tarafından okunur.

## Kararlılık
- Açılan yapım ayrıntıları artık sınırsız değil, en son açılan 40 yapım kadar bellekte tutulur; uzun oturumlarda bellek kullanımı azalır.
- Android'de bellek azaldığında görsel önbelleği boşaltılır. Uygulamanın neden kapandığı (bellek yetersizliği, yanıt vermeme, çökme) kaydedilir; tanılama açıksa beklenmeyen kapanışlar hata raporuna eklenir.

## Bilinen sınırlar
- Not: Bu güncellemeden sonra eski bir sürüme geri dönerseniz debrid, TMDB ve MDBList anahtarlarınızı (Windows'ta Simkl ve MDBList oturumlarını da) yeniden girmeniz gerekir; eski sürümler şifrelenmiş değerleri okuyamaz. Linux'ta anahtarlar şifrelenmez.
- Not: Bilgisayardaki "Ayrıntılı istatistikler" katmanında çözünürlük ve video/ses kodeki henüz gösterilmez.
- Not: İndirme sırası, sezon indirme, indirme klasörü ve yarım kalan indirmelerin kendiliğinden devam etmesi yalnızca bilgisayar sürümünde vardır; Android'de indirmeler önceki gibi başlar.
- Not: Android'deki ses paylaşımı ve kulaklık değişiklikleri ile Android TV / Google TV'deki "Watch Next" satırı gerçek bir cihazda denenmedi.
- Not: Windows'ta oynatılamayan dosya için hata ekranının açılması gerçek bir oynatmada denenmedi.
- Not: Uygulama içindeki güncelleme denetimi hâlâ yeni sürümleri bulamıyor; yeni paketleri sürüm sayfasından indirip kurun.
- Not: Linux paketleri bu sürüme sonradan eklenir; eklendiklerinde kurulum tablosuna da eklenecektir.

## Kurulum — hangi dosyayı indirmeliyim?

| Cihazınız | İndireceğiniz dosya |
|---|---|
| Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.47.msi` |
| Güncel Android telefon ve tablet | `BOATFLIX-Android-arm64-v8a-1.47.apk` |
| Android TV / Google TV, ya da hangisini seçeceğinizden emin değilseniz | `BOATFLIX-Android-universal-1.47.apk` (her Android cihazda çalışır, dosyası daha büyüktür) |
| Eski 32 bit telefon ve tabletler, çoğu TV kutusu | `BOATFLIX-Android-armeabi-v7a-1.47.apk` |
| Intel/AMD işlemcili Android cihazlar ve emülatörler | `BOATFLIX-Android-x86_64-1.47.apk` (32 bit olanlar için `x86`) |

`x86` ve `x86_64` dosyaları universal değildir; normal telefon ve tabletlere kurulmaz. Seçtiğiniz dosya kurulmazsa `universal` olanı deneyin.

Windows'ta MSI dosyasını uygulama kapalıyken, Android'de APK dosyasını mevcut uygulamanın üzerine kurun. Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.

Listedeki diğer dosyalar (`SHA256SUMS.txt`, imza, rapor, lisans) doğrulama içindir; indirmeniz gerekmez.
