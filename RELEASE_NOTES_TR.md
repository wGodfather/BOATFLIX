# BOATFLIX 1.40 — Sesli açılış, Trakt ve kişisel keşif (ön sürüm)

- BOATFLIX simgesi soldan sağa aydınlanır. Yeni giriş sesi uygulamaya gömülüdür; yaklaşık 2,8 saniyelik animasyonla çalar. Açılışı atladığınızda veya uygulama arka plana geçtiğinde ses durur. Ses cihazı kullanılamazsa uygulama normal açılır.
- Windows'ta ana ekranın yüklenmesi giriş animasyonundan sonra başlar. Açılış ana sayfaya yönlenir; Kitaplık'a girdiğinizde İndirilenler sekmesi varsayılan açılır.
- İndirme halkası tema renklerine uyar ve %20 küçültülmüştür. Seçilen kaynakta duraklatma, devam ettirme, iptal ve silme kontrolleri bulunur. Hız ve kalan süre sayısal gösterilir; hesaplama metinleri sürekli yanıp sönmez.
- Ana sayfaya film ve diziler için toplam 28 tür kategorisi eklendi. Kategorileri ana sayfa ayarlarından gösterebilir, gizleyebilir ve sıralayabilirsiniz.
- Aramada oyuncular ve yönetmenler ayrı bir satırda bulunur. Kişinin profiline girerek biyografisini ve ilgili film/dizi çalışmalarını görebilirsiniz.
- Entegrasyonlar üzerinden Trakt hesabı cihaz koduyla bağlanabilir. Client Secret uygulamaya gömülmez. Gerçek hesapla erişim ve izleme listesinin okunması yerelde doğrulandı; izleme ilerlemesinin gerçek hesaba yazılması ayrıca kullanıcı denemesi gerektirir.
- Yerel Windows önizlemesinde fragman bölümünü açarken oluşan eksik sınıf hatası düzeltildi. Paketlemede tüm derlenmiş sınıfların varlığı kontrol edilir; fragman ve otomatik atlama ayarı için ek ekran testleri bulunur.

## Kurulum

Windows: `BOATFLIX-Windows-x64-1.40.msi` dosyasını uygulama kapalıyken mevcut kurulumun üzerine kurun.

Android telefon/tablet ve Android TV/Google TV: `BOATFLIX-Android-universal-1.40.apk` dosyasını mevcut uygulamanın üzerine kurun. Modern telefonlar ve Huawei MatePad için `arm64-v8a` seçeneği de bulunur.

Ayarlar, kitaplık ve indirme kayıtları korunur. 1.39'dan yükseltme kontrolleri yayın paketleriyle çalıştırılır. SHA-256 değerleri, lisans ve doğrulama raporu yayına eklenir.

Bu yayın Windows ve Android telefon/tablet paketlerine odaklanır. Android TV/Google TV launcher desteği korunur; ayrı TV cihaz testi kapsamı doğrulama raporunda belirtilir. Fiziksel MatePad 11.5 üzerinde 60/120 FPS ölçümü ve iOS sesli açılış testi yapılmadığı için ön sürüm kanalı korunur.
