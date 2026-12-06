#!/usr/bin/env python3
"""Prepare the persistent site without overwriting an existing commit snapshot."""
import json
from pathlib import Path
import shutil
import sys

source, site, destination = map(Path, sys.argv[1:4])
manifest = json.loads((source / "manifest.json").read_text(encoding="utf-8"))
sha = manifest["sha"]
commit = destination / "commits" / sha
if not commit.exists():
    shutil.copytree(source, commit)
for asset in site.iterdir():
    if asset.is_file():
        shutil.copy2(asset, destination / asset.name)
index = destination / "index.json"
published = json.loads(index.read_text(encoding="utf-8")) if index.exists() else []
if not any(item["sha"] == sha for item in published):
    published.append({key: manifest[key] for key in ("sha", "subject", "date")})
published.sort(key=lambda entry: (entry["date"], entry["sha"]), reverse=True)
index.write_text(json.dumps(published, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
