"""Étape 3 : écrit app/src/main/assets/identification (tronc, têtes sur 8 bits, tables de correspondance) à partir des résultats de train.py."""
import json, os, struct, sys
import numpy as np
SRC, OUT = sys.argv[1], sys.argv[2]
here = os.path.dirname(os.path.abspath(__file__))
z = np.load(os.path.join(SRC, "heads.npz")); C = json.load(open(os.path.join(SRC, "classes.json")))
os.makedirs(OUT, exist_ok=True)


def quant(w, b, t, frozen=0):
    s = np.abs(w).max(1) / 127; s[s == 0] = 1
    q = np.clip(np.round(w / s[:, None]), -127, 127).astype(np.int8)
    return struct.pack("<iiif", w.shape[0], w.shape[1], frozen, float(t)) + s.astype("<f4").tobytes() + b.astype("<f4").tobytes() + q.tobytes()


# Sorties d'Iris qui ne sont pas des plantes (oiseaux, algues) : poids nuls et biais très bas, jamais proposées.
NOT_PLANTS = {"Chloris chloris", "Oenanthe picata", "Aegagropila linnaei", "Chondrus crispus", "Palmaria palmata"}
wp, bp = z["wp"].copy(), z["bp"].copy()
for i, n in enumerate(C["iris"]):
    if n in NOT_PLANTS: wp[i] = 0; bp[i] = -1000
open(os.path.join(OUT, "tetes.bin"), "wb").write(quant(wp, bp, z["tp"], int(z["no"])) + quant(z["wf"], z["bf"], z["tf"]))
rows = [n if a == n else f"{n}\t{a or '-'}" for n, a in zip(C["iris"], C["accepted"])] + C["new"]
open(os.path.join(OUT, "plantes.tsv"), "w").write("\n".join(rows) + "\n")
foods = dict(l.rstrip("\n").split("\t") for l in open(os.path.join(here, "aliments_lies.tsv")) if l.strip() and l[0] != "#")
T = {r[0]: r for r in (l.rstrip("\n").split("\t") for l in open(os.path.join(here, "produce.tsv")) if l.strip() and l[0] != "#")}
sp = {"kiwi": "Actinidia chinensis", "radis": "Raphanus raphanistrum"}  # espèce du catalogue (WCVP)
open(os.path.join(OUT, "aliments.tsv"), "w").write("".join("\t".join([k, T[k][1], T[k][2], sp.get(k, T[k][3]), foods.get(k, "")]) + "\n" for k in C["produce"]))
open(os.path.join(OUT, "tronc.tflite"), "wb").write(open(os.path.join(SRC, "backbone.tflite"), "rb").read())
nsp = len({a for n, a in zip(C["iris"], C["accepted"]) if a and n not in NOT_PLANTS} | set(C["new"]))
open(os.path.join(OUT, "modele.properties"), "w").write(f"version={C.get('version', '1')}\nespeces={nsp}\nespeces_ajoutees={len(C['new'])}\naliments={len(C['produce'])}\n")
print("espèces", nsp, "ajoutées", len(C["new"]), "aliments", len(C["produce"]), {f: os.path.getsize(os.path.join(OUT, f)) for f in os.listdir(OUT)})
