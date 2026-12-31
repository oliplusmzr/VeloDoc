# VeloDoc

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Privacy](https://img.shields.io/badge/İnternet%20İzni-YOK%20(100%25%20Çevrimdışı)-00C853)
![License](https://img.shields.io/badge/License-GPLv3-blue.svg)

**VeloDoc**, Android için sıfırdan **Kotlin** ve **Jetpack Compose (Material 3)** ile geliştirilmiş; hafif, 120Hz akıcılığında çalışan, reklamsız ve **%100 çevrimdışı** bir belge okuyucu ve düzenleyicisidir.

---

## ✨ Özellikler

* **Hızlı PDF Görüntüleyici:** Android'in yerel `PdfRenderer` motoruyla anlık sayfa çizimi, akıcı yakınlaştırma (pinch-to-zoom), sayfa içi metin seçme/kopyalama ve Chrome tarzı sarı/turuncu vurgulu **PDF içi arama (Ctrl+F)**.
* **Fotoğraftan PDF Oluşturma:** Galeriden çoklu fotoğraf seçerek veya kameradan çekim yaparak yerel `PdfDocument` API'si ile anında çok sayfalı A4 PDF oluşturma, sayfa sıralama ve kaydetme.
* **Office Belgeleri (DOCX, XLSX, PPTX):** Ağır üçüncü parti motorlar olmadan doğrudan OOXML ayrıştırıcı ile hızlı okuma; **PPTX** dosyalarında gömülü görselleri görüntüleme ve yatay kaydırmalı tam ekran **Sunum Modu**.
* **Metin & Kod Editörü:** `TXT`, `MD`, `CSV` ve `JSON` dosyalarını okuma, düzenleme, üzerine kaydetme veya "Farklı Kaydet" desteği.
* **Kaldığın Yerden Devam Et:** Belgelerdeki son okuma konumunu otomatik olarak hatırlar.
* **Material 3 & Kişiselleştirme:** Sistem / Açık / Koyu tema seçimi, Android 12+ için **Material You (Dinamik Renk)** desteği, tek dokunuşla önbellek temizleme ve Türkçe / İngilizce dil desteği.

---

## 🔒 Gizlilik: Sıfır İnternet İzni

VeloDoc, `AndroidManifest.xml` dosyasında **`INTERNET` iznini hiç istemez.**

* Reklam yok.
* Analitik, telemetri veya çökme takip SDK'sı yok.
* Belgeleriniz hiçbir sunucuya yüklenmez; tüm okuma, arama ve PDF oluşturma işlemleri tamamen cihazınızda gerçekleşir.

---

## 📥 Kurulum

### 1. Hazır APK İndir
En güncel derlemeyi [Releases](https://github.com/oliplusmzr/VeloDoc/releases) sayfasından veya [Actions](https://github.com/oliplusmzr/VeloDoc/actions) sekmesindeki son başarılı derlemenin **Artifacts** bölümünden indirip cihazınıza kurabilirsiniz.

### 2. Kaynak Koddan Derleme
Projeyi kendi bilgisayarınızda derlemek için **JDK 17** ve **Android SDK** gereklidir:

```bash
git clone [https://github.com/oliplusmzr/VeloDoc.git](https://github.com/oliplusmzr/VeloDoc.git)
cd VeloDoc
gradle assembleDebug