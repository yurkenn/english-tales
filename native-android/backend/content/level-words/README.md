# Seviye kelimeleri

- `words.tsv`: kelime, CEFR seviyesi (`-`: listede yok, yalnız hikâyede dokununca açılır), örnek cümle, 11 dilde anlam.
- `examples.tsv`: anlamı başka kaynaktan gelen (Kar Merdiveni, sözlük) ama örnek cümlesi olmayan kelimeler.
- Dosyaları değiştirdikten sonra: `python tooling/build_level_words.py`

Seviye ve konu kaynağı: The CEFR-J Wordlist Version 1.5. Compiled by Yukio Tono, Tokyo University of Foreign Studies.
Retrieved from https://github.com/openlanguageprofiles/olp-en-cefrj on 23/12/2026. Kaynak gösterildiğinde ticari kullanım
da ücretsizdir. `cefrj.tsv` o listenin burada kullanılan kısmıdır. Oxford 3000 listesinden veri alınmadı (02/01/2027: yalnız seviye karşılaştırması için bakıldı).

Anlamlar ve örnek cümleler Claude taslağıdır; ana dili konuşan biri incelemedi. Türkçe anlamlar 23/12/2026'da
FreeDict İngilizce-Türkçe sözlüğüyle karşılaştırıldı (yalnız denetim için, veri alınmadı): 758 kelimeden 82'sinde
farklı karşılık çıktı, hepsi eş anlamlı ya da daha güncel bir söyleyişti; 53 kelime o sözlükte yoktu. Sonradan eklenen baker, counter, folder ve sometimes bu karşılaştırmada yoktu.

02/01/2027: Harf Çarkı oyununda az kelimesi olan harfler için (B1 ve B2'de A, J, K, Q, U, V, Y, Z) CEFR-J'den 69 kelime eklendi.

02/01/2027: Oxford 3000 listesinde de geçen ama bizde olmayan kelimelerden 989'u CEFR-J'den eklendi (A1 31, A2 320, B1 492, B2 146; seviye CEFR-J'den, Oxford yalnız hangi kelimelerin eksik olduğunu görmek için). Ay ve gün adları, zamirler, yardımcı fiiller, edatlar ve aile uygulamasına uymayan kelimeler alınmadı.
