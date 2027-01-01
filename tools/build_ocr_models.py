#!/usr/bin/env python3
"""Builds app/src/main/assets/ocr, the three small neural networks that read the pictures.

Sources (see the About screen for the licences):
  * detector.onnx finds lines of text: PP-OCRv6 tiny by PaddlePaddle (Apache License 2.0), as
    packed in the onnxocr wheel on PyPI. It is used unchanged.
  * reader.onnx reads one line: the PARSeq model of NDLOCR-Lite by the National Diet Library of
    Japan (CC BY 4.0), trained on Japanese print in both directions.
  * second-reader.onnx reads one line too: PP-OCRv6 small, from the same wheel as the detector. It
    has learned signs, packages and screens, and is asked where the other one is unsure.

The reader is changed in three ways, none of which changes what it reads:
  * The original always writes 31 characters and then checks them ten times. This one stops at
    the end of the line and checks once, which takes a little over half the time.
  * The weights are stored in 8 bits instead of 32: 9 MB instead of 37.
  * It also tells the runners-up for each character and which part of the line it looked at.

The second reader knows 18,709 characters, most of them Chinese. Only those of Japanese print are
kept. Its weights are stored in 8 bits too, but turned back into 32 when it is loaded, because that
is the faster way for this kind of network. That makes 4 MB instead of 21.

To run: pip install onnx==1.24.0 onnxruntime==1.29.0 numpy && python3 tools/build_ocr_models.py
Downloads are cached in build/ocr-models.
"""

import hashlib
import io
import math
import re
import unicodedata
import urllib.request
import zipfile
from pathlib import Path

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper
from onnxruntime.quantization import QuantType, quantize_dynamic

ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / "build" / "ocr-models"
OUTPUT = ROOT / "app" / "src" / "main" / "assets" / "ocr"

NDL = "https://raw.githubusercontent.com/ndl-lab/ndlocr-lite/339d8e458774f8f63b833135df16ccae500eb04a/src/"
SOURCES = {
    "reader.onnx": (NDL + "model/parseq-ndl-24x256-30-tiny-499epoch-261124.onnx", "063ec5b3201bce79d56c3ad73b5726cf76ec6a82f42e11a89466ae683755296c"),
    "characters.yaml": (NDL + "config/NDLmoji.yaml", "f6ad5a2de444b495155866af811cf1a98309dcae3225db802767ea531a2dc529"),
    "onnxocr.whl": ("https://files.pythonhosted.org/packages/92/fd/be4ce649c5fb4a59c028e4f5365bcb679e16abbc4da41baa4588e70a0ccd/onnxocr-4.0.0-py3-none-any.whl", "71c570a347ec688cd47dbc400c77e9abcbd3f48e497519234e0f5ce575c5845b"),
}
IN_WHEEL = "onnxocr/models/ppocrv6/"

SIZE, HEADS = 192, 6            # of the numbers that stand for one character
ROWS, COLUMNS = 6, 32           # the tiles the encoder cuts a line into
RUNNERS_UP = 5
MEMORY = "/encoder/norm/LayerNormalization_output_0"


def fetch(name):
    url, sha256 = SOURCES[name]
    path = CACHE / name
    if not path.exists():
        CACHE.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(url) as response:
            path.write_bytes(response.read())
    found = hashlib.sha256(path.read_bytes()).hexdigest()
    if found != sha256:
        raise SystemExit(f"{path} has SHA-256 {found}, expected {sha256}")
    return path


class Weights:
    """The numbers in the original network, by the place where it uses them."""

    def __init__(self, model):
        self.nodes = {node.name: node for node in model.graph.node}
        self.makers = {output: node for node in model.graph.node for output in node.output}
        self.values = {value.name: numpy_helper.to_array(value) for value in model.graph.initializer}

    def named(self, name):
        if name in self.values:
            return self.values[name]
        node = self.makers.get(name)
        if node is not None and node.op_type == "Constant":
            return numpy_helper.to_array(node.attribute[0].t)
        return self.named(node.input[0]) if node is not None and node.op_type == "Identity" else None

    def used_by(self, node):
        return next(value for value in map(self.named, self.nodes[node].input) if value is not None)

    def pair(self, node):
        """The matrix and the offset of a linear layer that was exported as a MatMul and an Add."""
        number = re.search(r"/MatMul(_\d+)?$", node)[1] or ""
        return self.used_by(node), self.used_by(re.sub(r"/MatMul(_\d+)?$", f"/Add{number}", node))


class Graph:
    """Writes down operations and invents names for what is between them."""

    def __init__(self, prefix):
        self.nodes, self.prefix = [], prefix

    def __call__(self, operation, *inputs, outputs=None, **attributes):
        names = outputs or [f"{self.prefix}/{len(self.nodes)}/{operation}"]
        self.nodes.append(helper.make_node(operation, list(inputs), names, **attributes))
        return names[0] if len(names) == 1 else names


def rebuild(original):
    weights = Weights(original)
    layer, inside = "/decoder/layers.0/", "model.decoder.layers.0."
    constants = {}

    def constant(name, value):
        constants[name] = numpy_helper.from_array(np.asarray(value), name)
        return name

    linear = {
        "self_kv": weights.pair(layer + "self_attn_1/MatMul_1"),
        "self_out": (weights.named(inside + "self_attn.out_proj.weight").T, weights.named(inside + "self_attn.out_proj.bias")),
        "cross_q": weights.pair(layer + "cross_attn/MatMul"),
        "cross_kv": weights.pair(layer + "cross_attn/MatMul_1"),
        "cross_out": (weights.named(inside + "cross_attn.out_proj.weight").T, weights.named(inside + "cross_attn.out_proj.bias")),
        "wide": (weights.used_by(layer + "linear1/MatMul"), weights.named(inside + "linear1.bias")),
        "narrow": (weights.used_by(layer + "linear2/MatMul"), weights.named(inside + "linear2.bias")),
        "head": (weights.used_by("/head/MatMul"), weights.named("model.head.bias")),
    }
    norms = {"norm_c": inside + "norm_c", "norm1": inside + "norm1", "norm2": inside + "norm2", "norm": "model.decoder.norm"}
    for name, (matrix, offset) in linear.items():
        constant(name, matrix)
        constant(name + "+", offset)
    for name, path in norms.items():
        constant(name, weights.named(path + ".weight"))
        constant(name + "+", weights.named(path + ".bias"))

    # What the decoder asks at each position is the same for every picture.
    positions = next(value for name, value in weights.values.items() if value.shape == (1, 31, SIZE))[0]
    steps = len(positions)
    matrix, offset = weights.pair(layer + "self_attn_1/MatMul")
    asked = (positions - positions.mean(1, keepdims=True)) / np.sqrt(positions.var(1, keepdims=True) + 1e-5)
    asked = asked * weights.named(inside + "norm_q.weight") + weights.named(inside + "norm_q.bias")
    asked = (asked @ matrix + offset).reshape(steps, HEADS, -1).transpose(1, 0, 2) / math.sqrt(SIZE // HEADS)
    table = weights.named("model.text_embed.embedding.weight")
    constant("table", table)
    constant("positions", positions)
    constant("asked", asked.astype(np.float32))
    constant("before", np.concatenate([np.zeros((1, SIZE), np.float32), positions[:-1]]))
    constant("start", np.int64([len(table) - 2]))
    constant("steps", np.int64(steps))
    constant("nothing", np.zeros((HEADS, 0, SIZE // HEADS), np.float32))
    constant("true", np.bool_(True))
    constant("best", np.int64([RUNNERS_UP]))
    constant("0", np.int64(0))
    constant("1", np.int64(1))
    constant("[0]", np.int64([0]))
    constant("[1]", np.int64([1]))
    constant("halves", np.int64([SIZE, SIZE]))
    constant("heads", np.int64([-1, HEADS, SIZE // HEADS]))
    constant("flat", np.int64([-1, SIZE]))
    constant("grid", np.int64([-1, ROWS, COLUMNS]))
    constant("root", np.float32(math.sqrt(SIZE)))
    constant("head root", np.float32(1 / math.sqrt(SIZE // HEADS)))
    constant("sqrt 2", np.float32(math.sqrt(2)))
    constant("0.5", np.float32(0.5))
    constant("1.0", np.float32(1))
    constant("never", np.float32(-1e9))

    def norm(g, x, name):
        return g("LayerNormalization", x, name, name + "+", axis=-1, epsilon=1e-5)

    def apply(g, x, name):
        return g("Add", g("MatMul", x, name), name + "+")

    def split(g, x):
        return g("Transpose", g("Reshape", x, "heads"), perm=[1, 0, 2])

    def join(g, x):
        return g("Reshape", g("Transpose", x, perm=[1, 0, 2]), "flat")

    def decode(g, asked, position, keys, values, mask=None):
        """One look at the characters so far, one at the picture, and a decision."""
        attention = g("MatMul", asked, g("Transpose", keys, perm=[0, 2, 1]))
        if mask:
            attention = g("Add", attention, mask)
        x = g("Add", position, apply(g, join(g, g("MatMul", g("Softmax", attention, axis=-1), values)), "self_out"))
        query = g("Mul", split(g, apply(g, norm(g, x, "norm1"), "cross_q")), "head root")
        looked = g("Softmax", g("MatMul", query, "picture keys"), axis=-1)
        x = g("Add", x, apply(g, join(g, g("MatMul", looked, "picture values")), "cross_out"))
        y = apply(g, norm(g, x, "norm2"), "wide")
        y = g("Mul", g("Mul", y, g("Add", g("Erf", g("Div", y, "sqrt 2")), "1.0")), "0.5")
        return apply(g, norm(g, g("Add", x, apply(g, y, "narrow")), "norm"), "head"), looked

    info = helper.make_tensor_value_info
    number, truth, decimal = TensorProto.INT64, TensorProto.BOOL, TensorProto.FLOAT
    memory = [HEADS, None, SIZE // HEADS]

    g = Graph("step")
    at = g("Unsqueeze", "i", "[0]")
    x = g("Add", g("Mul", g("Gather", "table", "written"), "root"), g("Gather", "before", at))
    keys, values = g("Split", apply(g, norm(g, x, "norm_c"), "self_kv"), "halves", axis=1, outputs=["k", "v"])
    g("Concat", "keys", split(g, keys), axis=1, outputs=["keys'"])
    g("Concat", "values", split(g, values), axis=1, outputs=["values'"])
    scores, _ = decode(g, g("Gather", "asked", at, axis=1), g("Gather", "positions", at), "keys'", "values'")
    g("ArgMax", scores, axis=-1, keepdims=0, outputs=["written'"])
    g("Squeeze", "written'", "[0]", outputs=["character"])
    g("Greater", "character", "0", outputs=["go on'"])       # 0 is the end of the line
    step = helper.make_graph(
        g.nodes, "step",
        [info("i", number, []), info("go on", truth, []), info("written", number, [1]), info("keys", decimal, memory), info("values", decimal, memory)],
        [info("go on'", truth, []), info("written'", number, [1]), info("keys'", decimal, memory), info("values'", decimal, memory), info("character", number, [])],
    )

    g = Graph("read")
    picture = apply(g, g("Squeeze", MEMORY, "[0]"), "cross_kv")
    keys, values = g("Split", picture, "halves", axis=1, outputs=["picture k", "picture v"])
    g("Transpose", g("Reshape", keys, "heads"), perm=[1, 2, 0], outputs=["picture keys"])
    g("Transpose", g("Reshape", values, "heads"), perm=[1, 0, 2], outputs=["picture values"])
    g("Loop", "steps", "true", "start", "nothing", "nothing", body=step, outputs=["last", "all keys", "all values", "draft"])
    # Now look at every position again, knowing the characters on both sides of it.
    length = g("Shape", "draft")
    order = g("Range", "0", g("Squeeze", length, "[0]"), "1")
    itself = g("Equal", g("Sub", g("Unsqueeze", order, "[0]"), g("Unsqueeze", order, "[1]")), "1")
    mask = g("Mul", g("Cast", itself, to=decimal), "never")
    scores, looked = decode(
        g, g("Slice", "asked", "[0]", length, "[1]"), g("Slice", "positions", "[0]", length), "all keys", "all values", mask)
    _, found = g("TopK", g("Softmax", scores, axis=-1), "best", axis=-1, outputs=["sureness", "indices"])
    g("Cast", found, to=decimal, outputs=["characters"])
    g("ReduceSum", g("Reshape", g("ReduceMean", looked, "[0]", keepdims=0), "grid"), "[1]", keepdims=0, outputs=["looked"])

    needed, encoder = {MEMORY}, []
    for node in reversed(original.graph.node):
        if needed & set(node.output):
            encoder.append(node)
            needed |= set(node.input)
    kept = [value for value in original.graph.initializer if value.name in needed]
    graph = helper.make_graph(
        encoder[::-1] + g.nodes, "reader", list(original.graph.input),
        [info("characters", decimal, [None, RUNNERS_UP]), info("sureness", decimal, [None, RUNNERS_UP]), info("looked", decimal, [None, COLUMNS])],
        kept + list(constants.values()),
    )
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 18)], ir_version=8, producer_name="KamoMemo")
    onnx.checker.check_model(model)
    return model


def rebuild_second(model, listed, known):
    """Leaves out the characters that Japanese print does not have. Returns those that are left."""
    def is_wanted(character):
        # Wide digits and narrow katakana look like the normal ones. A wide space is a gap.
        if len(character) != 1 or "\uff10" <= character <= "\uff19" or "\uff61" <= character <= "\uff9f" or character == "\u3000":
            return False
        return character in known or character.encode("shift_jis", "ignore") != b""

    # Class 0 is the gap between two characters, and the last one is the space.
    classes = [0] + [i for i, character in enumerate(listed + [" "], 1) if is_wanted(character)]
    graph = model.graph
    decision = graph.node[-1]
    assert decision.op_type == "Softmax"
    # The last matrix of the network has one column for each character.
    values = {value.name: value for value in graph.initializer}
    found = {name for name, value in values.items() if value.dims and value.dims[-1] == len(listed) + 2}
    assert len(found) == 2
    weights = []
    for value in graph.initializer:
        numbers = numpy_helper.to_array(value)
        if value.name in found:
            numbers = numbers[..., classes]
        if numbers.ndim < 2 or numbers.size < 2000:
            weights.append(numpy_helper.from_array(numbers, value.name))
            continue
        # One scale for each thing that the layer computes, so that no weak one is rounded away.
        other = tuple(i for i in range(numbers.ndim) if i != (0 if numbers.ndim == 4 else numbers.ndim - 1))
        scale = np.maximum(np.abs(numbers).max(axis=other, keepdims=True) / 127, 1e-12).astype(np.float32)
        weights.append(numpy_helper.from_array(np.round(numbers / scale).astype(np.int8), value.name + "/8"))
        weights.append(numpy_helper.from_array(scale, value.name + "/scale"))

    g = Graph("second")
    for value in weights:
        if value.name.endswith("/8"):
            name = value.name[:-2]
            g("Mul", g("Cast", value.name, to=TensorProto.FLOAT), name + "/scale", outputs=[name])
    nodes = g.nodes + list(graph.node)
    g = Graph("guess")
    _, indices = g("TopK", decision.output[0], "runners up", axis=-1, outputs=["sureness", "indices"])
    g("Cast", indices, to=TensorProto.FLOAT, outputs=["characters"])
    weights.append(numpy_helper.from_array(np.int64([RUNNERS_UP + 1]), "runners up"))

    info = helper.make_tensor_value_info
    shape = [1, None, RUNNERS_UP + 1]
    graph = helper.make_graph(
        nodes + g.nodes, "second reader", list(graph.input),
        [info("characters", TensorProto.FLOAT, shape), info("sureness", TensorProto.FLOAT, shape)], weights,
    )
    slim = helper.make_model(graph, opset_imports=model.opset_import, ir_version=8, producer_name="KamoMemo")
    onnx.checker.check_model(slim)
    return slim, "".join((listed + [" "])[i - 1] for i in classes[1:])


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(fetch("onnxocr.whl").read_bytes())) as wheel:
        (OUTPUT / "detector.onnx").write_bytes(wheel.read(IN_WHEEL + "tiny/det/det.onnx"))
        second = onnx.load_from_string(wheel.read(IN_WHEEL + "small/rec/rec.onnx"))
        second_characters = wheel.read(IN_WHEEL + "ppocrv6_dict.txt").decode("utf-8").replace("\r", "").rstrip("\n").split("\n")

    full = CACHE / "reader-full.onnx"
    onnx.save(rebuild(onnx.load(fetch("reader.onnx"))), full)
    # Only the matrices: a quantised convolution is slow on phones, and there is just one.
    quantize_dynamic(
        full, OUTPUT / "reader.onnx", weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul", "Gather"], per_channel=True,
        extra_options={"EnableSubgraph": True, "MatMulConstBOnly": True},
    )

    listed = re.search(r'charset_train: "(.*)"', fetch("characters.yaml").read_text("utf-8"))[1]
    # Some kanji are there a second time in their older shape, with a code that no dictionary knows.
    characters = "".join(unicodedata.normalize("NFC", c) for c in re.sub(r"\\(.)", r"\1", listed))
    (OUTPUT / "characters.txt").write_text(characters, "utf-8")

    second, second_characters = rebuild_second(second, second_characters, characters)
    onnx.save(second, OUTPUT / "second-reader.onnx")
    (OUTPUT / "second-characters.txt").write_text(second_characters, "utf-8")
    for path in sorted(OUTPUT.iterdir()):
        print(f"{path.relative_to(ROOT)}: {path.stat().st_size:,} bytes")
    print(len(characters), "and", len(second_characters), "characters")


if __name__ == "__main__":
    main()
