# BOATFLIX geliştirme ve yayın

Ana depo: https://github.com/wGodfather/BOATFLIX. Ana dal: `main`.
Sürüm `composeApp/Configuration/DesktopVersion.properties` içinde tanımlanır.
Sürüm adı `N.NN` biçimindedir ve derleme kodu `major*100+minor` olur (örnek: `1.40` → `140`); CI bu kuralı denetler. Sonraki sürümlerde ikisi birlikte artırılır.

## Bağımsız kimlik

- Uygulama: BOATFLIX.
- Masaüstü paket kimliği: `com.wgodfather.boatflix.desktop`.
- Android paket kimliği: `com.wgodfather.boatflix`; geliştirme paketi: `com.wgodfather.boatflix.debug`.
- Windows MSI yükseltme kimliği: `aef97f97-f7b0-5a11-abfd-11fd8c07ad51`. Sonraki BOATFLIX sürümlerinde aynı kalmalıdır.
- Windows ayarları: `%APPDATA%/BOATFLIX`.
- Windows önbelleği: `%LOCALAPPDATA%/BOATFLIX/Cache`.
- Güncelleme deposu: `wGodfather/BOATFLIX`.

Nuvio kimlikleri ve ayar klasörleriyle paylaşım yapılmaz. Nuvio verileri otomatik taşınmaz.

## Windows derleme

JDK 17, MSVC C++ araçları, WebView2 SDK ve Git LFS gerekir.
`local.properties` dosyasını yerel olarak oluşturun; hesap/hizmet ayarlarını burada tutun.

```powershell
git clone https://github.com/wGodfather/BOATFLIX.git
cd BOATFLIX
git lfs pull
New-Item -ItemType File -Path local.properties -Force
.\gradlew.bat :composeApp:packageMsi "-Pnuvio.webview2.dir=C:/path/to/Microsoft.Web.WebView2"
```

GitHub Actions içindeki **BOATFLIX Windows** işini `main` dalında çalıştırın.
`create_draft=false` test ve paket çıktısı üretir; `create_draft=true` taslak sürüm hazırlar.
Doğrulama sonrasında GitHub Releases üzerinden paket ve SHA-256 dosyası yayımlanır.
Hizmet ayarları isteğe bağlı `NUVIO_DESKTOP_LOCAL_PROPERTIES_BASE64` secret'ından okunabilir.
Bu secret yoksa yerel/misafir kullanım için derlenir. Başka bir deponun secret'ları otomatik taşınmaz.

## Android mobil ve TV

**BOATFLIX Android and TV** iş akışı dört ABI ve evrensel imzalı APK üretir.
İmza için `BOATFLIX_ANDROID_KEYSTORE_BASE64`, `BOATFLIX_ANDROID_STORE_PASSWORD`,
`BOATFLIX_ANDROID_KEY_ALIAS`, `BOATFLIX_ANDROID_KEY_PASSWORD` depo secret'ları kullanılır.
Yeni sürümler aynı imza anahtarıyla hazırlanmalıdır; anahtar depoya eklenmez.
Mobil cihazda arama/torrent/indirme testleri, TV sistem imajında kumanda ve başlatıcı testleri çalışır.
Android TV ve Google TV aynı `LEANBACK_LAUNCHER` etkinliğini kullanır.

## Linux

**BOATFLIX Linux** iş akışı x86_64 AppImage, DEB, RPM ve Flatpak dosyaları üretir.
DEB ve Flatpak kurularak sanal ekranda açılışları kontrol edilir.
AppImage ve sistem paketleri libmpv, GTK3 ve WebKitGTK 4.1 sistem bileşenlerini kullanır;
DEB/RPM paketlerinin bağımlılıkları bu gereksinimleri tanımlar. Flatpak kendi çalışma ortamını kurar.
Linux ayarları `~/.config/boatflix`, önbelleği `~/.cache/boatflix` içindedir.

İlk yayın 1.31 Windows x64'tür. 1.32 Android ve Linux paketlerini ekler.
macOS ve iOS bu yayına dahil değildir.
Özgün projenin teknik paket/kaynak kod adları derleme uyumluluğu için yer yer korunur.
Simge kaynağı ve tekrar üretim aracı `assets/branding/` içindedir.
Kaynak kod GPL-3.0 lisansındadır; `LICENSE` ve `UPSTREAM_README.md` korunur.

## 1.36 entegrasyonu ve yayın

1.36, yayımlanmış 1.33 ana dalı üzerine kaynak listeleme ve eklenti süre sınırı düzeltmelerini birleştirir.
Başlık/yıl/bölüm, boyut, çözünürlük ve seeder bilgisi yeterli olan torrentler parçalar indirilmeden listelenir; `verifiedMedia` doldurulmaz. Eksik bilgili torrentler ve doğrudan kaynaklar ölçüm yolunu kullanır.
`setTimeout`, `clearTimeout`, `AbortController` ve `AbortSignal.timeout` eklenti çalışma ortamında desteklenir; masaüstünde iptal gerçek HTTP isteğine iletilir.
Masaüstü torrent sunucusu yalnızca kendi sürecini yönetir; tercih edilen 8092 portu doluysa boş port seçer ve veritabanını `torrserver/instances/<port>` altında tutar.
1.33'ün ortak bölüm dosyası seçim politikası doğrulama, oynatma ve indirmede korunur.

**BOATFLIX Windows and Mobile Release** iş akışı Windows ve Android telefon/tablet paketlerini aynı committen üretir.
Dal üzerinde yalnızca test/derleme; `main` üzerinde bütün testler geçtikten sonra 1.36 yayını yapılır.
Windows gerçek torrent paketi ve MSI 1.33 yükseltmesi, Android aynı imzalı 1.33 yükseltmesi, telefon ve tablet emülatör testleri zorunludur. TV/Linux yayın işleri bu sürümde çağrılmaz; mevcut destek kodu korunur.
Yayınlanan paketler üzerine yazılmaz. Kaynak SHA, imza, test raporu ve sağlama değerleri yayına eklenir.
