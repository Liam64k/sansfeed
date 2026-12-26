"""Prints Dimmer settings that block every section of the named apps. Used by the live pass of e2e.sh."""
import json
import pathlib
import re
import sys

catalog = pathlib.Path(__file__).parent.parent / "core/src/main/kotlin/app/dimmer/core/model/Catalog.kt"
names = re.findall(r'@SerialName\("([a-z_]+)"\)', catalog.read_text(encoding="utf-8"))

apps = {}
for app in sys.argv[1:]:
    sections = [name for name in names if name.startswith(app + "_")]
    if app not in names or not sections:
        sys.exit(f"no sections found for {app}")
    apps[app] = {"sections": {section: "BLOCK" for section in sections}, "waitBeforeOpening": False}
print(json.dumps({"apps": apps, "enabled": True, "onboardingDone": True, "accessibilityConsent": True}))
