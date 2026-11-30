<p align="center">
  <img src="docs/logo.jpg" alt="Xime Logosu" width="600">
</p>

<h1 align="center">Xime - Android için Wubi / Pinyin Giriş Yöntemi</h1>

<p align="center">
  <a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.zh-TW.md">繁體中文</a> · <a href="README.tr.md">Türkçe</a>
</p>

<p align="center">
  <a href="https://gitcode.com/ximeiorg/Xime/releases"><img alt="Çin yansısı" src="https://img.shields.io/badge/China%20mirror-GitCode-FC5531?logo=git&logoColor=white"></a>
  <a href="https://github.com/ximeiorg/Xime/releases"><img alt="Sürüm" src="https://img.shields.io/github/v/release/ximeiorg/Xime?label=release&color=2ea44f"></a>
  <a href="https://github.com/ximeiorg/Xime/actions/workflows/build.yml"><img alt="Derleme" src="https://img.shields.io/github/actions/workflow/status/ximeiorg/Xime/build.yml?label=build"></a>
  <img alt="Android 9.0+" src="https://img.shields.io/badge/Android-9.0%2B%20%7C%20API%2028-3DDC84?logo=android&logoColor=white">
  <a href="LICENSE"><img alt="Lisans" src="https://img.shields.io/badge/license-GPL--3.0-blue"></a>
  <a href="https://rime.im/"><img alt="Rime" src="https://img.shields.io/badge/powered%20by-Rime-00A0E9"></a>
</p>

<p align="center"><b>Çin'deki kullanıcılar</b>: GitHub yavaşsa APK'yı <a href="https://gitcode.com/ximeiorg/Xime/releases"><b>GitCode yansısından</b></a> indirebilirsiniz — kod ve sürümler otomatik olarak senkronize edilir.</p>

[<img src="https://f-droid.org/badge/get-it-on.png"
    alt="F-Droid'den edinin"
    height="80">](https://f-droid.org/packages/com.kingzcheung.xime)


[Windows Sürümü](https://github.com/ximeiorg/XimeYao) | [Linux Sürümü](https://github.com/ximeiorg/XimeChe) | [Tahminli Metin Modeli](https://github.com/ximeiorg/predictive-text) | [El Yazısı Modeli](https://github.com/ximeiorg/ochwpro)

Wubi (五笔) ve Pinyin desteğiyle verimli Çince metin girişi için tasarlanmış, [Rime](https://rime.im/) motoru üzerine kurulu bir Android giriş yöntemidir.

---

> Bu giriş yöntemi hem Wubi (五笔) hem de Pinyin girişini destekler. Geliştirici öncelikli olarak Wubi kullanıp Pinyin'i yedek olarak kullandığı için kaynaklar daha çok Wubi ağırlıklıdır.

<table align="center">
  <tr>
    <td><img src="docs/Screenshot/full_keyboard_light.jpg" width="180"><br><p align="center">Tam Klavye (Açık)</p></td>
    <td><img src="docs/Screenshot/full_keyboard_dark.jpg" width="180"><br><p align="center">Tam Klavye (Koyu)</p></td>
    <td><img src="docs/Screenshot/全键盘_下滑_light.jpg" width="180"><br><p align="center">Kök Kaydırma</p></td>
    <td><img src="docs/Screenshot/shotcut_light.jpg" width="180"><br><p align="center">Hızlı İşlemler</p></td>
  </tr>
  <tr>
    <td><img src="docs/Screenshot/floating.jpg" width="180"><br><p align="center">Yüzen Klavye</p></td>
    <td><img src="docs/Screenshot/t9_pinyin.jpg" width="180"><br><p align="center">T9 Pinyin</p></td>
    <td><img src="docs/Screenshot/number.jpg" width="180"><br><p align="center">Sayısal Tuş Takımı</p></td>
    <td><img src="docs/Screenshot/symbol.jpg" width="180"><br><p align="center">Semboller</p></td>
  </tr>
  <tr>
    <td><img src="docs/Screenshot/hw.png" width="180"><br><p align="center">El Yazısı</p></td>
    <td><img src="docs/Screenshot/hw2.png" width="180"><br><p align="center">El Yazısı (Adaylar)</p></td>
    <td><img src="docs/Screenshot/voice.jpg" width="180"><br><p align="center">Sesli Giriş</p></td>
    <td><img src="docs/Screenshot/emoji.jpg" width="180"><br><p align="center">Emoji Klavyesi</p></td>
  </tr>
  <tr>
    <td><img src="docs/Screenshot/theme_light.jpg" width="180"><br><p align="center">Tema Ayarları (Açık)</p></td>
    <td><img src="docs/Screenshot/theme_dark.jpg" width="180"><br><p align="center">Tema Ayarları (Koyu)</p></td>
    <td><img src="docs/Screenshot/plugin_light.jpg" width="180"><br><p align="center">Eklenti Yöneticisi</p></td>
    <td><img src="docs/Screenshot/扩展商店.png" width="180"><br><p align="center">Eklenti Mağazası</p></td>
  </tr>
</table>

## Özellikler

- **Çoklu Giriş Şemaları** - Yerleşik Wubi 86/98, Pinyin ve karma şemalar; şema mağazası veya kablosuz içe aktarma yoluyla özel şemaları (Shuangpin, Stroke vb.) destekler
- **Rime Motoru** - Doğru Çince girişi için olgun ve güvenilir Rime giriş yöntemi motoruyla güçlendirilmiştir
- **Zengin Klavye Düzenleri** - QWERTY tam klavye, T9 Pinyin, Stroke 9-tuş, El Yazısı, Sayısal Tuş Takımı (hesap makineli)
- **Yüzen Klavye** - Sürükleme destekli, yarı saydam yuvarlatılmış tasarımlı yüzen kart stili
- **Sesten Metne** - Yerel çevrimdışı ASR (yerleşik akışlı zipformer2 motoru) ve çevrimiçi ASR eklentileri (FunAsr, Volc vb.)
- **Yapay Zeka Desteği** - Daha hızlı giriş için Transformer tabanlı tahminli metin
- **Sade Arayüz** - Material Design 3, birden fazla renk şemasına sahip açık/koyu temalar
- **Klavye Ayarı** - Ayarlanabilir klavye yüksekliği ve konumu
- **Araç Çubuğu Özelleştirme** - Özelleştirilebilir araç çubuğu düğme düzeni ve işlevleri
- **Dokunsal Geri Bildirim** - Ayarlanabilir ses ve titreşim yoğunluğu
- **Kaydırma Hareketleri** - Kaydırma hareketleriyle imleç taşıma, silme, sembol girişi
- **Pano Yöneticisi** - Hızlı gönderme ve sabitleme özellikli pano geçmişi
- **Pano Senkronizasyonu** - Eklentiler (WebDAV, ximed vb.) aracılığıyla uzak cihazlarla çift yönlü pano senkronizasyonu
- **Aday Kod İpuçları** - Öğrenmeye yardımcı olmak için adaylar için Wubi kodlarını gösterir
- **Kök Gösterimi** - Hafıza desteği için tuşlarda aşağı kaydırarak Wubi köklerini gösterir
- **Fiziksel Klavye Desteği** - Donanım/Bluetooth klavye kullanırken yüzen aday çubuğu
- **WebDAV Senkronizasyonu** - Şemaları ve ayarları WebDAV üzerinden yedekleyin ve geri yükleyin
- **Eklenti Mağazası** - Yerleşik mağaza üzerinden genişletilebilir Lua eklentileri (emoji, pano senkronizasyonu, çevrimiçi ASR vb.)

## Gereksinimler

- Android 9.0 (API 28) veya üzeri

## Kurulum

### İndir

Cihazınızın mimarisine uygun APK'yı seçin:
- **arm64-v8a**: Modern telefonlar (çoğu kullanıcı için önerilir)
- **armeabi-v7a**: Eski 32 bit telefonlar
- **x86_64**: Emülatörler
- **universal**: Tüm mimariler (daha büyük dosya boyutu)

### Sürümlerden (Releases)

1. En son APK'yı [Releases](https://github.com/ximeiorg/Xime/releases) sayfasından indirin
2. Uygulamayı yükleyin
3. Sistem giriş yöntemi ayarlarından Xime'ı etkinleştirin
4. Xime'ı geçerli giriş yöntemi olarak ayarlayın

> **Çin yansısı**: GitHub yavaşsa veya engelliyse GitCode yansısını kullanın — [depo](https://gitcode.com/ximeiorg/Xime) · [sürümler](https://gitcode.com/ximeiorg/Xime/releases). Kod, etiketler ve sürüm dosyaları otomatik olarak senkronize edilir.

### Eklentiler (İsteğe Bağlı)

Eklentiler, uygulamanın Ayarlar > Eklenti Mağazası bölümünden yüklenip etkinleştirilebilen Lua betik eklentileridir (`.xipk` formatında):
- **kaomoji**: Kaomoji metin ifadeleri
- **meme-bunny**: Komik tavşan çıkartma paketi (8 çıkartma)
- **xime-fluent-emoji**: Fluent UI 3D tarzı emoji eklentisi (222 özenle seçilmiş 3D emoji, 9 kategori)
- **funasr-asr**: Alibaba Bailian FunAsr çevrimiçi konuşma tanıma
- **volc-asr**: Volcano Engine çevrimiçi konuşma tanıma
- **webdav-clipboard-sync**: WebDAV tabanlı pano senkronizasyonu
- **ximed-clipboard-sync**: ximed-service tabanlı pano senkronizasyonu

Tam eklenti listesi için [Eklenti Merkezi](https://ime.ximei.me/plugin-list.html) sayfasına bakın veya doğrudan uygulamanın Ayarlar > Eklenti Mağazası bölümünden göz atıp yükleyin.

### Kaynaktan Derleme

1. Projeyi klonlayın ve APK'yı derleyin
2. Uygulamayı yükleyin
3. Sistem giriş yöntemi ayarlarından Xime'ı etkinleştirin
4. Xime'ı geçerli giriş yöntemi olarak ayarlayın

## Dokümantasyon

Ayrıntılı dokümantasyon için [https://ime.ximei.me](https://ime.ximei.me) adresini ziyaret edin.

- [SSS (FAQ)](https://ime.ximei.me/faq.html)
- [Rime Şemaları Listesi](https://ime.ximei.me/rime-list.html)
- [Eklenti Listesi](https://ime.ximei.me/plugin-list.html)
- [Yapay Zeka Modelleri Listesi](https://ime.ximei.me/model-list.html)

## Derleme

```bash
# Alt modüllerle birlikte klonlayın
git clone --recursive https://github.com/ximeiorg/Xime.git

# Çin yansısı (alt modüller hâlâ GitHub'a işaret eder — gerekirse .gitmodules dosyasını güncelleyin)
git clone https://gitcode.com/ximeiorg/Xime.git

# Veya mevcut bir klonda alt modülleri başlatın
git submodule update --init --recursive

# Release APK derleyin
./gradlew assembleRelease
```

## Teknoloji Yığını

- Kotlin
- Jetpack Compose
- Material Design 3
- Rime (librime)
- JNI (Yerel C++)

## Katkıda Bulunma

Katkılarınızı bekliyoruz! PR göndermeden önce lütfen [CONTRIBUTING.md](CONTRIBUTING.md) dosyasını okuyun.

Temel kurallar:
- **Önce bir Issue açın** — Tüm değişiklikler öncesinde bir Issue üzerinden tartışma gerektirir
- **Minimum değişiklik** — PR'lar yalnızca gereken en az değişikliği içermelidir
- **GPG imzalama** — Tüm commit'ler GPG ile imzalanmış olmalıdır

## Teşekkürler

- [Rime](https://rime.im/) - Giriş yöntemi motoru
- [Trime](https://github.com/osfans/trime) - Yapılandırma referansı
- [fcitx5-android](https://github.com/fcitx5-android/fcitx5-android) - Klavye düzeni referansı
- [onnxruntime](https://github.com/microsoft/onnxruntime) - Tahminli metin ve konuşma tanıma modelleri için ONNX çıkarım çalışma zamanı

## Lisans

GPLv3 Lisansı

Telif Hakkı © 2026 Kingz Cheung

Xime adı, logosu ve diğer marka varlıkları GPLv3 lisansı kapsamında **değildir**.
Ayrıntılar için [TRADEMARKS.md](TRADEMARKS.md) dosyasına bakın.
