# Corvid Android uygulaması

Corvid'i telefondan yönetmek ve telefonla Corvid'e yayın göndermek için. Android 8 ve üstü.

## Ne yapar

- **Kanallar:** her kanalda ne yayında (ana kaynak, yedek yayın, bekleme görseli), bit hızı ve yayın hedefleri.
- **Kanal ekranı:** önizleme (sessiz başlar), kaynak / yedek / bekleme görselinin durumu ve hat kalitesi,
  Bağlan / Bağlantıyı kes (sorar), kayıt, yayın hedeflerini açıp kapama. Paneldeki kurallar birebir aynı:
  yedekler kaynak yayına çıkınca (en geç 20 sn sonra) başlatılır.
- **Yayın yap:** telefonun arka/ön kamerası ya da **USB capture kart** (UVC; HDMI → USB kartlar, USB kameralar)
  ile Corvid'e SRT veya RTMP yayın. Kanalların ana kaynak ve yedek adresleri (anahtarıyla) listeden seçilir
  (yönetici hesabı); diğer hesaplarda adres elle girilir. Hat kaldırmazsa bit hızı kendisi düşer, bağlantı
  koparsa 5 sn'de bir yeniden dener. Ekran kapansa da yayın sürer (bildirimde "Durdur").
  Yön: yatay (16:9; telefon dik tutulur, görüntünün ortasındaki yatay bant gider), dikey (9:16) ya da
  telefona göre.
- **Yayın ayarları:** OBS'teki gibi elle: çözünürlük, kare hızı, Mbit/s olarak bit hızı, anahtar kare
  aralığı, H.264/H.265, profil, donanım kodlayıcı (varsayılan) ya da yazılım; ses bit hızı, örnekleme,
  yankı/gürültü giderme; otomatik bit hızı ve SRT gecikmesi.
- **Ayarlar:** yedeğe geçiş süreleri, otomatik kontrol saatleri, yayın anahtarları, hesaplar, kanal ve yayın
  hedefi ayarları, sunucu ve kanal günlükleri (anahtarlar gizli); geri kalanı uygulama içindeki panelde.
- **Kontrol:** yayın öncesi otomatik kontrolün son sonucu, "Şimdi kontrol et".

Hesap rolleri panelle aynı: "İzleyici" yalnızca görür.

## Kurulum

APK'yı telefona indirip açın; Android "bilinmeyen kaynaklardan yükleme" iznini sorar. Girişte sunucu olarak
panelin adresini yazın (ör. `192.168.1.10:4501`). Corvid v1.10 ve üstünde uygulama aynı porttan HTTPS ile
bağlanır: ilk girişte sunucunun sertifika parmak izini gösterir (panelde Ayarlar → Sunucu'da da görünür),
onaylandıktan sonra yalnızca o sertifikayla konuşur. Daha eski sürümlerde düz HTTP kullanılır.
Uygulama kilidi (parmak izi / ekran kilidi), ekran görüntüsü engeli ve şifreli saklanan parola var.

## USB capture kart

- Telefon USB OTG desteklemeli. USB-C kartlar doğrudan, USB-A kartlar OTG adaptörüyle takılır.
- İlk takışta Android USB iznini sorar; "her zaman" seçilirse bir daha sormaz.
- Kartın 1080p/720p MJPEG modu seçilir. Ses kartın USB sesinden alınır (Ses: Otomatik); kartta ses yoksa
  telefon mikrofonu kullanılır ve ekranda yazar.
- Uzun yayında telefon ve kart için şarjlı bir USB-C hub önerilir.

## Derleme

```bash
cd android
./gradlew :app:testDebugUnitTest :app:assembleRelease   # APK: app/build/outputs/apk/release/
./gradlew :app:testDebugUnitTest --tests '*ScreensTest*' -Proborazzi.test.record=true   # ekran görüntüleri: app/build/screens/
CORVID_TEST_SERVER=127.0.0.1:4501 CORVID_TEST_PASSWORD=... ./gradlew :app:testDebugUnitTest --tests '*CorvidServerTest*'
```

Son test gerçek bir sunucuya karşı çalışır ve ilk kanalı bağlayıp keser: yayındaki sunucuda çalıştırmayın.

GitHub Actions (`.github/workflows/android.yml`) her `android/` değişikliğinde APK'yı derler (Actions →
"Android app" → Artifacts). İmza için depo ayarlarında (Settings → Secrets and variables → Actions) dört gizli
değer gerekir: `CORVID_KEYSTORE_B64` (`base64 -w0 corvid-release.jks`), `CORVID_KEYSTORE_PASSWORD`,
`CORVID_KEY_ALIAS` (`corvid`), `CORVID_KEY_PASSWORD`. Bunlar yoksa APK geçici bir anahtarla imzalanır ve
kurulu uygulamanın üstüne güncelleme olarak yüklenemez. Anahtar dosyasını kaybetmeyin: güncellemeler
hep aynı anahtarla imzalanmalı.

Kullanılan kütüphaneler: RootEncoder (Apache 2.0) yayın için, UVCAndroid (Apache 2.0) USB kart için,
Media3/ExoPlayer önizleme için.
