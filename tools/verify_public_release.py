#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Checks what the project promises to everyone who gets it: the licenses are all there, the data is the data whose
source is on record, no key of the layout is out of reach, and no backup takes anything from the phone.

Stops at the first thing that is wrong. Needs nothing but Python, so it can run before anything is built.
"""
import gzip
import hashlib
import json
import re
import sys
import xml.etree.ElementTree as ET
from itertools import combinations
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "android/app/src/main"
LATIN_ADDITIONS = ("es", "fr", "de", "pt", "it")


def require(condition, message):
    if not condition:
        sys.exit(message)


def digest(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()


def same(one, other):
    return one.is_file() and other.is_file() and one.read_bytes() == other.read_bytes()


# People who have only the app find the same texts in it.
require(same(ROOT / "LICENSE", ROOT / "LICENSES/GPL-3.0-only.txt"), "LICENSE is not the GPL text in LICENSES")
for text in sorted((ROOT / "LICENSES").glob("*.txt")):
    require(same(text, MAIN / "assets/licenses" / text.name), f"The app does not have the {text.name} of LICENSES")
require(same(ROOT / "THIRD_PARTY_NOTICES.md", MAIN / "assets/licenses/NOTICE.txt"),
        "The bundled NOTICE.txt must be an exact copy of THIRD_PARTY_NOTICES.md")

# What others made is still the file that was looked at when its license was written down.
unicode = json.loads((ROOT / "data/unicode/SOURCE.json").read_text())
wordlist = json.loads((ROOT / "data/dictionaries/SOURCE.json").read_text())
cldr_files = {f"{code}{suffix}.xml" for code in ("en", "vi", *LATIN_ADDITIONS) for suffix in ("", "-derived")}
require(cldr_files <= unicode["cldr_sources"].keys(), "Missing pinned CLDR annotations")
require({"emoji/catalog.json", "emoji/words.tsv"} <= unicode["assets"].keys(), "Missing pinned emoji assets")
for name, sha256 in unicode["assets"].items():
    require(digest(MAIN / "assets" / name) == sha256, f"Emoji asset differs from data/unicode/SOURCE.json: {name}")
recorded = {ROOT / "data/unicode" / name: entry for name, entry in unicode["cldr_sources"].items()}
recorded.update({ROOT / "data/dictionaries" / name: entry for name, entry in wordlist["files"].items()})
recorded[ROOT / "data/unicode/emoji-test.txt"] = unicode
recorded[MAIN / "assets/fonts/Inter.ttf"] = json.loads((MAIN / "assets/fonts/SOURCE.json").read_text())
for file, entry in recorded.items():
    require(digest(file) == entry["sha256"], f"{file.relative_to(ROOT)} is not the file that its SOURCE.json names")

vietnamese = ROOT / "data/vietnamese"
counts = json.loads((vietnamese / "SOURCE.json").read_text())
require(counts["license"] == "CC-BY-SA-4.0" and counts["generator"] == "tools/extract_vietnamese_counts.py",
        "Vietnamese counts lost their license or generator")
require(all("CC-BY-SA-4.0" in entry["license"] and len(entry["sha256"]) == 64
            for entry in counts["inputs"].values()), "Vietnamese count inputs need pinned CC BY-SA sources")
bundled_counts = ROOT / "android/app/src/main/assets/vietnamese"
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
for code in LATIN_ADDITIONS:
    inputs = {f"{source}_{code}" for source in ("openboard", "wordfreq", "c4", "tatoeba")}
    assets = {f"letters/{code}_words.tsv", f"letters/{code}.txt", f"phrases/{code}.bin"}
    require(inputs <= correction["inputs"].keys(), f"Missing pinned auto-correct inputs for {code}")
    require(assets <= correction["assets"].keys(), f"Missing pinned auto-correct assets for {code}")
require(all(entry["license"] and len(entry["sha256"]) == 64 for entry in correction["inputs"].values()),
        "Auto-correct inputs need pinned, licensed sources")
for folder, files in ((ROOT / "data/auto_correct", correction["files"]),
                      (ROOT / "android/app/src/main/assets", correction["assets"])):
    for name, entry in files.items():
        require(entry["license"] and digest(folder / name) == entry["sha256"],
                f"Auto-correct data differs from data/auto_correct/SOURCE.json: {name}")

chinese = json.loads((ROOT / "data/chinese/SOURCE.json").read_text())
require(all(len(entry["sha256"]) == 64 for entry in chinese["inputs"].values()), "Chinese inputs need pinned sources")
for name, entry in chinese["files"].items():
    require(digest(MAIN / "assets" / name) == entry["sha256"], f"Chinese asset differs from data/chinese/SOURCE.json: {name}")
swipes = json.loads((ROOT / "data/swipe/SOURCE.json").read_text())
require((ROOT / swipes["generator"]).is_file() and swipes["license"].startswith("MIT"),
        "The swipe model lost its generator or the license of its swipes")
require(all(len(entry["sha256"]) == 64 for entry in swipes["inputs"].values()), "Swipe inputs need pinned sources")
for name, entry in swipes["files"].items():
    require(digest(ROOT / "android/app/src/main/assets" / name) == entry["sha256"],
            f"Swipe model differs from data/swipe/SOURCE.json: {name}")

geometry = json.loads((MAIN / "assets/geometry.json").read_text())
require(geometry["schemaVersion"] == 2 and geometry["generator"] == "tools/build_layout.py",
        "geometry.json has to come from tools/build_layout.py")
for page, keys in geometry["states"].items():
    for key in keys:
        left, top, right, bottom = key["rect"]
        require(0 <= left < right <= geometry["sourceWidth"]
                and geometry["panelTop"] <= top < bottom <= geometry["sourceHeight"],
                f"The key {key['label']} of the page {page} is not all on the keyboard")
    for one, other in combinations(keys, 2):
        (left, top, right, bottom), (left2, top2, right2, bottom2) = one["rect"], other["rect"]
        require(max(left, left2) >= min(right, right2) or max(top, top2) >= min(bottom, bottom2),
                f"The keys {one['label']} and {other['label']} of the page {page} overlap")
number_row = geometry["numberRow"]
require([key["label"] for key in number_row] == list("1234567890"), "Invalid number row labels")
for key in number_row:
    left, top, right, bottom = key["rect"]
    require(0 <= left < right <= geometry["sourceWidth"]
            and 1728 - geometry["numberRowStep"] <= top < bottom <= 1728
            and abs((right - left) - (bottom - top)) < 0.01,
            f"Invalid number row key: {key['label']}")
renderer = (MAIN / "java/hu/keyboard/proof/keyboard/KeyboardProofView.java").read_text()
step = re.search(r"NUMBER_ROW = (\d+);", renderer)
require(step and int(step.group(1)) == geometry["numberRowStep"],
        "Renderer NUMBER_ROW differs from the generated numberRowStep")

android = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(MAIN / "AndroidManifest.xml").getroot()
permissions = {node.get(android + "name") for node in manifest if node.tag.startswith("uses-permission")}
require(permissions == {"android.permission.INTERNET", "android.permission.RECORD_AUDIO",
                        "android.permission.REQUEST_INSTALL_PACKAGES"}, "Unexpected permission")
require(manifest.find("application").get(android + "allowBackup") == "false", "Android may back up what the app keeps")
# allowBackup does not count when a new phone is set up from this one: that is what these rules are for.
require(manifest.find("application").get(android + "dataExtractionRules") == "@xml/data_extraction_rules",
        "The rules for a transfer to another phone are not in use")
rules = ET.parse(ROOT / "android/app/src/main/res/xml/data_extraction_rules.xml").getroot()
folders = {place + name for place in ("", "device_") for name in ("root", "file", "database", "sharedpref")} | {"external"}
for way in ("cloud-backup", "device-transfer"):
    section = rules.find(way)
    require(section is not None and not section.findall("include")
            and {node.get("domain") for node in section.findall("exclude") if node.get("path") == "."} == folders,
            f"The app's data could leave the phone: {way}")
print("Verified the licenses, the sources of all data, the key layout and what the manifest allows.")
