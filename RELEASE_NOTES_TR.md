# BOATFLIX 1.44 — Veri güvenliği, doğru puanlar ve kaynak düzeltmeleri

## Verileriniz
- Oturum süresi dolduğunda veya oturumu kapattığınızda indirmeler, kayıt dosyaları ve cihaz ayarları artık silinmez. Süresi dolan oturum önce yenilenmeye çalışılır; oturumu kapatmak yalnızca hesaba ait bilgileri kaldırır.
- Windows'ta ayarlar güvenli biçimde yazılır: yazma sırasında uygulama kapanırsa ayar dosyası bozulmaz, okunamayan bir ayar dosyasının da üzerine yazılmaz.
- Aynı anda süren indirmeler artık birbirinin durumunu (ilerleme, tamamlanma) ezmez.
- İptal ettiğiniz indirmeler yarım dosya bırakmaz. Uygulama açılırken hiçbir indirmeye ait olmayan yarım dosyalar silinir; indirme listesi okunamıyorsa bu temizlik yapılmaz.

## Oynatma
- Windows'ta bir torrent yayını oynarken torrent indirmeleri bekler ve oynatma bitince kaldıkları yerden devam eder; bağlantı oynatmaya ayrılır.
- Android / Android TV / Google TV: geçici bir görüntü çözücü hatasında oynatıcı önce bir kez yeniden dener ve kaldığınız yerden devam eder. TV'lerde video oynarken uygulama, ekranın aynı çözünürlükte ve içeriğin kare hızına uyan bir yenileme hızına geçmesini ister.
- Bir bölümde seçtiğiniz altyazı sağlayıcısı ve dili sonraki bölümlerde de kullanılır.

## Kaynaklar
- Geçerli dosyalar artık adında sayı geçtiği için (ör. Blade Runner 2049), adında yıl olmadığı için veya yapımın adı başka bir dilde yazıldığı için reddedilmez. Yılı farklı olan dosyalar (bir yıl pay bırakılarak) yine elenir.
- Alt çizgiyle ayrılmış bölüm numaraları (ör. `_S01E02_`) tanınır.

## Puanlar
- Bir sezonu açtığınızda her bölüm için gerçek IMDb puanı gösterilir; IMDb puanı bulunamayan bölümde IMDb etiketiyle başka bir puan gösterilmez.
- Film ve dizi puanları doğru etiketlenir: IMDb etiketi yalnızca gerçek IMDb puanında kullanılır, bulunamazsa TMDB puanı TMDB etiketiyle gösterilir. Trakt topluluk puanları artık IMDb puanı gibi gösterilmez.

## Arayüz
- Windows'ta uygulama açılış animasyonu oynarken arkada yüklenir; ana sayfa daha erken hazır olur.
- Windows'ta Esc tuşu bir önceki ekrana döner; ana sayfada bir şey yapmaz.
- Windows'ta yazılar sistemin metin boyutu ayarına (Ayarlar > Erişilebilirlik > Metin boyutu) uyar; ayarı değiştirirseniz bir sonraki açılışta geçerli olur.
- Windows'ta görseller ekranda gösterildikleri boyutta indirilir, gereğinden büyük görsel indirilmez. Kendi seçtiğiniz poster yüklenemezse yerine özgün poster gösterilir.
- Hata mesajları teknik metin yerine sade Türkçe veya İngilizce gösterilir (bağlantı yok, zaman aşımı, sunucu hatası gibi). Giriş ve kayıt ekranı yanlış şifre, zaten kayıtlı e-posta, onaylanmamış e-posta ve zayıf şifre gibi durumları ayrı ayrı belirtir.
- Türkçe arayüzde eksik kalan 335 metin çevrildi.

## Güvenlik
- Trakt oturum bilgileri Windows ve Android'de cihazda şifreli saklanır. Mevcut Trakt girişiniz güncellemeden sonra korunur.
- Eklentiler artık evinizdeki yerel ağa (modem, ağ diski gibi) ve cihazın kendisinde çalışan hizmetlere bağlanamaz. Eklenti deposu bir doğrulama değeri sunuyorsa indirilen eklenti kodu bununla karşılaştırılır; yenileme başarısız olursa kurulu eklenti korunur.
- Eklenti motorunda uygulamanın çökmesine yol açabilen bir hata düzeltildi.
- İndirilen güncelleme paketleri kurulmadan önce sürümün sağlama listesiyle karşılaştırılır; Windows'ta bu liste ayrıca imzasıyla doğrulanır.

## Bilinmesi gerekenler
- Not: Bu güncellemeden sonra eski bir sürüme geri dönerseniz Trakt oturumunuz kapanır ve yeniden giriş yapmanız gerekir.
- Not: İlk açılışta hiçbir indirmeye ait olmayan yarım indirme dosyaları silinir.
- Not: Uygulama içindeki güncelleme denetimi hâlâ yeni sürümleri bulamıyor; yeni paketleri sürüm sayfasından indirip kurun.
- Not: Android ve TV oynatıcısındaki yeniden deneme ve yenileme hızı değişiklikleri gerçek bir cihazda oynatılarak denenmedi.

## Kurulum
Windows: `BOATFLIX-Windows-x64-1.44.msi` dosyasını uygulama kapalıyken mevcut kurulumun üzerine kurun.

Android telefon/tablet ve Android TV/Google TV: `BOATFLIX-Android-universal-1.44.apk` dosyasını mevcut uygulamanın üzerine kurun; modern cihazlar için `arm64-v8a` seçeneği de vardır.

Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.
