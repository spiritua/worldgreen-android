"""Étape A : BioCLIP 2 (« professeur ») mesuré sur des photos publiées après la collecte de TreeOfLife-200M (GBIF : 1er mai 2024 ; EOL : août 2024).
  prof.py liste            banc (oct.-déc. 2026, déjà constitué), réglage (2025 - sept. 2026, autres auteurs), 22 plantes africaines et espèces v2 récentes
  prof.py lire <i> <n>     tranche i sur n : vecteurs BioCLIP 2 (768) et tronc Iris (plusieurs cadrages, autres photos de la même observation)
  prof.py textes           vecteurs des noms (nom accepté, synonymes, étiquette d'Iris)
  prof.py vitesse          temps par photo
Aucune photo n'est conservée : seuls les vecteurs et les références (identifiant, licence, auteur) le sont."""
import collections, gzip, json, os, random, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image
import common, features as F
from common import W, UA, Names, inat, load, pre_iris, db
from v2 import PLANTS, FREE, NC
D = os.environ.get("WG_PROF", "/tmp/prof"); os.makedirs(D, exist_ok=True)
M = os.environ.get("WG_MODELE", "/tmp/modele")   # branche camera-ml-v2-modele-essai
J = lambda f: json.load(gzip.open(f, "rt"))
OKL = FREE | NC; RECENT = "2024-09-01"


def obs_info(o):
    g = (o.get("geojson") or {}).get("coordinates") or [None, None]
    ph = [dict(id=p["id"], lic=p.get("license_code"), url=common.inat_url(p["id"], p["url"].rsplit(".", 1)[-1].split("?")[0])) for p in o.get("photos") or []]
    return dict(lat=g[1], lon=g[0], flou=bool(o.get("obscured")), prec=o.get("positional_accuracy"), captive=o.get("captive"), autres=[p for p in ph if p["lic"] in OKL])


def liste():
    names = Names(); C = json.load(open(f"{M}/classes.json")); L = []
    train_ids, train_by, seen_by = set(), collections.defaultdict(set), set()
    for l in gzip.open(f"{M}/attributions.tsv.gz", "rt"):
        n, s, i, lic, by = l.rstrip("\n").split("\t")
        if s == "inat": train_ids.add(i); train_by[n].add(by); seen_by.add(by)
    for f in ("plants", "old", "old2"):
        for m in J(f"{W}/meta_{f}.json.gz"):
            if m["src"] == "inat": seen_by.add(m["by"])
    inl = J("/tmp/v2/liste_inat.json.gz"); banc = J("/tmp/v2/liste_banc.json.gz")
    seen_by |= {m["by"] for m in inl} | {m["by"] for m in banc}
    for m in json.load(open(f"{W}/test.json")): seen_by.add(m["by"])
    for m in banc: L.append(dict(m, lot="banc", g=m["q"]))
    # espèces v2 : photos récentes, jamais apprises, d'auteurs absents de l'apprentissage de l'espèce
    k, ka = collections.Counter(), collections.Counter()
    for m in sorted(inl, key=lambda m: F.h(m["id"])):
        if m["date"] < RECENT or str(m["id"]) in train_ids or m["by"] in train_by[m["name"]] or m["lic"] not in OKL or m["name"] not in C["new"]: continue
        a = m["name"] in PLANTS
        if k[m["name"]] >= (60 if a else 5) or ka[m["name"], m["by"]] >= (5 if a else 2): continue
        k[m["name"]] += 1; ka[m["name"], m["by"]] += 1; L.append(dict(m, lot="v2", g="afr22" if a else "v2"))
    # lot de réglage : jamais le banc
    from evaluate import AFRICA, COMMON
    acc = sorted({a for a in C["accepted"] if a}); tir = {m["name"] for m in banc if m["q"] == "tirage"}; r = random.Random(99)
    pool = [a for a in acc if a not in tir]; r.shuffle(pool); nv = [n for n in C["new"] if n not in PLANTS]; r.shuffle(nv)
    for g, lst in (("afrique", AFRICA.split(";")), ("courantes", COMMON.split(";")), ("tirage", pool[:110]), ("ajoutees", nv[:90])):
        for n in lst:
            n = n.strip(); sp = names.accepted(n); kb = collections.Counter(); c = 0
            if not sp: continue
            try: R = inat("observations", taxon_name=n, photo_license="cc0,cc-by,cc-by-sa,cc-by-nc,cc-by-nc-sa", photos="true", quality_grade="research,casual", identifications="most_agree", per_page=200, created_d1="2025-01-01", created_d2="2026-09-30", order_by="random")["results"]
            except Exception as e: print(n, repr(e)[:70]); continue
            for o in R:
                who = o["user"].get("login") or "?"; t = o.get("taxon") or {}; ph = (o.get("photos") or [{}])[0]
                if who in seen_by or kb[who] >= 2 or c >= 12 or names.accepted(" ".join(t.get("name", "").split()[:2])) != sp or ph.get("license_code") not in OKL: continue
                kb[who] += 1; c += 1
                L.append(dict(name=sp, url=common.inat_url(ph["id"], ph["url"].rsplit(".", 1)[-1].split("?")[0]), src="inat", id=ph["id"], lic=ph["license_code"], by=who, obs=o["id"], date=o["created_at"][:10], lot="reglage", g=g, **obs_info(o)))
    todo = sorted({m["obs"] for m in L if "lat" not in m}); info = {}
    for i in range(0, len(todo), 100):
        try:
            for o in inat("observations", id=",".join(map(str, todo[i:i + 100])), per_page=200)["results"]: info[o["id"]] = obs_info(o)
        except Exception as e: print("obs", repr(e)[:80])
    for m in L:
        if "lat" not in m: m.update(info.get(m["obs"], dict(lat=None, lon=None, autres=[])))
        m["autres"] = [p for p in m["autres"] if p["id"] != m["id"]][:3]
    json.dump(L, gzip.open(f"{D}/liste.json.gz", "wt")); print(collections.Counter((m["lot"], m["g"]) for m in L), "avec position", sum(m["lat"] is not None for m in L), "avec d'autres photos", sum(bool(m["autres"]) for m in L))


def carre(im, k): s = min(im.size); w, h = im.size; return im.crop((0, 0, s, s) if k == 0 else (w - s, h - s, w, h))
def zoom(im, z): w, h = im.size; s = int(min(w, h) * z); l, t = (w - s) // 2, (h - s) // 2; return im.crop((l, t, l + s, t + s))
def bande(im): s = max(im.size); o = Image.new("RGB", (s, s), (128, 128, 128)); o.paste(im, ((s - im.width) // 2, (s - im.height) // 2)); return o
VUES = ["centre", "miroir", "zoom76", "zoom50", "bord1", "bord2", "entiere"]
def vues(im): return [pre_iris(v) for v in (im, im.transpose(0), zoom(im, .76), zoom(im, .5), carre(im, 0), carre(im, 1), bande(im))]


def bioclip():
    import open_clip, torch
    torch.set_num_threads(os.cpu_count()); m, _, pre = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip-2"); return m.eval(), pre, open_clip.get_tokenizer("hf-hub:imageomics/bioclip-2")


def get(u):
    for k in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=30) as r: return load(r.read(40_000_000))
        except Exception as e:
            if any(x in str(e) for x in ("404", "403", "410", "identify")): return None
            time.sleep(4 * (k + 1))


def lire(i, n):
    import torch
    from ai_edge_litert.interpreter import Interpreter
    L = J(f"{D}/liste.json.gz")[i::n]; it = Interpreter(model_path=f"{W}/backbone.tflite", num_threads=4); it.allocate_tensors(); a, b = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    def iris(x): it.set_tensor(a, x); it.invoke(); return it.get_tensor(b)[0].astype(np.float16)
    m, pre, _ = bioclip(); B, I, A, K = [], [], [], []; t0 = time.time(); tb = 0
    with ThreadPoolExecutor(8) as ex:
        for s in range(0, len(L), 16):
            c = L[s:s + 16]; ims = list(ex.map(lambda x: get(x["url"]), c)); q = [(x, y) for x, y in zip(c, ims) if y is not None]
            if not q: continue
            t = time.time()
            with torch.inference_mode(): z = m.encode_image(torch.stack([pre(y) for _, y in q]), normalize=True).numpy()
            tb += time.time() - t
            aut = list(ex.map(lambda p: get(p["url"]), [p for x, _ in q for p in x["autres"]])); j = 0
            for (x, y), v in zip(q, z):
                o = np.zeros((3, 960), np.float16); x["n_autres"] = 0
                for p in x["autres"]:
                    if aut[j] is not None: o[x["n_autres"]] = iris(pre_iris(aut[j])); x["n_autres"] += 1
                    j += 1
                B.append(v.astype(np.float16)); I.append(np.stack([iris(w) for w in vues(y)])); A.append(o); K.append(x)
            if s % 160 == 0: print(s, len(L), "s/photo BioCLIP", round(tb / len(K), 2), "total", round((time.time() - t0) / len(K), 2), flush=True)
    np.savez_compressed(f"{D}/lu_{i}.npz", b=np.stack(B), i=np.stack(I), a=np.stack(A)); json.dump(K, gzip.open(f"{D}/lu_{i}.json.gz", "wt")); print("lues", len(K), "sur", len(L))


def liste_t(cap=30):
    """Photos d'apprentissage du modèle « essai » (mêmes identifiants), au plus cap par espèce, licences libres d'abord."""
    ids = collections.defaultdict(set)
    for l in gzip.open(f"{M}/attributions.tsv.gz", "rt"): n, s, i, *_ = l.split("\t"); ids[n].add(i)
    L, k, seen = [], collections.Counter(), set(); P = sum((J(f"{W}/meta_{f}.json.gz") for f in ("plants", "old", "old2")), []) + sum((J(f"/tmp/v2/vmeta_{f}.json.gz") for f in ("inat", "gbif", "commons")), [])
    from v2 import PRODUCE
    for m in sorted(P, key=lambda m: (m["lic"] not in FREE, F.h(m["id"]))):
        if m["name"] in PRODUCE or str(m["id"]) not in ids[m["name"]] or m["id"] in seen or k[m["name"]] >= (100 if m["name"] in PLANTS else cap): continue
        seen.add(m["id"]); k[m["name"]] += 1; L.append({x: m.get(x) for x in ("name", "url", "src", "id", "lic", "by")})
    L.sort(key=lambda m: F.h(m["id"])); json.dump(L, gzip.open(f"{D}/liste_t.json.gz", "wt")); print(len(L), len(k), collections.Counter(m["lic"] for m in L))


def lire_t(i, n, minutes):
    """Lot reprenable : vecteurs du professeur pour les photos d'apprentissage."""
    import torch
    L = J(f"{D}/liste_t.json.gz")[i::n]; f = f"{D}/t_{i}.npz"; end = time.time() + 60 * minutes
    X, K, vus = (list(np.load(f)["b"]), J(f.replace(".npz", ".json.gz")), set(json.load(open(f + ".vus")))) if os.path.exists(f) else ([], [], set())
    m, pre, _ = bioclip(); todo = [x for x in L if str(x["id"]) not in vus]; t0 = time.time()
    with ThreadPoolExecutor(6) as ex:
        for s in range(0, len(todo), 32):
            if time.time() > end: break
            c = todo[s:s + 32]; q = [(x, y) for x, y in zip(c, ex.map(lambda x: get(x["url"]), c)) if y is not None]; vus |= {str(x["id"]) for x in c}
            if q:
                with torch.inference_mode(): X += list(m.encode_image(torch.stack([pre(y) for _, y in q]), normalize=True).numpy().astype(np.float16))
                K += [x for x, _ in q]
            if s % 640 == 0: print(s, len(todo), round((time.time() - t0) / (s + 32), 2), "s/photo", flush=True)
    np.savez(f, b=np.stack(X)); json.dump(K, gzip.open(f.replace(".npz", ".json.gz"), "wt")); json.dump(sorted(vus), open(f + ".vus", "w")); print("lues", len(K), "vues", len(vus), "sur", len(L))


def textes():
    import torch
    C = json.load(open(f"{M}/classes.json")); c = db("catalogue", "catalogue"); m, _, tok = bioclip(); rows = []
    pairs = {}
    for n, a in list(zip(C["iris"], C["accepted"])) + [(n, n) for n in C["new"]]:
        if a: pairs.setdefault(a, []).append(n)
    for a, ns in pairs.items():
        r = c.execute("SELECT s.synonyms, f.name FROM species s JOIN family f ON f.id = s.family_id WHERE s.name = ?", (a,)).fetchone() or ("", "")
        for n in dict.fromkeys([a] + ns + (r[0] or "").split("|")[:5]):
            if n: rows.append((a, n, r[1]))
    T = [lambda n, f: f"a photo of {n}.", lambda n, f: n, lambda n, f: f"a photo of Plantae Tracheophyta {f} {n}."]; Z = []
    with torch.inference_mode():
        for t in T:
            Z.append(np.concatenate([m.encode_text(tok([t(n, f) for _, n, f in rows[s:s + 64]]), normalize=True).numpy() for s in range(0, len(rows), 64)]).astype(np.float16)); print(len(rows), flush=True)
    np.savez_compressed(f"{D}/textes.npz", z=np.stack(Z)); json.dump(rows, open(f"{D}/textes.json", "w"), ensure_ascii=False)


def vitesse():
    import torch
    print(open("/proc/cpuinfo").read().split("model name")[1].split("\n")[0], os.cpu_count()); m, _, _ = bioclip(); v = m.visual; x = torch.randn(8, 3, 224, 224)
    print("paramètres image (M)", sum(p.numel() for p in v.parameters()) / 1e6)
    def chrono(tag, f, k=3):
        f(); t = time.time()
        for _ in range(k): f()
        print(tag, "s/photo", round((time.time() - t) / k / 8, 3), flush=True)
    with torch.inference_mode():
        ref = v(x); chrono("torch fp32", lambda: v(x))
        with torch.autocast("cpu", torch.bfloat16): chrono("torch bf16", lambda: v(x))
    try:
        import openvino as ov
        o = ov.convert_model(v, example_input=x); c = ov.Core().compile_model(o, "CPU", {"PERFORMANCE_HINT": "THROUGHPUT"}); r = torch.tensor(c(x.numpy())[0]); print("écart openvino", float(torch.cosine_similarity(r, ref).min())); chrono("openvino", lambda: c(x.numpy()))
    except Exception as e: print("openvino", repr(e)[:300])
    # élève : coût d'un pas d'apprentissage de MobileNetV4-Conv-Medium
    import timm
    for nm in ("mobilenetv4_conv_medium.e500_r256_in1k", "mobilenetv4_conv_small.e2400_r224_in1k"):
        s = timm.create_model(nm, pretrained=False, num_classes=0).train(); p = torch.nn.Linear(s.num_features if s(torch.randn(2, 3, 224, 224)).shape[1] == s.num_features else s(torch.randn(2, 3, 224, 224)).shape[1], 768); y = torch.randn(32, 3, 224, 224)
        opt = torch.optim.AdamW(list(s.parameters()) + list(p.parameters()), 1e-3); t = time.time()
        for _ in range(6): loss = p(s(y)).pow(2).mean(); opt.zero_grad(); loss.backward(); opt.step()
        print(nm, "M paramètres", round(sum(q.numel() for q in s.parameters()) / 1e6, 1), "apprentissage : photos/s", round(192 / (time.time() - t), 1), flush=True)


if __name__ == "__main__":
    c, a = sys.argv[1], [int(x) for x in sys.argv[2:]]; {"liste": liste, "textes": textes, "vitesse": vitesse, "lire": lire, "liste_t": liste_t, "lire_t": lire_t}[c](*a)
