"""Renfort (branche renfort, essais seulement, rien pour l'appli) : grands modèles, quantification, modèles plus petits.
  renfort_modeles.py quant <hub> <n>            exporte la tour image en ONNX, quantifie (int8 dynamique), mesure taille, temps, mémoire, et relit n photos du banc
  renfort_modeles.py lire <hub> <tag> <lot> <i> <n> <minutes>   vecteurs d'un autre modèle : lot = banc | reglage | appris (au plus CAP photos par espèce)
  renfort_modeles.py textes <hub> <tag>         vecteurs des noms (« a photo of X »)
  renfort_modeles.py bench <fichier.onnx> <fils>  temps par photo et mémoire (appelé par quant)
Aucune photo n'est conservée : seuls les vecteurs le sont. Entrées : /tmp/in (liste.json.gz, textes.json, t_*.json.gz). Sorties : /tmp/out."""
import collections, gzip, hashlib, io, json, os, resource, subprocess, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
import numpy as np
IN, OUT = os.environ.get("WG_IN", "/tmp/in"), os.environ.get("WG_OUT", "/tmp/out"); os.makedirs(OUT, exist_ok=True)
UA = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"; CAP = int(os.environ.get("WG_CAP", "8"))
J = lambda f: json.load(gzip.open(f, "rt"))
h = lambda x: hashlib.md5(str(x).encode()).hexdigest()


def get(u):
    from PIL import Image, ImageOps
    for k in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=30) as r: return ImageOps.exif_transpose(Image.open(io.BytesIO(r.read(40_000_000)))).convert("RGB")
        except Exception as e:
            if any(x in str(e) for x in ("404", "403", "410", "identify")): return None
            time.sleep(4 * (k + 1))


def modele(hub):
    import open_clip, torch
    torch.set_num_threads(os.cpu_count())
    if hub.startswith("local:"): m, _, pre = open_clip.create_model_and_transforms(hub[6:]); tok = open_clip.get_tokenizer(hub[6:])   # essai du code sans téléchargement
    else: m, _, pre = open_clip.create_model_and_transforms(hub); tok = open_clip.get_tokenizer(hub)
    return m.eval(), pre, tok


def lot(nom):
    if nom == "appris":
        import glob
        L = sum((J(f) for f in sorted(glob.glob(f"{IN}/t_*.json.gz"))), []); k = collections.Counter(); o = []
        for m in sorted(L, key=lambda m: h(m["id"])):
            if k[m["name"]] < CAP: k[m["name"]] += 1; o.append(m)
        return o
    return [m for m in J(f"{IN}/liste.json.gz") if m["lot"] == nom]


def lire(hub, tag, nom, i, n, minutes):
    import torch
    L = lot(nom)[i::n]; m, pre, _ = modele(hub); X, K = [], []; end = time.time() + 60 * minutes; t0 = time.time(); tm = 0
    with ThreadPoolExecutor(8) as ex:
        for s in range(0, len(L), 32):
            if time.time() > end: print("temps écoulé à", s); break
            c = L[s:s + 32]; q = [(x, y) for x, y in zip(c, ex.map(lambda x: get(x["url"]), c)) if y is not None]
            if not q: continue
            t = time.time()
            with torch.inference_mode(): X += list(m.encode_image(torch.stack([pre(y) for _, y in q]), normalize=True).numpy().astype(np.float16))
            tm += time.time() - t; K += [dict(id=x["id"], name=x["name"]) for x, _ in q]
            if s % 640 == 0: print(s, len(L), "s/photo modèle", round(tm / len(K), 3), "total", round((time.time() - t0) / len(K), 3), flush=True)
    np.savez(f"{OUT}/{tag}_{nom}_{i}.npz", b=np.stack(X)); json.dump(K, gzip.open(f"{OUT}/{tag}_{nom}_{i}.json.gz", "wt")); print("lues", len(K), "sur", len(L), "s/photo modèle", round(tm / max(len(K), 1), 3))


def textes(hub, tag):
    import torch
    rows = json.load(open(f"{IN}/textes.json")); m, _, tok = modele(hub); Z = []
    with torch.inference_mode():
        for s in range(0, len(rows), 256): Z.append(m.encode_text(tok([f"a photo of {n}" for _, n, _ in rows[s:s + 256]]), normalize=True).numpy().astype(np.float16))
    np.savez(f"{OUT}/{tag}_textes.npz", z=np.concatenate(Z)); print("textes", len(rows))


def bench(f, fils, n=12):
    import onnxruntime as ort
    o = ort.SessionOptions(); o.intra_op_num_threads = int(fils); t = time.time(); s = ort.InferenceSession(f, o, providers=["CPUExecutionProvider"]); tl = time.time() - t
    x = np.random.default_rng(0).standard_normal((1, 3, 224, 224)).astype(np.float32); s.run(None, {"x": x}); ts = []
    for _ in range(n): t = time.time(); s.run(None, {"x": x}); ts.append(time.time() - t)
    print(json.dumps(dict(fichier=os.path.basename(f), fils=int(fils), Mo=round(os.path.getsize(f) / 1e6, 1), chargement_s=round(tl, 2), s_photo=round(float(np.median(ts)), 3), memoire_max_Mo=round(int([l for l in open("/proc/self/status") if l.startswith("VmHWM")][0].split()[1]) / 1024))))


def sim_int8(m, bits=8):
    """Poids des couches linéaires arrondis sur `bits` bits, par ligne (simulation d'un stockage quantifié, calcul en flottant)."""
    import torch
    q = 2 ** (bits - 1) - 1
    with torch.no_grad():
        for n_, p in m.named_parameters():
            if p.ndim >= 2 and p.numel() > 10000:
                w = p.reshape(p.shape[0], -1); s = w.abs().amax(1, keepdim=True).clamp_min(1e-12) / q; p.copy_((torch.round(w / s).clamp(-q, q) * s).reshape(p.shape))
    return m


def quant(hub, n):
    import copy, torch, onnx
    from onnxruntime.quantization import quantize_dynamic, QuantType
    import onnxruntime as ort
    m, pre, _ = modele(hub); R = {"hub": hub}
    class V(torch.nn.Module):
        def __init__(s, v): super().__init__(); s.v = v
        def forward(s, x): return torch.nn.functional.normalize(s.v(x), dim=-1)
    v = V(m.visual).eval(); R["parametres_image_M"] = round(sum(p.numel() for p in v.parameters()) / 1e6, 1); print(R, flush=True)
    f32, f8 = f"{OUT}/img_fp32.onnx", f"{OUT}/img_int8.onnx"; x = torch.randn(1, 3, 224, 224)
    torch.onnx.export(v, (x,), f32, input_names=["x"], output_names=["z"], dynamic_axes={"x": {0: "n"}, "z": {0: "n"}}, opset_version=17, dynamo=False)
    R["ops"] = dict(collections.Counter(nd.op_type for nd in onnx.load(f32, load_external_data=False).graph.node).most_common(12)); print(R["ops"], flush=True)
    quantize_dynamic(f32, f8, weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul", "Gemm"])
    R["ops_int8"] = dict(collections.Counter(nd.op_type for nd in onnx.load(f8, load_external_data=False).graph.node).most_common(12)); print(R["ops_int8"], flush=True)
    R["bench"] = []
    for f in (f32, f8):
        for fils in (1, 4):
            try: R["bench"].append(json.loads(subprocess.run([sys.executable, __file__, "bench", f, str(fils)], capture_output=True, text=True, timeout=1500).stdout.strip().splitlines()[-1])); print(R["bench"][-1], flush=True)
            except Exception as e: print("bench", f, fils, repr(e)[:200])
    json.dump(R, open(f"{OUT}/quant.json", "w"), indent=1)
    # relecture de photos du banc : référence fp32 (PyTorch), poids fp16, poids int8 simulés par ligne, poids 4 bits simulés, fichier int8 dynamique réel (ONNX Runtime)
    L = [x for x in J(f"{IN}/liste.json.gz") if x["lot"] == "banc"]; L = sorted(L, key=lambda x: h(x["id"]))[:int(n)]
    v16 = copy.deepcopy(v).half().float(); v8 = sim_int8(copy.deepcopy(v)); v4 = sim_int8(copy.deepcopy(v), 4)
    o = ort.SessionOptions(); o.intra_op_num_threads = os.cpu_count(); s8 = ort.InferenceSession(f8, o, providers=["CPUExecutionProvider"])
    Z = collections.defaultdict(list); K = []; end = time.time() + 60 * float(os.environ.get("WG_MIN", "100")); T = collections.Counter()
    with ThreadPoolExecutor(8) as ex:
        for s in range(0, len(L), 16):
            if time.time() > end: print("temps écoulé à", s); break
            c = L[s:s + 16]; q = [(a, b) for a, b in zip(c, ex.map(lambda a: get(a["url"]), c)) if b is not None]
            if not q: continue
            xb = torch.stack([pre(b) for _, b in q])
            with torch.inference_mode():
                for k, mod in (("fp32", v), ("fp16", v16), ("int8_sim", v8), ("int4_sim", v4)): t = time.time(); Z[k] += list(mod(xb).numpy().astype(np.float16)); T[k] += time.time() - t
            t = time.time(); Z["int8_ort"] += list(s8.run(None, {"x": xb.numpy()})[0].astype(np.float16)); T["int8_ort"] += time.time() - t
            K += [dict(id=a["id"], name=a["name"]) for a, _ in q]
            if s % 160 == 0: print(s, len(L), {k: round(t / len(K), 3) for k, t in T.items()}, flush=True)
    if not K: print("aucune photo lue"); return
    np.savez(f"{OUT}/quant_vec.npz", **{k: np.stack(z) for k, z in Z.items()}); json.dump(K, gzip.open(f"{OUT}/quant_vec.json.gz", "wt"))
    R["s_photo_lot"] = {k: round(t / max(len(K), 1), 3) for k, t in T.items()}; R["photos"] = len(K)
    A = np.stack(Z["fp32"]).astype(np.float32); R["cosinus_moyen"] = {k: round(float((A * np.stack(z).astype(np.float32)).sum(1).mean()), 5) for k, z in Z.items()}
    json.dump(R, open(f"{OUT}/quant.json", "w"), indent=1); print(json.dumps(R, indent=1))
    for f in (f32, f8): os.remove(f)


def planches(f, par=30, cote=288):
    """Planches de photos (erreurs à examiner) : légende = vraie espèce / réponse."""
    from PIL import Image, ImageDraw
    L = json.load(open(f))
    with ThreadPoolExecutor(8) as ex: ims = list(ex.map(lambda x: get(x["url"]), L))
    for p in range(0, len(L), par):
        S = Image.new("RGB", (6 * cote, 5 * (cote + 34)), "white"); d = ImageDraw.Draw(S)
        for j, (x, im) in enumerate(zip(L[p:p + par], ims[p:p + par])):
            X0, Y0 = (j % 6) * cote, (j // 6) * (cote + 34)
            if im is not None: im.thumbnail((cote - 4, cote - 4)); S.paste(im, (X0 + 2, Y0 + 2))
            d.text((X0 + 3, Y0 + cote), f"{p + j} V: {x['vrai']}"[:46], fill="black"); d.text((X0 + 3, Y0 + cote + 12), f"R: {x['rep']}"[:46], fill=(170, 0, 0)); d.text((X0 + 3, Y0 + cote + 23), x.get("note", "")[:46], fill=(0, 0, 150))
        S.save(f"{OUT}/planche_{p // par}.jpg", quality=80)
    print("planches", (len(L) + par - 1) // par)


if __name__ == "__main__":
    a = sys.argv[1:]
    if a[0] == "quant": quant(a[1], a[2])
    elif a[0] == "lire": lire(a[1], a[2], a[3], int(a[4]), int(a[5]), float(a[6]))
    elif a[0] == "textes": textes(a[1], a[2])
    elif a[0] == "bench": bench(a[1], a[2])
    elif a[0] == "planches": planches(a[1])
