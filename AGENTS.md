# AGENTS.md

Pengembangan repo ini mengikuti standar di https://github.com/chucklebytes482/plan/tree/main/stddev

Baca sebelum bekerja: `00-kerja.md`, `02-proyek.md`, `03-ui.md`, `04-data.md`, `05-distribusi.md`, `06-otomatisasi.md`.

## Aturan rilis APK

- Ukuran APK rilis di bawah 10 MB (10.485.760 byte). Konfigurasi wajib: `isMinifyEnabled = true` (R8), `isShrinkResources = true`, `abiFilters`/`ndk.abiFilters` hanya `arm64-v8a`.
- Target perangkat uji acuan: Xiaomi 14 Pro 5G (arm64).
- Keystore rilis yang sudah dipakai aplikasi ini TIDAK boleh dibuat ulang atau diganti. Pakai secret repo yang ada (`KEY_ALIAS`, `KEY_PASSWORD`, `RELEASE_KEYSTORE_BASE64`, `STORE_PASSWORD`). Jika secret kosong atau tidak valid, rilis gagal; tidak ada fallback keystore.
- Jangan mengubah `applicationId`.
- Jangan mengedit manual `CHECKSUMS.txt` dan `CERT_FINGERPRINT.txt` pada rilis yang sudah terbit.

## Gate sebelum build APK

Workflow `quality-gate.yml` harus hijau sebelum `release.yml` membangun APK:

1. Konfigurasi build: R8, shrink, dan ABI sesuai aturan di atas (`verify_release_apk.py --config-only`).
2. `lintRelease` dan `testDebugUnitTest`.
3. Smoke test emulator (x86_64, APK debug) di GitHub Actions: aplikasi terbuka tanpa crash di logcat.
4. Setelah build rilis: ukuran < 10 MB, `apksigner verify`, ABI hanya `arm64-v8a`, dan sertifikat cocok dengan `EXPECTED_CERT_SHA256` dari rilis sebelumnya.

Jangan melemahkan gate untuk meloloskan build. Jika gate gagal, perbaiki penyebabnya dan laporkan apa adanya.

## Pengujian

- Pengujian AI-only lewat emulator. Tidak ada perangkat fisik dalam loop.
- Emulator di CI tidak mewakili Xiaomi 14 Pro atau HyperOS. Itu harus disebut dalam laporan.

## Git dan rilis

- Commit langsung ke `main`, pesan Indonesia singkat diawali kata kerja.
- Commit yang tidak dimaksudkan untuk rilis memakai `[skip ci]` di pesan.
- Jangan memicu rilis (`workflow_dispatch` pada `release.yml` atau push tanpa `[skip ci]`) tanpa persetujuan eksplisit untuk versi tersebut.

## Perbedaan dari standar

- `applicationId` tidak boleh diubah. Namespace kode sumber mengikuti standar: `runee.fun.idatzi`.
- Skrip `scripts/check_network_policy.py` ikut dijalankan di gate.
