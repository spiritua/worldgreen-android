"""Photos inexploitables : quelle netteté et quelle lumière font échouer le modèle ? 2 400 photos du calage, telles quelles puis floutées, assombries, surexposées.
Mesures faites sur l'image que lit le modèle (320 x 320) : variance du laplacien du gris, luminance moyenne. Aucune photo gardée."""
import glob, gzip, io, json, sys
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image, ImageFilter
import features as F
from common import W, pre_iris
from prof import get
from ai_edge_litert.interpreter import Interpreter
L = [m for f in sorted(glob.glob("/tmp/vieux/fl_*.json.gz")) for m in json.load(gzip.open(f, "rt")) if F.h("cal" + m["by"]) % 2 == 0 and m["lot"] != "sans"]; L = sorted(L, key=lambda m: F.h("q%s" % m["id"]))[:2400]
it = Interpreter(model_path=f"{W}/backbone.tflite", num_threads=4); it.allocate_tensors(); a, b = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
def mes(x):
    """Netteté sur l'image réduite de moitié (moyenne de 2 x 2) : les blocs du JPEG n'y passent plus pour des détails."""
    g = x[0] @ np.array([.299, .587, .114], np.float32); h = (g[::2, ::2] + g[1::2, ::2] + g[::2, 1::2] + g[1::2, 1::2]) / 4; l = 4 * h[1:-1, 1:-1] - h[:-2, 1:-1] - h[2:, 1:-1] - h[1:-1, :-2] - h[1:-1, 2:]
    return float(l.var()), float(g.mean())
def jpg(im):
    for q in (80, 90): b_ = io.BytesIO(); im.save(b_, "JPEG", quality=q); im = Image.open(io.BytesIO(b_.getvalue())).convert("RGB")
    return im
def lum(im, k): return im.point(lambda v: min(255, int(v * k)))
VAR = ["origine", "flou1", "flou2", "flou3", "flou4", "flou6", "flou8", "sombre0.3", "sombre0.12", "sombre0.05", "clair3", "clair8"]
def var(im):
    s = min(im.size) / 320; return [im] + [im.filter(ImageFilter.GaussianBlur(r * s)) for r in (1, 2, 3, 4, 6, 8)] + [lum(im, k) for k in (.3, .12, .05, 3, 8)]
X, Q, K = [], [], []
with ThreadPoolExecutor(8) as ex:
    for s in range(0, len(L), 48):
        for m, im in zip(L[s:s + 48], ex.map(lambda m: get(m["url"]), L[s:s + 48])):
            if im is None: continue
            v = [pre_iris(jpg(x)) for x in var(im)]; f = []
            for x in v: it.set_tensor(a, x); it.invoke(); f.append(it.get_tensor(b)[0].astype(np.float16))
            X.append(np.stack(f)); Q.append([mes(x) for x in v]); K.append(dict(id=m["id"], name=m["name"], connu=m["connu"], by=m["by"]))
        if s % 480 == 0: print(s, flush=True)
np.savez_compressed("/tmp/r/qualite.npz", f=np.stack(X), q=np.array(Q)); json.dump(dict(var=VAR, m=K), open("/tmp/r/qualite.json", "w"))
