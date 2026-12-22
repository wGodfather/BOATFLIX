# BOATFLIX 1.49 — Siyah ekran çözümü, çalışan güncelleme, tam yedek ve daha güvenli eklentiler

## Oynatıcı
- Android: cihazın çözemediği görüntüde (ör. 10 bit HEVC) siyah ekran kalmaz. Oynatıcı ayarı "Otomatik" ise video kendiliğinden yazılımla çözülmeye geçer. ExoPlayer elle seçilmişse görüntünün açılamadığı açıkça yazılır.
- Kaynak listesi, bu cihazda zorlanacak kaynakları gösterir ("Bu cihazda yazılımla oynatılır", "Bu cihazda takılabilir") ve takılma olasılığı yüksek olanları geriye alır.
- Hiç başlamayan torrentte sonsuza kadar beklenmez: durum yazılır, "Başka kaynak dene" ve "Beklemeye devam et" seçenekleri çıkar.
- Harici oynatıcı torrentlerle de çalışır (oynatıcının uygulamadan ayrı açıldığı cihazlarda). Hazırlanamazsa nedeni yazılır.
- Film ortasında bağlantı koparsa film "bitti" sayılmaz: hata yazılır ve kaldığınız yer korunur. Android'de yedek oynatıcı baştan değil, görüntünün durduğu yerden devam eder.
- İzleme bitince torrentin geçici dosyaları cihazda bırakılmaz.

## Güncelleme ve pencere (Windows)
- Uygulama içi güncelleme artık yeni sürümü bulur. Kurulum başarısız olursa bir sonraki açılışta nedeni söylenir.
- Uygulama ikinci kez açılırsa yeni bir pencere başlamaz, açık olan öne gelir. Böylece iki pencere birbirinin kayıtlarını ezmez.

## İndirme, yedek ve hesap
- Android: duraklatılan indirme kaldığı yerden devam eder.
- Yedek dosyası artık ayarların yanında kitaplığı, izleme geçmişini, "İzlemeye devam et" listesini, koleksiyonları, eklenti ve plugin adreslerini de taşır. Geri yükleme bu listelere ekleme yapar, buradakileri silmez.
- Hesapsız kullanımda "Çıkış yap" artık "Verileri sil ve çık" adını taşır, neyin silineceğini yazar ve onay ister.
- Silinen bir profilin verileri, aynı sıraya açılan yeni profile geçmez.
- Android: uygulama kayıtları (günlük) dışa aktarılabilir; adresler ve kişisel bilgiler gizlenir, hiçbir şey kendiliğinden gönderilmez.

## Eklentiler
- BOAT eklentisi artık hem Eklentiler hem Pluginler bölümünde hazır gelir. Kaldırırsanız geri eklenmez.

## Güvenlik
- Bir internet sayfasındaki bağlantı artık sormadan eklenti kuramaz; önce adres gösterilir ve onayınız istenir.
- Eklentilerin verdiği görsel, video, altyazı ve dış bağlantı adresleri yalnızca internete çıkabilir. Bilgisayarınızdaki dosyalara veya ağ paylaşımlarına yönlendiren adresler açılmaz.
- Bilgisayar oynatıcısı, bilgisayarda kurulu olabilecek `yt-dlp` programını artık çalıştırmaz.
- Eklentiler yüklenirken profil değiştirmek uygulamayı kapatabiliyordu; düzeltildi.

## Bilinen sınırlar
- Not: Bu sürümdeki değişiklikler otomatik testlerle doğrulandı. Siyah ekran çözümü Android emülatöründe denendi; bildirilen tabletteki hata orada aynen oluşturulamadı, gerçek tablet, telefon ve TV'de de denenmedi.
- Not: 1.48'den 1.49'a geçişte kurulumu hâlâ 1.48'in eski kurulum kodu yapar. Sorun çıkarsa paketi aşağıdaki tablodan indirip elle kurun.
- Not: Uygulama içi güncellemenin Windows kurulum adımı gerçek bir sürüm geçişinde henüz denenmedi.
- Not: Yazılımla çözülen 4K görüntü, zayıf cihazlarda takılabilir; 1080p kaynak seçmek daha iyi sonuç verir.
- Not: Linux paketleri bu sürümde yoktur.

## Kurulum — hangi dosyayı indirmeliyim?

| Cihazınız | İndireceğiniz dosya |
|---|---|
| Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.49.msi` |
| Güncel Android telefon ve tablet | `BOATFLIX-Android-arm64-v8a-1.49.apk` |
| Android TV / Google TV, ya da hangisini seçeceğinizden emin değilseniz | `BOATFLIX-Android-universal-1.49.apk` (her Android cihazda çalışır, dosyası daha büyüktür) |
| Eski 32 bit telefon ve tabletler, çoğu TV kutusu | `BOATFLIX-Android-armeabi-v7a-1.49.apk` |
| Intel/AMD işlemcili Android cihazlar ve emülatörler | `BOATFLIX-Android-x86_64-1.49.apk` (32 bit olanlar için `x86`) |

`x86` ve `x86_64` dosyaları universal değildir; normal telefon ve tabletlere kurulmaz. Seçtiğiniz dosya kurulmazsa `universal` olanı deneyin.

Windows'ta MSI dosyasını uygulama kapalıyken, Android'de APK dosyasını mevcut uygulamanın üzerine kurun. Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.

Listedeki diğer dosyalar (`SHA256SUMS.txt`, imza, rapor, lisans) doğrulama içindir; indirmeniz gerekmez.
