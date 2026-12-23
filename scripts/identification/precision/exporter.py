"""Mode précision : tour image de BioCLIP 2 (ViT-L/14, poids MIT) récrite avec des couches linéaires simples, puis exportée
en int8 par ligne de poids pour deux moteurs. Aucune photo n'est gardée.
  exporter.py modeles <hub>            tflite int8 (LiteRT) et onnx int8 (dynamique, MatMulNBits) dans $WG_OUT
  exporter.py bench <fichier> <fils>   temps par image, mémoire
  exporter.py fidelite <hub> <liste.json.gz> <n>   écart avec le modèle d'origine sur n photos (vecteurs)"""
import collections, gzip, io, json, os, subprocess, sys, time, urllib.request
import numpy as np
OUT = os.environ.get("WG_OUT", "/tmp/out"); os.makedirs(OUT, exist_ok=True)
UA = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"


def modele(hub):
    import open_clip, torch
    torch.set_num_threads(os.cpu_count()); m, _, pre = open_clip.create_model_and_transforms(hub[6:] if hub.startswith("local:") else hub); return m.eval(), pre


def tour(v):
    """Même calcul que open_clip.VisionTransformer (lecture du jeton de classe), sans MultiheadAttention : graphe court, poids par ligne."""
    import torch
    from torch import nn
    gelu = type(v.transformer.resblocks[0].mlp.gelu).__name__; print("activation", gelu, "| lecture", v.pool_type, "| pré-norme", type(v.ln_pre).__name__, flush=True)
    assert v.pool_type == "tok" and v.attn_pool is None

    class Bloc(nn.Module):
        def __init__(s, b):
            super().__init__(); a = b.attn; d = a.in_proj_weight.shape[1]; s.h, s.e = a.num_heads, d // a.num_heads
            s.n1, s.n2, s.f1, s.f2, s.o = b.ln_1, b.ln_2, b.mlp.c_fc, b.mlp.c_proj, a.out_proj
            s.q, s.k, s.v = (nn.Linear(d, d) for _ in range(3))
            for i, l in enumerate((s.q, s.k, s.v)): l.weight.data = a.in_proj_weight.data[i * d:(i + 1) * d].clone(); l.bias.data = a.in_proj_bias.data[i * d:(i + 1) * d].clone()
        def act(s, x): return x * torch.sigmoid(1.702 * x) if gelu == "QuickGELU" else torch.nn.functional.gelu(x)
        def forward(s, x):
            y = s.n1(x); t = y.shape[1]; f = lambda l: l(y).reshape(1, t, s.h, s.e).permute(0, 2, 1, 3)
            w = torch.softmax(torch.matmul(f(s.q) * s.e ** -.5, f(s.k).permute(0, 1, 3, 2)), -1)
            x = x + s.o(torch.matmul(w, f(s.v)).permute(0, 2, 1, 3).reshape(1, t, s.h * s.e))
            return x + s.f2(s.act(s.f1(s.n2(x))))

    class Tour(nn.Module):
        def __init__(s):
            super().__init__(); c = v.conv1; d, _, p, _ = c.weight.shape; s.p = p; s.lin = nn.Linear(3 * p * p, d, bias=False); s.lin.weight.data = c.weight.data.reshape(d, -1).clone()
            s.cls = nn.Parameter(v.class_embedding.data.reshape(1, 1, -1).clone()); s.pos = nn.Parameter(v.positional_embedding.data[None].clone())
            s.pre, s.post = v.ln_pre, v.ln_post; s.b = nn.ModuleList(Bloc(b) for b in v.transformer.resblocks); s.proj = nn.Linear(*v.proj.shape, bias=False); s.proj.weight.data = v.proj.data.T.clone()
        def forward(s, x):          # x : 1 x 3 x 224 x 224, normalisé
            g = x.shape[2] // s.p; x = x.reshape(1, 3, g, s.p, g, s.p).permute(0, 2, 4, 1, 3, 5).reshape(1, g * g, -1)
            x = s.pre(torch.cat([s.cls, s.lin(x)], 1) + s.pos)
            for b in s.b: x = b(x)
            z = s.proj(s.post(x[:, 0])); return z / torch.sqrt((z * z).sum(-1, keepdim=True))
    return Tour().eval()


def ops(f):
    import onnx
    return dict(collections.Counter(n.op_type for n in onnx.load(f, load_external_data=False).graph.node).most_common(14))


def modeles(hub, quoi="tflite,onnx"):
    import torch
    m, pre = modele(hub); print(pre, flush=True); v = m.visual; t = tour(v); x = torch.randn(1, 3, 224, 224)
    with torch.inference_mode(): a = torch.nn.functional.normalize(v(x), dim=-1); b = t(x); print("tour récrite, écart max", float((a - b).abs().max()), flush=True); assert (a - b).abs().max() < 1e-4
    json.dump(dict(pretraitement=str(pre), sortie=int(b.shape[1])), open(f"{OUT}/modele.json", "w"))
    if "onnx" in quoi:
        from onnxruntime.quantization import quantize_dynamic, QuantType
        from onnxruntime.quantization.matmul_nbits_quantizer import MatMulNBitsQuantizer
        import onnx
        f = f"{OUT}/fp32.onnx"; torch.onnx.export(t, (x,), f, input_names=["x"], output_names=["z"], opset_version=17, dynamo=False)
        quantize_dynamic(f, f"{OUT}/dyn_ligne.onnx", weight_type=QuantType.QInt8, per_channel=True, op_types_to_quantize=["MatMul", "Gemm"]); print("dyn", ops(f"{OUT}/dyn_ligne.onnx"), flush=True)
        for bs in (128,):
            q = MatMulNBitsQuantizer(onnx.load(f), bits=8, block_size=bs, is_symmetric=True, accuracy_level=4); q.process(); q.model.save_model_to_file(f"{OUT}/nbits8_{bs}.onnx"); print("nbits", ops(f"{OUT}/nbits8_{bs}.onnx"), flush=True); del q
    if "tflite" in quoi:
        import litert_torch
        litert_torch.convert(t, (x,)).export(f"{OUT}/fp32.tflite"); subprocess.run([sys.executable, __file__, "tflite8"], check=True)
    for f in sorted(os.listdir(OUT)): print(f, os.path.getsize(f"{OUT}/{f}") / 1e6)


def tflite8():
    """Poids sur 8 bits, une échelle par ligne ; activations quantifiées au vol, ligne par ligne (XNNPACK)."""
    from litert_quantizer import quantizer, recipe
    q = quantizer.Quantizer(f"{OUT}/fp32.tflite"); q.load_quantization_recipe(recipe.dynamic_wi8_afp32()); q.quantize().export_model(f"{OUT}/int8.tflite", overwrite=True)


def moteur(f, fils):
    """Fonction image normalisée (1x3x224x224) -> vecteur."""
    if f.endswith(".onnx"):
        import onnxruntime as ort
        o = ort.SessionOptions(); o.intra_op_num_threads = fils; o.add_session_config_entry("session.intra_op.allow_spinning", "0"); s = ort.InferenceSession(f, o, providers=["CPUExecutionProvider"]); return lambda x: s.run(None, {"x": x})[0][0]
    from ai_edge_litert.interpreter import Interpreter
    it = Interpreter(model_path=f, num_threads=fils); it.allocate_tensors(); i, o = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    def g(x): it.set_tensor(i, x); it.invoke(); return it.get_tensor(o)[0].copy()
    return g


def bench(f, fils, n=10):
    t = time.time(); g = moteur(f, int(fils)); tl = time.time() - t; x = np.random.default_rng(0).standard_normal((1, 3, 224, 224)).astype(np.float32); t = time.time(); g(x); p = time.time() - t; ts = []
    for _ in range(int(n)): t = time.time(); g(x); ts.append(time.time() - t)
    st = {l.split(":")[0]: int(l.split()[1]) // 1024 for l in open("/proc/self/status") if l.startswith(("VmHWM", "RssAnon", "RssFile"))}
    print(json.dumps(dict(fichier=os.path.basename(f), fils=int(fils), Mo=round(os.path.getsize(f) / 1e6, 1), chargement_s=round(tl, 2), premiere_s=round(p, 2), s_photo=round(float(np.median(ts)), 3), **st)))


def bancs(d, fils="1,2,4", n=10):
    import platform
    print(platform.machine(), os.cpu_count(), [l for l in open("/proc/cpuinfo") if l.startswith(("model name", "Features"))][:1])
    for f in sorted(os.listdir(d)):
        if f.endswith((".onnx", ".tflite")) and "fp32" not in f:
            for k in fils.split(","): r = subprocess.run([sys.executable, __file__, "bench", f"{d}/{f}", k, str(n)], capture_output=True, text=True); print((r.stdout.strip().splitlines() or [r.stderr[-600:]])[-1], flush=True)


def get(u):
    from PIL import Image, ImageOps
    for k in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=30) as r: return ImageOps.exif_transpose(Image.open(io.BytesIO(r.read(40_000_000)))).convert("RGB")
        except Exception as e:
            if any(x in str(e) for x in ("404", "403", "410", "identify")): return None
            time.sleep(3 * (k + 1))


def fidelite(hub, liste, n):
    """Photos du lot de réglage (jamais du banc)."""
    import hashlib, torch
    from concurrent.futures import ThreadPoolExecutor
    L = sorted((m for m in json.load(gzip.open(liste, "rt")) if m["lot"] == "reglage"), key=lambda m: hashlib.md5(str(m["id"]).encode()).hexdigest())[:int(n)]
    m, pre = modele(hub); F = [f for f in sorted(os.listdir(OUT)) if f.endswith((".onnx", ".tflite")) and "fp32" not in f]; G = {f: moteur(f"{OUT}/{f}", os.cpu_count()) for f in F}; Z = collections.defaultdict(list); K = []; T = collections.Counter()
    with ThreadPoolExecutor(8) as ex:
        for x, im in zip(L, ex.map(lambda q: get(q["url"]), L)):
            if im is None: continue
            t = pre(im)[None]
            with torch.inference_mode(): Z["fp32"].append(m.encode_image(t, normalize=True)[0].numpy())
            for f, g in G.items(): s = time.time(); Z[f].append(g(t.numpy())); T[f] += time.time() - s
            K.append(dict(id=x["id"], name=x["name"]))
    A = np.stack(Z["fp32"]); print("photos", len(K))
    for f in F: c = (A * np.stack(Z[f])).sum(1); print(f"{f:20s} cosinus moyen {c.mean():.5f} min {c.min():.4f} | s/photo {T[f] / len(K):.3f}")
    np.savez_compressed(f"{OUT}/fidelite.npz", **{k.replace(".", "_"): np.stack(z).astype(np.float16) for k, z in Z.items()}); json.dump(K, gzip.open(f"{OUT}/fidelite.json.gz", "wt"))


if __name__ == "__main__": {"modeles": modeles, "tflite8": tflite8, "bench": bench, "bancs": bancs, "fidelite": fidelite}[sys.argv[1]](*sys.argv[2:])
