"""Fetch the exact published ADE20K TFLite variant, verify its contract and run inference.

No model is substituted with a person-only or dummy network.
The generated asset is transferred from the tested build to the signed-release job.
"""
import hashlib
import io
import json
import pathlib
import sys
import tarfile
import urllib.request
import zipfile

import numpy as np
from tflite_runtime.interpreter import Interpreter

SOURCE = "spsayakpaul/deeplabv3-mobilenetv2/tfLite/ade20k/2"
URLS = [
    "https://www.kaggle.com/api/v1/models/" + SOURCE + "/download",
    "https://tfhub.dev/sayakpaul/deeplabv3-mobilenetv2-ade20k/1/default/2?lite-format=tflite",
]
LIMIT = 50_000_000
out = pathlib.Path("app/src/main/assets/models")
out.mkdir(parents=True, exist_ok=True)

def unpack(data):
    if data[4:8] == b"TFL3":
        return data
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:*") as archive:
        models = [m for m in archive.getmembers() if m.isfile() and m.name.endswith(".tflite")]
        if len(models) != 1 or not 100_000 <= models[0].size <= LIMIT:
            raise ValueError("Unexpected model archive")
        return archive.extractfile(models[0]).read()

def verify(model):
    if not 100_000 <= len(model) <= LIMIT or model[4:8] != b"TFL3":
        raise ValueError("Not a bounded TFLite flatbuffer")
    runtime = Interpreter(model_content=model, num_threads=2)
    runtime.allocate_tensors()
    inputs, outputs = runtime.get_input_details(), runtime.get_output_details()
    if len(inputs) != 1 or len(outputs) != 1:
        raise ValueError("Unexpected tensor count")
    a,b=inputs[0],outputs[0]
    ish,osh=tuple(a["shape"]),tuple(b["shape"])
    if len(ish)!=4 or ish[0]!=1 or ish[3]!=3 or not all(32<=x<=513 for x in ish[1:3]):
        raise ValueError(f"Bad RGB input {ish}")
    if len(osh)!=4 or osh[0]!=1 or osh[3]!=151 or not all(16<=x<=513 for x in osh[1:3]):
        raise ValueError(f"Bad ADE20K output {osh}")
    if a["dtype"]!=np.float32 or b["dtype"]!=np.float32:
        raise ValueError("Unexpected tensor dtype")
    # Metadata-populated TFHub variant: check the label ordering, not only shape.
    with zipfile.ZipFile(io.BytesIO(model)) as metadata:
        labels_ok=False
        for name in metadata.namelist():
            if not name.lower().endswith(".txt"):
                continue
            if metadata.getinfo(name).file_size>100_000:
                continue
            lines=metadata.read(name).decode("utf-8-sig").splitlines()
            if len(lines)==151 and all(word in lines[i].lower() for i,word in [(1,"wall"),(4,"floor"),(9,"window"),(15,"door")]):
                labels_ok=True
                break
        if not labels_ok:
            raise ValueError("ADE20K metadata label ordering does not match")
    runtime.set_tensor(a["index"],np.zeros(ish,dtype=np.float32))
    runtime.invoke()
    prediction=runtime.get_tensor(b["index"])
    if not np.isfinite(prediction).all() or float(prediction.max())==float(prediction.min()):
        raise ValueError("Invalid inference output")
    return list(map(int,ish)),list(map(int,osh))

errors=[]
for url in URLS:
    try:
        req=urllib.request.Request(url,headers={"User-Agent":"AR-Interior-Studio-CI/1.0","Accept":"application/octet-stream"})
        with urllib.request.urlopen(req,timeout=90) as response:
            data=response.read(LIMIT+1)
        if len(data)>LIMIT:
            raise ValueError("Model download exceeded limit")
        model=unpack(data)
        input_shape,output_shape=verify(model)
        (out/"indoor_ade20k.tflite").write_bytes(model)
        manifest={"source":SOURCE,"sha256":hashlib.sha256(model).hexdigest(),"bytes":len(model),
                  "inputShape":input_shape,"outputShape":output_shape,"normalization":"RGB / 127.5 - 1"}
        (out/"model-info.json").write_text(json.dumps(manifest,indent=2)+"\n")
        print("Verified model and real CPU inference:",json.dumps(manifest))
        break
    except Exception as e:
        errors.append(f"{url}: {type(e).__name__}: {e}")
else:
    sys.exit("Unable to prepare verified ADE20K model:\n"+"\n".join(errors))
