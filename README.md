# Mochi BLE Terminal (Android)

Aplikasi Android sederhana untuk scan, connect, dan mengirim teks UTF-8 ke ESP32-C3 melalui BLE GATT.

## BLE target
- Device name: `MOCHI_ROBOT`
- Service UUID: `12345678-1234-1234-1234-1234567890ab`
- Characteristic UUID: `12345678-1234-1234-1234-1234567890ac`

## Fitur
- Scan BLE dan otomatis connect ke MOCHI_ROBOT
- Disconnect
- Input teks bebas dan kirim UTF-8 apa adanya (tanpa tambahan newline)
- Log komunikasi

## Build APK melalui GitHub Actions
1. Upload seluruh isi folder proyek ini ke repository GitHub milikmu.
2. Pastikan branch utama bernama `main` atau `master`.
3. Buka tab **Actions** dan jalankan workflow **Build Mochi BLE Terminal APK** (atau push ke branch utama).
4. Setelah berhasil, buka hasil run dan unduh artifact `Mochi-BLE-Terminal-debug`.
5. Ekstrak ZIP artifact untuk mendapatkan `app-debug.apk`, lalu instal di HP.

Build memakai JDK 17, Gradle 8.9, Android Gradle Plugin 8.7.3, dan compile SDK 35.

## Catatan
- Nyalakan ESP32 dan pastikan firmware mengiklankan BLE dengan nama `MOCHI_ROBOT`.
- Aktifkan Bluetooth HP dan berikan izin Bluetooth saat diminta.
- APK debug ditujukan untuk instalasi/pengujian pribadi, belum untuk distribusi publik.
- Source code disimpan sebagai teks UTF-8.
