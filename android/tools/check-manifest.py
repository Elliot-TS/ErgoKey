#!/usr/bin/env python3
"""Fail if the manifest asks for a permission that is not on the allowlist, or does not
remove INTERNET (libraries merge their own permissions into ours; removal blocks that)."""
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"
ALLOWED = {"android.permission.VIBRATE"}  # haptics (M2-6); nothing else

root = ET.parse(sys.argv[1]).getroot()
bad = []
removed = set()
for el in list(root.iter("uses-permission")) + list(root.iter("uses-permission-sdk-23")):
    name = el.get(ANDROID + "name")
    if el.get(TOOLS + "node") == "remove":
        removed.add(name)
    elif name not in ALLOWED:
        bad.append(name)
if "android.permission.INTERNET" not in removed:
    bad.append("INTERNET is not removed with tools:node=\"remove\"")
app = root.find("application")
if app is None:
    sys.exit("manifest check failed: no <application>")
if app.get(ANDROID + "usesCleartextTraffic") == "true":
    bad.append("cleartext traffic must stay off")
if app.get(ANDROID + "allowBackup") != "false":
    bad.append("allowBackup must be false")
if app.get(ANDROID + "dataExtractionRules") is None:
    bad.append("dataExtractionRules missing")
if app.get(ANDROID + "debuggable") == "true":
    bad.append("debuggable must not be set in the manifest")
for svc in app.iter("service"):
    if svc.get(ANDROID + "exported") == "true" and svc.get(ANDROID + "permission") != "android.permission.BIND_INPUT_METHOD":
        bad.append("exported service without BIND_INPUT_METHOD: " + str(svc.get(ANDROID + "name")))
if bad:
    print("manifest check failed:\n  " + "\n  ".join(bad))
    sys.exit(1)
print("manifest ok")
