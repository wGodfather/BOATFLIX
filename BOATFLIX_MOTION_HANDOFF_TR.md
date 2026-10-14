# BOATFLIX 1.38 — açılış ve akıcılık çalışma durumu

14 Ekim 2026 Europe/Istanbul. Kullanıcı iki geliştirme istedi: premium BOATFLIX açılışı ve daha akıcı 60/120 Hz arayüz. Limit kesilirse 05:30'da devam etme yetkisi var. Bu sohbetin tek seferlik heartbeat otomasyonu `boatflix-a-l-ve-ak-c-l-k-05-30` (automation.toml ile doğrulandı). İş tamamlanırsa yeniden çalışma başlatmadan otomasyonu kapat.

## Yer ve kaynak

Yalnız `C:/Users/BoB-Opr-01/Documents/cloudstream/BOATFLIX-Interactive-Worktree`, dal `codex/boatflix-intro-smoothness`. Başlangıç `d0bdec7` (1.37 yayın sonrası CI düzeltmesi); üretim kodu `caab2f6`. Sonraki `440b9f8` ve `b6b85d5` yalnız test görüntüsü/QA iş akışı. BOATFLIX private kalır. BOAT/BOAT-Source eklentisine bu görevde değişiklik yok. Nuvio/VPN/diğer sohbet checkoutlarına dokunma. Mevcut push/Release yetkisi testler sonrası geçerli; genel izin tekrar isteme. Kullanıcıda fiziksel telefon/TV/ayrı Windows makinesi veya kod imzalama sertifikası yok. Günlük PC'ye kurulum, sistem/ağ değişikliği yapılmaz.

## Kod

- `BoatflixIntro.kt`: siyah-altın yerel vektör açılış; BOATFLIX yazısı merkezden açılır, ince yelken çizgileri/ışık geçişi, 2400 ms ve son fade. Dokunma, Enter/Space/Escape/TV merkez ve geri ile atlanır. MotionDurationScale=0 olduğunda statik marka kısa görünür. Metin/gradient/path drawWithCache, ilerleme yalnız draw/layer içinde okunur.
- `App.kt`: AppGate aynı anda arka planda yüklenir, intro rememberSaveable ile ana uygulama başlangıcında bir kez; bypass/native yardımcı route için açılmaz.
- `CardDepthEffect.kt`: her karede yapılan outline/path/gradient çizim hazırlığı artık boyut/density/style değişiminde cache yeniler.
- Windows `AsyncImage.desktop.kt`: mevcut yüksek kaliteli CPU yeniden boyutlandırma çizim thread'inden iki sınırlı arka plan worker'ına taşındı. İlk kare orijinal görüntüyü çizer, sonuç yalnız draw invalidate eder. Boyut değişen eski işi iptal eder. Renderer ve veri konumları korunur; Skiko varsayılan vsync zaten açık, uydurma 120 FPS property eklenmedi.
- Android `UiRefreshRateController.kt`: yalnız aynı çözünürlükte desteklenen en yüksek <=120 Hz tercih edilir; güç tasarrufunda <=60 Hz. Kalıcı sistem ayarı/resolution değişmez. Pause/destroy'da önceki pencere tercihi geri alınır.
- Sürüm 1.38 / kod 138. Upgrade testleri 1.37 → 1.38. Beş signed APK ve Windows MSI.

## Devam eden CI

Windows `38482824495` source caab2f6: önceki 134 + 2 motion test = beklenen 136; MSI ve upgrade. Android `38482827266` source caab2f6: 115 host + signed APK ve phone test. Testlerle eşzamanlı başlatıldı, henüz son sonuç yok. Yerel Gradle önceki görevde Windows JDK UnixDomainSocket connect hatasıyla çalışmadı; CI kullan.

Windows motion testi intro draw-only ilerleme, bitiş/skip ve 24 redraw'da outline cache/resize invalidation doğrular. Son test-only 440b9f8 Windows intro görüntüsünü de kaydeder. Android `BoatflixMotionUiTest`: gerçek intro görüntüsü + bitiş/skip, Window.FrameMetrics ile gerçek emülatör frame TOTAL_DURATION p50/p95 ve 16.67/8.33ms sayıları. Bu fiziksel cihaz FPS garantisi değildir; ham raporu yorumsuz tut. Emülatör animations=false değil, yeni QA animations açık.

Android artifact hazır olunca mevcut `boatflix-tv-qa.yml` branch üzerinden `build_run=<signed Android run>` ile çalıştır. İki TV + reusable phone/tablet işini açar. Beklenen phone 7, tablet 4, her TV remote/people/motion 4 + pack 1 = 5; toplam cihaz 21. Motion screenshot/timing phone android-ui-screenshots; tablet helper tüm fork-ui-qa'yı alır; TV tv-qa/screenshots. Son QA source 440b9f8 (veya yalnız test düzeltmesi) üretim koduyla eşit olmalı.

## Kalan

1. CI sonucu/derleme hatasını kontrol et ve gerçek hataları düzelt. Test sonucu uydurma, emülatörde ölçülen FPS'yi kullanıcı PC'sine genelleme.
2. Görüntüleri view_image ile incele. Intro kareleri okunur ve yerleşim düzgün olmalı. FPS raporunu al; frame cache testi ve IO resampling değişimini doğrula.
3. Paketleri ve QA'yı `build/release-1.38-final` altına indir. Windows 136 / Android host115 / cihaz21 test sıfır fail/error/skip; upgrade, APK signature/hash/version138 ve MSI aynı UpgradeCode doğrula.
4. RELEASE_NOTES_TR.md ve README'yi 1.38 yap, ayrı MOTION_VALIDATION_TR.md raporunu tamamla. Mevcut 1.37 raporu ve yayın paketlerini değiştirme.
5. `.github/scripts/prepare-mobile-windows-release.py` eski kapsam olabilir; önceki `build/assemble_137.py` yalnız referans, yeni source/run/test sayılarıyla 1.38 helper üret. QA_REPORT, LICENSE, RELEASE_MANIFEST, SHA256SUMS + 6 binary = 10 assets. Asset/digest/version tag commit tutarlı olsun. Yalnız doğrulanmış dosyalar.
6. main güncelse feature kaynaklarını fast-forward push; BOATFLIX private. Release draft 1.38 assets upload/hash sonra public publish (private repo üyelerine görünür) /latest. Yerel ve GitHub digestleri ve authenticated download Windows doğrula. App kaynak/test-only sonra tag farkını manifestte doğru belirt. Diğer kaynak depoları değişmez.
7. Tamamlandığında otomasyonu API ile pause; kullanıcıya kısa Türkçe Release linki, intro/akıcılık değişimi ve ölçüm sınırını bildir. Bu dosyayı gerçek sonuçlarla güncelle.

Kaynaklar: https://developer.android.com/develop/ui/compose/performance/bestpractices ; https://developer.android.com/reference/android/view/WindowManager.LayoutParams#preferredRefreshRate ; https://github.com/JetBrains/skiko/blob/master/skiko/src/jvmMain/kotlin/org/jetbrains/skiko/SkikoProperties.kt .

İlk Windows/Android çalışmaları intro cache scope içinde DrawScope.center kullanımı nedeniyle derleme hatası verdi. Merkez cache boyutundan açık Offset olarak hesaplanarak düzeltildi; yeni üretim kaynak commit ve yeni run IDs son git/CI durumundan okunmalı. Önceki caab2f6 paket üretmedi; son yayın kaynağı olarak kullanma.

## Son aktif durum (14 Ekim 02:25 civarı)

Üretim kaynak son düzeltmesi `f730d6f`; yeni Windows run `38483756968`, Android run `38483759774`, ikisi aynı kaynaktan devam ediyor. Önceki runları final olarak kullanma. Son test-only b6b85d5 intro sekansından 6 PNG kaydeder; tablet/phone pull helper görüntüleri ve frame-timings.json dosyasını korur. Windows test de intro.png üretir. HEAD f730d6f.

README.md ve RELEASE_NOTES_TR.md 1.38 olarak güncellendi, yeni MOTION_VALIDATION_TR.md raporu sonuç bekliyor (henüz bu üç belge commit edilmedi). `build/assemble_138.py` hazır; mevcut aktif runlar/source f730 ve beklenen 136/115/21 testlerini ve dört timing raporunu zorunlu tutar. Run veya kaynak değişirse helper'ı gerçek final kaynağıyla güncelle. tv-run.json CI device run hazır olunca doldurulacak.

Kullanıcı takılmayı Windows'ta belirgin yaşamadığını, Windows'u 30 FPS gibi hissettiğini; küçük takılma ve düşük FPS'yi TABLETTE gördüğünü söyledi. Tablet model/Android sürümü async soruldu, yanıt gelirse uygula. Asıl ölçüm tablet frame raporuna odaklanmalı. Haze defaultlarını varsayımla değiştirme; önce gerçek sonuçları incele. MainActivity aynı çözünürlük high-Hz tercihi ve common kart geometri cache'i tablet kapsamına dahildir.

Windows 38483756968 üretim kodunu derledi, test derlemesinde Compose assertExists/assertDoesNotExist üye metotlarının gereksiz importları çözülemedi. Desktop ve Android test importları kaldırıldı; yalnız test değişti. Android 38483759774 APK üretimini sürdürür; aynı eski import hatası UI derlemesinde çıkabilir. Paketler başarılı build aşamasından korunup yeni test-only QA ile doğrulanabilir.

## Son kaynak ve device QA (14 Ekim 02:45)

Üretim kaynağı f730d6f değişmedi. Windows aktif retry `38485249309`, yalnız test import fix'i içeren ea41959 kaynağında. Android signed build `38483759774` beş APK artifact'ını oluşturdu (host tests/signing step başarılı); eski UI importları nedeniyle cihaz aşaması fail beklenebilir, bu doğrulama değildir. Final telefon/tablet/TV koşusu `38485943967`, ea41959 kaynak dalında, aynı APKları kullanır. `build/release-1.38-final/tv-run.json` kaydedildi. Android paket indirmesi session5290 ile başladı; tool returned running olup bitişini write_stdin ile kontrol et, QA artifact henüz oluşmamış olabilir.

Kullanıcının tablet modeli HUAWEI MatePad 11.5. Modelin 2023 ve 2025 standart resmi sayfaları 120 Hz destek gösteriyor; yıl/OS belirtilmedi. Model özel fiziksel test yok. Marka tespit edilince yüksek Hz için OEM/private API veya sistem ayarı eklenmedi. Windows kullanıcı belirgin jank değil düşük FPS hissi, tablet ufak jank ve düşük FPS bildiriyor.

Publisher build/assemble_138.py Windows retry ID ile güncellendi; Windows build head ile f730d6f üretim kaynaklarının (incl build configs) eşitliği zorunlu. Android build aynıf730. Final test/device sonuçlarını al, görüntü ve tablet frame JSON'larını incele, raporu tamamla. source f730 ile final release doc commit ayrımını manifestte doğru tut. Fiziksel MatePad'de 120 FPS iddia etme.

Windows 38485249309: 136 tests, 1 failed yalnız intro testinin manuel clock ile yeniden mount sonrası frame ilerletmeden node araması. Intro otomatik bitiş/draw-only ve kart cache/resize kontrolleri geçti. Desktop/Android testine yeniden mount ve skip sonrasında frame advance eklendi; üretim kodu değişmedi. Motion PNG test working directory composeApp/build/motion-qa olabilir; artifact her iki konumu toplar. Windows ve device QA bu test kaynağından yenilenmeli.

14 Ekim 02:50 son test-only kaynak84e8a88: Windows retry38486489183, final4-device QA38486493048; üretimf730, Android signed build38483759774 değişmedi. Eski cihazQA38485943967 ve yanlışlıkla eski kaynakta başlatılan38486422561/38486426091 iptal edildi; bunları gate sayma. helper ve tv-run.json sonIDs ile güncellendi. Motion raporu/README/ReleaseNotes hâlâ dirty, sonuçlardan sonra doccommit gerekiyor.

Windows 38486489183 başarılı:136 tests, sıfır hata/atlama, MSI 1.37→1.38 upgrade PASS. Android build38483759774 host115 PASS/APKlar hazır ama eski test importları UI derleme aşamasında fail oldu (beklenen). Bunlar ilk tasarım kaynakf730 paketleridir. Gerçek Windows önizlemesinde başlık gradient'i TextLayout yerel koordinatları yerine pencere koordinatlarıyla uygulanmış (düz krem çıktı) ve üç soyut çizgi yelken yerine buhar gibi göründü. Görsel QA nedeniyle sadece Intro gradient koordinatı düzeltildi ve ince geometrik yelkenli amblemi çizildi; yeni kaynak/paketler yeniden oluşturulmalı. Önceki paketleri final sayma. Yeni final klasör build/release-1.38-approved kullanılacak. Eski dört cihaz QA tamamlanırsa baseline ölçümleri koru; son tasarımla ayrı finalQA gerekiyor.

14 Ekim03:15 durum: Son üretim tasarımı780e344, Windows38488137472 ve Android38488139993 sürüyor. Yeni test-only52c85f5: performans metodu Compose test rule'dan çıkarılıp ayrı BoatflixFrameTimingTest ile normal Android Choreographer/pencere saatine taşındı; handler background thread ve faz p50 dökümü kaydedilir. Eski tablet 38486493048 başarılı4test; Compose sanal saatli rapor221örnek p50=218.865ms p95=283.841ms çıktı. Bunu fizikselFPS veya finalnormal-clock ölçümü olarak sunma. Eski rapor build/release-1.38-final/qa/tablet-final altında korunur. Final normal clockQA yeni APKrun38488139993 artifact hazır olunca featureHEAD52c85f5(or doc-only successor) ile TVworkflow çağrılmalı; yeni cihazrunID build/release-1.38-approved/tv-run.json'a yazılacak.

14 Ekim03:27 FINAL production780e344, son Windows38488137472 SUCCESS136tests/MSI+upgradePASS; paket ve QA build/release-1.38-approved altına indirildi. Gerçek PNG artık altın gradient ve net yelkenli amblemi gösterir (view_image incelendi). Android38488139993 host/signedAPK step SUCCESS, paket artifact hazır ve approved/packages/android indirme session63128 ile başladı; cihaz aşaması eski(testclock)measure metodunu çalıştırır. FINAL bağımsız normal-clock 4-device QA38490206933, source832fcd6(test/hand-off-only successor) ve aynı signedAPKları kullanıyor. approved/tv-run.json güncellendi. Helper assemble_138.py FINAL source780/runs38488137472/38488139993 ile güncel. Device final klasörleri approved/qa/phone-final,tablet-final,android-tv-final,google-tv-final kullanılacak; eski f730 ölçümleri release-1.38-final klasöründe kalır, karıştırma.

FINAL21devicechecks passed38490206933. Normal-clock sonuçlar 60/120FPS bütçesini geçemedi (tablet p50=553.50ms / p95=661.81ms, softwareGPU). Fiziksel MatePad FPS doğrulanmadı. 1.38 PRERELEASE olarak yayınlanacak; latest stable1.37 kalacak, performans hedefine ulaşıldı denmeyecek. Approved4QA klasörleri tamamlandı. MOTION_VALIDATION_TR.md gerçek tablo/CI sonuçlarıyla güncel; README/ReleaseNotes ön sürüm etiketi eklendi. helper manifest fpsTargetValidated=false, functionalChecksPassed=true, releaseChannel=preview. Yayımlarken --prerelease ve --latest=false kullan. Sonra normal-clock gerçek cihaz geri bildirimi gerekir; aynı koşullarda tekrarci/emulatortesti sonuç garantisi vermez.

## Yayımlanan sonuç / kalan gerçek cihaz kontrolü

1.38 ön sürüm yayımlandı: https://github.com/wGodfather/BOATFLIX/releases/tag/1.38 . Tag0f1ea8ce9347553b8187168d7b066f125c49dc6d, test edilen üretim780e344. 10 asset upload/digest eşleşti. Authenticated ARM64 APK+manifest/QA/hash indirmesi tekrar SHA256 eşleşti. Repo private. Son stable/latest1.37 (korundu). Kaynak main fast-forward güncellendi.

05:30 limit devamı otomasyonu PAUSED: limit nedeniyle iş yarım kalmadı; bütün yapılabilir kod/derleme/test/paketleme tamamlandı. Aynı emülatör şartlarıyla yeniden stable FPS iddiası üretme. Hedef FPS TAMAMLANMADI: Fiziksel MatePad11.5 erişimi ve cihazda akıcılık/kare ölçümü gerekiyor. Kullanıcıdan yeni gerçek cihaz sonuçları gelirse yalnız o kalan performans işini sürdür; yayınlanmış paketleri asla üzerine yazma. Kaynak/model/OS/ekranyenilemesi ölçümünü doğrula, gerekirse yeni sürüm üret. Legacy Nuvio/VPN otomasyonu hâlâ paused ve bu görevle ilgili değil.
