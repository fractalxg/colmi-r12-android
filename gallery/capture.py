#!/usr/bin/env python3
"""Record each required scenario from the installed debug build."""
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
INVENTORY = json.loads((ROOT / "gallery/inventory.json").read_text(encoding="utf-8"))
PACKAGE = "io.github.fractalxg.colmir12"
ACTIVITY = PACKAGE + "/.GalleryActivity"
REMOTE_XML = "/data/local/tmp/colmi-gallery.xml"


def command(*args, binary=False):
    return subprocess.check_output(args, cwd=ROOT, text=not binary, timeout=35)


def adb(*args, binary=False):
    return command("adb", *args, binary=binary)


def source_paths():
    raw = command("git", "ls-tree", "-rz", "--full-tree", "HEAD", binary=True)
    return [entry.split(b"\t", 1)[1].decode("utf-8") for entry in raw.split(b"\0") if entry]


def check_inventory():
    screens = INVENTORY["screens"]
    ids = set()
    sources = set(source_paths())
    for screen in screens:
        if not re.fullmatch(r"[a-z0-9-]+", screen["id"]) or screen["id"] in ids:
            raise ValueError(f"Identificador inválido ou duplicado: {screen['id']}")
        ids.add(screen["id"])
        if not screen["scenarios"]:
            raise ValueError(f"Sem cenários: {screen['id']}")
        if not set(screen["sources"]) <= sources:
            raise ValueError(f"Fonte ausente: {screen['id']}: {set(screen['sources']) - sources}")
        cases = [case["id"] for case in screen["scenarios"]]
        if len(cases) != len(set(cases)) or any(not re.fullmatch(r"[a-z0-9-]+", case) for case in cases):
            raise ValueError(f"Cenário inválido ou duplicado: {screen['id']}")
    kotlin = ROOT / "app/src/main/java/io/github/fractalxg/colmir12"
    routes = (kotlin / "RingNavigation.kt").read_text(encoding="utf-8")
    runtime_sections = set(re.findall(r'"([^"]+)" to (?:listOf|emptyList)', routes))
    runtime_sections.update(re.findall(r'const val INACTIVITY_SECTION = "([^"]+)"', routes))
    inventoried = {screen["section"] for screen in screens if "section" in screen}
    if runtime_sections != inventoried:
        raise ValueError(f"Abas sem inventário: {runtime_sections - inventoried}. Abas removidas: {inventoried - runtime_sections}.")
    runtime_metrics = set(re.findall(r'^    ([A-Z][A-Z_]+)\(', routes.split("internal val ringSections")[0], flags=re.MULTILINE))
    inventoried_metrics = {screen["metric"] for screen in screens if "metric" in screen}
    if runtime_metrics != inventoried_metrics:
        raise ValueError(f"Cartões sem inventário: {runtime_metrics - inventoried_metrics}. Cartões removidos: {inventoried_metrics - runtime_metrics}.")
    manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    components = set(re.findall(r'android:name="\.([^"]+)"', manifest))
    expected = {"MainActivity", "RingSummaryWidget", "RingBatteryWidget", "RingMiniWidget", "RingSyncService", "RingSyncAlarm"}
    if components != expected:
        raise ValueError(f"Componentes novos ou removidos. Revise o inventário: {components ^ expected}")


def expected_cases():
    return {(screen["id"], case["id"]): screen for screen in INVENTORY["screens"] for case in screen["scenarios"]}


def png_size(data):
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("Arquivo sem cabeçalho PNG")
    return struct.unpack(">II", data[16:24])


def validate(output, manifest):
    expected = expected_cases()
    orientation = os.environ.get("CAPTURE_ORIENTATION", "portrait")
    actual = {(entry["screen"], entry["scenario"]): entry for entry in manifest["captures"]}
    if any(entry["orientation"] != orientation for entry in actual.values()):
        raise ValueError("Orientação divergente no manifesto.")
    problems = [f"Captura ausente: {screen}/{case}" for screen, case in sorted(set(expected) - set(actual))]
    if len(actual) != len(manifest["captures"]) or actual.keys() - expected.keys():
        problems.append("O manifesto tem capturas duplicadas ou desconhecidas.")
    width = INVENTORY["viewport"]["width"]
    height = INVENTORY["viewport"]["height"]
    if orientation == "landscape":
        width, height = height, width
    for key, entry in actual.items():
        path = output / entry["image"]
        try:
            data = path.read_bytes()
            if png_size(data) != (width, height) or hashlib.sha256(data).hexdigest() != entry["sha256"]:
                raise ValueError("Resolução ou checksum divergente")
        except (ValueError, OSError, struct.error) as error:
            problems.append(f"{key[0]}/{key[1]}: {error}")
    sha = command("git", "rev-parse", "HEAD").strip()
    if manifest["sha"] != sha or manifest["files"] != source_paths():
        problems.append("SHA ou árvore do manifesto diverge do checkout efetivamente renderizado.")
    if problems:
        raise ValueError("\n".join(problems))


def prepare():
    viewport = INVENTORY["viewport"]
    adb("shell", "wm", "size", f"{viewport['width']}x{viewport['height']}")
    adb("shell", "wm", "density", str(viewport["density"]))
    adb("shell", "input", "keyevent", "82")
    for setting in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        adb("shell", "settings", "put", "global", setting, "0")
    adb("shell", "settings", "put", "system", "font_scale", "1.0")
    adb("shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "clock", "-e", "hhmm", "0930")
    adb("shell", "settings", "put", "global", "sysui_demo_allowed", "1")
    adb("shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "enter")
    adb("shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "clock", "-e", "hhmm", "0930")
    adb("shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "battery", "-e", "level", "100", "-e", "plugged", "false")
    adb("shell", "appwidget", "grantbind", "--package", PACKAGE)
    orientation = os.environ.get("CAPTURE_ORIENTATION", "portrait")
    adb("shell", "wm", "fixed-to-user-rotation", "enabled")
    adb("shell", "wm", "user-rotation", "lock", "1" if orientation == "landscape" else "0")
    expected = (viewport["height"], viewport["width"]) if orientation == "landscape" else (viewport["width"], viewport["height"])
    for _ in range(12):
        if png_size(adb("exec-out", "screencap", "-p", binary=True)) == expected:
            break
        time.sleep(.5)
    else:
        raise RuntimeError(f"O Android não entrou na orientação {orientation}.")


def interface_text():
    adb("shell", "rm", "-f", REMOTE_XML)
    adb("shell", "uiautomator", "dump", REMOTE_XML)
    root = ET.fromstring(adb("shell", "cat", REMOTE_XML))
    return "\n".join(node.get(field, "") for node in root.iter("node") for field in ("text", "content-desc", "resource-id"))


def handle_permission_prompt():
    root = ET.fromstring(adb("shell", "cat", REMOTE_XML))
    for element in root.iter("node"):
        if element.get("resource-id", "").endswith(":id/permission_allow_button"):
            left, top, right, bottom = map(int, re.findall(r"\d+", element.get("bounds", "")))
            adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
            time.sleep(.5)
            return
    raise ValueError("O controle de permissão não foi encontrado para encerrar o cenário.")


def capture(screen, case, output):
    orientation = os.environ.get("CAPTURE_ORIENTATION", "portrait")
    adb("shell", "cmd", "statusbar", "collapse")
    adb("shell", "am", "force-stop", PACKAGE)
    if screen["id"] == "sync-notification":
        adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
    result = adb("shell", "am", "start", "-W", "-n", ACTIVITY, "--es", "screen", screen["id"], "--es", "state", case["id"])
    if "Error" in result:
        raise RuntimeError(result)
    if screen["id"] == "sync-notification":
        adb("shell", "cmd", "statusbar", "expand-notifications")
    for attempt in range(9 if orientation == "landscape" else 5):
        try:
            visible = interface_text()
        except (ET.ParseError, subprocess.SubprocessError):
            continue
        if case["expect"].casefold() in visible.casefold():
            if screen["id"].startswith("permission-") and "permissioncontroller" not in visible:
                continue
            image = f"png/{orientation}/{screen['id']}/{case['id']}.png"
            data = adb("exec-out", "screencap", "-p", binary=True)
            target = output / image
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            if screen["id"].startswith("permission-"):
                handle_permission_prompt()
            print(f"Capturado: {screen['id']}/{case['id']}", flush=True)
            return {"screen": screen["id"], "scenario": case["id"], "image": image, "orientation": orientation,
                    "sha256": hashlib.sha256(data).hexdigest()}
        if orientation == "landscape" and not screen["id"].startswith("permission-") and screen["id"] != "sync-notification":
            adb("shell", "input", "swipe", "1200", "834", "1200", "375", "375")
        elif screen["id"] == "gestures" and case["id"] in ("calibrating", "recognized", "touch"):
            adb("shell", "input", "swipe", "540", "1910", "540", "830", "400")
        time.sleep(.35)
    diagnostic = Path("gallery-diagnostics") / f"{screen['id']}--{case['id']}.png"
    diagnostic.parent.mkdir(parents=True, exist_ok=True)
    try:
        diagnostic.write_bytes(adb("exec-out", "screencap", "-p", binary=True))
    except subprocess.SubprocessError:
        pass
    raise ValueError(f"Marcador não visível: {case['expect']!r}. Interface: {visible[:1700] if 'visible' in locals() else '(sem XML)'}")


def main():
    check_inventory()
    if len(sys.argv) > 1 and sys.argv[1] == "--check-inventory":
        print(f"{len(INVENTORY['screens'])} telas, {len(expected_cases())} cenários obrigatórios.")
        return
    output = Path(sys.argv[1] if len(sys.argv) > 1 else "gallery-output")
    output.mkdir(parents=True, exist_ok=True)
    captures = []
    failures = []
    prepare()
    for screen in INVENTORY["screens"]:
        for case in screen["scenarios"]:
            try:
                captures.append(capture(screen, case, output))
            except (RuntimeError, ValueError, subprocess.SubprocessError) as error:
                failures.append({"screen": screen["id"], "scenario": case["id"], "reason": str(error)})
                print(f"Falha em {screen['id']}/{case['id']}: {error}", file=sys.stderr, flush=True)
    sha = command("git", "rev-parse", "HEAD").strip()
    manifest = {"schema": 1, "sha": sha, "subject": command("git", "log", "-1", "--format=%s").strip(),
                "date": command("git", "log", "-1", "--format=%cI").strip(), "repo": "fractalxg/colmi-r12-android",
                "files": source_paths(), "inventory": INVENTORY, "captures": captures}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    if failures:
        diagnostic = Path("gallery-diagnostics")
        diagnostic.mkdir(exist_ok=True)
        (diagnostic / "pending.json").write_text(json.dumps(failures, ensure_ascii=False, indent=2), encoding="utf-8")
    validate(output, manifest)


if __name__ == "__main__":
    main()
