# Billing WiFi

Aplikasi billing pelanggan WiFi / RT-RW net. Satu file web (`index.html`) dibungkus aplikasi Android.

## Isi repo
| File | Fungsi |
|---|---|
| `index.html` | Aplikasi (data tersimpan di perangkat) |
| `xlsx.full.min.js` | Pustaka impor Excel/CSV (offline) |
| `MainActivity.java` | Java utama: WebView + jembatan `window.Android` (printer Bluetooth, cetak, simpan file, warna status bar) |
| `setup.sh` | Membuat proyek Android di folder `android/` |
| `.github/workflows/build-apk.yml` | Membangun APK otomatis di GitHub |
| `.github/workflows/pages.yml` | (Opsional) Versi web lewat GitHub Pages. Hapus jika tidak perlu |

## Membangun APK di GitHub
1. Unggah semua file ini ke repo (cabang `main`).
2. Buka tab **Actions** → workflow **Build APK** berjalan otomatis (atau tekan **Run workflow**).
3. Setelah hijau, unduh APK di bagian **Artifacts** → `billing-wifi-apk`.

## Tanda tangan (penting agar bisa update tanpa kehilangan data)
Tanpa langkah ini, APK dibuat versi *debug* yang tanda tangannya berubah tiap build. Aplikasi lama harus dihapus dulu sebelum memasang yang baru, dan **data di dalamnya ikut hilang** (unduh cadangan dulu).

1. Di komputer dengan JDK: `bash setup.sh keystore`
2. Simpan `billing-release.jks` dan kata sandinya di tempat aman (jangan di-commit).
3. Tambahkan 4 secret di *Settings → Secrets and variables → Actions*: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (nilainya dicetak oleh perintah tadi).

Build berikutnya otomatis menghasilkan APK rilis bertanda tangan tetap.

## Membangun di komputer sendiri
Butuh JDK 17, Android SDK (platform 34) dan Gradle 8.x:

    bash setup.sh build

Hasil: `android/app/build/outputs/apk/debug/app-debug.apk`.

Ganti nama paket atau nama aplikasi: `APP_ID=id.contoh.billing APP_NAME="Nama WiFi" bash setup.sh`.

## Catatan
- Setelah memasang, izinkan **Perangkat di sekitar** saat diminta agar printer Bluetooth bisa dipakai. Pasangkan (pairing) printer lebih dulu di pengaturan Bluetooth Android.
- Simpan file (cadangan, template) memakai pemilih lokasi Android, jadi Anda yang menentukan foldernya.
- Data tersimpan di penyimpanan aplikasi. Jika sebelumnya memakai APK lain, pulihkan lewat **Pengaturan → Backup dan restore**.
