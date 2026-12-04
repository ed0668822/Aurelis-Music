"""CPU-only publisher adapters. Conversion freezes the original checkpoint."""
from collections import Counter
import hashlib
import json
import math
from pathlib import Path
import shutil
import sys
import tarfile

import numpy as np
import onnx
import onnxruntime as ort

from registry import download, raw, sha256


def upstream(model, root, paths):
    for path in paths:
        download(raw(model, path), root / path, allow_empty=path.endswith("/__init__.py"))
    sys.path.insert(0, str(root))


def cpu_session(path):
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    options.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    options.enable_cpu_mem_arena = False
    return ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"])


def audio_signal(samples, rate):
    time = np.arange(samples, dtype=np.float32) / rate
    return (0.15 * np.sin(2 * np.pi * 440 * time) +
            0.08 * np.sin(2 * np.pi * 660 * time) * np.cos(2 * np.pi * 2 * time)).astype(np.float32)


def sample_tensor(shape):
    return np.random.default_rng(42).uniform(0.02, 0.5, shape).astype(np.float32)


def torch_export(network, inputs, path, input_names, output_names, dynamic_axes=None, *, fold_constants=True):
    import torch
    network.eval()
    with torch.inference_mode():
        prediction = network(*inputs)
    if isinstance(prediction, torch.Tensor):
        prediction = (prediction,)
    torch.onnx.export(
        network, inputs, str(path), input_names=input_names, output_names=output_names,
        opset_version=17, dynamic_axes=dynamic_axes, do_constant_folding=fold_constants, dynamo=False,
    )
    return {
        "path": path,
        "input": {name: value.detach().numpy() for name, value in zip(input_names, inputs, strict=True)},
        "expected": [value.detach().numpy() for value in prediction],
    }


def mel_file(directory, filters, rate, length, hop, frames, transform, center, fft=None):
    filters = np.asarray(filters, dtype="<f4")
    filters.tofile(directory / "mel.f32")
    return {"rate": rate, "length": length, "fft": fft or length, "hop": hop, "frames": frames,
            "bands": filters.shape[0], "transform": transform, "center": center, "file": "mel.f32"}


def beat(model, inputs, root, package):
    upstream(model, root, [
        "beat_this/__init__.py", "beat_this/inference.py", "beat_this/preprocessing.py", "beat_this/utils.py",
        "beat_this/model/__init__.py", "beat_this/model/beat_tracker.py",
        "beat_this/model/roformer.py", "beat_this/model/postprocessor.py",
    ])
    import torch
    from beat_this.inference import load_model
    from beat_this.preprocessing import LogMelSpect

    network = load_model(str(inputs / "small0.ckpt")).float().eval()

    class BeatGraph(torch.nn.Module):
        def forward(self, features):
            result = network(features)
            return result["beat"], result["downbeat"]

    graph = BeatGraph()
    graph.add_module("tracker", network)
    frontend = LogMelSpect()
    features = frontend(torch.from_numpy(audio_signal(661059, 22050))).unsqueeze(0)
    fixture = torch_export(graph, (features,), package / "beat.onnx", ["mel"], ["beat", "downbeat"])
    mel = mel_file(package, frontend.spect_class.mel_scale.fb.T.numpy(), 22050, 1024, 441, 1500, "beat", True)
    return [fixture], sum(parameter.numel() for parameter in network.parameters()), {"mel": mel}


def verify_yamnet_license(model, inputs, root, reference):
    import tensorflow as tf
    metadata = root / "kaggle-publisher.json"
    download(model["license_evidence"], metadata)
    listings = json.loads(metadata.read_text())["models"]
    publisher = next(entry for entry in listings if entry["ref"] == "google/yamnet")
    variant = next(entry for entry in publisher["instances"] if entry["slug"] == "yamnet" and
                   entry["framework"] == "tensorFlow2" and entry["versionNumber"] == 1)
    if variant["licenseName"] != "Apache 2.0":
        raise ValueError("YAMNet publisher variant no longer lists Apache 2.0")
    saved_root = root / "kaggle-yamnet"
    with tarfile.open(inputs / "kaggle-yamnet.tar.gz") as archive:
        archive.extractall(saved_root, filter="data")
    graph, = saved_root.rglob("saved_model.pb")
    saved = tf.saved_model.load(str(graph.parent))

    def digests(values):
        return Counter(hashlib.sha256(str(tuple(v.shape)).encode() + v.tobytes()).hexdigest() for v in values)

    checkpoint = tf.train.load_checkpoint(str(graph.parent / "variables/variables"))
    published = digests(
        np.asarray(checkpoint.get_tensor(name)) for name in checkpoint.get_variable_to_shape_map()
        if name.endswith("/.ATTRIBUTES/VARIABLE_VALUE")
    )
    original = digests(v.numpy() for v in reference.variables)
    if original - published:
        raise ValueError("H5 weights differ from Google's Apache-2.0 SavedModel variant")
    for size in (15600, 32000):
        signal = tf.convert_to_tensor(audio_signal(size, 16000))
        expected = {tensor.shape[-1]: tensor.numpy() for tensor in reference(signal)}
        outputs = saved(signal)
        if isinstance(outputs, dict):
            outputs = outputs.values()
        for tensor in outputs:
            np.testing.assert_allclose(tensor.numpy(), expected[tensor.shape[-1]], atol=1e-5, rtol=1e-4)


def yamnet(model, inputs, root, package):
    base = "research/audioset/yamnet"
    upstream(model, root, [f"{base}/{file}" for file in ("yamnet.py", "params.py", "features.py", "yamnet_class_map.csv")])
    sys.path.insert(0, str(root / base))
    import tensorflow as tf
    import tf2onnx
    import features
    import params
    import yamnet as source
    from tf_keras import Input, Model

    settings = params.Params()
    frames_model = source.yamnet_frames_model(settings)
    frames_model.load_weights(str(inputs / "yamnet.h5"))
    feature_input = Input((96, 64), name="mel")
    predictions, embeddings = source.yamnet(feature_input, settings)
    network = Model(feature_input, [predictions, embeddings])
    network.set_weights(frames_model.get_weights())
    verify_yamnet_license(model, inputs, root, frames_model)
    waveform = tf.convert_to_tensor(audio_signal(15600, 16000))
    _, patches = features.waveform_to_log_mel_spectrogram_patches(waveform, settings)
    expected = [value.numpy() for value in frames_model(waveform)[:2]]
    path = package / "yamnet.onnx"
    tf2onnx.convert.from_keras(network, input_signature=[tf.TensorSpec((1, 96, 64), tf.float32, name="mel")],
                              opset=17, output_path=str(path))
    filters = tf.signal.linear_to_mel_weight_matrix(64, 257, 16000, 125, 7500).numpy().T
    mel = mel_file(package, filters, 16000, 400, 160, 96, "yamnet", False, fft=512)
    (package / "labels.json").write_text(json.dumps(source.class_names(str(root / base / "yamnet_class_map.csv")).tolist()))
    return [{"path": path, "input": {"mel": patches.numpy()}, "expected": expected}], sum(
        math.prod(variable.shape) for variable in network.trainable_weights
    ), {"mel": mel}


def musicnn(model, inputs, root, package):
    upstream(model, root, ["musicnn/__init__.py", "musicnn/models.py", "musicnn/configuration.py"])
    import librosa
    import tensorflow as tf
    import tf2onnx
    from musicnn import configuration, models

    tf.compat.v1.disable_eager_execution()
    with tf.Graph().as_default():
        with tf.name_scope("model"):
            input_tensor = tf.compat.v1.placeholder(tf.float32, (1, 187, 96), name="mel")
            scores, *_, embedding = models.define_model(input_tensor, tf.constant(False), "MTT_musicnn", 50)
            tags = tf.nn.sigmoid(scores, name="tags")
            embedding = tf.identity(embedding, name="embedding")
        variables = tf.compat.v1.trainable_variables()
        saver = tf.compat.v1.train.Saver()
        test = sample_tensor((1, 187, 96))
        with tf.compat.v1.Session() as session:
            saver.restore(session, str(inputs / "mtt"))
            expected = session.run([tags, embedding], {input_tensor: test})
            frozen = tf.compat.v1.graph_util.convert_variables_to_constants(
                session, session.graph_def, [tags.op.name, embedding.op.name],
            )
        path = package / "musicnn.onnx"
        tf2onnx.convert.from_graph_def(frozen, input_names=[input_tensor.name],
                                      output_names=[tags.name, embedding.name], opset=17, output_path=str(path))
    filters = librosa.filters.mel(sr=16000, n_fft=512, n_mels=96)
    mel = mel_file(package, filters, 16000, 512, 256, 187, "musicnn", True)
    (package / "labels.json").write_text(json.dumps(configuration.MTT_LABELS))
    return [{"path": path, "input": {input_tensor.name: test}, "expected": expected}], sum(
        math.prod(variable.shape) for variable in variables
    ), {"mel": mel}


def whisper(model, inputs, root, package):
    files = ["__init__.py", "audio.py", "decoding.py", "model.py", "timing.py", "tokenizer.py", "transcribe.py",
             "utils.py", "version.py", "assets/mel_filters.npz", "assets/multilingual.tiktoken"]
    upstream(model, root, [f"whisper/{name}" for name in files])
    import torch
    import whisper as source
    from whisper.model import disable_sdpa
    from whisper.tokenizer import get_tokenizer

    weights = source.load_model(str(inputs / "tiny.pt"), device="cpu").float().eval()
    audio = audio_signal(480000, 16000)
    mel_pad = source.log_mel_spectrogram(audio).unsqueeze(0)
    tokenizer = get_tokenizer(True, num_languages=weights.num_languages)

    class Decoder(torch.nn.Module):
        def __init__(self, network):
            super().__init__()
            self.network = network

        def forward(self, tokens, audio_features):
            return self.network(tokens, audio_features)[:, -1, :]

    with disable_sdpa():
        encoder = torch_export(weights.encoder, (mel_pad,), package / "encoder.onnx", ["mel"], ["audio_features"])
        with torch.no_grad():
            audio_features = weights.encoder(mel_pad)
        prompt = torch.tensor([tokenizer.sot_sequence_including_notimestamps])
        decoder = torch_export(Decoder(weights.decoder), (prompt, audio_features), package / "decoder.onnx",
                               ["tokens", "audio_features"], ["logits"], {"tokens": {1: "length"}},
                               fold_constants=False)
    filters = source.audio.mel_filters("cpu", 80).numpy()
    mel = mel_file(package, filters, 16000, 400, 160, 3000, "whisper", True)
    shutil.copyfile(root / "whisper/assets/multilingual.tiktoken", package / "multilingual.tiktoken")
    vocabulary = {"sot": tokenizer.sot, "eot": tokenizer.eot, "no_speech": tokenizer.no_speech,
                  "transcribe": tokenizer.transcribe, "no_timestamps": tokenizer.no_timestamps,
                  "languages": dict(zip(tokenizer.all_language_codes, tokenizer.all_language_tokens, strict=True))}
    (package / "tokens.json").write_text(json.dumps(vocabulary))
    return [encoder, decoder], sum(parameter.numel() for parameter in weights.parameters()), {"mel": mel}


def original(name, model, inputs, root, package):
    asset = model["inputs"][0]["name"]
    path = package / asset
    shutil.copyfile(inputs / asset, path)
    session = cpu_session(path)
    input_info, = session.get_inputs()
    shape = [1 if not isinstance(dim, int) else dim for dim in input_info.shape]
    samples = math.prod(shape)
    sample = audio_signal(samples, 22050 if name == "pitch" else 16000).reshape(shape)
    result = {"path": path, "input": {input_info.name: sample}, "expected": session.run(None, {input_info.name: sample})}
    if name == "pitch":
        graph = onnx.load(path).graph
        dense = {value.name: value for value in graph.initializer}
        # The official graph includes a fixed CQT frontend plus batch norm constants.
        # Report initializer elements separately; count the saved trainable variables.
        prefix = "basic_pitch/saved_models/icassp_2022/nmp/"
        files = ["saved_model.pb", "variables/variables.index", "variables/variables.data-00000-of-00001"]
        upstream(model, root, [prefix + file for file in files])
        import tensorflow as tf
        reference = tf.saved_model.load(str(root / prefix))
        variables = getattr(reference, "trainable_variables", None)
        if variables is None:
            raise ValueError("The official Basic Pitch SavedModel lacks trainable variable metadata")
        parameters = sum(math.prod(value.shape) for value in variables)
        return [result], parameters, {"official_initializer_elements": sum(math.prod(v.dims) for v in dense.values())}
    return [result], model["parameters"], {}


def signature(value):
    return {"name": value.name, "shape": value.shape, "type": value.type}


def build_fixture(fixture, package):
    path = fixture["path"]
    onnx.checker.check_model(str(path))
    session = cpu_session(path)
    actual = session.run(None, fixture["input"])
    expected_outputs = fixture["expected"]
    if len(actual) != len(expected_outputs):
        raise ValueError("ONNX changed output count")
    directory = package / "fixtures" / path.stem
    directory.mkdir(parents=True, exist_ok=True)
    entries = []
    max_abs = 0.0
    for i, (name, array) in enumerate(fixture["input"].items()):
        filename = f"in{i}.bin"
        dtype = "<i8" if array.dtype == np.int64 else "<f4"
        array.astype(dtype).tofile(directory / filename)
        entries.append(["input", name, dtype, ",".join(map(str, array.shape)), filename])
    for i, (observed, expected) in enumerate(zip(actual, expected_outputs, strict=True)):
        np.testing.assert_allclose(observed, expected, atol=0.0005, rtol=0.003, equal_nan=False)
        if not np.isfinite(observed).all():
            raise ValueError("Inference returned non-finite values")
        max_abs = max(max_abs, float(np.max(np.abs(observed - expected))))
        filename = f"out{i}.bin"
        expected.astype("<f4").tofile(directory / filename)
        entries.append(["output", session.get_outputs()[i].name, "<f4", ",".join(map(str, observed.shape)), filename])
    (directory / "tensors.tsv").write_text("".join("\t".join(row) + "\n" for row in entries))
    return {"file": path.name, "sha256": sha256(path), "bytes": path.stat().st_size,
            "inputs": [signature(value) for value in session.get_inputs()],
            "outputs": [signature(value) for value in session.get_outputs()],
            "reference_max_absolute_error": max_abs}


def prepare(name, model, inputs, root, package, inventory):
    converters = {"beat": beat, "yamnet": yamnet, "musicnn": musicnn, "whisper": whisper}
    if name in converters:
        fixtures, parameters, extra = converters[name](model, inputs, root, package)
    else:
        fixtures, parameters, extra = original(name, model, inputs, root, package)
    graphs = [build_fixture(fixture, package) for fixture in fixtures]
    if sum(graph["bytes"] for graph in graphs) * 3 > 512 * 1024 * 1024:
        raise ValueError("The standalone scheduler cannot admit this graph set within its session budget")
    extras = {p.name: sha256(p) for p in sorted(package.iterdir()) if p.is_file() and p.suffix != ".onnx"}
    result = {key: model[key] for key in (
        "version", "repository", "revision", "code_license", "weights_license", "license_evidence", "redistribute"
    )} | {"id": name, "parameters": parameters, "graphs": graphs, "publisher_files": inventory,
          "additional_files": extras,
          "fixture_files": {str(p.relative_to(package)): sha256(p)
                            for p in sorted((package / "fixtures").rglob("*")) if p.is_file()}} | extra
    (package / "manifest.json").write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    print(json.dumps(result, sort_keys=True))
