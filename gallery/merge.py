#!/usr/bin/env python3
"""Combine the independently validated portrait and landscape artifacts."""
import hashlib
import json
from pathlib import Path
import shutil
from capture import INVENTORY, expected_cases, png_size

source = Path("gallery-incoming")
output = Path("gallery-output")
output.mkdir(exist_ok=True)
combined = None
for orientation in ("portrait", "landscape"):
    directory = source / f"capturas-{orientation}"
    manifest = json.loads((directory / "manifest.json").read_text(encoding="utf-8"))
    captures = manifest.pop("captures")
    if combined is None:
        combined = {**manifest, "captures": []}
    if any(manifest[key] != combined[key] for key in manifest):
        raise ValueError(f"Metadados de {orientation} não correspondem ao mesmo commit.")
    width, height = (INVENTORY["viewport"][key] for key in ("width", "height"))
    size = (width, height) if orientation == "portrait" else (height, width)
    actual = set()
    for item in captures:
        key = (item["screen"], item["scenario"])
        if item["orientation"] != orientation or key in actual:
            raise ValueError(f"Captura inválida ou duplicada: {orientation}/{key}.")
        actual.add(key)
        image = f"png/{orientation}/{key[0]}/{key[1]}.png"
        path = directory / item["image"]
        data = path.read_bytes()
        if item["image"] != image or png_size(data) != size or hashlib.sha256(data).hexdigest() != item["sha256"]:
            raise ValueError(f"Imagem inválida: {image}.")
        target = output / image
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
        combined["captures"].append(item)
    missing = expected_cases().keys() - actual
    if missing or actual - expected_cases().keys():
        raise ValueError(f"Cobertura incompleta em {orientation}. Ausentes: {sorted(missing)}.")
(output / "manifest.json").write_text(json.dumps(combined, ensure_ascii=False, indent=2), encoding="utf-8")
print(f"{len(combined['captures'])} capturas verificadas em duas orientações · {combined['sha']}")
