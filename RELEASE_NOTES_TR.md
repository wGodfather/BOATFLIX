# BOATFLIX 1.51 — Büyük bakım sürümü: açılmayan filmler, kararan sayfalar, TV kumandası

## Film açılmıyorsa
- **Torrent motoru artık yavaş yanıt veren ağlarda da açılır.** Bazı ağlar, motorun açılırken yaptığı DNS ve adres sorgularını yanıtsız bırakır. Uygulama motoru 15 saniyede kapattığı için böyle bir ağda hiçbir kaynak açılmıyordu. Artık yeterince bekler ve ağın yavaş olduğunu söyler.
- Motor yine de açılamazsa "Bilinmiyor" yerine nedeni ve ne yapmanız gerektiği yazar; örneğin antivirüsün `TorrServer.exe` dosyasını karantinaya alması. Bozulan veya silinen motor dosyası kendiliğinden yenilenir.
- **Yeni: Oynatma testi** (Ayarlar → Gelişmiş → Sorun giderme). Torrent motorunu, interneti, torrent ağını ve boş alanı dener, sonucu açık bir dille söyler. Hiçbir şey oynamıyorsa ilk bakılacak yer burasıdır.
- Zaten oynayan torrent kaynağını yeniden seçmek artık siyah ekranda bırakmaz.

## Hız
- Bir filme tıkladığınızda sayfa kararmaz; filmin afişi ve adı hemen görünür, kalanı arkasından gelir.
- Yanıt vermeyen tek bir eklenti kaynak ekranını bir dakika bekletmez. Açılışta ulaşılamayan eklentiler uygulamayı yeniden başlatmadan geri gelir.
- Kaynak listeleri 10 dakika hazır tutulur; geri dönüp yeniden açtığınızda baştan aranmaz.

## Android TV
- Yüksek bit hızlı büyük torrent filmlerindeki düzenli donmalar azaltıldı. Cihazda yeterli yer yoksa bu, film yarıda durmadan önce söylenir.
- Film bitince Geri tuşu oynatıcıdan çıkar.
- İleri/geri sarınca hedef süre ekranda görünür; tuşu basılı tutmak filmi takıltmaz. 0–9 tuşları filmin ilgili yerine atlar.
- Ayarlardaki kaydırıcılar kumandayı hapsetmez; altlarındaki torrent, kaynak ve çözücü ayarlarına ulaşılır. Geri döndüğünüzde seçim, açtığınız afişin veya kaynağın üzerinde kalır.
- Kumandanın yeniden bağlanması veya koyu temaya geçiş filmi başa sarmaz.

## Oynatıcı
- Trakt, Simkl ve MDBList'ten gelen kaldığınız yer torrent kaynaklarında da çalışır.
- "Görüntü yok mu?" ile yazılım çözücüye geçince ses ve altyazı seçiminiz korunur.
- **Windows:** Seçtiğiniz ses dili hatırlanır ve tercih ettiğiniz dil kendiliğinden seçilir. Cihaz dili Türkçe ise Türkçe dublajı olan dosyalar artık Türkçe başlar; Ayarlar → Oynatma'dan değiştirebilirsiniz.
- Filmin biteceği saat süre göstergesinin yanında yazar. Oynatma hızı film veya dizi başına hatırlanır.
- Windows'ta oynatıcıdan VLC, mpv veya PotPlayer'a geçilebilir.

## Kaynaklar, indirmeler, kitaplık
- Kaynak ekranına "4K", "1080p" ve "Türkçe" süzgeçleri eklendi. Son izlediğiniz bölümle aynı sürüm işaretlenir.
- Film sayfasındaki "Released" gibi durum yazıları ve "Movie" etiketi artık Türkçedir.
- Adı sayı olan bölümler ("S07E08 - 100" gibi) artık pakette bulunur.
- İnternet kesilince indirme kuyruğu hataya düşmez, bağlantıyı bekler. Tümünü duraklat, sürdür ve yeniden dene düğmeleri eklendi. İndirme sürerken pencereyi kapatınca ne yapılacağı sorulur.
- İndirme sürerken profil değiştirmek diğer profilin indirme listesini bozmaz.
- Kitaplıkta **Son izlenenler** sekmesi var. "İzlemeye devam et"ten kaldırılan dizi hemen geri gelmez; kaldırma işlemi geri alınabilir.
- Windows ve Linux'ta takip ettiğiniz dizilerin yeni bölümleri açılışta günde bir kez bildirilir.

## Ayarlar ve profiller
- Hesap açmadan da profillere PIN konabilir. PIN unutulursa profil ancak verileri silinerek kaldırılabilir.
- Profil rengi seçilebilir. Windows ve Linux'ta arayüz boyutu %80–150 arasında ayarlanır (Ctrl +, Ctrl −, Ctrl 0).
- Ayarlarda arama Windows ve Linux'ta her zaman görünür ve daha çok ayarı bulur. Yedek, ana sayfa düzenini ve torrent ayarlarını da içerir.

## Güvenlik
- Torrent motoru artık parolayla korunur; tarayıcıda açık bir web sayfası ona erişemez.
- Android'de sertifikası geçersiz olan https kaynakları açılmaz ve nedeni yazar.
- İndirilen dosyalar yalnızca video uzantısıyla kaydedilir. Dışa aktarılan kayıtlarda dosya adları ve IPv6 adresleri gizlenir.

## Linux
- DEB paketi başlat menüsüne iki yerine tek simge ekler. Linux paketleri artık her sürümle birlikte hazırlanır; bu sayfaya diğerlerinden yaklaşık yarım saat sonra eklenir.

## Bilinen sınırlar
- Not: Bu sürüm otomatik testlerle, Windows'ta ve Android TV emülatöründe denendi. Gerçek bir televizyonda, tablette ve Linux masaüstünde henüz denenmedi.
- Not: "Hiçbir kaynak açılmıyor" düzeltmesi, sorgulara yanıt vermeyen bir ağ taklit edilerek doğrulandı. Sorun sizde sürerse Oynatma testi'nin gösterdiği sonucu bildirin.
- Not: Yazılımla çözülen 4K görüntü zayıf cihazlarda takılabilir; 1080p kaynak seçmek daha iyi sonuç verir.
- Not: Uygulama içi güncellemenin Windows kurulum adımı gerçek bir sürüm geçişinde henüz denenmedi. Sorun çıkarsa paketi aşağıdaki tablodan indirip elle kurun.

## Kurulum — hangi dosyayı indirmeliyim?

| Cihazınız | İndireceğiniz dosya |
|---|---|
| Windows 10/11 bilgisayar | `BOATFLIX-Windows-x64-1.51.msi` |
| Güncel Android telefon ve tablet | `BOATFLIX-Android-arm64-v8a-1.51.apk` |
| Android TV / Google TV, ya da hangisini seçeceğinizden emin değilseniz | `BOATFLIX-Android-universal-1.51.apk` (her Android cihazda çalışır, dosyası daha büyüktür) |
| Eski 32 bit telefon ve tabletler, çoğu TV kutusu | `BOATFLIX-Android-armeabi-v7a-1.51.apk` |
| Intel/AMD işlemcili Android cihazlar ve emülatörler | `BOATFLIX-Android-x86_64-1.51.apk` (32 bit olanlar için `x86`) |
| Ubuntu 24.04+, Debian 13+, Linux Mint 22+ | `BOATFLIX-Linux-x86_64-1.51.deb` — `sudo apt install ./BOATFLIX-Linux-x86_64-1.51.deb` ile kurun; gereken paketleri apt kendisi yükler |
| Fedora | `BOATFLIX-Linux-x86_64-1.51.rpm` — `sudo dnf install ./BOATFLIX-Linux-x86_64-1.51.rpm` ile kurun |
| Linux — kurulum yapmadan denemek istiyorsanız | `BOATFLIX-Linux-x86_64-1.51.AppImage` (kurulum gerektirmez; oynatma için sistemde mpv kitaplığı (libmpv) ve WebKitGTK 4.1 kurulu olmalıdır) |
| Flatpak kullanan dağıtımlar (Flathub ekli olmalı) | `BOATFLIX-Linux-x86_64-1.51.flatpak` — `flatpak install ./BOATFLIX-Linux-x86_64-1.51.flatpak` ile kurun |

`x86` ve `x86_64` dosyaları universal değildir; normal telefon ve tabletlere kurulmaz. Seçtiğiniz dosya kurulmazsa `universal` olanı deneyin.

AppImage dosyasını çalıştırmak için terminalde `chmod +x BOATFLIX-Linux-x86_64-1.51.AppImage && ./BOATFLIX-Linux-x86_64-1.51.AppImage` yazın. Açılmazsa `libfuse2` paketini (Ubuntu 24.04 ve üzerinde `libfuse2t64`) kurun.

Windows'ta MSI dosyasını uygulama kapalıyken, Android'de APK dosyasını mevcut uygulamanın üzerine kurun. Ayarlar, kitaplık, indirme kayıtları ve Trakt girişi korunur.

Listedeki diğer dosyalar (`SHA256SUMS.txt`, `SHA256SUMS-Linux.txt`, `SHA256SUMS-Flatpak.txt`, `.zsync`, imzalar, rapor, lisans) doğrulama içindir; indirmeniz gerekmez.
