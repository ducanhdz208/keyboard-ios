#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Fail when publication sources, licenses or generated artwork lose their provenance."""
from pathlib import Path
import gzip
import hashlib
import json
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def require(condition, message):
    if not condition:
        raise SystemExit(message)


for excluded in ("references", "evidence", "tools/trace_ink.py", "tools/measure_reference.py"):
    require(not (ROOT / excluded).exists(), f"Private reference material present: {excluded}")

require((ROOT / "LICENSE").read_bytes() == (ROOT / "LICENSES/GPL-3.0-only.txt").read_bytes(),
        "Default license differs from the preserved GPL text")
for path in (ROOT / "LICENSES").glob("*.txt"):
    bundled = ROOT / "ui-demo/app/src/main/assets/licenses" / path.name
    require(bundled.is_file() and bundled.read_bytes() == path.read_bytes(),
            f"APK license missing or changed: {path.name}")
notice = (ROOT / "ui-demo/app/src/main/assets/licenses/NOTICE.txt").read_text()
require((ROOT / "THIRD_PARTY_NOTICES.md").read_text() in notice, "Bundled attribution is stale")

dictionaries = ROOT / "ui-demo/engine/src/main/assets/dictionaries"
inventory = json.loads((dictionaries / "SOURCE.json").read_text())
require(inventory["commit"] == "6c7582aae8577f2953a597a547924bbea3d832f4",
        "Dictionary upstream changed: repeat the licensing review")
require({p.name for p in dictionaries.glob("*.dict")} == set(inventory["files"]),
        "Dictionary inventory is incomplete")
for name, entry in inventory["files"].items():
    require(entry["license"] == "GPL-3.0-only", f"Unreviewed dictionary license: {name}")
    require(digest(dictionaries / name) == entry["sha256"], f"Dictionary hash mismatch: {name}")
    source = ROOT / entry["source"]["path"]
    require(digest(source) == entry["source"]["sha256"], f"Wordlist hash mismatch: {source.name}")
    require(gzip.decompress(source.read_bytes()).startswith(b"dictionary="),
            f"Missing editable wordlist: {source.name}")

unicode_dir = ROOT / "data/unicode"
inventory = json.loads((unicode_dir / "SOURCE.json").read_text())
require(digest(unicode_dir / "emoji-test.txt") == inventory["sha256"], "Emoji source hash mismatch")
for name, entry in inventory["cldr_sources"].items():
    require(digest(unicode_dir / name) == entry["sha256"], f"CLDR hash mismatch: {name}")
font_dir = ROOT / "ui-demo/app/src/main/assets/fonts"
font = json.loads((font_dir / "SOURCE.json").read_text())
require(digest(font_dir / "Inter.ttf") == font["sha256"], "Inter font hash mismatch")

vietnamese = ROOT / "data/vietnamese"
counts = json.loads((vietnamese / "SOURCE.json").read_text())
require(counts["license"] == "CC-BY-SA-4.0" and counts["generator"] == "tools/extract_vietnamese_counts.py",
        "Vietnamese counts lost their license or generator")
require(all("CC-BY-SA-4.0" in entry["license"] and len(entry["sha256"]) == 64
            for entry in counts["inputs"].values()), "Vietnamese count inputs need pinned CC BY-SA sources")
bundled_counts = ROOT / "ui-demo/app/src/main/assets/vietnamese"
require({p.name for p in bundled_counts.iterdir()} == {"syllables.tsv", "loans.tsv"},
        "Vietnamese asset inventory is incomplete")
for name, entry in counts["files"].items():
    require(digest(vietnamese / name) == entry["sha256"], f"Vietnamese count hash mismatch: {name}")
    require((bundled_counts / name).read_bytes() == (vietnamese / name).read_bytes(),
            f"Vietnamese asset differs from data/vietnamese: {name}")
english = json.loads((ROOT / "data/english/SOURCE.json").read_text())
require(english["license"] == "CC-BY-SA-4.0", "English counts lost their license")
for name, entry in english["files"].items():
    require(digest(ROOT / "data/english" / name) == entry["sha256"], f"English count hash mismatch: {name}")
source = english["inputs"]["subtitles"]
raw = gzip.decompress((ROOT / "data/english/subtitles_50k.txt.gz").read_bytes())
require(len(raw) == source["bytes"] and hashlib.sha256(raw).hexdigest() == source["sha256"],
        "English counts differ from the pinned input")
require("CC BY-SA 4.0" in (ROOT / "THIRD_PARTY_NOTICES.md").read_text()
        and "hermitdave/FrequencyWords" in (ROOT / "THIRD_PARTY_NOTICES.md").read_text(),
        "Vietnamese count attribution missing from notices")

correction = json.loads((ROOT / "data/auto_correct/SOURCE.json").read_text())
require((ROOT / correction["generator"]).is_file(), "Auto-correct data lost its generator")
require(all(entry["license"] and len(entry["sha256"]) == 64 for entry in correction["inputs"].values()),
        "Auto-correct inputs need pinned, licensed sources")
for folder, files in ((ROOT / "data/auto_correct", correction["files"]),
                      (ROOT / "ui-demo/app/src/main/assets", correction["assets"])):
    for name, entry in files.items():
        require(entry["license"] and digest(folder / name) == entry["sha256"],
                f"Auto-correct data differs from data/auto_correct/SOURCE.json: {name}")

swipes = json.loads((ROOT / "data/swipe/SOURCE.json").read_text())
require((ROOT / swipes["generator"]).is_file() and swipes["license"].startswith("MIT"),
        "The swipe model lost its generator or the license of its swipes")
require(all(len(entry["sha256"]) == 64 for entry in swipes["inputs"].values()), "Swipe inputs need pinned sources")
for name, entry in swipes["files"].items():
    require(digest(ROOT / "ui-demo/app/src/main/assets" / name) == entry["sha256"],
            f"Swipe model differs from data/swipe/SOURCE.json: {name}")

geometry = json.loads((ROOT / "ui-demo/app/src/main/assets/geometry.json").read_text())
require(geometry["schemaVersion"] == 2 and geometry["generator"] == "tools/build_layout.py",
        "Keyboard layout must be generated from row rules")


def no_traces(value):
    if isinstance(value, dict):
        require(not {"ink", "paths", "icons"}.intersection(value), "Traced artwork in layout data")
        for child in value.values():
            no_traces(child)
    elif isinstance(value, list):
        for child in value:
            no_traces(child)


no_traces(geometry)
for state, keys in geometry["states"].items():
    for index, key in enumerate(keys):
        left, top, right, bottom = key["rect"]
        require(0 <= left < right <= geometry["sourceWidth"] and 1650 <= top < bottom <= 2556,
                f"Invalid {state} key: {key['label']}")
        for other in keys[index + 1:]:
            x0, y0, x1, y1 = other["rect"]
            require(min(right, x1) <= max(left, x0) or min(bottom, y1) <= max(top, y0),
                    f"Overlapping {state} keys: {key['label']} / {other['label']}")
number_row = geometry["numberRow"]
require([key["label"] for key in number_row] == list("1234567890"), "Invalid number row labels")
for key in number_row:
    left, top, right, bottom = key["rect"]
    require(0 <= left < right <= geometry["sourceWidth"]
            and 1728 - geometry["numberRowStep"] <= top < bottom <= 1728
            and abs((right - left) - (bottom - top)) < 0.01,
            f"Invalid number row key: {key['label']}")
renderer = (ROOT / "ui-demo/app/src/main/java/hu/keyboard/proof/KeyboardProofView.java").read_text()
step = re.search(r"NUMBER_ROW = (\d+);", renderer)
require(step and int(step.group(1)) == geometry["numberRowStep"],
        "Renderer NUMBER_ROW differs from the generated numberRowStep")
require(not re.search(r"inkPath|drawMeasuredText|optJSONArray\(\"paths\"", renderer),
        "Screenshot-artwork renderer returned")
manifest = ET.parse(ROOT / "ui-demo/app/src/main/AndroidManifest.xml")
android = "{http://schemas.android.com/apk/res/android}"
permissions = {node.get(android + "name") for node in manifest.findall("uses-permission")}
require(permissions == {"android.permission.INTERNET", "android.permission.RECORD_AUDIO",
                        "android.permission.REQUEST_INSTALL_PACKAGES"}, "Unexpected permission")
require(manifest.find("application").get(android + "allowBackup") == "false", "Backup policy changed")
# allowBackup does not count when a new phone is set up from this one: that is what these rules are for.
require(manifest.find("application").get(android + "dataExtractionRules") == "@xml/data_extraction_rules",
        "The rules for a transfer to another phone are not in use")
rules = ET.parse(ROOT / "ui-demo/app/src/main/res/xml/data_extraction_rules.xml").getroot()
folders = {place + name for place in ("", "device_") for name in ("root", "file", "database", "sharedpref")} | {"external"}
for way in ("cloud-backup", "device-transfer"):
    section = rules.find(way)
    require(section is not None and not section.findall("include")
            and {node.get("domain") for node in section.findall("exclude") if node.get("path") == "."} == folders,
            f"The app's data could leave the phone: {way}")
print("Verified public-source boundary, the English wordlist, font/Unicode provenance, "
      "APK notices and generated key geometry.")
