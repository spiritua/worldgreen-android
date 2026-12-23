"""Étape 3 : écrit app/src/main/assets/identification (tronc, têtes sur 8 bits, tables de correspondance) à partir des résultats de train.py."""
import json, os, struct, sys
import numpy as np
SRC, OUT = sys.argv[1], sys.argv[2]
here = os.path.dirname(os.path.abspath(__file__))
z = np.load(os.path.join(SRC, "heads2.npz")); C = json.load(open(os.path.join(SRC, "classes.json")))
os.makedirs(OUT, exist_ok=True)


def quant(w, b):
    s = np.abs(w).max(1) / 127; s[s == 0] = 1
    q = np.clip(np.round(w / s[:, None]), -127, 127).astype(np.int8)
    return struct.pack("<ii", w.shape[0], w.shape[1]) + s.astype("<f4").tobytes() + b.astype("<f4").tobytes() + q.tobytes()


# Sorties d'Iris qui ne sont pas des plantes (oiseaux, algues) : poids nuls et biais très bas, jamais proposées.
NOT_PLANTS = {"Chloris chloris", "Oenanthe picata", "Aegagropila linnaei", "Chondrus crispus", "Palmaria palmata"}
wp, bp, w0, b0 = z["wj"].copy(), z["bj"].copy(), z["w0"].copy(), z["b0"].copy()
for i, n in enumerate(C["iris"]):
    if n in NOT_PLANTS: wp[i] = 0; bp[i] = -1000; w0[i] = 0; b0[i] = -1000
# Format 2 : signature, part maximale d'Iris et exposant, puis trois têtes (Iris d'origine ; toutes les espèces + « pas une plante » ; aliments + « autre »).
open(os.path.join(OUT, "tetes.bin"), "wb").write(b"WG2\0" + struct.pack("<ff", float(z["lam"]), float(z["gam"])) + quant(w0, b0) + quant(wp, bp) + quant(z["wf"], z["bf"]))
few = set(C["few"])   # troisième colonne « ? » : espèce apprise sur peu de photos
rows = [n if a == n else f"{n}\t{a or '-'}" for n, a in zip(C["iris"], C["accepted"])] + [n + ("\t\t?" if n in few else "") for n in C["new"]]
open(os.path.join(OUT, "plantes.tsv"), "w").write("\n".join(rows) + "\n")
foods = dict(l.rstrip("\n").split("\t") for l in open(os.path.join(here, "aliments_lies.tsv")) if l.strip() and l[0] != "#")
T = {r[0]: r for r in (l.rstrip("\n").split("\t") for l in open(os.path.join(here, "produce.tsv")) if l.strip() and l[0] != "#")}
sp = {"kiwi": "Actinidia chinensis", "radis": "Raphanus raphanistrum"}  # espèce du catalogue (WCVP)
open(os.path.join(OUT, "aliments.tsv"), "w").write("".join("\t".join([k, T[k][1], T[k][2], sp.get(k, T[k][3]), foods.get(k, "")]) + "\n" for k in C["produce"]))
open(os.path.join(OUT, "tronc.tflite"), "wb").write(open(os.path.join(SRC, "backbone.tflite"), "rb").read())
nsp = len({a for n, a in zip(C["iris"], C["accepted"]) if a and n not in NOT_PLANTS} | set(C["new"]))
nc = C["kind"] == "essai"
open(os.path.join(OUT, "modele.properties"), "w").write(f"""version=2-{C['kind']}
especes={nsp}
especes_ajoutees={len(C['new'])}
especes_peu_sures={len(few)}
aliments={len(C['produce'])}
photos_non_commerciales={'oui' if nc else 'non'}
# MODELE D'ESSAI, NON COMMERCIAL : ne pas publier (Play Store, publicite) sans l'accord d'iNaturalist ou un avis juridique. Appris surtout sur des photos iNaturalist""" + (", dont une partie CC BY-NC et CC BY-NC-SA" if nc else " CC0, CC BY et CC BY-SA") + """. Les conditions d'iNaturalist (article 7) interdisent d'entrainer une IA a des fins commerciales avec ses donnees.
""")
print("espèces", nsp, "ajoutées", len(C["new"]), "aliments", len(C["produce"]), {f: os.path.getsize(os.path.join(OUT, f)) for f in os.listdir(OUT)})
