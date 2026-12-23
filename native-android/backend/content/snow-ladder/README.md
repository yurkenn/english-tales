# Kar Merdiveni kelimeleri

- `words.tsv`: kelime, ilk çıkabileceği seviye, elle yazılmış İngilizce ipucu.
- `meanings.tsv`: oyundaki anlamı veren çeviriler. Türkçe dışındakiler taslaktır, ana dili konuşan biri kontrol etmelidir.
- Dosyaları değiştirdikten sonra: `python tooling/build_snow_ladders.py`

Seviyelerin kaynağı: The CEFR-J Wordlist Version 1.5. Compiled by Yukio Tono, Tokyo University of Foreign Studies.
Retrieved from https://github.com/openlanguageprofiles/olp-en-cefrj on 23/12/2026. Kaynak gösterildiğinde ticari kullanım
da ücretsizdir. Listede bulunmayan `hid`, `hung` ve `tied` elle seviyelendi. Oxford 3000 listesinden veri alınmadı.
