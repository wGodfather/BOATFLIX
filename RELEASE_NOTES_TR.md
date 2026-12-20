# BOATFLIX 1.48 — Bulunamayan kaynaklar, daha isabetli kaynak seçimi, arama ve akıcı açılış

## Kaynak bulma
- Sezon paketlerindeki bölümler artık bulunur: dosya adında dizinin adı yoksa (ör. `S01E03.mkv`) klasör adına bakılır.
- Kesme işaretli ve "&" / "and" içeren adlar eşleşir (ör. "Schindler's List" ile `Schindlers.List`).
- Tek dosyada iki-dört bölüm içeren kaynaklar (`S01E01E02`, `S01E01-02`) ve bölümleri baştan sona numaralanan anime dosyaları (ör. `Dizi - 137`) kabul edilir.
- Torrent kaynaklarında süre denetimi gevşetildi: uzatılmış sürümler ve çift bölümler artık elenmez; süresi okunamayan torrent yalnızca bu yüzden reddedilmez.
- "Yine de göster", süre sınırına takılan veya dosya adı eşleşmeyen torrentleri de listeler (doğrulanmamış olarak).
- En küçük dosya boyutu sınırı dizi bölümlerinde dörtte bir uygulanır (varsayılan 1 GB yerine 256 MB); filmlerde değişmedi.
- Önceki izlemeden kalan sağlayıcı filtresi boş çıkarsa ve başka sağlayıcılarda kaynak varsa liste kendiliğinden "Tümü"ne döner.
- Yanıt vermeyen eklentiler kaynak ekranında adlarıyla ve "Tekrar dene" ile gösterilir.
- Açılışta listesi yüklenemeyen eklenti iki kez daha denenir; kaynak ekranı, listesi hâlâ yüklenen eklentiyi 5 saniyeye kadar bekler.

## Kaynak seçimi
- Kalite etiketleri daha doğru okunur: "1080p.UHD.BluRay" artık 4K sayılmaz, "DTS-HD" içindeki "HD" 720p sayılmaz.
- Sinema kaydı (CAM, TS, TC, SCR) kaynaklar listenin en sonuna gider.
- 10'dan az seed'i olan (veya seed sayısı bilinmeyen) bir torrent, sağlıklı ve bir alt çözünürlükteki kaynağın önüne geçmez.
- Aynı çözünürlükte, yaklaşık 60 Mbit/s üstündeki dosyalar bu sınırın altındakilerin arkasına sıralanır.
- Oynatıcı içindeki kaynak paneli ve sonraki bölümün otomatik oynatılması, kaynak listesiyle aynı sırayı kullanır.
- Otomatik oynatmanın seçtiği kaynak hiç başlamazsa sıradaki kaynak kendiliğinden denenir (en fazla iki kaynak daha). Elle seçtiğiniz kaynakta bu yapılmaz.

## Arama, ayrıntılar ve kitaplık
- Arama satırlarında "Tümünü gör": ilk 20 sonuçla sınırlı kalınmaz.
- Aramaya yıl ("dune 2021"), IMDb numarası (`tt1160419`), IMDb veya TMDB bağlantısı yazılabilir. Adında yıl geçen yapımlar ("Blade Runner 2049") da bulunur.
- Türkçe adı veya özeti olmayan yapımlar özgün adıyla ve İngilizce özetiyle gösterilir; adı boş olduğu için listelerden düşen yapımlar artık görünür.
- Bir sezonun bilgisi alınamazsa dizi sayfası yine açılır; alınamayan sezon bir kez daha denenir.
- Bir arama isteği başarısız olduğunda "sonuç yok" yerine hata ve "Tekrar dene" gösterilir.
- Kitaplıkta başlığa göre arama alanı.
- Ayrıntı sayfasında "Nerede izlenir": yapımın Türkiye'de hangi abonelik ve kiralama hizmetlerinde bulunduğu (kaynak: JustWatch).

## Oynatıcı ve altyazı
- Altyazı dilini hiç ayarlamadıysanız artık cihazın dili kullanılır: ses o dilde değilse altyazı kendiliğinden açılır. Daha önce yaptığınız seçim ("Yok" dahil) değişmez.
- Android: UTF-8 olmayan eski Türkçe altyazı dosyalarında (windows-1254) ş, ğ, ı, İ harfleri doğru görünür.
- Bilgisayar: hata ekranındaki "Tekrar dene" artık oturumun başladığı yere değil, kaldığınız yere döner.

## Açılış
- Açılış animasyonu artık ses aygıtını beklemez; ilk karede başlar. Önceki sürümlerde aygıt açılana kadar 1,5 saniyeye varan bir bekleme olabiliyordu.
- Animasyon çizilen karelere göre ilerler; yavaş bir karede ileri atlamaz.
- Amblem görseli ve ses arka planda hazırlanır.

## Giriş ekranı
- Bu sürümde hesap sunucusu tanımlı değildir; e-posta ile giriş hiçbir pakette çalışmıyordu ve yanıltıcı bir bağlantı hatası gösteriyordu. Artık açık bir mesaj gösterilir ve TV ile giriş düğmesi gizlenir. "Hesapsız devam et" her zamanki gibi çalışır.
- Boş e-posta veya kısa şifreyle "Giriş yap"a basıldığında artık bir uyarı çıkar.

## Bilinen sınırlar
- Not: Bu sürümdeki değişiklikler otomatik testlerle doğrulandı; çalışan uygulamada ve gerçek cihazlarda (Windows, Linux, macOS, Android, TV) denenmedi.
- Not: Ses aygıtı yarım saniyeden geç hazır olursa açılış animasyonu sessiz oynar.
- Not: Eski altyazı dosyalarının karakter düzeltmesi yalnızca Android'dedir.
- Not: "Nerede izlenir" yalnızca Türkiye verisini gösterir.
- Not: Trakt bağlantısı Ayarlar bölümünden yapılır; giriş ekranında yer almaz.
- Not: Uygulama içindeki güncelleme denetimi hâlâ yeni sürümleri bulamıyor; yeni paketleri sürüm sayfasından indirip kurun.
- Not: Linux paketleri bu sürüme sonradan eklenir; eklendiklerinde kurulum tablosuna da eklenecektir.

## Kurulum — hangi dosyayı indirmeliyim?

| Cihazınız | İndireceğiniz dosya |
|---|---|
| Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.48.msi` |
| Güncel Android telefon ve tablet | `BOATFLIX-Android-arm64-v8a-1.48.apk` |
| Android TV / Google TV, ya da hangisini seçeceğinizden emin değilseniz | `BOATFLIX-Android-universal-1.48.apk` (her Android cihazda çalışır, dosyası daha büyüktür) |
| Eski 32 bit telefon ve tabletler, çoğu TV kutusu | `BOATFLIX-Android-armeabi-v7a-1.48.apk` |
| Intel/AMD işlemcili Android cihazlar ve emülatörler | `BOATFLIX-Android-x86_64-1.48.apk` (32 bit olanlar için `x86`) |

`x86` ve `x86_64` dosyaları universal değildir; normal telefon ve tabletlere kurulmaz. Seçtiğiniz dosya kurulmazsa `universal` olanı deneyin.

Windows'ta MSI dosyasını uygulama kapalıyken, Android'de APK dosyasını mevcut uygulamanın üzerine kurun. Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.

Listedeki diğer dosyalar (`SHA256SUMS.txt`, imza, rapor, lisans) doğrulama içindir; indirmeniz gerekmez.
