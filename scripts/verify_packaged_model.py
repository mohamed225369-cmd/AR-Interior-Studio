import hashlib
import json
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as apk:
    info=json.loads(apk.read("assets/models/model-info.json"))
    model=apk.read("assets/models/indoor_ade20k.tflite")
    assert model[4:8]==b"TFL3"
    assert len(model)==info["bytes"]
    assert hashlib.sha256(model).hexdigest()==info["sha256"]
    assert info["outputShape"][-1]==151
    print("Packaged model SHA-256:",info["sha256"])
