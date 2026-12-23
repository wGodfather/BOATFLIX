# BOATFLIX 1.50 — Siyah ekranda "Görüntü yok mu?" düğmesi

## Oynatıcı (Android)
- Bazı tablet ve telefonlarda cihazın kendi çözücüsü 10 bit videoyu kabul eder ama siyah ekran verir; ses ve süre ilerler, hata çıkmaz. Uygulama bunu kendiliğinden anlayamadığı için oynatıcının düğmelerine **"Görüntü yok mu?"** eklendi. Basınca video kaldığı yerden uygulamanın yazılım çözücüsüne geçer.
- Cihaz o video türünü (ör. 10 bit HEVC) hatırlar. Aynı türdeki videolar sonraki seferde kendiliğinden yazılım çözücüyle açılır; düğmeye yeniden basmanız gerekmez.
- Yazılım çözücüdeyken aynı yerde **"Cihaz çözücüsüne dön"** görünür. Basınca kayıt silinir ve video kaldığı yerden cihazın çözücüsüyle devam eder.
- Bu kayıt yalnızca o cihazda tutulur; profile, yedeğe ve eşitlemeye girmez.
- Daha önce siyah ekran yüzünden Ayarlar → Oynatma → Çözücü bölümünde oynatıcıyı elle libmpv yaptıysanız, "Oynatma Motoru"nu yeniden "Otomatik" yapabilirsiniz. Böylece yalnızca sorunlu video türü yazılımla çözülür, diğerleri cihazın çözücüsünde kalır.

## Yedek
- Yedek dosyasına yalnızca içinde kişisel anahtar bulunmadığı kesin olan adresler yazılır.
- BOAT kataloğundaki afişler artık yedekte yer alır.

## Bilinen sınırlar
- Not: Yeni düğme otomatik testlerle ve Android emülatöründe doğrulandı. Sorunun görüldüğü gerçek tablette henüz denenmedi.
- Not: Yazılımla çözülen 4K görüntü zayıf cihazlarda takılabilir; 1080p kaynak seçmek daha iyi sonuç verir.
- Not: Uygulama içi güncellemenin Windows kurulum adımı gerçek bir sürüm geçişinde henüz denenmedi. Sorun çıkarsa paketi aşağıdaki tablodan indirip elle kurun.
- Not: Linux paketleri bu sürümde yoktur.

## Kurulum — hangi dosyayı indirmeliyim?

| Cihazınız | İndireceğiniz dosya |
|---|---|
| Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.50.msi` |
| Güncel Android telefon ve tablet | `BOATFLIX-Android-arm64-v8a-1.50.apk` |
| Android TV / Google TV, ya da hangisini seçeceğinizden emin değilseniz | `BOATFLIX-Android-universal-1.50.apk` (her Android cihazda çalışır, dosyası daha büyüktür) |
| Eski 32 bit telefon ve tabletler, çoğu TV kutusu | `BOATFLIX-Android-armeabi-v7a-1.50.apk` |
| Intel/AMD işlemcili Android cihazlar ve emülatörler | `BOATFLIX-Android-x86_64-1.50.apk` (32 bit olanlar için `x86`) |

`x86` ve `x86_64` dosyaları universal değildir; normal telefon ve tabletlere kurulmaz. Seçtiğiniz dosya kurulmazsa `universal` olanı deneyin.

Windows'ta MSI dosyasını uygulama kapalıyken, Android'de APK dosyasını mevcut uygulamanın üzerine kurun. Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.

Listedeki diğer dosyalar (`SHA256SUMS.txt`, imza, rapor, lisans) doğrulama içindir; indirmeniz gerekmez.
