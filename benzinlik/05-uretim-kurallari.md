# Benzinlik: üretim kuralları ve prompt şablonları (stil 2)

Bu dosya her bölüm için tek kaynak. Codex, Antigravity, Claude kim üretirse üretsin bu adımları sırayla uygular. 30 Kasım ve 1 Aralık bölümlerinde yaşanan her hata aşağıda bir kurala bağlandı.

## 0. Yaşanan hatalar ve karşılık gelen kural
| Hata | Nerede | Kural |
|---|---|---|
| Müşteri pompadan pencereye ışınlandı, araba yer değiştirdi | 1 Ara, 4,0 sn | R1 zincirleme, R2 durum tablosu |
| Klip geçişinde ortam sesi kesildi, kısa sessizlik | 1 Ara, 4 ve 12 sn | R8 ses yatağı |
| Video müşteri kadrajdan çıkarken bitti | 1 Ara, son | R9 kapanış |
| Fiyat sayacı ve "Bugünün kalıbı" yok | 1 Ara | R10 zorunlu katmanlar |
| İçerideki müşteri dışarıda da göründü, fazladan motorcu | 30 Kas | R2, R5 kontrol |
| Klipler arası 19 dB ses sıçraması, renk kayması | 30 Kas | R8, R7 |
| Logo, plakada uydurma yazı, fazladan kişi | 30 Kas görseller | R4 yasak listesi |

## 1. Değişmez sahne kartı (her prompta aynen kopyalanır)
```
SCENE BIBLE (never change): Vertical 9:16 cozy stylized 3D animated film look, soft cinematic lighting, NOT photorealistic. Night. Inside a small roadside gas station market on a forested mountain highway (Bolu mountain, Turkey). Camera fixed inside the shop, slightly above eye level, behind and slightly left of the shopkeeper, looking out through a large front window with an open sliding night service window in the middle. Shopkeeper "Rıza Usta": elderly Turkish man, grey hair, dark brown wool beanie, burgundy cable-knit cardigan, sits on a red bar stool with his back to the camera. On the wooden counter: steaming tulip glass of tea on a saucer, copper samovar and simit display box on the left, old beige cash register on the right, orange tabby cat sleeping on a plaid blanket at the right corner. Pendant lamp top left, red neon sign "DAĞ YOLU PETROL" top right inside the glass. Outside: white fuel canopy with downlights and two red pumps on the right, wet road curving into snowy pine forest. Foreground shelves with chips, chocolate and water bottles bottom left and right. Warm amber light inside, cold blue-navy outside.
```

## 2. Bölüm akışı (sırayla, atlanmaz)
1. **Hava ve tarih:** O günün Bolu Dağı havası (WebSearch, tvbolu.com.tr). Rozet metni buna göre: `BOLU DAĞI • 1 ARALIK • KARLI GECE`.
2. **Müşteri kartı:** araç (marka logosu yok, plaka boş), kıyafet, yüz, ses tonu. Tek cümlelik tarif her prompta aynen girer.
3. **Durum tablosu (R2)** ve **klip planı** yazılır, sonra görseller, sonra klipler.
4. **Görseller (Codex, oguz'un seçtiği "6.2 sol" ayarıyla):** S1 boş sahne, ihtiyaç varsa S-son (müşteri pencerede). S1 dışındakilerin hepsi S1 düzenlemesi.
5. **Klipler (Google Flow, gflow ile, Omni omni-1.2-flash; başka video aracı kullanılmaz):** her klip bir öncekinin son karesinden başlar (R1).
6. **Kontrol (R5)**, sonra **kurgu (R7–R10)**, sonra teslim.

## 3. Kurallar
**R1 Zincirleme.** Sadece ilk klip S1'den başlar. Sonraki her klip, bir önceki klibin **son karesinden** (`ffmpeg -sseof -0.05 -i K1.mp4 -frames:v 1 K1_last.png`) başlar. Müşterinin konum değiştirdiği kilit anlar için bitiş karesi de verilir. Ayrı çizilmiş bir görselle klip başlatmak yasak (1 Aralık'taki sıçramanın sebebi buydu). Klipler aynı anda değil, sırayla üretilir.

**R2 Durum tablosu.** Her klip için başta ve sonda kimin nerede olduğu yazılır. Bir klibin "son durumu", sonrakinin "başlangıç durumu" ile birebir aynı olmalı. Konum değişiyorsa (pompa → pencere, araba park yerine) bu değişim **bir klibin içinde ekranda** gösterilir, kesmede değil.

Örnek (1 Aralık):
| Klip | Başta | Sonda |
|---|---|---|
| K1 (sessiz) | araba pompada, adam yakıt dolduruyor | aynı |
| K1b (sessiz geçiş) | aynı | araba geride park, adam pencerede, su+cips tezgâhta |
| K2 (konuşma) | adam pencerede | adam pencerede, para tezgâhta |
| K3 (konuşma + çıkış) | adam pencerede | adam gitti, araba yerinde ya da yola çıkıyor |

**R3 Klip süresi.** Konuşmalı klip 8 sn, en fazla 3–4 replik (bir klipte toplam konuşma ≤ 6 sn). Sessiz geçiş 4–8 sn. Diyalog repliği kısa ve A1–A2 seviyesinde.

**R4 Yasak listesi (her prompta aynen):**
```
CONTINUITY: Locked static camera, no camera movement, no zoom. Keep framing, lighting, colors and every object exactly as in the start frame. Exactly one customer and one vehicle in the whole scene; no other people, animals or vehicles appear inside or outside. The shopkeeper stays on his stool; the cat stays asleep in its spot; the tea keeps steaming. No logos, no brand names, blank licence plate, no extra text or subtitles. Characters keep the same face, clothes and colors for the whole clip.
```

**R5 Kontrol (her klip, kurgudan önce).** Her 0,5 saniyeden bir kare çıkarılır, cam bölgesi büyütülerek bakılır:
- müşteri ve araba durum tablosundaki yerde mi, ikinci kopya var mı;
- kişi ya da araç bir karede sıçrıyor mu;
- logo veya yazı belirmiş mi;
- konuşma ağız hareketiyle uyumlu mu, replikler eksiksiz mi;
- son kare temiz mi (bir sonraki klibin başlangıcı olacak).

Hata varsa klip reddedilir ve aynı prompt + aynı başlangıç karesiyle yeniden üretilir. Küçük hata kurguda yamalanır (03-gecis-sistemi.md).

**R6 Kredi.** Flow omni-1.2-flash 720p: 4 sn = 12, 8 sn = 24 kredi. Harcamadan önce oguz'a tahmini yazılır. Mac oturumu yalnızca oguz'un kendi yazdığı, kredi sınırı içeren onayı kabul eder.

**R7 Renk.** Kurgu her klibin sabit bölgelerini (tavan + raflar) S1'e eşitler.

**R8 Ses yatağı.** Klip seslerinin altına baştan sona tek, kesintisiz bir ortam sesi döşenir (kar/rüzgâr + dükkân uğultusu). Klipler ölçülüp hedefe çekilir (sessiz −24, konuşmalı −20 LUFS). Her kesmede 0,25 sn görüntü ve ses geçişi. Kesmede sessizlik ya da uğultunun kaybolması kabul edilmez.

**R9 Kapanış.** Müşteri çıktıktan sonra en az 2,5 sn sakin plan: dükkân, kar, çay buharı, araba farlarının uzaklaşması. Bu kısım ya son klibin sessiz kuyruğu ya da ayrı 4 sn'lik sessiz klip. "Bugünün kalıbı" kartı bu sakin bölümün üstüne gelir.

**R10 Zorunlu katmanlar (kurgu ekler):**
- üstte tarih/yer/hava rozeti (ilk saniyeden sona);
- yakıt doldurma sırasında pompa sayacı (litre, ₺/L, toplam; o günün gerçek fiyatı);
- EN beyaz + TR sarı altyazı, konuşan adı küçük etiket;
- son 2,5 sn "Bugünün kalıbı" (bölümün ana cümlesi, EN + TR);
- yazılar IG/TikTok güvenli alanında (üst 220 px, alt 450 px, sağ x>940 boş).

## 3b. Paylaşım
Her bölüm tek paylaşım paneline eklenir (kapak, video indirme, açıklama). Saat: **her gece 22:00** (masallar 20:00'de). Kapak: müşterinin pencerede göründüğü kare + "GECE BENZİNLİĞİ / Bolu Dağı · tarih" yazısı, altyazısız bir an seçilir.

## 4. Prompt şablonları

### Codex görsel (S1)
```
<SCENE BIBLE>
Outside is EMPTY: no people, no vehicles. No logos, no extra text, no watermark. Output exactly 9:16 portrait.
```

### Codex görsel düzenleme (S-son)
```
EDIT the attached image. Keep every existing object, the camera, framing and lighting in the exact same pixel position. The ONLY change: <müşteri kartı> stands outside at the open service window facing the camera and the shopkeeper, <eşyalar> on the counter; <araç kartı> parked <yer>, empty. No other people or vehicles, no logos, blank plate.
```

### Flow klibi
```
<SCENE BIBLE>
<CONTINUITY>
START STATE: <durum tablosundaki başlangıç>.
ACTION (in order, timed): 0–2 s <...>; 2–5 s <...>; 5–8 s <...>.
END STATE: <durum tablosundaki son>. The last frame must show exactly this.
DIALOGUE (English, natural, slow and clear for learners; only these lines, no extra words):
Shopkeeper (warm, slightly raspy elderly voice): "<...>"
Customer (<ses tonu>): "<...>"
AUDIO: <ortam sesleri>. No music.
```
Konuşmasız klipte DIALOGUE yerine: `No speech at all.`

### Kontrol listesi (teslimden önce)
- [ ] her kesmede iki yandaki kareler aynı durumda (R1, R2)
- [ ] cam taraması temiz (R5)
- [ ] ses yatağı kesintisiz, kesmelerde boşluk yok (R8)
- [ ] sonda ≥ 2,5 sn sakin kapanış + kalıp kartı (R9)
- [ ] rozet, fiyat sayacı, altyazılar, güvenli alan (R10)
