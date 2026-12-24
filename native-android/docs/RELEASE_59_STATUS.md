# 59 / 2.5.0

**Canlıda.** 13 Aralık 2026'da %100 dağıtımla üretime gönderildi, incelemeden geçti; herkese açık Play sayfası 2.5.0 gösteriyor. Uygulama kaynak commit'i: `e0026859` (master).

## İçerik

Sihirli Kutu animasyonlu hikâyesi, üç yeni oyun, A1 hikâyeleri ve kelimeler için kayıtlı ses, yenilenen Premium ekranları, "Kelimelerimin peşinde" ve haftalık hafıza kontrolü. Önceki yayın 58 / 2.4.1 (`codex/chunkybox-hotfix`, `55d3b518`); içindeki düğme düzeltmesi master'da var. Sunucu değişikliği yok. Üretimde `get_energy_policy` 13 Aralık'ta `enabled: true` döndürdü; yani Premium ve okuma hakları canlıda zaten açık.

## Kanıt

- GitHub: PR #200'ün son commit'inde bütün işler geçti. Yerelde 534/534 cihaz testi; Premium kapalı ve açık, normal ve 320x640 ekranda.
- İmzalı paket `verify_release.py --expected-version-code 59` denetiminden geçti: APK 22.965.937 bayt, AAB 30.068.100 bayt, AAB SHA-256 `6625a7158aa3d2b8fedc485d63cb3d675a9f2f671ab12354e3918d13e300614a`. R8 mapping Crashlytics'e yüklendi. [Rapor](release-evidence/2026-12-13-59-2.5.0.json)
- Güncelleme denemesi (Android 16 emülatör, misafir): 58 kuruldu, bir hikâye bitirildi, bir kelime kaydedildi, üstüne 59 kuruldu. Seri, biten hikâye, kayıtlı kelime, günlük plan ve kalan okuma hakkı korundu. Aynı pakette hikâye, oyun, hafıza kontrolü ve Premium ekranı çökmeden açıldı.

## Denenmeyenler

- Gerçek satın alma, deneme süresi ve iptal. Uygulama sahibi bunu canlıda denemeye karar verdi.
- Hesapla giriş yapmış bir kullanıcının güncellemesi ve gerçek telefon.

## Satıcı durumu (trader status)

13 Aralık'ta hesap “trader” olarak beyan edildi. Uygulama beyanı, kullanım koşulları olarak `https://englishtales-app.web.app/subscription-terms.html` ile incelemeye gönderildi; bu kayıt yazıldığında sonucu bekleniyordu.
