"""risques.tsv : pour chaque espèce du modèle, part (en %) des observations de son genre qui viennent d'espèces voisines absentes du modèle : monde, puis Afrique, Europe, Asie,
Amérique du Sud, Amérique du Nord, Océanie. Source : comptages publics d'iNaturalist (frequences.py). usage : risques.py dossier_modele frequences.json.gz dossier_assets"""
import os, sys
from niveaux import Espace
E = Espace(sys.argv[1], sys.argv[2]); out = os.path.join(sys.argv[3], "risques.tsv")
open(out, "w").write("".join(f"{n}\t{' '.join(str(round(100 * x)) for x in E.risque[i])}\n" for n, i in sorted(E.col.items()))); print(len(E.col), os.path.getsize(out))
