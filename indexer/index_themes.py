#!/usr/bin/env python3
"""
HyperOSThemes otomatik açık kaynak tema tarayıcı (indexer).

GitHub'daki açık kaynak HyperOS/MIUI tema depolarını ve isteğe bağlı
JSON beslemelerini tarar; görselleri, indirme linklerini (.mtz / release),
lisans bilgilerini ve otomatik kategori/etiketleri çıkararak tek bir
`catalog/themes.json` dosyası üretir.
"""

from __future__ import annotations

import datetime as dt
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

ROOT_DIR = Path(__file__).resolve().parent.parent
SOURCES_PATH = Path(__file__).resolve().parent / "sources.json"
CATALOG_PATH = ROOT_DIR / "catalog" / "themes.json"

USER_AGENT = "HyperOSThemes-Indexer/1.0 (+https://github.com/open-source/hyperosthemes)"

CATEGORY_RULES: list[tuple[str, list[str]]] = [
    ("AMOLED", ["amoled", "oled", "pure black", "true black"]),
    ("Koyu Mod", ["dark", "night", "obsidian", "shadow", "black", "koyu"]),
    ("Minimal", ["minimal", "clean", "simple", "lite", "sade", "flat"]),
    ("iOS Tarzı", ["ios", "iphone", "apple", "liquid glass", "cupertino"]),
    ("İkon Paketi", ["icon", "icons", "ikon", "glyph"]),
    ("Kilit Ekranı", ["lockscreen", "lock screen", "aod", "depth", "kilit"]),
    ("Kontrol Merkezi", ["control center", "status bar", "qs", "kontrol"]),
    ("Renkli", ["neon", "gradient", "cyberpunk", "pastel", "color", "vibrant"]),
    ("Material", ["material", "monet", "pixel", "aosp", "oneui", "one ui"]),
]


def http_get_json(url: str, timeout: int = 15) -> Any:
    headers = {
        "User-Agent": USER_AGENT,
        "Accept": "application/vnd.github+json, application/json",
    }
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if token and "api.github.com" in url:
        headers["Authorization"] = f"Bearer {token}"

    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        raw = resp.read().decode("utf-8", errors="replace")
        return json.loads(raw)


def infer_categories(text: str) -> list[str]:
    low = text.lower()
    found: list[str] = []
    for cat, keywords in CATEGORY_RULES:
        if any(kw in low for kw in keywords):
            found.append(cat)
    if not found:
        found.append("Genel")
    return found[:3]


def infer_rom_support(text: str) -> str:
    low = text.lower()
    has_cn = any(k in low for k in ["china rom", "cn rom", "çin rom", "hyperos cn"])
    has_global = any(k in low for k in ["global", "eea", "miui global", "theme store"])
    if has_global and has_cn:
        return "Global & Çin"
    if has_global:
        return "Global"
    if has_cn:
        return "Çin ROM"
    return "Belirtilmedi"


def clean_title(raw_name: str) -> str:
    name = re.sub(r"[-_]+", " ", raw_name).strip()
    return name[:1].upper() + name[1:] if name else "Adsız Tema"


def scan_github_repo(repo: dict[str, Any]) -> dict[str, Any] | None:
    full_name = repo.get("full_name", "")
    if not full_name:
        return None

    name = repo.get("name", full_name)
    description = (repo.get("description") or "").strip()
    topics = repo.get("topics") or []
    combined_text = " ".join([name, description, " ".join(topics)])

    mtz_url = ""
    file_size_bytes = 0
    release_tag = "main"

    # Try latest release for .mtz asset
    try:
        rel_url = f"https://api.github.com/repos/{full_name}/releases/latest"
        release = http_get_json(rel_url, timeout=10)
        if isinstance(release, dict):
            release_tag = release.get("tag_name") or release_tag
            for asset in release.get("assets") or []:
                aname = (asset.get("name") or "").lower()
                if aname.endswith(".mtz") or aname.endswith(".zip"):
                    mtz_url = asset.get("browser_download_url") or ""
                    file_size_bytes = int(asset.get("size") or 0)
                    if aname.endswith(".mtz"):
                        break
    except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError, ValueError):
        pass

    owner = repo.get("owner") or {}
    author = owner.get("login") or "Topluluk"
    html_url = repo.get("html_url") or f"https://github.com/{full_name}"
    license_info = repo.get("license") or {}
    license_name = license_info.get("spdx_id") or "Açık Kaynak"
    if license_name == "NOASSERTION":
        license_name = "Topluluk Lisansı"

    # Use GitHub OpenGraph preview image as guaranteed fast fallback
    preview_url = f"https://opengraph.githubassets.com/1/{full_name}"

    categories = infer_categories(combined_text)
    rom_support = infer_rom_support(combined_text)
    updated_at = (repo.get("pushed_at") or repo.get("updated_at") or "")[:10]

    theme_id = "gh-" + re.sub(r"[^a-z0-9]+", "-", full_name.lower()).strip("-")
    return {
        "id": theme_id,
        "title": clean_title(name),
        "author": author,
        "description": description or f"{author} tarafından paylaşılan açık kaynak HyperOS/MIUI teması.",
        "categories": categories,
        "tags": sorted(set([t.lower() for t in topics[:6]] + [c.lower() for c in categories])),
        "version": release_tag,
        "romSupport": rom_support,
        "sourceType": "OPEN_SOURCE",
        "sourceName": "GitHub",
        "license": license_name,
        "stars": int(repo.get("stargazers_count") or 0),
        "fileSizeBytes": file_size_bytes,
        "updatedAt": updated_at,
        "previewImages": [preview_url],
        "downloadUrl": mtz_url,
        "storeUrl": "",
        "repoUrl": html_url,
    }


def scan_all_sources(config: dict[str, Any]) -> list[dict[str, Any]]:
    seen_ids: set[str] = set()
    excluded = {r.lower() for r in config.get("excluded_repos", [])}
    max_per_query = int(config.get("max_repos_per_query", 20))
    items: list[dict[str, Any]] = []

    for query in config.get("github_queries", []):
        encoded = urllib.parse.quote(query)
        url = f"https://api.github.com/search/repositories?q={encoded}&sort=stars&order=desc&per_page={max_per_query}"
        try:
            data = http_get_json(url, timeout=15)
            repos = data.get("items") or []
        except Exception as exc:
            print(f"[WARN] GitHub araması başarısız ({query}): {exc}", file=sys.stderr)
            continue

        for repo in repos:
            full_name = (repo.get("full_name") or "").lower()
            if not full_name or full_name in excluded or repo.get("archived"):
                continue
            item = scan_github_repo(repo)
            if item and item["id"] not in seen_ids:
                seen_ids.add(item["id"])
                items.append(item)

    for feed_url in config.get("custom_json_feeds", []):
        try:
            data = http_get_json(feed_url, timeout=15)
            feed_items = data.get("themes", data) if isinstance(data, dict) else data
            if isinstance(feed_items, list):
                for entry in feed_items:
                    if isinstance(entry, dict) and entry.get("id") and entry["id"] not in seen_ids:
                        seen_ids.add(entry["id"])
                        items.append(entry)
        except Exception as exc:
            print(f"[WARN] Özel JSON beslemesi okunamadı ({feed_url}): {exc}", file=sys.stderr)

    items.sort(key=lambda x: (x.get("stars", 0), x.get("updatedAt", "")), reverse=True)
    return items


def main() -> int:
    if not SOURCES_PATH.exists():
        print(f"[ERROR] Kaynak dosyası bulunamadı: {SOURCES_PATH}", file=sys.stderr)
        return 1

    config = json.loads(SOURCES_PATH.read_text(encoding="utf-8"))
    scanned = scan_all_sources(config)

    # Preserve curated/existing entries when offline or no results returned
    existing_themes: list[dict[str, Any]] = []
    if CATALOG_PATH.exists():
        try:
            existing_data = json.loads(CATALOG_PATH.read_text(encoding="utf-8"))
            existing_themes = existing_data.get("themes") or []
        except Exception:
            existing_themes = []

    if scanned:
        by_id: dict[str, dict[str, Any]] = {}
        # Keep manually curated JSON themes first if marked CURATED
        for t in existing_themes:
            if t.get("sourceType") == "CURATED":
                by_id[t["id"]] = t
        for t in scanned:
            by_id.setdefault(t["id"], t)
        merged = list(by_id.values())
    else:
        print("[WARN] Canlı taramadan yeni sonuç alınamadı, mevcut katalog korunuyor.", file=sys.stderr)
        merged = existing_themes

    categories = sorted({cat for t in merged for cat in (t.get("categories") or [])})
    catalog = {
        "schemaVersion": 1,
        "generatedAt": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "sourceSummary": f"Otomatik açık kaynak taraması + HyperOSThemes JSON katalog ({len(merged)} tema)",
        "categories": categories,
        "themes": merged,
    }

    CATALOG_PATH.parent.mkdir(parents=True, exist_ok=True)
    CATALOG_PATH.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"[OK] {len(merged)} tema -> {CATALOG_PATH}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
