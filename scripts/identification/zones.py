"""Zones pour l'a priori géographique de l'écran Identifier (tout reste sur le téléphone). usage : zones.py dossier_geojson_wgsrpd [dossier_assets]
  zones.tsv    espèce du modèle, « c » si comestible ou souvent cultivée, zones WGSRPD niveau 3 où la WCVP la connaît (indigène + introduite)
  regions.tsv  zone niveau 3, région niveau 2
  pays.tsv     code ISO du pays, zones niveau 3
  grille.bin   grille de 0,25 degré : nombre de zones, codes de 3 lettres, puis suites (zone + 1 ou 0, longueur) en entiers de 16 bits, du nord-ouest au sud-est"""
import collections, json, os, struct, sys
import numpy as np, shapely, shapely.geometry as sg
from common import ASSETS, db
G, OUT = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else os.path.join(ASSETS, "identification")
WIDE = 40          # introduite dans au moins 40 zones : souvent cultivée
load = lambda n: json.load(open(os.path.join(G, f"level{n}.geojson"), encoding="utf-8"))["features"]
cat = db("catalogue", "catalogue"); l2 = dict(cat.execute("SELECT code, l2 FROM region")); codes = sorted(l2); food = {x for (x,) in db("nutrition", "nutrition").execute("SELECT DISTINCT sp FROM link")}
keys = {}
for l in open(os.path.join(OUT, "plantes.tsv"), encoding="utf-8"):
    p = l.rstrip("\n").split("\t"); a = p[1] if len(p) > 1 and p[1] else p[0]
    if p[0] and a != "-": keys[a] = 1
rows = []
for k in sorted(keys):
    r = cat.execute("SELECT native, introduced FROM species WHERE name = ?", (k,)).fetchone()
    n, i = (sorted({c for c in (x or "").split(",") if c in l2}) for x in (r or ("", "")))
    if n or i: rows.append((k, "c" if k in food or len(i) >= WIDE else "", " ".join(sorted(set(n) | set(i)))))
open(os.path.join(OUT, "zones.tsv"), "w").write("".join("\t".join(r) + "\n" for r in rows))
open(os.path.join(OUT, "regions.tsv"), "w").write("".join(f"{c}\t{l2[c]}\n" for c in codes))
iso = collections.defaultdict(set)
for f in load(4):
    p = f["properties"]; c = (p.get("ISO_Code") or "").strip().upper()
    if len(c) == 2 and p["Level3_cod"] in l2: iso[c].add(p["Level3_cod"])
# Codes ISO anciens ou absents du fichier de 2001 : pays actuels, zones botaniques inchangées.
for old, new in {"YU": ("RS", "ME", "XK"), "TP": ("TL",), "UK": ("GB",), "SD": ("SS",)}.items():
    for c in new: iso[c] |= iso.get(old, set())
for old in ("YU", "TP", "UK", "UM", "BV", "HM", "AQ", "TF", "GS"): iso.pop(old, None)
for c, z in {"PS": "PAL", "HK": "CHS", "MF": "LEE", "BL": "LEE", "CW": "NLA", "BQ": "NLA", "SX": "LEE", "JE": "FRA", "GG": "FRA", "IM": "GRB"}.items():
    if z in l2 and not iso.get(c): iso[c] = {z}
open(os.path.join(OUT, "pays.tsv"), "w").write("".join(f"{c}\t{' '.join(sorted(iso[c]))}\n" for c in sorted(iso)))
F3 = [f for f in load(3) if f["properties"]["LEVEL3_COD"] in l2]; geo = [sg.shape(f["geometry"]).buffer(0) for f in F3]; ci = {c: i for i, c in enumerate(codes)}; idx = [ci[f["properties"]["LEVEL3_COD"]] + 1 for f in F3]
S = .25; NX, NY = int(360 / S), int(180 / S); lon = -180 + S / 2 + S * np.arange(NX); lat = 90 - S / 2 - S * np.arange(NY); X, Y = np.meshgrid(lon, lat); g = np.zeros(NX * NY, np.uint16)
pi, ti = shapely.STRtree(geo).query(shapely.points(X.ravel(), Y.ravel()), predicate="within"); g[pi] = np.array(idx, np.uint16)[ti]; g = g.reshape(NY, NX)
for a, k in zip(geo, idx):   # petites îles et côtes : les cases vides touchées par le contour
    c = shapely.get_coordinates(a); y = np.clip(((90 - c[:, 1]) / S).astype(int), 0, NY - 1); x = np.clip(((c[:, 0] + 180) / S).astype(int), 0, NX - 1); q = g[y, x] == 0; g[y[q], x[q]] = k
for a, k in zip(geo, idx):   # zone plus petite qu'une case (Washington) : la case de son centre
    if not (g == k).any(): p = a.representative_point(); g[int((90 - p.y) / S), int((p.x + 180) / S)] = k
v = g.ravel(); cut = np.r_[0, np.flatnonzero(np.diff(v)) + 1, len(v)]; b = [struct.pack("<H", len(codes)), "".join(codes).encode("ascii")]
for s, e in zip(cut[:-1], cut[1:]):
    n = int(e - s)
    while n > 0: r = min(n, 65535); b.append(struct.pack("<HH", int(v[s]), r)); n -= r
open(os.path.join(OUT, "grille.bin"), "wb").write(b"".join(b)); np.save("/tmp/ml/grille.npy", g)
print("espèces", len(rows), "cultivées", sum(r[1] == "c" for r in rows), "sans zone", len(keys) - len(rows), "pays", len(iso), "zones sur la grille", len(set(v.tolist())) - 1, "sur", len(codes), {f: os.path.getsize(os.path.join(OUT, f)) for f in ("zones.tsv", "regions.tsv", "pays.tsv", "grille.bin")})
print([c for c in codes if ci[c] + 1 not in set(v.tolist())])
