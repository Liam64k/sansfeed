"""Prints Dimmer settings for the live passes of e2e.sh: pages blocks every page of the named apps, extras turns\nfollowing only on and hides every button instead."""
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
extras = {name for name, rest in entries if "SectionKind.SUGGESTED)" in rest or "SectionKind.BUTTON)" in rest}
if sys.argv[1] not in ("pages", "extras"):
    sys.exit("pages or extras?")

apps = {}
for app in sys.argv[2:]:
    sections = [name for name in names if name in known and name.startswith(app + "_") and (name in extras) == (sys.argv[1] == "extras")]
    if app not in names:
        sys.exit(f"no app {app}")
    apps[app] = {"sections": {section: "BLOCK" for section in sections}}
print(json.dumps({"apps": apps, "enabled": True, "onboardingDone": True, "accessibilityConsent": True,
                  "pictureConsent": True}))
