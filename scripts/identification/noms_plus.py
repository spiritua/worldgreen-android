"""Noms seuls : vecteurs de texte BioCLIP 2 des espèces courantes absentes du modèle (frequences.json.gz), noms acceptés et trois synonymes au plus. usage : noms_plus.py <i> <n>"""
import gzip, json, os, sys
import numpy as np, torch
from common import db
from prof import bioclip
i, n = int(sys.argv[1]), int(sys.argv[2]); C = json.load(open("/tmp/modele/classes.json")); m0 = {a for a in C["accepted"] if a} | set(C["new"]); d = json.load(gzip.open("/tmp/freq/frequences.json.gz", "rt")); c = db("catalogue", "catalogue"); rows = []
for a in sorted(x for x in d if x not in m0)[i::n]:
    r = c.execute("SELECT synonyms FROM species WHERE name = ?", (a,)).fetchone()
    if r is None: continue
    for x in dict.fromkeys([a] + [s for s in (r[0] or "").split("|") if len(s.split()) == 2][:3]): rows.append((a, x))
m, _, tok = bioclip(); Z = []
with torch.inference_mode():
    for s in range(0, len(rows), 64):
        Z.append(m.encode_text(tok([f"a photo of {x}." for _, x in rows[s:s + 64]]), normalize=True).numpy().astype(np.float16))
        if s % 1280 == 0: print(s, len(rows), flush=True)
np.savez(f"/tmp/r/np_{i}.npz", z=np.concatenate(Z)); json.dump(rows, open(f"/tmp/r/np_{i}.json", "w"), ensure_ascii=False)
