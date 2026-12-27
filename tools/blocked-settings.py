"""Prints Dimmer settings for e2e.sh and replica.sh.

pages blocks every page of the named apps, extras turns following only on and hides every button instead.
only takes one app and then exactly the sections to block, which can be none.
"""
import json
import pathlib
import re
import sys

core = pathlib.Path(__file__).parent.parent / "core/src/main"
catalog = (core / "kotlin/app/dimmer/core/model/Catalog.kt").read_text(encoding="utf-8")
entries = re.findall(r'@SerialName\("([a-z_]+)"\)([^@]*)', catalog)
rules = json.loads((core / "resources/rules.json").read_text(encoding="utf-8"))
# Dimmer offers no switch for a section without a rule.
known = {section["section"] for app in rules["apps"] for section in app["sections"]}
names = [name for name, _ in entries]
extras = {name for name, rest in entries if re.search(r"SectionKind\.(SUGGESTED|BUTTON)\b", rest)}
if sys.argv[1] not in ("pages", "extras", "only"):
    sys.exit("pages, extras or only?")

apps = {}
if sys.argv[1] == "only":
    app, *sections = sys.argv[2:]
    wrong = [name for name in sections if name not in names or not name.startswith(app + "_")]
    if app not in names or wrong:
        sys.exit(f"no {wrong or app}")
    apps[app] = {"sections": {section: "BLOCK" for section in sections}}
for app in sys.argv[2:] if sys.argv[1] != "only" else []:
    sections = [name for name in names if name in known and name.startswith(app + "_") and (name in extras) == (sys.argv[1] == "extras")]
    if app not in names:
        sys.exit(f"no app {app}")
    apps[app] = {"sections": {section: "BLOCK" for section in sections}}
print(json.dumps({"apps": apps, "enabled": True, "onboardingDone": True, "accessibilityConsent": True,
                  "pictureConsent": True}))
