"""Lit les photos retenues dans une liste : vecteurs et empreintes seulement. Aucune image n'est enregistrée sur le disque (mémoire vive, puis oubli).
  lire.py <liste.json.gz> <i> <n> <dossier> <minutes>      reprenable : ce qui est déjà dans lu_<i> est sauté"""
import collections, gzip, io, json, os, re, sys, threading, time, urllib.parse, urllib.request, zipfile
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import torch, open_clip, cv2
from ai_edge_litert.interpreter import Interpreter
from common import W, UA, load, pre_iris
F, I, N, D, MIN = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4], int(sys.argv[5]); os.makedirs(D, exist_ok=True)
base = os.path.join(D, "lu_" + os.path.basename(F).split(".")[0] + f"_{I}"); L = json.load(gzip.open(F, "rt"))
TYPES = ["a photo of a living plant with green leaves", "a close-up photo of a flower", "a photo of fresh fruit", "a photo of nuts or seeds", "a photo of raw roots or tubers", "a photo of chopped green leaves", "a photo of a tree trunk or bark", "a photo of a whole tree",
         "a photo of a cooked dish on a plate", "a photo of a bowl of soup or stew", "a pressed herbarium specimen on paper", "a botanical drawing or illustration", "a map", "a chart or diagram", "a photo of a person", "a photo of a market with people", "a photo of powder or flour", "a photo of dried bark or sticks", "a packaged product with a label", "a photo of an animal or insect", "a photo of a building or a landscape", "a microscope image", "a wooden object or timber"]
GAP = {"upload.wikimedia.org": .35, "thumb.wikimedia.org": .35, "live.staticflickr.com": .4, "inaturalist-open-data.s3.amazonaws.com": .05, "floraoftheworld.org": 2, "korupplants.myspecies.info": 2, "annonaceae.myspecies.info": 2, "www.ebi.ac.uk": 1.5}
last, locks, bad = collections.defaultdict(float), collections.defaultdict(threading.Lock), collections.Counter(); END = time.time() + 60 * MIN; ZIP = {}


def brut(u):
    h = u.split("/")[2]
    for k in range(3):
        with locks[h]:
            w = last[h] + GAP.get(h, 1.5) - time.time()
            if w > 0: time.sleep(w)
            last[h] = time.time()
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=60) as r: return r.read(60_000_000)
        except urllib.error.HTTPError as e:
            bad[f"{h} {e.code}"] += 1
            if e.code in (401, 403, 404, 410): return None   # refus : on n'insiste pas
            time.sleep(min(90, int(e.headers.get("Retry-After") or 0) or 15 * (k + 1)))
        except Exception as e: bad[f"{h} {type(e).__name__}"] += 1; time.sleep(4 * (k + 1))


def image(x):
    if time.time() > END: return "tard"
    try:
        if x["src"] == "pmc":
            p, g = x["id"].split("/", 1)
            with locks["zip" + p]:
                if p not in ZIP: d = brut(f"https://www.ebi.ac.uk/europepmc/webservices/rest/{p}/supplementaryFiles?includeInlineImage=true"); ZIP[p] = zipfile.ZipFile(io.BytesIO(d)) if d else None
            z = ZIP[p]; g = re.sub(r"\.(jpe?g|png|gif|tiff?)$", "", g, flags=re.I)
            c = [n for n in (z.namelist() if z else []) if os.path.basename(n).rsplit(".", 1)[0] == g and re.search(r"\.(jpe?g|png|tiff?)$", n, re.I)]
            d = z.read(sorted(c, key=lambda n: -z.getinfo(n).file_size)[0]) if c else None
        else: d = brut(x["url"])
        if not d: return None
        im = load(d); taille = im.size; im.thumbnail((1400, 1400)); return im, taille
    except Exception as e: bad["lecture " + type(e).__name__] += 1; return None


def hachages(im):
    g = np.asarray(im.convert("L").resize((9, 8), Image.LANCZOS), np.int16); dh = np.packbits(g[:, 1:] > g[:, :-1]).tobytes().hex()
    c = cv2.dct(np.asarray(im.convert("L").resize((32, 32), Image.LANCZOS), np.float32))[:8, :8].flatten(); return dh, np.packbits(c > np.median(c[1:])).tobytes().hex()


it = Interpreter(model_path=os.path.join(W, "backbone.tflite"), num_threads=4); it.allocate_tensors(); a, b = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
def iris(v): it.set_tensor(a, v); it.invoke(); return it.get_tensor(b)[0].astype(np.float16)
torch.set_num_threads(os.cpu_count())
bio, _, prb = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip-2"); bio.eval()
cl, _, prc = open_clip.create_model_and_transforms("ViT-B-32", pretrained="laion2b_s34b_b79k"); cl.eval()
with torch.inference_mode(): T = cl.encode_text(open_clip.get_tokenizer("ViT-B-32")(TYPES), normalize=True)
visage = cv2.CascadeClassifier(cv2.data.haarcascades + "haarcascade_frontalface_default.xml")
X, B, M, fail = [], [], [], []
if os.path.exists(base + ".npz"): d = np.load(base + ".npz"); X, B = list(d["iris"]), list(d["bio"]); M = json.load(gzip.open(base + ".json.gz", "rt")); fail = json.load(open(base + ".echecs.json"))
vu = {m["k"] for m in M} | set(fail); todo = [x for x in L[I::N] if x["k"] not in vu]; print("à lire", len(todo), flush=True)
with ThreadPoolExecutor(8) as ex:
    for s in range(0, len(todo), 16):
        if time.time() > END: break
        c = todo[s:s + 16]; ims = list(ex.map(image, c)); fail += [x["k"] for x, y in zip(c, ims) if y is None]; q = [(x, *y) for x, y in zip(c, ims) if isinstance(y, tuple)]
        if not q: continue
        with torch.inference_mode():
            z = bio.encode_image(torch.stack([prb(y) for _, y, _ in q]), normalize=True).numpy().astype(np.float16); t = (100 * cl.encode_image(torch.stack([prc(y) for _, y, _ in q]), normalize=True) @ T.T).softmax(-1).numpy()
        for (x, y, taille), zz, tt in zip(q, z, t):
            w, h = y.size; k = y.crop((int(w * .12), int(h * .12), int(w * .88), int(h * .88))); X.append(np.stack([iris(pre_iris(v)) for v in (y, y.transpose(0), k, k.transpose(0))])); B.append(zz)
            dh, ph = hachages(y); g = np.asarray(y.convert("L")); f = visage.detectMultiScale(g, 1.1, 6, minSize=(max(40, min(w, h) // 12),) * 2)
            M.append(dict(x, dh=dh, ph=ph, taille=taille, visages=len(f), types={str(j): round(float(tt[j]), 3) for j in np.argsort(-tt)[:4]}))
        ZIP = {k: v for k, v in list(ZIP.items())[-20:]}
        if s % 320 == 0: print(s, len(todo), dict(bad), flush=True)
if M:
    np.savez_compressed(base + ".npz", iris=np.stack(X), bio=np.stack(B))
    with gzip.open(base + ".json.gz", "wt") as f: json.dump(M, f, ensure_ascii=False)
json.dump(fail, open(base + ".echecs.json", "w")); print("lues", len(M), "échecs", len(fail), "sur", len(L[I::N]), dict(bad))
