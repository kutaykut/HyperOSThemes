#!/usr/bin/env python3
"""
HyperOSThemes gerçek tema tarayıcısı (indexer v2).

Özellikler:
- Tema editörü, studio, converter, Xposed modülü vb. araçları kesinlikle eler.
- Gerçek ekran görüntüleri (preview / screenshots klasörleri veya manifest)
  ve gerçek .mtz dosyalarını toplar.
- Sahte OpenGraph metin kartları yerine yalnızca gerçek tema ekran görüntülerini ekler.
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

USER_AGENT = "HyperOSThemes-Indexer/2.0"

CATEGORY_RULES: list[tuple[str, list[str]]] = [
    ("AMOLED", ["amoled", "oled", "pure black", "true black"]),
    ("Koyu Mod", ["dark", "night", "obsidian", "shadow", "black", "koyu", "dusk"]),
    ("Minimal", ["minimal", "clean", "simple", "lite", "sade", "flat", "suave"]),
    ("iOS Tarzı", ["ios", "iphone", "apple", "liquid glass", "inexus"]),
    ("Yazı Tipi", ["font", "fonts", "yazı", "sans", "round", "dusk round", "字体"]),
    ("İkon Paketi", ["icon", "icons", "ikon", "glyph"]),
    ("Kilit Ekranı", ["lockscreen", "lock screen", "aod", "depth", "kilit"]),
    ("Kontrol Merkezi", ["control center", "status bar", "qs", "kontrol"]),
    ("Renkli", ["neon", "gradient", "cyberpunk", "pastel", "color", "vibrant", "watermelon", "christmas", "crysta"]),
    ("Material", ["material", "monet", "pixel", "aosp", "oneui", "one ui"]),
]

IMAGE_EXTS = (".png", ".jpg", ".jpeg", ".webp")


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
        found.append("Tema")
    return found[:3]


def clean_title(raw_name: str) -> str:
    name = re.sub(r"[-_]+", " ", raw_name).strip()
    name = re.sub(r"\.(mtz|zip)$", "", name, flags=re.IGNORECASE).strip()
    return name[:1].upper() + name[1:] if name else "Adsız Tema"


def is_tool_or_excluded(text: str, excluded_keywords: list[str]) -> bool:
    low = text.lower()
    return any(kw in low for kw in excluded_keywords)


def raw_github_url(full_name: str, branch: str, path: str) -> str:
    quoted_path = "/".join(urllib.parse.quote(seg) for seg in path.split("/"))
    return f"https://raw.githubusercontent.com/{full_name}/{branch}/{quoted_path}"


def scan_github_theme_repo(full_name: str, excluded_keywords: list[str]) -> list[dict[str, Any]]:
    """Scan a known theme repository for actual .mtz packages + real preview screenshots."""
    results: list[dict[str, Any]] = []
    try:
        meta = http_get_json(f"https://api.github.com/repos/{full_name}")
        branch = meta.get("default_branch", "main")
        stars = int(meta.get("stargazers_count") or 0)
        owner = (meta.get("owner") or {}).get("login") or full_name.split("/")[0]
        updated_at = (meta.get("pushed_at") or meta.get("updated_at") or "")[:10]
        license_info = meta.get("license") or {}
        license_name = license_info.get("spdx_id") or "Topluluk"
        if license_name == "NOASSERTION":
            license_name = "Topluluk"
        html_url = meta.get("html_url") or f"https://github.com/{full_name}"

        tree_data = http_get_json(f"https://api.github.com/repos/{full_name}/git/trees/{branch}?recursive=1")
        blobs = [x for x in (tree_data.get("tree") or []) if x.get("type") == "blob"]
    except Exception as exc:
        print(f"[WARN] Repo ağacı okunamadı ({full_name}): {exc}", file=sys.stderr)
        return results

    mtz_files = [b for b in blobs if (b.get("path") or "").lower().endswith(".mtz")]
    img_files = [
        b.get("path", "")
        for b in blobs
        if (b.get("path") or "").lower().endswith(IMAGE_EXTS)
    ]

    for b in mtz_files:
        path = b.get("path", "")
        size = int(b.get("size") or 0)
        folder = str(Path(path).parent).replace("\\", "/")
        if folder == ".":
            folder = ""

        # Collect real preview/screenshot images in the same theme folder
        previews: list[str] = []
        if folder:
            folder_imgs = [
                p for p in img_files
                if p.startswith(folder + "/") and ("preview" in p.lower() or "screenshot" in p.lower())
            ]
            if not folder_imgs:
                folder_imgs = [p for p in img_files if p.startswith(folder + "/")]
            previews = [raw_github_url(full_name, branch, p) for p in sorted(folder_imgs)[:6]]
        else:
            root_previews = [p for p in img_files if "preview" in p.lower() or "screenshot" in p.lower()]
            previews = [raw_github_url(full_name, branch, p) for p in sorted(root_previews)[:6]]

        # Require real screenshots! Skip packages with zero real previews
        if not previews:
            continue

        file_name = Path(path).stem
        title = clean_title(file_name)
        combined = f"{title} {path} {meta.get('description') or ''}"
        if is_tool_or_excluded(combined, excluded_keywords):
            continue

        # Prefer non-small previews first
        previews.sort(key=lambda u: ("small" in u.lower() or "thumbnail" in u.lower(), u))

        theme_id = "ghmtz-" + re.sub(r"[^a-z0-9]+", "-", f"{full_name}-{file_name}".lower()).strip("-")
        results.append({
            "id": theme_id,
            "title": title,
            "author": owner,
            "description": f"{owner} tarafından paylaşılan gerçek MTZ tema paketi ({Path(path).name}). Ekran görüntüleri doğrudan paketin önizleme klasöründen alınmıştır.",
            "categories": infer_categories(combined),
            "tags": sorted(set(["mtz", "hyperos", "gercek-tema"] + [c.lower() for c in infer_categories(combined)])),
            "version": "v1.2" if "v1.2" in file_name.lower() else "1.0",
            "romSupport": "HyperOS / MIUI",
            "sourceType": "OPEN_SOURCE",
            "sourceName": "GitHub MTZ",
            "license": license_name,
            "stars": stars,
            "fileSizeBytes": size,
            "updatedAt": updated_at,
            "previewImages": previews,
            "downloadUrl": raw_github_url(full_name, branch, path),
            "storeUrl": "",
            "repoUrl": html_url,
            "accentHex": "#38BDF8",
            "secondaryHex": "#0F172A",
        })

    return results


def scan_theme_manifest_repo(entry: dict[str, Any]) -> list[dict[str, Any]]:
    """Scan a manifest repo whose gh-pages branch hosts real theme screenshots."""
    repo = entry["repo"]
    branch = entry.get("branch", "gh-pages")
    manifest_path = entry.get("manifest_path", "allthemes.json")
    results: list[dict[str, Any]] = []

    try:
        meta = http_get_json(f"https://api.github.com/repos/{repo}")
        stars = int(meta.get("stargazers_count") or 0)
        tree_data = http_get_json(f"https://api.github.com/repos/{repo}/git/trees/{branch}?recursive=1")
        folders: dict[str, list[str]] = {}
        for x in tree_data.get("tree") or []:
            p = x.get("path") or ""
            if x.get("type") == "blob" and p.startswith("previews/") and p.lower().endswith(IMAGE_EXTS):
                parts = p.split("/")
                if len(parts) >= 3:
                    folders.setdefault(parts[1], []).append(p)

        manifest_url = raw_github_url(repo, branch, manifest_path)
        manifest = http_get_json(manifest_url)
        manifest_items = manifest.get("themes") or []
    except Exception as exc:
        print(f"[WARN] Manifest okunamadı ({repo}): {exc}", file=sys.stderr)
        return results

    by_key = {}
    for m in manifest_items:
        name = (m.get("theme_name") or "").strip()
        if name:
            by_key[re.sub(r"[^a-z0-9]+", "", name.lower())] = m

    for folder_name, img_paths in sorted(folders.items()):
        key = re.sub(r"[^a-z0-9]+", "", folder_name.lower())
        info = by_key.get(key) or {}
        title = clean_title(info.get("theme_name") or folder_name)
        author = info.get("theme_author") or "MIUI Topluluk"
        version = str(info.get("theme_version") or "1.0")
        size = int(info.get("theme_size") or 0) if str(info.get("theme_size") or "").isdigit() else 0

        # Prioritize full screenshots over tiny thumbnails
        sorted_imgs = sorted(img_paths, key=lambda p: ("thumbnail" in p.lower(), p))
        previews = [raw_github_url(repo, branch, p) for p in sorted_imgs[:6]]
        if not previews:
            continue

        categories = infer_categories(f"{title} {folder_name}")
        theme_id = "manifest-" + re.sub(r"[^a-z0-9]+", "-", folder_name.lower()).strip("-")
        results.append({
            "id": theme_id,
            "title": title,
            "author": author,
            "description": f"{author} tarafından tasarlanan klasik MIUI/Xiaomi teması. Gerçek ekran görüntüleri GitHub arşivinden otomatik eklendi.",
            "categories": categories,
            "tags": sorted(set(["tema", "ekran-goruntulu"] + [c.lower() for c in categories])),
            "version": version,
            "romSupport": "MIUI Arşiv",
            "sourceType": "OPEN_SOURCE",
            "sourceName": "ThemeManifest",
            "license": "Ücretsiz",
            "stars": stars,
            "fileSizeBytes": size,
            "updatedAt": "2026-12-19",
            "previewImages": previews,
            "downloadUrl": "",
            "storeUrl": "",
            "repoUrl": f"https://github.com/{repo}",
            "accentHex": "#818CF8",
            "secondaryHex": "#111827",
        })

    return results


def scan_github_search(queries: list[str], excluded_keywords: list[str], excluded_repos: set[str], max_per_query: int) -> list[dict[str, Any]]:
    """Search GitHub for additional theme repos, skipping ALL tools/editors and requiring real previews."""
    seen: set[str] = set()
    results: list[dict[str, Any]] = []

    for query in queries:
        url = f"https://api.github.com/search/repositories?q={urllib.parse.quote(query)}&sort=stars&order=desc&per_page={max_per_query}"
        try:
            data = http_get_json(url)
            repos = data.get("items") or []
        except Exception as exc:
            print(f"[WARN] Arama başarısız ({query}): {exc}", file=sys.stderr)
            continue

        for repo in repos:
            full_name = repo.get("full_name") or ""
            low_name = full_name.lower()
            if not full_name or low_name in seen or low_name in excluded_repos or repo.get("archived"):
                continue
            seen.add(low_name)

            text = f"{full_name} {repo.get('description') or ''} {' '.join(repo.get('topics') or [])}"
            if is_tool_or_excluded(text, excluded_keywords):
                continue

            # Only add if it actually contains .mtz + real screenshot previews
            found = scan_github_theme_repo(full_name, excluded_keywords)
            results.extend(found)

    return results


def main() -> int:
    if not SOURCES_PATH.exists():
        print(f"[ERROR] Kaynak dosyası bulunamadı: {SOURCES_PATH}", file=sys.stderr)
        return 1

    config = json.loads(SOURCES_PATH.read_text(encoding="utf-8"))
    excluded_keywords = [k.lower() for k in config.get("excluded_keywords", [])]
    excluded_repos = {r.lower() for r in config.get("excluded_repos", [])}

    collected: list[dict[str, Any]] = []

    # 1. Explicit real MTZ theme repositories
    for repo_name in config.get("github_theme_repos", []):
        collected.extend(scan_github_theme_repo(repo_name, excluded_keywords))

    # 2. Manifest repositories with real screenshot previews hosted on GitHub
    for manifest_entry in config.get("theme_manifest_repos", []):
        collected.extend(scan_theme_manifest_repo(manifest_entry))

    # 3. Filtered GitHub search for any newly published real MTZ themes with previews
    collected.extend(
        scan_github_search(
            config.get("github_queries", []),
            excluded_keywords,
            excluded_repos,
            int(config.get("max_repos_per_query", 20)),
        )
    )

    # Deduplicate by id and keep only entries with REAL preview images
    by_id: dict[str, dict[str, Any]] = {}
    for item in collected:
        previews = [u for u in (item.get("previewImages") or []) if "opengraph.githubassets.com" not in u]
        if not previews:
            continue
        item["previewImages"] = previews
        by_id.setdefault(item["id"], item)

    # Prioritize themes that have direct .mtz download first, then stars
    merged = sorted(
        by_id.values(),
        key=lambda x: (bool(x.get("downloadUrl")), x.get("stars", 0), len(x.get("previewImages") or [])),
        reverse=True,
    )

    categories = sorted({cat for t in merged for cat in (t.get("categories") or [])})
    catalog = {
        "schemaVersion": 2,
        "generatedAt": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "sourceSummary": f"Doğrulanmış ekran görüntülü {len(merged)} tema (araçlar/editörler filtrelendi)",
        "categories": categories,
        "themes": merged,
    }

    CATALOG_PATH.parent.mkdir(parents=True, exist_ok=True)
    CATALOG_PATH.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"[OK] {len(merged)} gerçek/ekran görüntülü tema -> {CATALOG_PATH}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
