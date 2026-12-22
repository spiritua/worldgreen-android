#!/usr/bin/env python3
"""
Génère ce que le serveur doit savoir, à partir des MÊMES sources que l'appli (aucune liste écrite deux fois) :

  migrations/20261222180100_regles.sql     plantes interdites et sensibles : domain/LocationGuard.kt, fiches
                                           assets/plantes/*.json, et noms WCVP dont un synonyme est concerné
  catalogue/lot-NN.txt                     noms acceptés du catalogue (assets/catalogue), format compact, < 1 Mo chacun
  migrations/20261222180200_catalogue.sql  empreintes SHA-256 de ces lots et fonctions de chargement
  tests/mailles.csv                        vecteurs de la grille de floutage, vérifiés aussi par Kotlin et par SQL

  python3 supabase/scripts/generer.py          écrit les fichiers
  python3 supabase/scripts/generer.py --verifier   échoue si les fichiers du dépôt ne correspondent plus aux sources
"""
import gzip, hashlib, json, math, pathlib, re, sqlite3, sys, tempfile, unicodedata
from collections import defaultdict

RACINE = pathlib.Path(__file__).resolve().parents[2]
SB = RACINE / "supabase"
ASSETS = RACINE / "app/src/main/assets"
GARDE = RACINE / "app/src/main/java/com/worldgreen/app/domain/LocationGuard.kt"
LOT_MAX = 900_000
ADRESSE = "https://raw.githubusercontent.com/spiritua/worldgreen-android/main/supabase/catalogue/"


def norm(s):
    s = unicodedata.normalize("NFD", (s or "").strip().lower())
    return "".join(c for c in s if unicodedata.category(c) != "Mn")


def binome(s):
    return " ".join([m for m in norm(s).replace("×", " ").split() if m != "x"][:2])


def ensemble(nom):
    m = re.search(r"val " + nom + r" = setOf\((.*?)\n?\s*\)\n", GARDE.read_text("utf-8"), re.S)
    assert m, f"{nom} introuvable dans LocationGuard.kt"
    v = set(re.findall(r'"([^"]+)"', m.group(1)))
    assert v, nom
    return v


def fiches():
    """Équivalent de MapIndex.guard() : interdite dans un pays ; rare, menacée ou citée par la CITES."""
    interdits, sensibles = set(), set()
    for f in sorted((ASSETS / "plantes").glob("*.json")):
        p = json.loads(f.read_text("utf-8"))
        cles = {b for b in map(binome, (p.get("synonymes") or []) + [p.get("nom_scientifique")]) if " " in b}
        lois, cons = p.get("statut_legal") or [], p.get("conservation") or {}
        if any(norm(l.get("statut")).startswith("interdit") for l in lois):
            interdits |= cles
        if cons.get("plante_rare") is True or (cons.get("statut_uicn") or "").strip().upper() in {"VU", "EN", "CR", "EW"} \
                or any("cites" in " ".join(str(l.get(k) or "") for k in ("statut", "detail", "pays")).lower() for l in lois):
            sensibles |= cles
    return interdits, sensibles


def catalogue():
    brut = b"".join(p.read_bytes() for p in sorted((ASSETS / "catalogue").glob("catalogue.db.gz.*")))
    with tempfile.NamedTemporaryFile(suffix=".db") as t:
        t.write(gzip.decompress(brut)); t.flush()
        d = sqlite3.connect(t.name)
        return list(d.execute("SELECT s.name, COALESCE(f.name, ''), COALESCE(s.synonyms, '') FROM species s LEFT JOIN family f ON f.id = s.family_id"))


ESPECE = re.compile(r"^((?:× )?\S+) ((?:× )?[^\s.]+)$")


def maille(lat, lon, echelle):
    grande = math.floor(lat / .1 + 1e-9); milieu = abs((grande + .5) * .1)
    pla = .1 / echelle
    plo = (.1 if milieu < 45 else .2 if milieu < 65 else .4 if milieu < 77 else .8 if milieu < 84 else 1.6) / echelle
    r, c = math.floor(lat / pla + 1e-9), math.floor(lon / plo + 1e-9)
    deg = 40_075_016.686 / 360
    dx = plo / 2 * deg * math.cos(math.radians(min(abs(r * pla), abs(r * pla + pla))))
    return r * pla + pla / 2, c * plo + plo / 2, math.hypot(pla / 2 * deg, dx) * 1.02


def produire():
    out = {}
    gi, ei = ensemble("FORBIDDEN_GENERA"), ensemble("FORBIDDEN_SPECIES")
    fs, gs, es = ensemble("SENSITIVE_FAMILIES"), ensemble("SENSITIVE_GENERA"), ensemble("SENSITIVE_SPECIES")
    fi, fse = fiches()
    interdits = {("genre", x): "garde" for x in gi} | {("espece", x): "garde" for x in ei} | {("espece", x): "fiche" for x in fi - ei}
    sensibles = {("famille", x): "garde" for x in fs} | {("genre", x): "garde" for x in gs} | {("espece", x): "garde" for x in es} | {("espece", x): "fiche" for x in fse - es}
    concerne = lambda b, l: ("espece", b) in l or ("genre", b.split(" ")[0]) in l
    base_i, base_s = dict(interdits), dict(sensibles)

    genres, vus, lignes_cat = defaultdict(list), set(), catalogue()
    acceptes = {binome(n) for n, _, _ in lignes_cat}
    for nom, famille, syn in lignes_cat:
        m = ESPECE.match(nom)
        if not m or nom.lower() in vus:
            continue  # sections de Taraxacum et Ranunculus, homonymes
        vus.add(nom.lower())
        syns = [s for s in syn.split("|") if s]
        # Même logique que LocationGuard : un seul nom concerné suffit, synonymes compris.
        if any(concerne(binome(s), base_i) for s in syns + [nom]):
            # Un ancien nom de variété peut porter le nom d'une autre espèce acceptée (coquelicot) : celle-ci reste permise.
            for s in [nom] + [s for s in syns if binome(s) not in acceptes]:
                if " " in binome(s) and not concerne(binome(s), base_i): interdits.setdefault(("espece", binome(s)), "synonyme WCVP")
        elif norm(famille) not in fs and not concerne(binome(nom), base_s) and any(concerne(binome(s), base_s) for s in syns):
            sensibles.setdefault(("espece", binome(nom)), "synonyme WCVP")
        g, e = m.groups()
        courts = ["." + s[len(g) + 1:].replace("× ", "×") if s.startswith(g + " ") else s for s in syns if ESPECE.match(s)][:3]
        assert not re.search(r"[;=|\t\n]", nom + "".join(courts)), nom
        genres[(g, famille)].append(e.replace("× ", "×") + ("=" + "|".join(courts) if courts else ""))

    q = lambda s: "'" + s.replace("'", "''") + "'"
    def valeurs(l): return ",\n".join(f"  ({q(r)}, {q(c)}, {q(src)})" for (r, c), src in sorted(l.items()))
    out[SB / "migrations/20261222180100_regles.sql"] = (
        "-- GÉNÉRÉ par supabase/scripts/generer.py depuis domain/LocationGuard.kt, les fiches et le catalogue. Ne pas modifier à la main.\n"
        "-- Remplace les deux listes, puis recalcule les positions publiques déjà enregistrées.\n"
        "delete from wg.taxons_interdits;\ndelete from wg.taxons_sensibles;\n"
        f"insert into wg.taxons_interdits (rang, cle, source) values\n{valeurs(interdits)};\n"
        f"insert into wg.taxons_sensibles (rang, cle, source) values\n{valeurs(sensibles)};\n"
        "select wg.republier_tout();\n").encode()

    lots, cour, taille = [], [], 0
    for (g, f), l in sorted(genres.items()):
        ligne = f"{g}\t{f}\t{';'.join(sorted(l))}\n".encode()
        if taille + len(ligne) > LOT_MAX: lots.append(cour); cour, taille = [], 0
        cour.append((ligne, len(l))); taille += len(ligne)
    lots.append(cour)
    lignes = []
    for i, l in enumerate(lots, 1):
        b = b"".join(x for x, _ in l)
        out[SB / f"catalogue/lot-{i:02d}.txt"] = b
        lignes.append(f"  ({i}, 'lot-{i:02d}.txt', '{hashlib.sha256(b).hexdigest()}', {len(b)}, {sum(n for _, n in l)})")
    out[SB / "migrations/20261222180200_catalogue.sql"] = (SB / "scripts/catalogue.modele.sql").read_text("utf-8") \
        .replace("@@LOTS@@", ",\n".join(lignes)).replace("@@ADRESSE@@", ADRESSE).encode()

    csv = ["lat,lon,echelle,centre_lat,centre_lon,rayon_m"]
    lat = -83.97
    while lat < 84:
        lon = -179.93
        while lon < 180:
            for e in (1, 10):
                a, o, r = maille(lat, lon, e); csv.append(f"{lat:.5f},{lon:.5f},{e},{a:.6f},{o:.6f},{r:.1f}")
            lon += 23.717
        lat += 2.9137
    out[SB / "tests/mailles.csv"] = ("\n".join(csv) + "\n").encode()
    print(f"{len(interdits)} clés interdites, {len(sensibles)} sensibles, {len(vus)} espèces, {len(genres)} genres, {len(lots)} lots")
    return out


def main():
    out = produire()
    attendus = {p for p in out}
    if "--verifier" in sys.argv:
        faux = [str(p.relative_to(RACINE)) for p, b in out.items() if not p.exists() or p.read_bytes() != b]
        faux += [str(p) for p in (SB / "catalogue").glob("lot-*.txt") if p not in attendus]
        if faux: sys.exit("À régénérer (python3 supabase/scripts/generer.py) : " + ", ".join(faux))
        print("Fichiers générés à jour."); return
    for p in (SB / "catalogue").glob("lot-*.txt"): p.unlink()
    for p, b in out.items(): p.write_bytes(b); print(f"  {p.relative_to(RACINE)} : {len(b)} octets")


main()
