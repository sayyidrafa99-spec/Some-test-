# DS4 Android - build APK rilis bertanda tangan

1. Buat keystore (sekali saja, simpan baik-baik, jangan di-upload):
   keytool -genkeypair -v -keystore release.jks -alias ds4 -keyalg RSA -keysize 4096 -validity 10000
2. Ubah ke base64:  base64 -w0 release.jks
3. Di GitHub: Settings > Secrets and variables > Actions, tambahkan:
   KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS (ds4), KEY_PASSWORD
4. Tab Actions > "Build signed release APK" > Run workflow.
5. Unduh artifact, cocokkan SHA-256 dengan SHA256SUMS.txt, lalu install.

Keamanan bawaan: tanpa izin INTERNET, backup dimatikan, cleartext traffic dimatikan,
kode diperkecil dan diobfuscate (R8), APK ditandatangani kunci milikmu.
Layanan Aksesibilitas hanya memproses tombol gamepad dan mengabaikan semua input lain.
