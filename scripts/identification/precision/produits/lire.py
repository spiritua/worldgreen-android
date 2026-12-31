"""Fruits et légumes : vecteurs de la tour embarquée. Aucune photo gardée.
  lire.py <i> <n> <minutes>     photos de lecture.json.gz ; Commons : trois téléchargements à la fois
  lire.py textes                vecteurs des noms de produits (plusieurs formulations)"""
import collections, gzip, json, os, sys, time
from concurrent.futures import ThreadPoolExecutor
import numpy as np
ICI = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(ICI, "..")); O = os.environ.get("WG_OUT", "/tmp/out"); os.makedirs(O, exist_ok=True)
if sys.argv[1] == "textes":
    import open_clip, torch
    m, _, _ = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip-2"); m.eval(); tok = open_clip.get_tokenizer("hf-hub:imageomics/bioclip-2"); R = [l.rstrip("\n").split("\t") for l in open(os.path.join(ICI, "..", "..", "produce.tsv")) if not l.startswith("#")]; F_ = ("a photo of {e}", "a photo of {e} at a market", "a photo of {s} fruit or root, {e}", "a photo of raw {e}"); Z = []
    with torch.inference_mode():
        for r in R: Z.append(m.encode_text(tok([f.format(e=r[2].lower(), s=r[3] or r[2]) for f in F_]), normalize=True).numpy())
    np.savez(f"{O}/produits_textes.npz", cles=np.array([r[0] for r in R]), z=np.stack(Z).astype(np.float16)); print(len(R)); sys.exit()
from ai_edge_litert.interpreter import Interpreter
from exporter import get
from lire import prepare
i, n, minutes = int(sys.argv[1]), int(sys.argv[2]), float(sys.argv[3]); L = json.load(gzip.open(f"{ICI}/lecture.json.gz", "rt")); ix = list(range(len(L)))[i::n]; ix.sort(key=lambda j: L[j]["lot"] == "base"); it = Interpreter(model_path=os.environ["WG_TOUR"], num_threads=os.cpu_count()); it.allocate_tensors(); a, b = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
def lu(j):
    if L[j]["src"] == "commons": time.sleep(.25)
    im = get(L[j]["url"]); return None if im is None else prepare(im)
X, K, t0 = [], [], time.time()
with ThreadPoolExecutor(3) as ex:
    for s in range(0, len(ix), 48):
        if time.time() - t0 > 60 * minutes: print("temps écoulé à", s); break
        for j, x in zip(ix[s:s + 48], ex.map(lu, ix[s:s + 48])):
            if x is not None: it.set_tensor(a, x); it.invoke(); X.append(it.get_tensor(b)[0].astype(np.float16)); K.append(j)
        if s % 480 == 0: print(s, len(ix), len(K), round(time.time() - t0), "s", flush=True)
np.savez(f"{O}/pv_{i}.npz", j=np.array(K), b=np.stack(X)); print("lues", len(K), "sur", len(ix), collections.Counter(L[j]["k"] for j in ix if j not in set(K)).most_common(8))
