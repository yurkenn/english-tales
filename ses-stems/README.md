# Müziksiz ses parçaları (4 tanıtım reeli)

Hepsi 44,1 kHz, 16 bit, stereo (iki kanal aynı), süre ve zamanlama final mp4 ile birebir.
Her dosya final miksle aynı kazanç ve aynı sınırlayıcıdan geçti; yalnız müzik çıkarıldı.
Kontrol: aynı yolla yeniden kurulan tam miks, final mp4 sesinden çıkarılınca artık -58…-68 dB (sinyal ≈ -20 dB). Yani zamanlama ve seviye örnek düzeyinde tutuyor.

| Reel | Final mp4 | Süre | Dosyalar |
|---|---|---|---|
| fun/funny | `01-fun-funny/render/reel-fun-funny.mp4` | 19,000 s | `fun-funny_voice+sfx.wav`, `fun-funny_voice.wav` |
| Sihirli Kutu 1 · Uyan Mimo | `02-sihirli-kutu/render/wake.mp4` | 29,867 s | `wake_voice+sfx.wav`, `wake_voice.wav`, `wake_timing.json` |
| Sihirli Kutu 2 · Saklambaç | `02-sihirli-kutu/render/hide.mp4` | 29,467 s | `hide_voice+sfx.wav`, `hide_voice.wav`, `hide_timing.json` |
| Sihirli Kutu 3 · Zıplamalar | `02-sihirli-kutu/render/jump.mp4` | 29,433 s | `jump_voice+sfx.wav`, `jump_voice.wav`, `jump_timing.json` |

`*_voice+sfx.wav` = konuşma + efektler (yeni müzik bunun altına konur). `*_voice.wav` = yalnız konuşma.
Efekt tek başına gerekirse: voice+sfx − voice. Kaynak klasörlere dokunulmadı; `scripts/` bu dosyaları üreten kopyalar.

## fun/funny (01-fun-funny)

Kurgu `build.sh`, ses `ses.py` (48 kHz mono iç miks → `build/mix.wav`, mp4'e AAC 192k).
- **Konuşma**, iki kaynaktan, her biri bir kez:
  - `kaynak/fun-funny.mp4` 0–4,47 s → reelde 0 s'de (giriş 4 ms, çıkış 200 ms fade). Bu Flow/Instagram videosu.
  - `kaynak/uygulama-sahne.mp4` 4,417–8,292 s → reelde 9,90 s'de (giriş 30 ms, çıkış 180 ms fade). Uygulamanın sahne videosu.
- **Müzik** (`bed`): ses.py'de sentezlenen Re majör fon, 4,5 s'de başlar, 9,35–9,85 arası kısılıp kapanır, 14,4'te döner, 16,8'de son akor. Kazanç: konuşmanın 13 dB altı (g=0,249).
- **Efektler**: geçiş hışırtısı 5,40 s (0,42 s, kazanç 0,16); dokunuş 9,40 s; başarı zili 13,767 s ve 13,917 s.
- **Son işlem**: tepe 0,9'a normalize → -15 LUFS'e +2,9 dB → alimiter limit 0,78, attack 4 ms, release 70 ms.

Replikler (fun-funny_voice.wav, whisper + sessizlik ölçümü):

| Başla | Bit | Kim | Replik | Kaynak |
|---|---|---|---|---|
| 0,08 | 3,00 | Pip | Tali, your birthday party was so funny! | fun-funny.mp4 |
| 3,00 | 4,41 | Tali | Did people laugh at me? | fun-funny.mp4 |
| 9,92 | 11,07 | Tali | You mean fun! | uygulama-sahne.mp4 |
| 11,07 | 13,45 | Pip | Oh, got it! You're a really fun clown! | uygulama-sahne.mp4 |

**Ayrılamayan kısım:** bu iki kaynak videonun kendi sesinde müzik konuşmanın altına gömülü; ayrı konuşma dosyası yok (uygulama da sahne başına tek mp4 taşıyor). Bu yüzden fun-funny_voice.wav, 0–4,47 ve 9,90–13,78 aralıklarında kaynakların kendi fon müziğini de içeriyor. Temiz konuşma için ya bir kaynak ayırma modeli (Demucs gibi, indirme gerekir) ya da bu dört repliğin yeniden seslendirilmesi gerekir.

## Sihirli Kutu 1-3 (02-sihirli-kutu)

Kurgu ve zamanlama `sahne.py build()`, ses `ses.py mix()` (48 kHz mono → `render/<video>.wav`, mp4'e AAC 192k).
- **Konuşma**: uygulamanın ses paketi `ses/*.m4a` (`ses/index.json` konuşmacı+metinden dosyaya). Temiz, müziksiz. Her klip baştaki/sondaki sessizlik kırpılır, en yüksek %60 bölümün RMS'i 0,16'ya eşitlenir, 5 ms fade.
- **Müzik**: ses.py'de sentezlenen fon (her videoya ayrı tempo/ton), konuşmanın 14 dB altı; konuşma varken ayrıca ~5 dB duck; kapanıştan 2,9 s önce son akor.
- **Efektler**: soru tıkırtıları (quiz bitişinden 3,4 s önce, 1,133 s arayla 3 kez), dokunuş (tap anı), doğruysa 4 notalı arpej, yanlışsa iki notalı "ıh-ıh" (dokunuştan 0,12 s sonra), özet zili (recap ve +0,12 s).
- **Son işlem**: tepe 0,95 sınırı → -15 LUFS'e kazanç (wake +4,9, hide +5,4, jump +5,1 dB) → aynı alimiter.

Tüm replik ve dokunuş zamanları `*_timing.json` içinde. Özet:

**wake** (open / close / shake): 0,12–3,62 Can "Oh no! The show starts now. Mimo is asleep!" · 4,07–5,15 soru "What do you say to Mimo?" · dokunuşlar 8,32 / 12,72 / 16,28 · 9,04–11,86 Can "The box is open, but Mimo is still asleep!" · 13,43–15,44 Ece "It's already closed. Zzz…" · 17,01–19,45 Mimo "Who's shaking my box? I'm awake!" · 19,87–21,83 Ece "Good morning, Mimo! It's showtime!" · özet 22,27 · kapanış kartı 26,47.

**hide** (in front of / behind / next to): 0,12–1,60 Mimo "Quick! Where can I hide?" · 2,90–3,98 soru · dokunuşlar 7,15 / 11,98 / 15,35 · 7,87–11,14 Can "I can see you! You're in front of the box." · 12,71–14,51 Can "You're next to the box. I can see you!" · 16,08–18,72 Can "Where is Mimo? I can't see him!" · 19,14–21,43 Mimo "I'm behind the box. Hee hee!" · özet 21,87 · kart 26,07.

**jump** (once / twice / three times): 0,12–2,12 Ece "Today the magic number is two!" · 2,90–3,98 soru · dokunuşlar 7,15 / 11,85 / 15,78 · 7,87–11,01 Mimo "I jumped once. The box is still closed!" · 12,58–14,94 Can "That's three times. Too many!" · 16,51–18,67 Can "Twice! The box is open!" · 19,09–21,37 Can "What a show! Thank you, Mimo!" · özet 21,83 · kart 26,03.

Sihirli Kutu'da ayrılamayan bir şey yok: müzik sentezlendiği için tamamen çıkarıldı.

## Mini oyunlar (04-mini-oyunlar)

Kurgu ve ses `oyun.py` (`kurgu.json`'dan okur; müzik ve efekt sentezi `02-sihirli-kutu/ses.py`). 48 kHz mono iç miks → `render/<oyun>.wav`, mp4'e AAC 192k. Ekran kayıtlarının kendi sesi kullanılmıyor; bütün ses sentez.
- **Müzik**: `ses.bed()` fonu (`kurgu.json` `muzik` stili), kazanç 0,07/rms; listen'da kelime okunurken fon %65 kısılır.
- **Efektler**: dokunuş tıkı (`dokun`), doğru arpeji (`hit`), yanlış "ıh-ıh" (`miss`), soru tıkırtıları, özet ve kapanış zili. Kaynak saniyeleri kesim/hız tablosuyla reel saniyesine çevrilir; çevrilmiş zamanlar `*_timing.json` `events` içinde.
- **Son işlem**: tepe 0,9 → -16 LUFS'e kazanç (scoops +6,7, shutter +6,9, airmail +6,8, listen +6,3 dB) → alimiter limit 0,75, attack 4 ms, release 70 ms.
- Kontrol: yeniden kurulan tam miks final mp4'ten çıkarılınca artık -58…-72 dB.

| Reel | Final mp4 | Süre | Konuşma | Dosyalar |
|---|---|---|---|---|
| Dondurma tezgâhı | `render/scoops.mp4` (TikTok: `scoops-tiktok.mp4`, aynı ses) | 33,033 s | yok | `scoops_voice+sfx.wav` |
| Tam o an | `render/shutter.mp4` (TikTok: `shutter-tiktok.mp4`, aynı ses) | 32,600 s | yok | `shutter_voice+sfx.wav` |
| Ada postası | `render/airmail.mp4` | 32,467 s | yok | `airmail_voice+sfx.wav` |
| Okunmayan harfler / knife | `render/listen.mp4` | 34,667 s | var | `listen_voice+sfx.wav`, `listen_voice.wav` |

Konuşmasız üç reelde `_voice.wav` tamamen sessiz olacağı için eklenmedi; `_voice+sfx.wav` orada yalnız efekt.

**listen konuşması**: uygulamanın ses paketindeki kelime kayıtları (`kaynak/ses/knife|thumb|castle.wav`, apk `assets/voice`). ElevenLabs, model `eleven_v4`, konuşmacı `narrator`; paketin kayıtlı üretimlerinde ses "Bella - Professional, Bright, Warm". Kokoro değil. (Bu üç kelimenin üretim kaydı repoda yok; aynı narrator paketinden geldikleri için büyük ihtimalle aynı Bella sesi.)

| Başla | Bit | Kelime |
|---|---|---|
| 0,300 | 0,957 | knife |
| 1,800 | 2,457 | knife |
| 7,100 | 7,757 | knife |
| 8,800 | 9,372 | thumb |
| 10,430 | 11,002 | thumb |
| 15,830 | 16,402 | thumb |
| 17,530 | 18,151 | castle |
| 18,960 | 19,581 | castle |
| 24,660 | 25,281 | castle |
| 27,517 | 28,174 | knife (özet) |
| 28,617 | 29,189 | thumb (özet) |
| 29,717 | 30,338 | castle (özet) |
