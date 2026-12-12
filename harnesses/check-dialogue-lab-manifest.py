#!/usr/bin/env python3
"""Validate the actual APK manifest supplied by apkanalyzer; does not simulate Android."""
import sys
from xml.etree import ElementTree

NS = "{http://schemas.android.com/apk/res/android}"
PKG = "studio.gba.app"
MAIN = PKG + ".MainActivity"
EDITOR = "app.gbafangame.editor.EditorActivity"


def require(test, problem):
    if not test:
        raise SystemExit(problem)


def check(root):
    require(root.tag == "manifest" and root.get("package") == PKG, "unexpected APK application ID")
    app = root.find("application")
    require(app is not None, "APK application is missing")
    by_name = {}
    for component in [*app.findall("activity"), *app.findall("activity-alias")]:
        name = component.get(NS + "name", "")
        if name.startswith("."):
            name = PKG + name
        require(name and name not in by_name, "missing or duplicate activity")
        by_name[name] = component
        if component.tag == "activity-alias":
            target = component.get(NS + "targetActivity", "")
            require(target != EDITOR, "unexpected alias for the private editor")
    require(MAIN in by_name and by_name[MAIN].get(NS + "exported") == "true", "launcher not exported")
    require(EDITOR in by_name and by_name[EDITOR].tag == "activity", "editor activity missing")
    editor = by_name[EDITOR]
    require(editor.get(NS + "exported") == "false" and editor.find("intent-filter") is None,
            "dialogue route's editor must be internal")
    launchers = []
    for name, component in by_name.items():
        for filt in component.findall("intent-filter"):
            if any(a.get(NS + "name") == "android.intent.action.MAIN" for a in filt.findall("action")) and any(
                c.get(NS + "name") == "android.intent.category.LAUNCHER" for c in filt.findall("category")
            ):
                launchers.append(name)
    require(launchers == [MAIN], "launcher route changed")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: check-dialogue-lab-manifest.py MANIFEST_XML")
    check(ElementTree.parse(sys.argv[1]).getroot())
    print("STUDIO_DIALOGUE_APK_MANIFEST_PRIVATE_EDITOR_OK")
