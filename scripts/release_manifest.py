"""Generate the update manifest for a verified, signed APK."""
import hashlib
import json
import os
import pathlib
import re

apk = pathlib.Path("release-output/AR-Interior-Studio.apk")
version = os.environ["RELEASE_VERSION_NAME"]
code = int(os.environ["RELEASE_VERSION_CODE"])
cert = os.environ["CERTIFICATE_SHA256"]
assert re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version)
assert 1 <= code <= 2100000000
assert re.fullmatch(r"[0-9a-f]{64}", cert)
assert 0 < apk.stat().st_size <= 100 * 1024 * 1024
with apk.open("rb") as stream:
    digest = hashlib.file_digest(stream, "sha256").hexdigest()
metadata = {
    "schema": 1,
    "packageName": "com.interior.studio",
    "versionName": version,
    "versionCode": code,
    "apk": apk.name,
    "bytes": apk.stat().st_size,
    "sha256": digest,
    "certificateSha256": cert,
}
(apk.parent / "update.json").write_text(json.dumps(metadata, indent=2) + "\n")
