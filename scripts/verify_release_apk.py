#!/usr/bin/env python3
"""Gerbang kualitas artefak rilis APK.

Dijalankan di CI sebelum APK rilis diunggah atau dipublikasikan.

Memeriksa:
- Ukuran APK di bawah batas (default 10 MiB = 10.485.760 byte).
- Native library hanya untuk arm64-v8a (folder lib/<abi>/ selain arm64-v8a = gagal).
- classes.dex ada (APK benar-benar berisi kode Dalam bentuk dex).
- Konfigurasi release di app/build.gradle.kts: isMinifyEnabled = true,
  isShrinkResources = true, abiFilters hanya arm64-v8a.
- Opsional: SHA-256 sertifikat penandatangan sama dengan --expected-cert-sha256
  (wajib untuk aplikasi yang sudah pernah dirilis, agar pembaruan bisa dipasang).

Keluar dengan kode 1 jika ada pemeriksaan yang gagal. Laporan ditulis ke --report.
"""
import argparse
import hashlib
import os
import pathlib
import re
import subprocess
import sys
import zipfile

DEFAULT_MAX_BYTES = 10 * 1024 * 1024
ALLOWED_ABIS = {"arm64-v8a"}


def find_apksigner() -> str | None:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        return None
    base = pathlib.Path(sdk) / "build-tools"
    candidates = sorted(base.glob("*/apksigner"))
    return str(candidates[-1]) if candidates else None


def cert_sha256(apk: pathlib.Path) -> tuple[str | None, str]:
    signer = find_apksigner()
    if not signer:
        return None, "apksigner tidak ditemukan (ANDROID_HOME belum diset)"
    proc = subprocess.run(
        [signer, "verify", "--print-certs", str(apk)],
        capture_output=True,
        text=True,
    )
    out = proc.stdout + proc.stderr
    if proc.returncode != 0:
        return None, f"apksigner verify gagal: {out.strip()}"
    # Diagnostik: tampilkan keluaran mentah apksigner supaya format yang tak terduga terlihat di log CI.
    print("--- keluaran apksigner verify --print-certs ---")
    print(out.strip() or "(kosong)")
    print("--- akhir keluaran apksigner ---")
    # apksigner 36 mencetak "V2 Signer: certificate SHA-256 digest:" untuk APK bertanda tangan v2 saja,
    # sedangkan build-tools lama mencetak "Signer #1 certificate SHA-256 digest:". Dua format diterima.
    m = re.search(
        r"(?:Signer #\d+|V[1-4] Signer)[^\n]*?certificate SHA-256 digest:\s*([0-9a-fA-F]{64})",
        out,
    )
    if not m:
        return None, "SHA-256 sertifikat tidak ditemukan di output apksigner (lihat keluaran mentah di log)"
    return m.group(1).lower(), out


def check_gradle_config(gradle_file: pathlib.Path) -> list[str]:
    errors: list[str] = []
    if not gradle_file.is_file():
        return [f"{gradle_file} tidak ditemukan"]
    text = gradle_file.read_text(encoding="utf-8")
    m = re.search(r"\brelease\s*\{(.*?)\n\s{4}\}", text, re.S)
    if not m:
        return ["blok buildTypes.release tidak ditemukan"]
    block = m.group(1)
    if not re.search(r"isMinifyEnabled\s*=\s*true", block):
        errors.append("release: isMinifyEnabled belum true (R8 wajib aktif)")
    if not re.search(r"isShrinkResources\s*=\s*true", block):
        errors.append("release: isShrinkResources belum true")
    abis = set(re.findall(r"abiFilters\s*\+?=\s*(?:listOf\()?\"([^\"]+)\"", block))
    abis |= set(re.findall(r"abiFilters\s*\+=\s*listOf\(\"([^\"]+)\"\)", block))
    if not abis:
        errors.append("release: abiFilters belum diset")
    elif abis - ALLOWED_ABIS:
        errors.append(f"release: abiFilters berisi ABI tidak diizinkan: {sorted(abis - ALLOWED_ABIS)}")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=pathlib.Path, nargs="?")
    parser.add_argument("--config-only", action="store_true", help="hanya cek konfigurasi Gradle")
    parser.add_argument("--gradle", type=pathlib.Path, default=pathlib.Path("app/build.gradle.kts"))
    parser.add_argument("--max-bytes", type=int, default=DEFAULT_MAX_BYTES)
    parser.add_argument("--expected-cert-sha256", default="")
    parser.add_argument("--report", type=pathlib.Path, default=pathlib.Path("quality-report.md"))
    args = parser.parse_args()

    results: list[tuple[bool, str]] = []

    def record(ok: bool, msg: str) -> None:
        results.append((ok, msg))

    apk = args.apk
    if args.config_only:
        pass
    elif apk is None or not apk.is_file():
        record(False, f"APK tidak ditemukan: {apk}")
    else:
        size = apk.stat().st_size
        record(size < args.max_bytes, f"Ukuran {size} byte (batas < {args.max_bytes} byte)")

        with zipfile.ZipFile(apk) as z:
            names = z.namelist()
        abis = {n.split("/")[1] for n in names if n.startswith("lib/") and n.count("/") >= 2}
        bad_abis = abis - ALLOWED_ABIS
        record(not bad_abis, f"ABI native: {sorted(abis) or ['(tidak ada)']}" +
               (f" — ditolak: {sorted(bad_abis)}" if bad_abis else ""))
        record("classes.dex" in names, "classes.dex ada di APK")

        digest, info = cert_sha256(apk)
        if digest is None:
            record(False, info.strip())
        else:
            record(True, f"SHA-256 sertifikat: {digest}")
            if args.expected_cert_sha256:
                exp = args.expected_cert_sha256.strip().lower()
                record(digest == exp, "Sertifikat sama dengan rilis sebelumnya" if digest == exp
                       else f"Sertifikat BEDA dengan rilis sebelumnya (harap {exp}). Pembaruan tidak bisa dipasang.")

        record(True, f"SHA-256 APK: {hashlib.sha256(apk.read_bytes()).hexdigest()}")

    for err in check_gradle_config(args.gradle):
        record(False, f"Konfigurasi: {err}")
    if not any(m.startswith("Konfigurasi") for _, m in results):
        record(True, "Konfigurasi release: R8, shrink, arm64-v8a saja")

    failed = [m for ok, m in results if not ok]
    lines = ["# Laporan gerbang kualitas APK", ""]
    lines += [f"- {'OK' if ok else 'GAGAL'}: {msg}" for ok, msg in results]
    lines += ["", f"Hasil: {'LULUS' if not failed else 'GAGAL'}"]
    args.report.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
