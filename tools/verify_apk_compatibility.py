#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Checks an APK before anyone gets it and prints what it found as JSON: the oldest Android it runs on, what it may do,
the hardware it asks for, and whether its native library loads on every phone, also on one with memory pages of 16 KB.

Usage: tools/verify_apk_compatibility.py [--abis arm64-v8a,armeabi-v7a] [--aapt FILE] APK
"""
import argparse
import json
import os
import re
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

PAGE = 16384
# How to read an ELF file, by its fifth byte: its bits, its header and one entry of its table of segments. An entry
# begins with the kind of the segment and ends with its alignment.
ELF = {1: (32, "<16s2H5I6H", "<8I"), 2: (64, "<16s2HI3QI6H", "<2I6Q")}
LOADED = 1

sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
parser = argparse.ArgumentParser(description="Checks an APK before anyone gets it.")
parser.add_argument("apk", type=Path)
parser.add_argument("--abis", default="arm64-v8a,armeabi-v7a", help="the processors it is for, separated by commas")
parser.add_argument("--aapt", default=f"{sdk}/build-tools/36.0.0/aapt2" if sdk else None, help="an aapt2 of your own")
args = parser.parse_args()
if not args.aapt:
    parser.error("ANDROID_HOME must be the Android SDK, or --aapt the path of an aapt2")


def require(condition, message):
    if not condition:  # Not an assert, which python3 -O leaves out.
        sys.exit(message)


def dump(what):
    command = [args.aapt, "dump", what, args.apk]
    return subprocess.run(command, check=True, stdout=subprocess.PIPE, encoding="utf-8").stdout


def segments(name, data):
    """How many bits a library is made for, and how each part of it that goes into memory is aligned."""
    require(data[:4] == b"\x7fELF" and data[4] in ELF and data[5] == 1, f"{name} is not a library for Android")
    bits, header, entry = ELF[data[4]]
    fields = struct.unpack_from(header, data)
    start, count = fields[5], fields[10]
    table = struct.iter_unpack(entry, data[start:start + count * struct.calcsize(entry)])
    return bits, [segment[-1] for segment in table if segment[0] == LOADED]


badging, permissions = dump("badging"), dump("permissions")
oldest = re.search(r"^(?:minSdkVersion|sdkVersion):'(\d+)'", badging, re.M)
require(oldest and oldest[1] == "33", "The app is for Android 13 (33) and newer, and tested from there on")
report = {"apk": args.apk.name, "min_sdk": int(oldest[1])}
asked = set(re.findall(r"^uses-permission: name='([^']+)'", permissions, re.M))
allowed = {"android.permission.INTERNET", "android.permission.RECORD_AUDIO",
           "android.permission.REQUEST_INSTALL_PACKAGES"}
if "package: name='io.github.ducanhdz208.keyboardios.beta'" in badging:
    # The developer beta updates itself, over Wi-Fi and without a question.
    allowed |= {"android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION", "android.permission.ACCESS_NETWORK_STATE"}
require(asked == allowed, f"Unexpected permissions: {asked ^ allowed}")
report["permissions"] = sorted(asked)
# A store hides an app from phones without the hardware it asks for, be it only by asking for a permission. This one
# needs a touch screen and no more.
hardware = set(re.findall(r"^ *uses-feature: name='([^']+)'", badging, re.M)) - {"android.hardware.faketouch"}
require(not hardware, f"Phones without this would not be offered the app: {hardware}")
report["libraries"] = {}
with zipfile.ZipFile(args.apk) as apk, args.apk.open("rb") as raw:
    notice = Path(__file__).resolve().parents[1] / "THIRD_PARTY_NOTICES.md"
    require(apk.read("assets/licenses/NOTICE.txt") == notice.read_bytes(),
            "The APK notice differs from THIRD_PARTY_NOTICES.md")
    found = {entry.filename: entry for entry in apk.infolist() if re.match(r"lib/.*\.so$", entry.filename)}
    wanted = {f"lib/{abi}/libswipe.so" for abi in args.abis.split(",")}
    require(found.keys() == wanted, f"The native libraries are {sorted(found)} instead of {sorted(wanted)}")
    for name, entry in found.items():
        bits, aligned = segments(name, apk.read(entry))
        require(aligned and min(aligned) >= PAGE, f"{name} does not load with pages of 16 KB: {aligned}")
        compressed = entry.compress_type != zipfile.ZIP_STORED
        if not compressed:
            # Android reads it right out of the APK then, so it has to begin where a page does. Before it come a header
            # of 30 bytes, the name and what fills the space up to the page. The header ends with the size of those two.
            raw.seek(entry.header_offset + 26)
            name_length, extra_length = struct.unpack("<2H", raw.read(4))
            begin = entry.header_offset + 30 + name_length + extra_length
            require(begin % PAGE == 0, f"{name} does not begin at a page of 16 KB in the APK")
        report["libraries"][name] = {"bits": bits, "aligned": aligned, "compressed": compressed}
print(json.dumps(report, indent=2))
