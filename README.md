# BOATFLIX

![BOATFLIX](composeApp/src/commonMain/composeResources/drawable/app_logo_wordmark_original.png)

BOATFLIX, Windows, Linux, Android mobil, Android TV ve Google TV için bağımsız bir medya uygulamasıdır.
Uygulama, eklediğiniz kaynaklarla film ve dizileri keşfetmenizi, kitaplık oluşturmanızı ve medya oynatmanızı sağlar.

## İndir

İndirmeler [Sürümler sayfasında](https://github.com/wGodfather/BOATFLIX/releases) yayımlanır. En üstteki sürüm en yeni ön sürümdür; **"Latest" etiketli sürüm son kararlı sürümdür.** Her sürümün notları, SHA-256 değerleri ve doğrulama raporu sürüm sayfasındadır.

| Cihaz | Dosya |
|---|---|
| Windows x64 | `BOATFLIX-Windows-x64-<sürüm>.msi` |
| Android telefon / tablet | `BOATFLIX-Android-universal-<sürüm>.apk` (daha küçük indirme için `arm64-v8a`) |
| Android TV / Google TV | `BOATFLIX-Android-universal-<sürüm>.apk` (32 bit kutular için `armeabi-v7a`) |
| Linux x86_64 | Son Linux paketleri [1.33](https://github.com/wGodfather/BOATFLIX/releases/tag/1.33) sürümündedir (AppImage, DEB, RPM, Flatpak) |

Android 7.0 veya üstü gerekir; mimariden emin değilseniz evrensel APK'yı kullanın. Linux paketleri x86_64 içindir; ARM Linux yoktur. Android paket kimliği ve imzası sürümler arasında korunur.
Uygulamayı güncelledikten sonra BOAT eklenti deposunu yenileyin.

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
