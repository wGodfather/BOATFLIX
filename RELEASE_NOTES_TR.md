# BOATFLIX 1.45 — Kaldığınız yerden devam ve torrent oynatmada bellek kullanımı

## Kaldığınız yerden devam (tüm platformlar)
- Oynatma sırasında izlediğiniz yer artık her 10 saniyede bir cihaza kaydedilir. Önceden dakikada bir kaydediliyordu ve ilk dakika hiç kaydedilmiyordu; uygulama çöktüğünde veya zorla kapatıldığında bir dakikaya kadar, bu ilk dakikada olduysa izlediğiniz kısmın tamamı kaybolabiliyordu.
- Uygulama arka plana geçtiğinde izlediğiniz yer hemen kaydedilir. Önceden ancak uygulama yeniden ekrana geldiğinde kaydediliyordu.
- İzleme ilerlemesi kaynağı olarak Trakt, Simkl veya MDBList seçiliyken cihazda kayıtlı yer dikkate alınmıyordu: çevrimdışı izledikten sonra, bir çökmeden sonra ya da servise ulaşılamadığında yapım kaldığı yerden devam etmiyor ve "İzlemeye Devam Et" listesinde görünmüyordu. Artık cihazdaki kayıt servisin listesiyle birlikte kullanılır; hangisi daha yeniyse o geçerli olur.
- Servisin farklı bir kimlikle listelediği bir yapım artık iki kez değil, bir kez gösterilir.
- Başka bir cihazda izlemeye başladığınız bir yapım artık ayrıntılar ekranından, indirilmiş bir dosyadan veya otomatik kaynak seçimiyle açıldığında da kaldığı yerden devam eder. Önceden yalnızca kaynak listesinden elle seçim yapıldığında devam ediyor, diğer yollarda baştan başlıyordu.

## Oynatma (Android / Android TV)
- Torrent motorunun bellekte tuttuğu ara bellek artık cihazın RAM miktarına göre ayarlanır: RAM'in yaklaşık 1/32'si, en az 64 MB, en fazla 256 MB. Önceden Android Go cihazlar dışında her cihaza, RAM'i ne olursa olsun 256 MB ayrılıyordu. Bu, RAM'i az olan tablet ve TV kutularında torrent kaynağı oynarken belleğin zorlanmasını azaltır.

## Bilinmesi gerekenler
- Not: Bir tablette bildirilen, oynatma sırasında takılma, donma ve uygulamanın kapanması sorununun nedeni cihazın kayıtları olmadan kesinleştirilemedi. Bu sürüm olası nedenlerden birini (bellek) azaltır ve sorun yeniden yaşanırsa izlediğiniz yerin korunmasını sağlar. Sorun sürerse nedenini bulmak için cihazın uygulama kapanış kaydı gerekir.
- Not: İzleme ilerlemesi kaynağı Trakt (veya Simkl/MDBList) iken çevrimdışı sonuna kadar izlediğiniz bir bölümden sonra "sonraki bölüm", ancak servis bu bilgiyi aldıktan sonra ilerler.
- Not: Bu sürümdeki değişiklikler otomatik testlerle doğrulandı; gerçek bir Android cihazda denenmedi.
- Not: Uygulama içindeki güncelleme denetimi hâlâ yeni sürümleri bulamıyor; yeni paketleri sürüm sayfasından indirip kurun.

## Kurulum — hangi dosyayı indirmeliyim?

| Cihazınız | İndireceğiniz dosya |
|---|---|
| Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.45.msi` |
| Güncel Android telefon ve tablet | `BOATFLIX-Android-arm64-v8a-1.45.apk` |
| Android TV / Google TV, ya da hangisini seçeceğinizden emin değilseniz | `BOATFLIX-Android-universal-1.45.apk` (her Android cihazda çalışır, dosyası daha büyüktür) |
| Eski 32 bit telefon ve tabletler, çoğu TV kutusu | `BOATFLIX-Android-armeabi-v7a-1.45.apk` |
| Intel/AMD işlemcili Android cihazlar ve emülatörler | `BOATFLIX-Android-x86_64-1.45.apk` (32 bit olanlar için `x86`) |

`x86` ve `x86_64` dosyaları universal değildir; normal telefon ve tabletlere kurulmaz. Seçtiğiniz dosya kurulmazsa `universal` olanı deneyin.

Windows'ta MSI dosyasını uygulama kapalıyken, Android'de APK dosyasını mevcut uygulamanın üzerine kurun. Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.

Listedeki diğer dosyalar (`SHA256SUMS.txt`, imza, rapor, lisans) doğrulama içindir; indirmeniz gerekmez.
