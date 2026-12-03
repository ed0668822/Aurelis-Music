"""Build immutable, private Kaggle submissions for the campaign."""
import hashlib
import json
from pathlib import Path

CPU_PACKAGES = ["numpy==2.2.6", "pandas==2.2.3", "onnxruntime==1.23.2", "requests==2.32.5"]
GPU_PACKAGES = ["numpy==2.2.6", "onnx==1.20.1", "onnxruntime==1.23.2", "onnxscript==0.5.6"]
SCRIPTS = {
    "recover": ["models/pilot.py", "kaggle/resume.py"],
    "prepare": ["datasets/fma.py", "preprocessing/features.py", "kaggle/prepare.py"],
    "trial": ["models/ranking.py"],
    "context": ["models/ranking.py", "models/music_context.py"],
    "batch": ["models/ranking.py", "kaggle/ranking_batch.py"],
    "probe": ["models/ranking.py", "kaggle/ranking_probe.py"],
    "refine": ["models/ranking.py", "kaggle/ranking_refine.py"],
    "final": ["models/ranking.py"],
    "multitask": ["models/ranking.py","kaggle/ranking_refine.py","kaggle/campaign_multitask.py"],
}
ENTRY = {"recover": "resume.py", "prepare": "prepare.py", "trial": "ranking.py", "context": "music_context.py", "batch": "ranking_batch.py", "probe": "ranking_probe.py", "multitask":"campaign_multitask.py", "refine": "ranking_refine.py", "final": "ranking.py"}


def build(cfg, spec, folder):
    kind = spec["kind"]
    gpu = kind in {"recover", "trial"} or kind == "batch" and spec["device"] == "cuda"
    gpu_prepare = kind == "prepare" and spec.get("device") == "cuda"
    gpu = gpu or gpu_prepare
    dependencies = (["numpy==2.2.6","pandas==2.2.3","requests==2.32.5",
                     "onnxruntime-gpu[cuda,cudnn]==1.23.2"] if gpu_prepare else ["numpy==2.2.6"] if kind in {"batch", "probe", "refine", "multitask"} else
                    GPU_PACKAGES if gpu or kind in {"final","context"} else CPU_PACKAGES)
    sources = {Path(path).name: (Path("training") / path).read_text() for path in SCRIPTS[kind]}
    recipe = dict(spec=spec, sources=sources, packages=dependencies, name=cfg["name"],
                  notebook_sha=hashlib.sha256(Path(__file__).read_bytes()).hexdigest())
    job_id = hashlib.sha256(json.dumps(recipe, sort_keys=True).encode()).hexdigest()[:20]
    slug = f'aurelis-intelligence-{kind}-{job_id}'
    ref = f'{cfg["owner"]}/{slug}'
    cells = [
        "import os, subprocess, sys\nfrom pathlib import Path\n"
        "os.chdir('/kaggle/working')\n"
        "target = '/tmp/aurelis-dependencies'\n"
        f"subprocess.run([sys.executable,'-m','pip','install','--only-binary=:all:',"
        f"'--target',target,*{dependencies!r}],check=True)\n"
        "env = dict(os.environ, PYTHONPATH=target, OMP_NUM_THREADS='1', OPENBLAS_NUM_THREADS='1')",
        "source_dir = Path('/tmp/aurelis-scripts')\nsource_dir.mkdir(exist_ok=True)\n"
        f"for name, content in {sources!r}.items():\n    (source_dir/name).write_text(content)\n"
        f"(source_dir/'spec.json').write_text({json.dumps(spec)!r})\n"
        f"subprocess.run([sys.executable,str(source_dir/{ENTRY[kind]!r}),str(source_dir/'spec.json')],"
        "env=env,check=True)",
        "import hashlib, json\n"
        "output = Path('campaign_result.json')\n"
        f"report = dict(json.loads(output.read_text()), job_id={job_id!r})\n"
        "output.write_text(json.dumps(report, allow_nan=False, indent=2))\n"
        "def checksum(path):\n    with path.open('rb') as stream:\n"
        "        return hashlib.file_digest(stream,'sha256').hexdigest()\n"
        "files = ('campaign_result.json','checkpoint.pt','data_manifest.json','features.npz',"
        "'partitions.json','candidate.onnx','context_labels.json') + tuple(p.name for p in Path('.').glob('checkpoint-*.pt'))\n"
        "Path('SHA256SUMS').write_text(''.join(f'{checksum(Path(name))}  {name}\\n' "
        "for name in files if Path(name).is_file()))",
    ]
    notebook = dict(nbformat=4, nbformat_minor=4, metadata={"kernelspec": {
        "display_name":"Python 3","language":"python","name":"python3"}, "language_info":{"name":"python"}},
        cells=[dict(cell_type="code", metadata={}, execution_count=None, outputs=[], source=source.splitlines(True))
               for source in cells])
    (folder / "campaign.ipynb").write_text(json.dumps(notebook))
    (folder / "kernel-metadata.json").write_text(json.dumps(dict(
        id=ref, title=f"Aurelis Intelligence {kind} {job_id}", code_file="campaign.ipynb",
        language="python", kernel_type="notebook", is_private=True, enable_gpu=gpu,
        enable_internet=True, enable_tpu=False, kernel_sources=spec["sources"])))
    timeout = {"recover": 600, "prepare": 21600, "trial": 1800, "probe": 600, "refine": 900, "batch": 600 if gpu else (2400 if spec.get("purpose") == "capacity" else 900), "final": 1800, "context": 900, "multitask":900}[kind]
    if gpu_prepare:
        timeout = 1500
    if kind == "refine" and spec.get("strategy") == "anchored-contrastive":
        timeout = 900 if spec.get("finalization") else 1800
    return dict(id=job_id, ref=ref + "/1", spec=spec, timeout_seconds=timeout,
                reserved_seconds=timeout * 2 if gpu else 0, status="INTENT", misses=0)
