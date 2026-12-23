"""Étape 4 : marque « ? » (peu sûre, jamais « probable » dans l'appli) les espèces complétées dont la mesure n'autorise pas la confiance :
moins de 5 photos de contrôle, ou moins de 25 % de bonnes premières réponses. Ne change ni les scores ni l'ordre des réponses.
Usage : prudence.py mesures.json dossier_assets"""
import json, os, re, sys
P = json.load(open(sys.argv[1]))["par_espece"]; out = sys.argv[2]
weak = {n for n, e in P.items() if e["au_modele"] and (e["peu_sure"] or "top1" not in e or e["top1"] < 25)}
f = os.path.join(out, "plantes.tsv"); rows = [l.split("\t") for l in open(f).read().splitlines()]
for r in rows:
    if (r[1] if len(r) > 1 and r[1] not in ("", "-") else r[0]) in weak: r += [""] * (3 - len(r)); r[2] = "?"
open(f, "w").write("\n".join("\t".join(r) for r in rows) + "\n")
n = sum(len(r) > 2 and r[2] == "?" for r in rows)
f = os.path.join(out, "modele.properties"); t = open(f).read()
open(f, "w").write(re.sub(r"especes_peu_sures=\d+", f"especes_peu_sures={n}", t)); print("peu sûres", n)
