"""Validate the network-enabled model package and its very small cross-app surface."""
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

analyzer, source = sys.argv[1:]
apk = Path(source)
root = ET.fromstring(subprocess.check_output([analyzer, "manifest", "print", source]))
attr = "{http://schemas.android.com/apk/res/android}"
suffix = ".testbuild" if "debug" in apk.name else ""
app_id = "com.nullxoid.android.models" + suffix

def require(value, message):
    if not value:
        raise ValueError(message)

app = root.find("application")
require(root.get("package") == app_id and root.get(attr + "sharedUserId") is None, "Unexpected downloader identity")
require(app is not None and all(app.get(attr + key) == "false" for key in ("allowBackup", "usesCleartextTraffic")),
        "Unexpected backup or transport policy")
require(suffix or app.get(attr + "debuggable") != "true", "Distribution package is debuggable")
permissions = {n.get(attr + "name") for n in root if n.tag.startswith("uses-permission")}
require(permissions == {"android.permission.INTERNET"}, f"Unexpected downloader permissions {permissions}")
peers = {p.get(attr + "name") for p in root.findall("queries/package")}
require(peers == {"com.nullxoid.android.edge" + suffix}, "Unexpected package visibility")
externals = [(c.tag, c.get(attr + "name")) for c in app if c.get(attr + "exported") == "true"]
require(externals == [("activity", "com.nullxoid.android.models.DownloadActivity")], "Unexpected exported component")
activity = app.find("activity")
filters = [{n.get(attr + "name") for n in f if n.tag in {"action", "category"}}
           for f in activity.findall("intent-filter")]
require({"com.nullxoid.android.models.ACQUIRE", "android.intent.category.DEFAULT"} in filters
        and {"android.intent.action.MAIN", "android.intent.category.LAUNCHER"} in filters,
        "Missing user launch or paired model-request filter")
providers = app.findall("provider")
require(len(providers) == 1, "Unexpected provider count")
p = providers[0]
require(p.get(attr + "authorities") == app_id + ".files" and p.get(attr + "exported") == "false"
        and p.get(attr + "grantUriPermissions") != "true", "Incorrect handoff provider scope")
grants = p.findall("grant-uri-permission")
require(len(grants) == 1 and grants[0].attrib == {attr + "pathPrefix": "/handoff/"}, "Overbroad URI grant")
with ZipFile(apk) as archive:
    require(not any(n.startswith("lib/") for n in archive.namelist()), "Unexpected native payload")
print(f"PASS {apk.name}: independent identity, INTERNET only, read-grant provider limited to /handoff/, no native runtime")
