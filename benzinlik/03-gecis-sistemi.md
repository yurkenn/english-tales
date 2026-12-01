# Klip geçişleri: analiz ve kurallar (30 Kasım bölümünden)

## Ölçümler (her kesmenin iki yanındaki kare)
| Kesme | Ne değişiyor | Ölçüm |
|---|---|---|
| K1 → K2 | Scooter camın önünden bir anda pompanın yanına ışınlanıyor, çaydan çıkan buhar kayboluyor | kare farkı 6,6 (en kötü) |
| K2 → K3 | Kedi uyanık ve oturur haldeyken bir anda uyuyor, kuryenin konumu değişiyor | 4,9 |
| K3 → K4 | Neredeyse aynı (K3 bitiş karesi olarak G3 verildi) | 3,6 (en iyi) |
| Ses | K1–K2 −34 LUFS, K3–K4 −15 LUFS: kesmede **19 dB sıçrama** | en çok göze/kulağa batan |
| Renk/ışık | Flow her klibi kaynak görselden ~%3 daha parlak ve biraz kırmızı açıyor | küçük ama birikiyor |
| Kamera | Kadraj kaymıyor (tavan bölgesi farkı ~2) | sorun değil |

## Asıl neden
1. **Her klip önceden çizilmiş sabit bir görselden (G1/G2/G3) başlıyor.** Ama bir önceki klip o görselde bitmiyor: Flow karakterleri 4–8 saniyede başka yere götürüyor. Sonraki klip G2'den başlayınca her şey "geri sarılıyor". K3'te başlangıç VE bitiş karesi verildiği için o geçiş temiz çıktı.
2. **Her klibin sesi Flow'da ayrı üretiliyor.** Konuşmasız klipler çok kısık, konuşmalı klipler çok yüksek geliyor.
3. Flow'un her üretimde rengi/pozlamayı biraz oynatması.
4. Promptta yasaklanmadığı için Flow sahneye fazladan araç/kişi/logo ekliyor.

## Kurulan sistem
**Üretim (Mac, gflow):**
- Zincirleme üretim: K1'i üret → **K1'in son karesini** çıkar → K2'nin başlangıç karesi o olsun → K2'nin son karesi K3'ün başlangıcı... Klipler sırayla üretilir, aynı anda değil. Bir klibin son karesi bozuksa (fazladan kişi vb.) o klip zinciri bozmadan önce yeniden üretilir.
- Hikâyenin kilit anları için bitiş karesi de verilir (ör. kurye tezgâhta = G3). Böylece hem başlangıç hem bitiş kilitlenir.
- Her prompta sabit "süreklilik" eki: `Locked static camera. Exactly one customer and one vehicle in the whole scene. No other people, cars or text. Keep lighting, colors and all objects exactly as in the start frame. The cat stays where it is unless told.`
- Konuşmalı klipler 8 sn, sessiz geçiş klipleri 4 sn.

**Kurgu (bulut, `kurgu/kurgu.py`, ücretsiz):**
- Renk eşleme: her klibin sabit bölgeleri (tavan + raflar) G1'in renk ortalamasına çekilir.
- Ses eşleme: her klip ölçülüp hedef seviyeye getirilir (sessiz klipler −24, konuşmalı −20 LUFS) + baştan sona tek bir sabit ortam sesi altında çalar.
- Kesmelerde 0,25 sn görüntü ve ses geçişi (xfade/acrossfade).
- Tarih, pompa sayacı, altyazı, zil: önceki gibi.

## İçeri/dışarı tutarlılığı (oguz'un 30 Kasım uyarısı)
Sorun: kurye içeride kasiyerle konuşurken camda dışarıda ikinci bir kurye görünüyor (7,8–10,4 sn); sonda kurye daha kapıdayken dışarıya başka bir motorcu geliyor.

**Neden:** Flow her klipte sahneyi baştan "hayal ediyor". Başlangıç karesinde dışarıda kurye varsa (G2) ve prompt "içeri giriyor" diyorsa, model bazen içeri girmiş kuryeyi yeni biri olarak çizip dışarıdakini de bırakıyor.

**Kurallar:**
1. **Durum tablosu:** Her bölüm için saniye saniye "kim nerede" tablosu yazılır (müşteri: yol / pompa / kapı / içeride / gitti; araç: yol / pompada / gitti). Klip promptu bu tabloyu açıkça söyler: "From the moment he enters, the forecourt outside the window is EMPTY except his parked scooter. Nobody else appears outside."
2. **Başlangıç karesi durumla uyumlu olmalı:** Müşterinin içeride olduğu klip, dışarıda kimsenin olmadığı bir kareden başlar (bir önceki klibin son karesi, o da kontrol edilmiş olarak).
3. **Kontrol adımı (her klip, kurgudan önce):** Videonun her 0,5 saniyesinden cam bölgesi büyütülmüş kareler çıkarılır, durum tablosuyla karşılaştırılır. Aynı kişi aynı anda iki yerdeyse ya da fazladan biri varsa klip reddedilir ya da kurgu yaması yapılır.
4. **Kurgu yaması (`yamalar`):** Kamera sabit olduğu için cam bölgesi aynı videonun temiz bir anından alınan görüntüyle kapatılabilir. Ama kasiyerin başı yamanın içine giriyorsa çift yüz oluşur; bu durumda yama küçük tutulur ve kalan kısım yeniden üretimle düzeltilir.
5. **Görüntüyü dondurma (`goruntu_bit`):** Klibin sonunda fazladan biri belirirse görüntü o andan önce dondurulur, ses devam eder.
