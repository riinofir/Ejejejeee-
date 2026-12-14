#!/usr/bin/env bash
# setup.sh - membuat proyek Android (folder ./android) dari file web + MainActivity.java.
#
# Pemakaian:
#   bash setup.sh            buat / perbarui proyek Android di ./android
#   bash setup.sh build      buat proyek lalu bangun APK debug (butuh JDK 17, Android SDK, Gradle 8.x)
#   bash setup.sh keystore   buat keystore tanda tangan rilis + cetak nilai untuk GitHub Secrets
#
# Variabel opsional: APP_ID (default com.billing.wifi), APP_NAME (default "Billing WiFi"),
#                    VERSION_NAME (default 1.0)
set -euo pipefail
cd "$(dirname "$0")"

APP_ID="${APP_ID:-com.billing.wifi}"
APP_NAME="${APP_NAME:-Billing WiFi}"
VERSION_NAME="${VERSION_NAME:-1.0}"
OUT="android"
APP="$OUT/app/src/main"

die() { echo "ERROR: $*" >&2; exit 1; }

cmd_keystore() {
  command -v keytool >/dev/null || die "keytool tidak ditemukan. Pasang JDK 17 dulu."
  local ks="billing-release.jks" alias="${KEY_ALIAS:-billing}" pass="${KS_PASS:-}"
  [ -e "$ks" ] && die "$ks sudah ada. Hapus atau pindahkan dulu agar tidak tertimpa."
  if [ -z "$pass" ]; then
    read -r -s -p "Buat kata sandi keystore (min. 6 karakter): " pass; echo
  fi
  [ "${#pass}" -ge 6 ] || die "Kata sandi minimal 6 karakter."
  keytool -genkeypair -v -keystore "$ks" -alias "$alias" -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass "$pass" -keypass "$pass" -dname "CN=$APP_NAME" >/dev/null 2>&1
  echo
  echo "Keystore dibuat: $ks   (SIMPAN FILE INI DAN KATA SANDINYA. Jangan di-commit ke GitHub.)"
  echo "Tambahkan 4 secret di GitHub: Settings > Secrets and variables > Actions > New repository secret"
  echo "  KEY_ALIAS         = $alias"
  echo "  KEYSTORE_PASSWORD = (kata sandi yang tadi Anda ketik)"
  echo "  KEY_PASSWORD      = (sama dengan kata sandi di atas)"
  echo "  KEYSTORE_BASE64   = (isi satu baris di bawah ini)"
  echo
  base64 < "$ks" | tr -d '\n'; echo
}

cmd_setup() {
  [ -f index.html ]        || die "index.html tidak ditemukan di folder ini."
  [ -f MainActivity.java ] || die "MainActivity.java tidak ditemukan di folder ini."
  [[ "$APP_ID" =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$ ]] || die "APP_ID tidak valid: $APP_ID"

  echo "==> Membuat proyek Android di ./$OUT (paket $APP_ID)"
  rm -rf "$OUT"
  local pkgdir="$APP/java/${APP_ID//.//}"
  mkdir -p "$pkgdir" "$APP/assets" "$APP/res/values" "$APP/res/values-night" \
           "$APP/res/drawable" "$APP/res/drawable-anydpi-v26"

  # --- Java utama: paket disesuaikan dengan APP_ID
  sed -E "s/^package .*;/package ${APP_ID};/" MainActivity.java > "$pkgdir/MainActivity.java"

  # --- Aset web
  cp index.html "$APP/assets/index.html"
  [ -f xlsx.full.min.js ] && cp xlsx.full.min.js "$APP/assets/xlsx.full.min.js" \
    || echo "    (peringatan) xlsx.full.min.js tidak ada: impor Excel akan memuat dari internet."

  # --- Gradle
  cat > "$OUT/settings.gradle" <<EOT
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "BillingWiFi"
include ':app'
EOT

  cat > "$OUT/build.gradle" <<'EOT'
plugins {
    id 'com.android.application' version '8.2.2' apply false
}
EOT

  cat > "$OUT/gradle.properties" <<'EOT'
org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8
android.useAndroidX=true
android.nonTransitiveRClass=true
EOT

  cat > "$OUT/app/build.gradle" <<EOT
plugins {
    id 'com.android.application'
}

def ksFile = System.getenv('KEYSTORE_FILE')
def vCode = (System.getenv('VERSION_CODE') ?: '1').toInteger()

android {
    namespace '${APP_ID}'
    compileSdk 34

    defaultConfig {
        applicationId '${APP_ID}'
        minSdk 24
        targetSdk 34
        versionCode vCode
        versionName '${VERSION_NAME}'
    }

    signingConfigs {
        release {
            if (ksFile) {
                storeFile file(ksFile)
                storePassword System.getenv('KEYSTORE_PASSWORD')
                keyAlias System.getenv('KEY_ALIAS') ?: 'billing'
                keyPassword System.getenv('KEY_PASSWORD') ?: System.getenv('KEYSTORE_PASSWORD')
            }
        }
    }

    buildTypes {
        release {
            minifyEnabled false
            if (ksFile) {
                signingConfig signingConfigs.release
            }
        }
    }

    compileOptions {
        sourceCompatibility JavaVersion.VERSION_17
        targetCompatibility JavaVersion.VERSION_17
    }
}

dependencies {
    implementation 'androidx.webkit:webkit:1.9.0'
}
EOT

  # --- Manifest
  cat > "$APP/AndroidManifest.xml" <<EOT
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
    <uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
    <uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
    <uses-feature android:name="android.hardware.bluetooth" android:required="false" />

    <application
        android:label="@string/app_name"
        android:icon="@drawable/ic_launcher"
        android:roundIcon="@drawable/ic_launcher"
        android:allowBackup="true"
        android:usesCleartextTraffic="false"
        android:theme="@style/AppTheme">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|keyboard|uiMode|density"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
EOT

  # --- Resource
  cat > "$APP/res/values/strings.xml" <<EOT
<resources>
    <string name="app_name">${APP_NAME}</string>
</resources>
EOT
  cat > "$APP/res/values/colors.xml" <<'EOT'
<resources>
    <color name="brand">#6D3BD1</color>
    <color name="bg">#EEF2F1</color>
    <color name="ic_bg">#6D3BD1</color>
</resources>
EOT
  cat > "$APP/res/values-night/colors.xml" <<'EOT'
<resources>
    <color name="bg">#0D1311</color>
</resources>
EOT
  cat > "$APP/res/values/styles.xml" <<'EOT'
<resources>
    <style name="AppTheme" parent="android:Theme.Material.Light.NoActionBar">
        <item name="android:windowBackground">@color/bg</item>
        <item name="android:statusBarColor">@color/brand</item>
        <item name="android:navigationBarColor">@color/bg</item>
    </style>
</resources>
EOT

  # --- Ikon: ungu dengan simbol WiFi (vektor, tanpa file gambar)
  local wifi='
    <path android:fillColor="#FFFFFF" android:pathData="M54,72m-5,0a5,5 0 1,0 10,0a5,5 0 1,0 -10,0"/>
    <path android:strokeColor="#FFFFFF" android:strokeWidth="6" android:strokeLineCap="round" android:pathData="M44.1,62.1 A14,14 0 0 1 63.9,62.1"/>
    <path android:strokeColor="#FFFFFF" android:strokeWidth="6" android:strokeLineCap="round" android:pathData="M35.6,53.6 A26,26 0 0 1 72.4,53.6"/>
    <path android:strokeColor="#FFFFFF" android:strokeWidth="6" android:strokeLineCap="round" android:pathData="M27.1,45.1 A38,38 0 0 1 80.9,45.1"/>'
  cat > "$APP/res/drawable/ic_launcher.xml" <<EOT
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#6D3BD1" android:pathData="M0,0h108v108h-108z"/>${wifi}
</vector>
EOT
  cat > "$APP/res/drawable/ic_launcher_fg.xml" <<EOT
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">${wifi}
</vector>
EOT
  cat > "$APP/res/drawable-anydpi-v26/ic_launcher.xml" <<'EOT'
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_bg" />
    <foreground android:drawable="@drawable/ic_launcher_fg" />
</adaptive-icon>
EOT

  echo "==> Selesai. Proyek siap dibangun:  gradle -p $OUT assembleDebug"
}

cmd_build() {
  cmd_setup
  if [ -x "$OUT/gradlew" ]; then G="$OUT/gradlew"; elif command -v gradle >/dev/null; then G="gradle"; else
    die "Gradle tidak ditemukan. Pasang Gradle 8.x atau jalankan lewat GitHub Actions."; fi
  "$G" -p "$OUT" assembleDebug --no-daemon
  echo "==> APK: $OUT/app/build/outputs/apk/debug/app-debug.apk"
}

case "${1:-setup}" in
  setup)    cmd_setup ;;
  build)    cmd_build ;;
  keystore) cmd_keystore ;;
  *) die "Perintah tidak dikenal: $1  (pakai: setup | build | keystore)" ;;
esac
