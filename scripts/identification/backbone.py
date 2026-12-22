"""Coupe Iris 9 (TFLite, CC BY 4.0, brunopaiva15/iris) avant sa dernière couche : tronc -> 960 valeurs ; la matrice W, b est rendue à part."""
import os, numpy as np
from common import W, fetch
from ai_edge_litert import schema_py_generated as S
import flatbuffers
B = "https://huggingface.co/brunopaiva15/iris/resolve/main/"


def cut():
    for u, f in (("plants.tflite", "iris9.tflite"), ("model.json", "iris_model.json"), ("labels.txt", "iris_labels.txt")):
        p = os.path.join(W, f)
        if not os.path.exists(p): open(p, "wb").write(fetch(B + u, timeout=300))
    m = S.ModelT.InitFromObj(S.Model.GetRootAsModel(open(os.path.join(W, "iris9.tflite"), "rb").read(), 0))
    g = m.subgraphs[0]
    code = lambda o: max(m.operatorCodes[o.opcodeIndex].builtinCode, m.operatorCodes[o.opcodeIndex].deprecatedBuiltinCode)
    sm, fc = g.operators[-1], g.operators[-2]
    assert code(sm) == S.BuiltinOperator.SOFTMAX and code(fc) == S.BuiltinOperator.FULLY_CONNECTED
    feat, wt, bt = fc.inputs[0], fc.inputs[1], fc.inputs[2]
    src = {o.outputs[0]: o for o in g.operators}
    def const(t):  # matrice f16 derrière un DEQUANTIZE
        t = src[t].inputs[0] if t in src else t
        d = np.frombuffer(bytes(m.buffers[g.tensors[t].buffer].data), np.float16 if g.tensors[t].type == S.TensorType.FLOAT16 else np.float32)
        return t, d.reshape(g.tensors[t].shape).astype(np.float32)
    (wi, w), (bi, b) = const(wt), const(bt)
    drop = {id(sm), id(fc)} | {id(src[t]) for t in (wt, bt) if t in src}
    g.operators = [o for o in g.operators if id(o) not in drop]
    for t in (wi, bi):
        m.buffers[g.tensors[t].buffer].data = None
        g.tensors[t].shape = [0]
    g.outputs = [feat]
    for s in m.signatureDefs or []:
        for o in s.outputs: o.tensorIndex = feat
    fb = flatbuffers.Builder(1 << 24); fb.Finish(m.Pack(fb), b"TFL3")
    out = os.path.join(W, "backbone.tflite"); open(out, "wb").write(bytes(fb.Output()))
    np.savez(os.path.join(W, "iris_head.npz"), w=w, b=b)
    print("tronc", os.path.getsize(out), "tête", w.shape)
    return out
