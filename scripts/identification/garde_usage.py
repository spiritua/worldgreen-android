"""Garde-fou commun à train2.py, train3.py et prof_final.py : arrête l'apprentissage si une photo de contrôle ou de mesure, un auteur réservé
ou une photo écartée se trouve parmi les photos apprises. La colonne « usage » du lot africain décide seule : aucun nouveau partage par auteur."""
import gzip, json, os, re, sys
ICI = os.path.dirname(os.path.abspath(__file__)); net = lambda x: re.sub(r"\s+", " ", str(x)); lignes = lambda f: [l.rstrip("\n").split("\t") for l in open(os.path.join(ICI, f)) if l.strip() and l[0] != "#"]
RESERVES = {(n, a) for n, a, *_ in lignes("reserves_v3.tsv")}            # auteurs mis de côté en plus : leurs photos passent en contrôle
ECARTEES = {(n, s, net(i)) for n, s, i, *_ in lignes("ecartees_v3.tsv")}  # photos regardées puis écartées
def applique(M):
    """Auteurs réservés en plus : « apprendre » devient « controle ». Photos écartées : « ecartee ». Les photos de contrôle d'origine ne bougent pas."""
    for m in M:
        if m["usage"] != "apprendre": continue
        if (m["name"], m["by"]) in RESERVES: m["usage"] = "controle"
        elif (m["name"], m["src"], net(m["id"])) in ECARTEES: m["usage"] = "ecartee"
    return M
def verifie(appris, lot, quoi):
    """appris : photos réellement données à l'apprentissage ; lot : toutes les photos du lot africain, colonne usage comprise."""
    interdit = {(m["src"], net(m["id"])): m["usage"] for m in lot if m["usage"] != "apprendre"}; auteurs = {(m["name"], m["by"]) for m in lot if m["usage"] == "controle"}; faute = []
    for m in appris:
        u = m.get("usage", "apprendre")
        if u == "apprendre": u = interdit.get((m["src"], net(m["id"])), u)
        if u == "apprendre" and (m["name"], m["by"]) in auteurs: u = "auteur réservé"
        if u == "apprendre" and (m["name"], m["src"], net(m["id"])) in ECARTEES: u = "écartée"
        if u != "apprendre": faute.append((u, m["name"], m["src"], net(m["id"])))
    if faute: sys.exit(f"ARRÊT ({quoi}) : {len(faute)} photo(s) interdite(s) à l'apprentissage, par exemple {faute[:3]}")
    print(f"garde-fou {quoi} : {len(appris)} photos apprises, aucune de contrôle, de mesure, d'auteur réservé ou écartée ({len(interdit)} surveillées)", flush=True)
def lot_africain(dossier, noms=("afrique", "afrique_sanslicence", "afrique_produits")):
    f = [f"{dossier}/jeu/vmeta_{n}.json.gz" for n in noms]; return applique([m for x in f if os.path.exists(x) for m in json.load(gzip.open(x, "rt"))])
