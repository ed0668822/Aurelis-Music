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
from kagglesdk.kernels.types.kernels_api_service import ApiGetAcceleratorQuotaStatisticsRequest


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
    packages = {
        "prepare": ["numpy==2.2.6", "pandas==2.2.3", "onnxruntime==1.23.2", "requests==2.32.5"],
        "pilot": ["numpy==2.2.6", "onnx==1.20.1", "onnxruntime==1.23.2"],
    }
    cell(
        "import os, subprocess, sys\nfrom pathlib import Path\n"
        "os.chdir('/kaggle/working')\n"
        "dependencies = '/tmp/aurelis-neural-packages'\n"
        "runner = sys.executable\n"
        f"subprocess.run([runner,'-m','pip','install','--only-binary=:all:','--target',dependencies,*{packages[stage]!r}],check=True)\n"
        "execution_env = dict(os.environ, PYTHONPATH=dependencies)"
    )

    def script(relative_path, arguments="[]"):
        source = (path / relative_path).read_text()
        cell(f"Path('/tmp/aurelis-stage.py').write_text({source!r})\n"
             f"subprocess.run([runner,'/tmp/aurelis-stage.py',*({arguments})],env=execution_env,check=True)")

    if stage == "prepare":
        script("datasets/fma.py")
        script("preprocessing/features.py")
        cell("import shutil\nshutil.rmtree('data')")
    else:
        sources.append(verified(args.features_ref))
        if args.resume_ref:
            sources.append(verified(args.resume_ref))
        cell("import shutil\n"
             "def source_file(name):\n    paths=list(Path('/kaggle/input').rglob(name))\n"
             "    if len(paths)!=1: raise ValueError(f'Ambiguous or absent input: {name}')\n    return paths[0]\n"
             "for name in ('dataset_manifest.json','features.npz'):\n    shutil.copyfile(source_file(name),name)\n")
        script("models/pilot.py", "['--resume',str(source_file('checkpoint.pt')),'--epochs','6']"
               if args.resume_ref else "[]")
        cell("Path('features.npz').unlink()\nPath('dataset_manifest.json').unlink()")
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
        metadata = {"kernelspec":{"display_name":"Python 3","language":"python","name":"python3"},
                    "language_info":{"name":"python"}}
        (root/leaf).write_text(json.dumps(dict(cells=code,metadata=metadata,nbformat=4,nbformat_minor=4)))
        meta = dict(id=ref,title=slug,code_file=leaf,language="python",kernel_type="notebook",
                    is_private=True,enable_gpu=stage=="pilot",enable_tpu=False,enable_internet=True,
                    kernel_sources=sources)
        (root/"kernel-metadata.json").write_text(json.dumps(meta))
        command = ["kaggle", "kernels", "push", "-p", folder, "--timeout", "1800"]
        if stage == "pilot":
            with api.build_kaggle_client() as client:
                statistics = client.kernels.kernels_api_client.get_accelerator_quota_statistics(
                    ApiGetAcceleratorQuotaStatisticsRequest())
            quota = statistics.gpu_quota
            if quota is None or quota.total_time_allowed is None or quota.is_pay_to_scale_enabled:
                raise SystemExit("Free GPU quota could not be verified")
            remaining = quota.total_time_allowed.total_seconds()
            for duration in (quota.time_used, quota.time_reserved):
                if duration is not None:
                    remaining -= duration.total_seconds()
            print(f"Free GPU quota available: {remaining / 3600:.2f} hours", flush=True)
            if remaining < 3600:
                raise SystemExit("Insufficient verified free quota for 30 minutes on the T4 pool")
            command += ["--accelerator", "NvidiaTeslaT4"]
        subprocess.run(command, check=True)
        print("Private notebook: https://www.kaggle.com/code/"+ref)


if __name__=="__main__":
    submit()
