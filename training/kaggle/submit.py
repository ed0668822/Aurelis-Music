"""Submit a versioned private notebook. Kaggle credentials stay on the Actions runner."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

from kaggle import api


def account():
    owner, _ = api._introspect_token(os.environ["KAGGLE_API_TOKEN"])
    if not owner:
        raise SystemExit("Kaggle could not confirm the API token owner")
    return owner


def submit():
    p = argparse.ArgumentParser()
    p.add_argument("stage", choices=["prepare","pilot"])
    p.add_argument("--cpu-ref",required=True)
    p.add_argument("--features-ref",default="")
    p.add_argument("--resume-ref",default="")
    args = p.parse_args()
    owner = account()
    def verified(ref):
        if not re.fullmatch(re.escape(owner)+r"/aurelis-[a-z0-9-]+/[1-9][0-9]*",ref):
            raise ValueError("Expected an owned, versioned Aurelis notebook")
        state = subprocess.check_output(["kaggle","kernels","status",ref],text=True).lower()
        if "complete" not in state:
            raise ValueError("Source notebook must be complete")
        return ref
    path = Path("training")
    verified(args.cpu_ref)
    sources = []
    code = []
    def cell(source):
        code.append(dict(cell_type="code",metadata={},execution_count=None,outputs=[],source=source.splitlines(True)))
    stage = args.stage
    if stage == "prepare":
        cell("%pip install -q onnxruntime==1.20.1 numpy==1.26.4 pandas==2.2.3 requests==2.32.5")
        cell("import os, sys\nfrom pathlib import Path\nos.chdir('/kaggle/working')\nsys.argv=['fma.py']")
        cell((path/"datasets/fma.py").read_text())
        cell((path/"preprocessing/features.py").read_text())
        cell("import shutil\nshutil.rmtree('data')  # Only derived features and the licensed manifest are persisted.")
    else:
        sources.append(verified(args.features_ref))
        if args.resume_ref:
            sources.append(verified(args.resume_ref))
        cell("%pip install -q onnxruntime==1.20.1 onnx==1.17.0 numpy==1.26.4")
        cell("import os, sys, shutil\nfrom pathlib import Path\nos.chdir('/kaggle/working')\n"
             "def source_file(name):\n    paths=list(Path('/kaggle/input').rglob(name))\n"
             "    if len(paths)!=1: raise ValueError(f'Ambiguous or absent input: {name}')\n    return paths[0]\n"
             "for name in ('dataset_manifest.json','features.npz'):\n    shutil.copyfile(source_file(name),name)\n"
             +"sys.argv=['pilot.py']"+("+['--resume',str(source_file('checkpoint.pt')),'--epochs','6']" if args.resume_ref else ""))
        cell((path/"models/pilot.py").read_text())
        cell("from pathlib import Path\nPath('features.npz').unlink()\nPath('dataset_manifest.json').unlink()")
    key = hashlib.sha256(json.dumps([stage,code,sources,args.cpu_ref],sort_keys=True).encode()).hexdigest()[:12]
    slug = f"aurelis-v3-{stage}-{key}"
    ref = owner+"/"+slug
    # Private owner inventory and exact ID check before push. Fail closed on API errors.
    with tempfile.TemporaryDirectory() as folder:
        root = Path(folder)
        result = subprocess.check_output(["kaggle","kernels","list","--mine","--search",key,"--csv"],text=True)
        if ref in result:
            print("Existing run:",ref)
            return
        leaf = stage+".ipynb"
        (root/leaf).write_text(json.dumps(dict(cells=code,metadata={},nbformat=4,nbformat_minor=4)))
        meta = dict(id=ref,title=slug,code_file=leaf,language="python",kernel_type="notebook",
                    is_private=True,enable_gpu=stage=="pilot",enable_tpu=False,enable_internet=True,
                    kernel_sources=sources)
        (root/"kernel-metadata.json").write_text(json.dumps(meta))
        subprocess.run(["kaggle","kernels","push","-p",folder,"--timeout","3600"],check=True)
        print("Private notebook: https://www.kaggle.com/code/"+ref)


if __name__=="__main__":
    submit()
