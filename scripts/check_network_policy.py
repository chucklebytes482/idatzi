#!/usr/bin/env python3
"""Verifikasi kebijakan jaringan Idatzi.

Aturan:
- Izin manifest hanya boleh INTERNET, ACCESS_NETWORK_STATE, dan VIBRATE.
- Dependensi Firebase, Auth, OkHttp, Retrofit, Ktor, dan Volley dilarang.
  SDK jaringan yang diizinkan: play-services-ads (iklan banner) dan UMP (persetujuan iklan).
- Kode iklan dan jaringan tidak boleh ada di paket ime/ (keyboard).

Gagal (exit 1) bila salah satu aturan dilanggar.
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
MANIFEST = ROOT / "app" / "src" / "main" / "AndroidManifest.xml"
GRADLE_FILES = [ROOT / "app" / "build.gradle.kts", ROOT / "gradle" / "libs.versions.toml"]
IME_DIR = ROOT / "app" / "src" / "main" / "java" / "com" / "example" / "ime"

ALLOWED_PERMISSIONS = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.VIBRATE",
}
FORBIDDEN_DEPENDENCY_PATTERNS = [
    r"firebase",
    r"play-services-auth",
    r"google-services",
    r"okhttp",
    r"retrofit",
    r"ktor",
    r"volley",
]
IME_FORBIDDEN_PATTERNS = [
    r"com\.google\.android\.gms\.ads",
    r"com\.example\.ads",
    r"\bMobileAds\b",
    r"\bAdView\b",
    r"\bAdBanner\b",
    r"java\.net\b",
    r"javax\.net\b",
    r"HttpURLConnection",
]


def check_manifest(errors: list[str]) -> None:
    manifest = MANIFEST.read_text(encoding="utf-8")
    for perm in re.findall(r'<uses-permission[^>]*android:name="([^"]+)"', manifest):
        if perm not in ALLOWED_PERMISSIONS:
            errors.append(f"Izin tidak diizinkan: {perm} ({MANIFEST.relative_to(ROOT)})")


def check_gradle(errors: list[str]) -> None:
    for gradle in GRADLE_FILES:
        for line in gradle.read_text(encoding="utf-8").lower().splitlines():
            stripped = line.strip()
            if stripped.startswith("//"):
                continue
            for pattern in FORBIDDEN_DEPENDENCY_PATTERNS:
                if re.search(pattern, stripped):
                    errors.append(f"Dependensi terlarang: '{stripped}' ({gradle.relative_to(ROOT)})")
                    break


def check_ime(errors: list[str]) -> None:
    for source in sorted(IME_DIR.rglob("*.kt")):
        text = source.read_text(encoding="utf-8")
        for pattern in IME_FORBIDDEN_PATTERNS:
            if re.search(pattern, text):
                errors.append(f"Kode iklan/jaringan di keyboard: /{pattern}/ ({source.relative_to(ROOT)})")


def main() -> int:
    errors: list[str] = []
    check_manifest(errors)
    check_gradle(errors)
    check_ime(errors)

    if errors:
        print("Verifikasi kebijakan jaringan GAGAL:")
        for e in errors:
            print(f"  - {e}")
        return 1

    print("Verifikasi kebijakan jaringan OK: izin dibatasi, SDK jaringan hanya iklan, dan keyboard bebas iklan.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
