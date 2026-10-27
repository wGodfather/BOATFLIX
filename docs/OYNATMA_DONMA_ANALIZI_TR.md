# Dizi izlerken donma: oynatma hattı analizi (27 Ekim 2026)

Kapsam: Windows, torrent kaynağı (B.O.A.T). Hiçbir kod değiştirilmedi; bu belge kanıt, hipotez ve önerilen sıradır.

## 1. Oynatma hattı nasıl çalışıyor

```
B.O.A.T eklentisi (torrentio/torrentsdb/tpb) → infohash + dosya indeksi
  → P2pStreamingEngine.desktop: magnet (varsayılan tracker listesi + kaynağınkiler)
  → kendi başlattığı TorrServer süreci (127.0.0.1, rastgele port, %APPDATA%\BOATFLIX\torrserver\instances\<port>)
      /torrents add → metadata bekle (60 s) → dosya seç → /stream?link=<hash>&index=N&play
  → libmpv (player_bridge.cpp): vo=gpu-next, hwdec auto (NVIDIA VSR açıksa d3d11va + scale=2),
      demuxer-max-bytes 512 MiB, demuxer-max-back-bytes 256 MiB, cache-secs 36000, deband, spline36
  → Her 1 s: TorrServer /stats (hız, eş, seed, preloaded) → oynatıcı overlay'i
  → "Yükleniyor" = mpv paused-for-cache || core-idle; tampon = demuxer-cache-time
```

## 2. Kanıtlar (bu makineden)

| Kanıt | Kaynak | Anlamı |
|---|---|---|
| TorrServer **varsayılan ayarlarla** çalışıyor: `CacheSize 64 MiB`, `UseDisk false`, `ReaderReadAHead 95`, `PreloadCache 50`, `ConnectionsLimit 25`, `PeersListenPort 0`, `TorrentDisconnectTimeout 30` | `%APPDATA%\BOATFLIX\torrserver\instances\57490\settings.json` | Uygulama hiçbir ayar göndermiyor (`P2pStreamingEngine.desktop.kt:385-399` yalnız eski settings.json'u kopyalıyor). 64 MiB, 15 Mbps 4K'da ~35 s, 60 Mbps remux'ta ~9 s veriye denk; torrent tarafında derin ön yükleme yok |
| Ayarlardaki "P2P önbellek 2/5/10 GB" seçeneği **Windows'ta hiçbir yere bağlı değil** | `P2pStreaming.kt:107-124` yalnız kaydediyor; `desktopMain` altında hiç okunmuyor (Android `P2pSettingsStorage.android.kt` okuyor) | Kullanıcı önbelleği büyütse de masaüstünde etkisi yok |
| `ConnectionsLimit 25` | settings.json | Torrent başına en çok 25 eş; "seed sayısı fazla" olsa da bağlanan eş sayısı 25 ile sınırlı, 4K için az |
| Kartlardaki `👤 58` indeksleyicinin (Torrentio) bildirdiği sayı | `StreamListingPolicy.seedCount` etiketi ayrıştırır | Canlı bağlanan eş değil; gerçek sayı yalnız oynatma overlay'indeki TorrServer `/stats` değerinde |
| mpv tamponu 512 MiB, "yükleniyor" yalnız `paused-for-cache`/`core-idle` | `player_bridge.cpp:1660-1664, 1113-1119` | Ağ yetersizse mpv tamponu boşalır ve spinner çıkar; **ağ dışı** takılma (decode/GPU) bu bayraklarda görünmez |
| NVIDIA'da VSR açıksa `vf=d3d11vpp=scale=2` + `deband` + `spline36` + tone-mapping | `player_bridge.cpp:1631-1657` | 4K HEVC 10-bit HDR'da GPU'yu zorlar; tampon doluyken bile kare donması/atlaması üretebilir |
| Oynatma veya TorrServer için **kalıcı günlük yok**; TorrServer çıktısı yalnız konsola `log.d` | `P2pStreamingEngine.desktop.kt:403-410`; `%APPDATA%\BOATFLIX\logs` yalnız `source-verification.log` | Yaşanmış bir donmanın nedeni sonradan okunamıyor |
| Güvenlik duvarında `torrserver.exe` için gelen bağlantı izni var (4 kural) | `netsh advfirewall` | Gelen eş bağlantıları muhtemelen engelli değil (kuralın hangi yolu işaret ettiği kontrol edilmedi) |
| Ses/altyazı doğrulama için ffprobe aynı torrenti ayrıca açıyor; ayrıntı çözücü aynı hash'i `dropTorrent` ile bırakabiliyor | Analiz raporu O5 (lease yarışı), `P2pStreamingEngine.desktop.kt:70-91, 126-130` | Nadir: oynatılan torrentin motor tarafından düşürülmesi akışı keser (bu "donma" değil kopma olur) |

## 3. Hipotezler (kanıt gücüne göre)

**H1 — Ağ aktarımı anlık bit hızının altına düşüyor (en olası).** Seed sayısı yüksek görünse de bağlanan eş ≤ 25, torrent tarafında 64 MiB'lik dar pencere ve rastgele dinleme portu ile sadece giden bağlantılar. 4K/remux'ta birkaç yavaş parça mpv'nin tamponunu boşaltır → `paused-for-cache` → spinner. Belirti: donma anında overlay'de "Xs buffered" sıfıra yakın, hız düşük.

**H2 — Decode/GPU darboğazı (ikinci olası, özellikle 4K HEVC HDR).** gpu-next + tone-mapping + deband + spline36 + (NVIDIA'da) 2x VSR filtresi. Belirti: tampon dolu ("30s+ buffered"), hız normal ama görüntü takılıyor/kare atlıyor, ses devam edebiliyor; CPU/GPU %100.

**H3 — Motor tarafı kopma.** Aynı hash için ayrıntı çözücü/doğrulayıcı `dropTorrent` çağırırsa veya 30 s okuyucusuz kalırsa torrent düşer; mpv akış sonu görür. Belirti: donma değil, oynatma biter/hata.

**H4 — Sezon paketi parça seçimi.** TorrServer yalnız okuyucu konumunun çevresindeki parçaları ister; mpv'nin 512 MiB ileri okuması bu konumu ileri taşıdığı için ağ hızı yeterliyse sorun olmaz. Düşük olasılık; H1'in alt durumu.

Kanıt eksikliği: bu makinede hangi hipotezin gerçekleştiği **ölçülemiyor**, çünkü donma anındaki hız/eş/tampon/hwdec değerleri hiçbir yere yazılmıyor.

## 4. Önerilen sıra (Phase 1 → düzeltme)

1. **Teşhis kaydı (küçük, önce bu).** `paused-for-cache` ve `core-idle` geçişlerinde, ayrıca her 5 s'de: konum, `demuxer-cache-time`, TorrServer hız/eş/seed/preloaded, `hwdec-current`, `frame-drop-count`, `vo-delayed-frame-count` değerlerini `%APPDATA%\BOATFLIX\logs\playback.log` dosyasına yaz; TorrServer stdout'unu da `torrserver.log`'a yönlendir. Bir donma yaşandıktan sonra log, H1/H2/H3'ü ayırır. Kabul: bir donma sonrası logda stall başlangıcı ve o andaki değerler okunur.
2. **H1 doğrulanırsa:** uygulama başlangıçta `settings.json` yazsın: `CacheSize` 256–512 MiB (RAM; `UseDisk` kapalı kalır), `ConnectionsLimit` 60–100, `PeersListenPort` sabit (ör. 32400) + UPnP, `ReaderReadAHead 95` korunur. Windows'ta P2P önbellek ayarını bu değere bağla ya da seçeneği masaüstünde gizle. Oynatmaya başlamadan önce kısa ön tampon (örn. 8–10 s video) bekle. Kabul: aynı kaynakta donma sayısı/rebuffer süresi önce/sonra tablosu.
3. **H2 doğrulanırsa:** 2160p'de `deband` ve VSR 2x'i kapat (yalnız ≤1080p'de aç), `vd-lavc-threads` çekirdek sayısına göre, hwdec başarısızsa yazılıma düşüşü logla; ayarlara "Hafif işleme" anahtarı. Kabul: aynı dosyada `frame-drop-count` artışı durur.
4. **H3:** `startStream` lease'i `api.addTorrent` öncesinde alsın (analiz raporu O5). Küçük, bağımsız.

Her adım tek değişiklik, önce yerel paket ve sizin testiniz.
