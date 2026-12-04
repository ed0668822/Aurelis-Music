"""Reuse the reference fixture tensors and add the own FP32 test vectors for ADB."""
import json
from pathlib import Path
import shutil
import sys
import tarfile

import numpy as np

from prepare import SOURCES
import onnxruntime as ort


def session(path):
    options = ort.SessionOptions()
    options.intra_op_num_threads = options.inter_op_num_threads = 1
    options.enable_cpu_mem_arena = False
    return ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])


def record(directory, inputs, outputs):
    directory.mkdir(parents=True)
    index = []
    for side, entries in (("input", inputs), ("output", outputs)):
        for i, (name, array) in enumerate(entries.items()):
            file = f"{side}{i}.bin"
            dtype = "<f4" if array.dtype.kind == "f" else "<i8"
            array.astype(dtype).tofile(directory / file)
            index.append("\t".join((side, name, dtype, ",".join(map(str, array.shape)), file)))
    (directory / "tensors.tsv").write_text("\n".join(index) + "\n")


def main(work):
    target = work / "probe-tensors"
    target.mkdir()
    for name in SOURCES["assets"]:
        if name.startswith("fusion-android-"):
            continue
        core = name.removeprefix("fusion-").removesuffix("-fp32.tar.gz")
        with tarfile.open(work / "reference" / name) as archive:
            for item in archive:
                path = Path(item.name)
                if (item.isfile() and len(path.parts) == 3 and path.parts[0] == "fixtures" and
                        all(part not in (".", "..", "/") for part in path.parts)):
                    output = target / core / path
                    output.parent.mkdir(parents=True, exist_ok=True)
                    with archive.extractfile(item) as stream, output.open("wb") as file:
                        shutil.copyfileobj(stream, file)
    for model in ("fusion", "eq"):
        values = json.loads((work / "evidence" / f"{model}-fixture.json").read_text())
        record(target / model / "fixtures" / model, *(
            {key: np.asarray(value, dtype=np.float32) for key, value in values[side].items()}
            for side in ("inputs", "outputs")
        ))
    if SOURCES["ranker"]["redistribute"]:
        ranker = session(work / "payload" / "ranker" / "ranker.onnx")
        vector = np.arange(256, dtype=np.float32).reshape(1, 256) / 256
        inputs = {"ced_embedding": vector}
        outputs = dict(zip([node.name for node in ranker.get_outputs()], ranker.run(None, inputs), strict=True))
        record(target / "ranker" / "fixtures" / "ranker", inputs, outputs)
    with tarfile.open(work / "distribution" / "android-probe-fixtures.tar.gz", "w:gz") as archive:
        for item in sorted(target.rglob("*")):
            if item.is_file():
                archive.add(item, arcname=item.relative_to(target), recursive=False)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
