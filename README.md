# BOATFLIX

![BOATFLIX](composeApp/src/commonMain/composeResources/drawable/app_logo_wordmark_original.png)

BOATFLIX, Windows, Linux, Android mobil, Android TV ve Google TV için bağımsız bir medya uygulamasıdır.
Uygulama, eklediğiniz kaynaklarla film ve dizileri keşfetmenizi, kitaplık oluşturmanızı ve medya oynatmanızı sağlar.

## İndir

[BOATFLIX 1.39 deneme sürümü — Windows, Android ve TV](https://github.com/wGodfather/BOATFLIX/releases/tag/1.39)

**Son kararlı sürüm: [1.37](https://github.com/wGodfather/BOATFLIX/releases/tag/1.37).** 1.39, gerçek MatePad üzerinde 60/120 FPS doğrulanmadığından ön sürümdür.

1.39, yalnız seçilen kaynağa bağlı yüzde halkası, hız/kalan süre ve ayrıntılı İndirilenler ekranını ekler. Önceki BOATFLIX marka açılışını ve arayüz çizim optimizasyonlarını korur. Windows kapak yeniden boyutlandırması çizim sırasında ana thread'i bekletmez; kart efektleri önbellek kullanır. Android uygun cihazlarda aynı çözünürlükte 120 Hz'e kadar yenileme tercih eder, güç tasarrufunda 60 Hz ile sınırlar. Önceki TMDB kişi profilleri, logo/sezon kapakları ve yalnız torrent kaynakları korunur.
Uygulamayı güncelledikten sonra BOAT eklenti deposunu yenileyin.
Önceden yanlış tamamlanmış bölümleri güncellemeden sonra yeniden indirin.

| Cihaz | Dosya |
|---|---|
| Windows x64 | [MSI](https://github.com/wGodfather/BOATFLIX/releases/download/1.39/BOATFLIX-Windows-x64-1.39.msi) |
| Linux x86_64 (1.33) | [AppImage](https://github.com/wGodfather/BOATFLIX/releases/download/1.33/BOATFLIX-Linux-x86_64-1.33.AppImage) · [DEB](https://github.com/wGodfather/BOATFLIX/releases/download/1.33/BOATFLIX-Linux-x86_64-1.33.deb) · [RPM](https://github.com/wGodfather/BOATFLIX/releases/download/1.33/BOATFLIX-Linux-x86_64-1.33.rpm) · [Flatpak](https://github.com/wGodfather/BOATFLIX/releases/download/1.33/BOATFLIX-Linux-x86_64-1.33.flatpak) |
| Android telefon / tablet | [Evrensel APK](https://github.com/wGodfather/BOATFLIX/releases/download/1.39/BOATFLIX-Android-universal-1.39.apk) |
| Android TV / Google TV | [Evrensel APK](https://github.com/wGodfather/BOATFLIX/releases/download/1.39/BOATFLIX-Android-universal-1.39.apk) |

1.39 yayını Windows, Android telefon/tablet, Android TV ve Google TV içindir. Linux indirmeleri önceki 1.33 sürümündedir. Android paket kimliği ve imzası korunur.
Daha küçük indirmeler için sürüm sayfasında `arm64-v8a`, `armeabi-v7a`, `x86` ve `x86_64` APK'ları da bulunur.
32 bit ARM TV kutuları için `armeabi-v7a`, 64 bit Android cihazlar için `arm64-v8a` seçilebilir;
mimariden emin değilseniz evrensel APK'yı kullanın. Android 7.0 veya üstü gerekir.
Linux paketleri x86_64 içindir; ARM Linux bu sürümde yoktur.

[Sürümler ve güncellemeler](https://github.com/wGodfather/BOATFLIX/releases)

BOATFLIX, Nuvio'dan ayrı kurulur. Kendi ayar, önbellek ve indirme klasörlerini kullanır;
güncellemelerini bu depodan alır. Nuvio'daki mevcut profil ve ayarlar otomatik taşınmaz.
Sürüm numaraları 1.31, 1.32, 1.33 şeklinde ilerler.

## Kaynak ve derleme

[Derleme ve yayın bilgileri](FORK_TR.md). Windows, Linux ve Android için ayrı derleme iş akışları bulunur.
macOS ve iOS kurulum paketleri bu sürüme dahil değildir.

## Kaynak proje ve lisans

BOATFLIX, [NuvioMedia/NuvioDesktop](https://github.com/NuvioMedia/NuvioDesktop)
ve [wGodfather/NuvioDesktop](https://github.com/wGodfather/NuvioDesktop) kaynaklarından türetilmiştir.
Başlangıç kaynak sürümü: `027683a` (BOATFLIX marka değişikliği), `f3e2502` (Türkiye fork tabanı).
Özgün proje yazarlarının telif hakları ve atıfları korunur.
Kaynak kod [GPL-3.0](LICENSE) ile sunulur. Özgün proje belgesi [UPSTREAM_README.md](UPSTREAM_README.md) içindedir.

Sağlanan kullanıcı görseli BOATFLIX simgesi olarak kullanılır. Medya uygulamayla birlikte sağlanmaz;
kullanıcı kaynaklarını kendisi ekler.
