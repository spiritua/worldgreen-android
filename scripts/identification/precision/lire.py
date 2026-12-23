"""Vecteurs de la tour image embarquée (fichier publié, LiteRT) sur les lots de calage et le banc neuf de la branche camera-ml.
  lire.py <i> <n> <minutes>     lots : lecture.json.gz (identifiant, adresse, lot) ; reprend ce qui est déjà lu dans /tmp/vieux
Même préparation que l'appli : carré central, réduction bicubique à 224 px, puis normalisation. Aucune photo n'est gardée."""
import glob, gzip, json, os, sys, time
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image
from exporter import get
MOY, ECT = np.array([0.48145466, 0.4578275, 0.40821073], np.float32), np.array([0.26862954, 0.26130258, 0.27577711], np.float32)


def prepare(im):
    w, h = im.size; s = min(w, h); l, t = (w - s) // 2, (h - s) // 2
    x = np.asarray(im.crop((l, t, l + s, t + s)).resize((224, 224), Image.BICUBIC), np.float32) / 255
    return ((x - MOY) / ECT).transpose(2, 0, 1)[None]


if __name__ == "__main__":
    from ai_edge_litert.interpreter import Interpreter
    i, n, minutes = int(sys.argv[1]), int(sys.argv[2]), float(sys.argv[3]); O = os.environ.get("WG_OUT", "/tmp/out"); os.makedirs(O, exist_ok=True)
    deja = {k for f in glob.glob("/tmp/vieux/v_*.npz") for k in np.load(f)["id"]}
    L = [m for m in json.load(gzip.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "lecture.json.gz"), "rt"))[i::n] if m["id"] not in deja]
    it = Interpreter(model_path=os.environ["WG_TOUR"], num_threads=os.cpu_count()); it.allocate_tensors(); a, b = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    X, K = [], []; t0 = time.time(); tm = 0
    def lu(m):
        im = get(m["url"]); return None if im is None else prepare(im)
    with ThreadPoolExecutor(8) as ex:
        for s in range(0, len(L), 64):
            if time.time() - t0 > 60 * minutes: print("temps écoulé à", s); break
            for m, x in zip(L[s:s + 64], ex.map(lu, L[s:s + 64])):
                if x is None: continue
                t = time.time(); it.set_tensor(a, x); it.invoke(); X.append(it.get_tensor(b)[0].astype(np.float16)); K.append(m["id"]); tm += time.time() - t
            if s % 640 == 0: print(s, len(L), "s/photo", round(tm / max(len(K), 1), 3), "total", round(time.time() - t0), flush=True)
    np.savez(f"{O}/v_{int(time.time())}_{i}.npz", id=np.array(K), b=np.stack(X)); print("lues", len(K), "sur", len(L))
