# HyperOSThemes Otomatik Tema İndeksleyici

Bu klasör, açık kaynak HyperOS/MIUI temalarını belirli aralıklarla otomatik tarayıp `catalog/themes.json` dosyasını güncelleyen Python botunu içerir.

## Nasıl Kullanılır?
1. Bu projeyi kendi GitHub repona yükle.
2. `indexer/sources.json` dosyasına eklemek istediğin GitHub arama sorgularını veya kendi JSON besleme linklerini yaz.
3. `.github/workflows/update-themes.yml` dosyası **her 6 saatte bir** otomatik çalışarak `catalog/themes.json` dosyasını günceller.
4. Oluşan Raw JSON bağlantısını Android uygulamasındaki **Ayarlar → Uzak Katalog (themes.json) URL** alanına yapıştır.

## Yerelde Çalıştırmak İçin
```bash
python3 indexer/index_themes.py
```
