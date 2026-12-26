"""Check the packaged Android manifest, runtime dependencies and native ABI."""
import argparse
import re
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apkanalyzer")
    parser.add_argument("dependencies", type=Path)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    xml = subprocess.check_output([args.apkanalyzer, "manifest", "print", str(args.apk)])
    root = ET.fromstring(xml)
    attr = "{http://schemas.android.com/apk/res/android}"
    app_id = "com.nullxoid.android.edge" + (".testbuild" if "debug" in args.apk.name else "")
    if root.get("package") != app_id or root.get(attr + "sharedUserId") is not None:
        raise ValueError("Unexpected package ID")
    paired_id = "com.nullxoid.android.models" + (".testbuild" if app_id.endswith(".testbuild") else "")
    if {n.get(attr + "name") for n in root.findall("queries/package")} != {paired_id}:
        raise ValueError("Unexpected downloader visibility")
    permissions = {node.get(attr + "name") for node in root if node.tag.startswith("uses-permission")}
    app = root.find("application")
    if app is None or any(app.get(attr + key) != "false" for key in ("allowBackup", "usesCleartextTraffic")):
        raise ValueError("Expected backup and cleartext restrictions")
    if app_id == "com.nullxoid.android.edge" and app.get(attr + "debuggable") == "true":
        raise ValueError("Personal-data installation must use a non-debuggable release build")
    exported = {
        (component.tag, component.get(attr + "name"))
        for component in app if component.get(attr + "exported") == "true"
    }
    print(f"{args.apk.name} permissions: {sorted(permissions)}", flush=True)
    print(f"{args.apk.name} exported components: {sorted(exported)}", flush=True)
    if permissions - {app_id + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION", "android.permission.USE_BIOMETRIC", "android.permission.RECORD_AUDIO"}:
        raise ValueError(f"Unexpected permission: {permissions}")
    if "android.permission.RECORD_AUDIO" not in permissions:
        raise ValueError("Missing on-demand microphone permission")
    if exported != {("activity", "com.nullxoid.android.edge.EdgeActivity")}:
        raise ValueError(f"Unexpected exported components: {exported}")
    with ZipFile(args.apk) as apk:
        libraries = [name for name in apk.namelist() if name.startswith("lib/") and name.endswith(".so")]
        if "lib/arm64-v8a/liblitertlm_jni.so" not in libraries:
            raise ValueError("Missing ARM64 LiteRT-LM native runtime")
        if "lib/arm64-v8a/libsqlcipher.so" not in libraries:
            raise ValueError("Missing ARM64 SQLCipher")
        if any(not name.startswith("lib/arm64-v8a/") for name in libraries):
            raise ValueError("Unexpected native ABI")
    dependencies = args.dependencies.read_text()
    if "com.google.ai.edge.litertlm:litertlm-android:0.20.1" not in dependencies:
        raise ValueError("Expected pinned LiteRT-LM runtime")
    if re.search(r"(?:io\.ktor|com\.squareup\.okhttp3|com\.google\.firebase|io\.sentry):", dependencies):
        raise ValueError("Unexpected server, HTTP or telemetry dependency")
    if re.search(r"com\.google\.android\.play:(?:ai-delivery|asset-delivery):", dependencies):
        raise ValueError("Unexpected Play model delivery integration")
    print(f"PASS {args.apk.name}: package, permissions, exported components, backup, "
          "runtime dependencies and ARM64 JNI library")


if __name__ == "__main__":
    main()
