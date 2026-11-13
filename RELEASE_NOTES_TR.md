# BOATFLIX 1.43 — 4K torrent oynatmada tamponlama (ön sürüm)

## Windows'ta torrent oynatma
- Oynatma önceden hiç tampon birikmeden başlıyordu; veri bitince yaklaşık bir saniye sonra devam ediyor ve birkaç saniye sonra yeniden duruyordu. Artık oynatma, başlamadan ve durduktan sonra devam etmeden önce yaklaşık 10 saniyelik tampon birikmesini bekler. Bir dakika içinde duraklamalar tekrarlanırsa bu süre 20, ardından 30 saniyeye çıkar.
- Bu bekleme oynatıcıda tamponlama olarak gösterilir; bekleme sırasında oynat/duraklat düğmesi çalışmaya devam eder.
- Torrent motoru artık oynatıcılar arasında açık kalır: kaynak değiştirdiğinizde veya bir içeriği yeniden açtığınızda eş arama sıfırdan başlamaz. Motor uygulamadan çıkınca kapatılır; bir çökmeden sonra açık kalan kopya bir sonraki açılışta kapatılır.
- Torrent başına eş bağlantı sınırı 100'den 200'e çıkarıldı.
- Kaynağın kendi tracker listesi artık oynatma ve indirmelerde de kullanılır.
- Kaldığınız yerden devam ederken oynatıcı kayıtlı konuma yükleme sırasında daha erken atlar.

## Android / Android TV / Google TV'de oynatma
- Çok yüksek bit hızlı (4K) yayınlarda oynatıcı ileriye neredeyse hiç tampon tutmuyordu; tampon boyutu artık cihazın belleğine göre ayarlanır.
- Torrent kaynakları yaklaşık 5 saniyelik tampon birikince başlar, durduktan sonra yaklaşık 10 saniyelik tamponla devam eder.

## Eklentiler
- BOAT kaynak deposu artık uygulamayla birlikte gelir; elle eklemeniz gerekmez. Daha önce eklediyseniz ikinci kez eklenmez; kaldırırsanız kaldırılmış olarak kalır.

## Bilinmesi gerekenler
- Not: Bu değişiklikler otomatik testlerden geçti, ancak bu ön sürümden önce kurulu uygulamada ve gerçek bir TV cihazında oynatılarak denenmedi; ilk geri bildiriminiz bu yüzden önemli.
- Not: Bit hızı bağlantınızın ve eşlerin sağlayabileceğinden yüksek olan bir dosya yine tamponlamak için duraklar; sürekli takılma yerine daha az ama daha uzun duraklamalar görürsünüz. Bu tür içeriklerde daha küçük ve daha çok seed'i olan bir kaynak daha akıcı oynar.

## Kurulum
Windows: `BOATFLIX-Windows-x64-1.43.msi` dosyasını uygulama kapalıyken mevcut kurulumun üzerine kurun.

Android telefon/tablet ve Android TV/Google TV: `BOATFLIX-Android-universal-1.43.apk` dosyasını mevcut uygulamanın üzerine kurun; modern cihazlar için `arm64-v8a` seçeneği de vardır.

Ayarlar, kitaplık ve indirme kayıtları korunur. Değişiklikler oynatma ve eklenti deposuyla sınırlıdır; arayüz ve kumanda kullanımı değişmedi.
