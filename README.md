# ئائىلە چەمبىرى (Aile Çemberi)

%100 doğal Uygurca (`ug`, RTL) arayüze sahip, **Samsung Find Hub** esintili, hızlı ve sonuç odaklı yerel Android aile konum takip uygulaması.

## Özellikler

- **Sonuç Odaklı Hızlı Arayüz:** Tam ekran harita, yüzer aile üye kartları ve yalnızca istendiğinde açılan detay/ayar pencereleri.
- **Her Zaman Görünen Aile Listesi:** Konum paylaşsın ya da paylaşmasın tüm aile üyeleri listede görünür; bir üyeye dokunduğunuzda canlı konum çağrısı sessizce arka planda çalışır.
- **Öncelikli Bağlantı ve Otomatik Çevrimdışı Yedekleme:**
  1. **Wi-Fi / Mobil İnternet:** Firestore üzerinden anlık konum çağrısı (`locatePings`) ve canlı senkronizasyon.
  2. **Otomatik Bluetooth / Wi-Fi Direct Ağı:** İnternet kesildiğinde veya bulut yanıtı geciktiğinde Google Nearby Connections üzerinden çok atlamalı (multi-hop) yerel ağ otomatik devreye girer.
  3. **Diğer Yedekler:** Önbellekteki çevrimdışı harita döşemeleri, donanımsal pusula radarı, QR kod ve SMS ile konum isteği/paylaşımı.
- **GitHub Releases Üzerinden Otomatik Güncelleme:** Uygulama açılışta `releases/latest/download/version.json` dosyasını (ve yedek olarak GitHub Releases API'sini) kontrol eder; yeni sürüm yayınlandığında uygulama içinden indirip kurar.

## Proje Yapısı

- `android-app/` — Kotlin + Jetpack Compose yerel Android uygulaması
- `firestore.rules` — Cloud Firestore güvenlik kuralları (5/5 bağımsız güvenlik denetimi)
- `firebase-blueprint.json` — Firestore veri şeması
- `server.js`, `src/` — İsteğe bağlı barındırma / indirme sunucusu

## Derleme ve Yeni Sürüm Yayınlama

1. `android-app/keystore.properties` dosyasını yerel olarak oluşturun (git'e eklenmez):
   ```properties
   storeFile=release.jks
   storePassword=...
   keyAlias=ailecemberi
   keyPassword=...
   ```
2. Release APK derleyin:
   ```bash
   cd android-app
   gradle testReleaseUnitTest assembleRelease
   ```
3. Yeni sürümü `vX.Y.Z` etiketiyle GitHub Releases altında yayınlayın ve `aile-cemberi-vX.Y.apk` ile `version.json` dosyalarını ekleyin. Kurulu cihazlar yeni sürümü otomatik algılar.
