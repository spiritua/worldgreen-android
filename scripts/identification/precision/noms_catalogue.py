"""Vecteurs BioCLIP 2 des noms de TOUTES les espèces du catalogue (WCVP), 8 bits par valeur (vecteurs unitaires, une échelle par ligne).
  noms_catalogue.py <a|c> <i> <n>    a : « a photo of Genre espèce » ; c : classification complète (ordre et classe : référentiel GBIF des familles)
Sortie : $WG_OUT/noms_<a|c>_<i>.npz (id du catalogue, q int8, s échelle)."""
import json, os, sys, time, urllib.parse
import numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from common import db, fetch
sorte, i, n = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]); O = os.environ.get("WG_OUT", "/tmp/out"); os.makedirs(O, exist_ok=True)
R = db("catalogue", "catalogue").execute("SELECT s.id, s.name, f.name FROM species s JOIN family f ON f.id = s.family_id ORDER BY s.id").fetchall(); fam = sorted({r[2] for r in R}); R = R[i::n]
rang = {}
if sorte == "c":
    for f in fam:
        try: g = json.loads(fetch("https://api.gbif.org/v1/species/match?kingdom=Plantae&rank=FAMILY&name=" + urllib.parse.quote(f))); rang[f] = " ".join(x for x in ("Plantae", g.get("phylum"), g.get("class"), g.get("order"), f) if x)
        except Exception as e: rang[f] = "Plantae " + f; print(f, repr(e)[:80])
    print(len(rang), "familles, sans ordre :", [f for f, x in rang.items() if len(x.split()) < 5][:20], flush=True)
import open_clip, torch
torch.set_num_threads(os.cpu_count()); m, _, _ = open_clip.create_model_and_transforms("hf-hub:imageomics/bioclip-2"); m.eval(); tok = open_clip.get_tokenizer("hf-hub:imageomics/bioclip-2")
T = tok([f"a photo of {b}" if sorte == "a" else f"a photo of {rang[f]} {b}" for _, b, f in R]).numpy(); L = (T != 0).sum(1); o = np.argsort(L, kind="stable"); print("textes", len(R), "jetons, médiane", int(np.median(L)), "max", int(L.max()), flush=True)
def encode(t, court):
    """Le masque est causal : couper après le dernier jeton utile ne change rien (vérifié plus bas)."""
    t = torch.tensor(t[:, :court] if court else t)
    x = m.token_embedding(t) if hasattr(m, "token_embedding") else m.text.token_embedding(t); s = m if hasattr(m, "token_embedding") else m.text; k = t.shape[1]
    x = s.transformer(x + s.positional_embedding[:k], attn_mask=s.attn_mask[:k, :k]); x = s.ln_final(x)[torch.arange(len(t)), t.argmax(-1)]; return torch.nn.functional.normalize(x @ s.text_projection, dim=-1)
with torch.inference_mode():
    a, b = m.encode_text(torch.tensor(T[:16]), normalize=True), encode(T[:16], int(L[:16].max())); print("coupure, écart max", float((a - b).abs().max())); assert (a - b).abs().max() < 1e-4
    Q, S = np.zeros((len(R), a.shape[1]), np.int8), np.zeros(len(R), np.float32); t0 = time.time()
    for k in range(0, len(R), 256):
        j = o[k:k + 256]; z = encode(T[j], int(L[j].max())).numpy(); s = np.abs(z).max(1) / 127; Q[j] = np.round(z / s[:, None]); S[j] = s
        if k % 25600 == 0: print(k, round(time.time() - t0), "s", flush=True)
np.savez(f"{O}/noms_{sorte}_{i}.npz", id=np.array([r[0] for r in R], np.int32), q=Q, s=S); print("fini", round(time.time() - t0), "s")
