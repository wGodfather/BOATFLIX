# BOATFLIX 1.46 — Görüntü modları: ekranı doldurma

## Oynatıcı (Windows, Android, Android TV)
- Oynatıcıdaki görüntü boyutu düğmesinin (hız düğmesinin yanında, üzerinde geçerli modun adı yazan düğme) artık dört modu var ve bu modlar her cihazda aynı anlama geliyor:

| Mod | Ne yapar |
|---|---|
| Sığdır | Görüntünün tamamı görünür. Videonun ve ekranın biçimi farklıysa kenarlarda siyah şeritler kalır. |
| Doldur | Görüntüyü bozmadan ekranı doldurur; ekrana sığmayan kısım kırpılır. Şeritsiz izlemek için seçilecek mod budur. |
| Yakınlaştır | Görüntüyü üçte bir oranında büyütür. Siyah şeritleri video dosyasının kendisinde bulunan, Doldur'un hiçbir şey değiştirmediği videolar içindir. |
| Uzat | Görüntüyü gererek ekranı doldurur. Hiçbir kısım kırpılmaz, ancak oranlar bozulur. |

- Düğmeye her bastığınızda bir sonraki moda geçilir. Seçiminiz sonraki videolar için hatırlanır.
- Önceden Android'de "Doldur" görüntüyü kırpmak yerine geriyordu ve "Uzat" hiçbir şey yapmıyordu. Windows'ta "Doldur" modu hiç yoktu; görüntüyü bozmadan dolduran mod "Yakınlaştır" adını taşıyordu.

## Bilinmesi gerekenler
- Not: Daha önce "Doldur" veya "Yakınlaştır" modunu seçtiyseniz, bu mod artık yeni anlamıyla çalışır. İstediğiniz modu yeniden seçmek için düğmeye bir kez basın.
- Not: Android'de "Yakınlaştır" yalnızca otomatik testlerle doğrulandı; gerçek bir cihazda denenmedi. Cihazınızda büyütülen görüntü ekrana yayılmak yerine bir çerçevenin içinde kesilmiş görünüyorsa "Doldur" modunu kullanın.
- Not: Görüntünün içine çizilen görsel efektli altyazılar (bazı anime altyazıları) "Yakınlaştır" modunda görüntüyle birlikte büyür ve kenarlarda kesilebilir. Normal altyazılar bundan etkilenmez.
- Not: Bu sürüm 1.45'teki tüm değişiklikleri de içerir (kaldığınız yerden devam, Android'de torrent oynatmada bellek kullanımı).
- Not: Uygulama içindeki güncelleme denetimi hâlâ yeni sürümleri bulamıyor; yeni paketleri sürüm sayfasından indirip kurun.

## Kurulum — hangi dosyayı indirmeliyim?

| Cihazınız | İndireceğiniz dosya |
|---|---|
| Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.46.msi` |
| Güncel Android telefon ve tablet | `BOATFLIX-Android-arm64-v8a-1.46.apk` |
| Android TV / Google TV, ya da hangisini seçeceğinizden emin değilseniz | `BOATFLIX-Android-universal-1.46.apk` (her Android cihazda çalışır, dosyası daha büyüktür) |
| Eski 32 bit telefon ve tabletler, çoğu TV kutusu | `BOATFLIX-Android-armeabi-v7a-1.46.apk` |
| Intel/AMD işlemcili Android cihazlar ve emülatörler | `BOATFLIX-Android-x86_64-1.46.apk` (32 bit olanlar için `x86`) |

`x86` ve `x86_64` dosyaları universal değildir; normal telefon ve tabletlere kurulmaz. Seçtiğiniz dosya kurulmazsa `universal` olanı deneyin.

Windows'ta MSI dosyasını uygulama kapalıyken, Android'de APK dosyasını mevcut uygulamanın üzerine kurun. Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.

Listedeki diğer dosyalar (`SHA256SUMS.txt`, imza, rapor, lisans) doğrulama içindir; indirmeniz gerekmez.
