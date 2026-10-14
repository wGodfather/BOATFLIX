# BOATFLIX 1.39 — Kaynağa özel indirme ilerlemesi (ön sürüm)

- Kaynak listesinde indirme halkası yalnız seçtiğiniz kaynakta görünür. Başka kaynaklar aynı bölüm için yanlışlıkla indiriliyormuş gibi gösterilmez.
- Büyük yüzde halkası, dosyaya yazılan baytlardan ölçülen hız ve tahmini kalan süre eklendi. Duraklama veya güncel hız ölçümü yokken eski hız ve süre gösterilmez.
- Kitaplık → İndirilenler ekranında durum özeti, alınan/toplam/kalan boyut, hız, süre, kaynak, eklenti, seçilen torrent dosyası ve hedef dosya adı bulunur. Duraklatma, devam etme, yeniden deneme ve oynatma kontrolleri korunur.
- Torrent paketinin toplamı ile seçilen bölüm dosyasının boyutu ayrı gösterilir. Seçilen dosyanın metadata boyutu ve gelen/kaydedilen bayt sayısı karşılaştırılır.
- Eski indirme kayıtları ve kullanıcı verileri korunur. Yeni ölçülen hız diskten geri yüklenmez.

## Kurulum

Windows: `BOATFLIX-Windows-x64-1.39.msi` dosyasını indirip BOATFLIX kapalıyken mevcut kurulumun üzerine kurun.
Telefon/tablet ve Android TV/Google TV: `BOATFLIX-Android-universal-1.39.apk` dosyasını mevcut uygulamanın üzerine kurun. Mimariye özel APK seçenekleri de bulunur.

Yeni görünüm için Kitaplık → İndirilenler'i açın veya içerikte bir torrent kaynağını indirmeye başlayın. Tamamlanmış indirmelerde hız ve kalan süre gösterilmez; yeni metadata alanları eski kayıtlar için mevcutsa görünür.

İncelenen Reacher S3B6 dosyası yalnız o bölümdür: 48 dakika 18 saniye, 4K HEVC ve 24 ses parçası içerir; 9,7 GiB boyutu bu bölüm dosyasına aittir. Tüm sezonun indirildiği saptanmadı. Ayrıntılı inceleme `QA_REPORT.md` içinde bulunur.

Bu yayın 1.38 açılış ve çizim iyileştirmelerini de içerir. Fiziksel MatePad 11.5 üzerinde 60/120 FPS henüz doğrulanmadığından ön sürüm olarak sunulur; son kararlı sürüm 1.37 kalır.
BOAT eklentisi 1.11.0 değişmez. Sağlama değerleri, kaynak commit'i, test kapsamı ve lisans yayına dahildir.
