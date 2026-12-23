import sys, os; os.environ["WG_ML_DIR"] = "/home/claude/wg-essai/w/wgml"; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
from common import db
import shapely, shapely.geometry as sg
G = json.load(open("/tmp/geo/level3.geojson"))["features"]; geo = [sg.shape(f["geometry"]).buffer(0) for f in G]; code = [f["properties"]["LEVEL3_COD"] for f in G]; tree = shapely.STRtree(geo)
zone = []
for m in M:
    if m["lat"] is None: zone.append(None); continue
    pt = sg.Point(m["lon"], m["lat"]); h = tree.query(pt, predicate="within"); zone.append(code[int(h[0]) if len(h) else int(tree.nearest(pt))])
con = db("catalogue", "catalogue"); l2 = {c: a for c, a in con.execute("SELECT code, l2 FROM region")}; codes = sorted(l2); ci = {c: i for i, c in enumerate(codes)}
D3 = np.ones((K, len(codes)), np.float32); D2 = D3.copy(); sans = 0
for n, k in col.items():
    r = con.execute("SELECT native, introduced FROM species WHERE name = ?", (n,)).fetchone(); a = [set((x or "").split(",")) - {""} for x in (r or ("", ""))]
    if not (a[0] | a[1]): sans += 1; continue
    s = a[0] | a[1]; s2 = {l2.get(x) for x in s}; D3[k] = [c in s for c in codes]; D2[k] = [l2[c] in s2 for c in codes]
zi = np.array([ci.get(x, -1) for x in zone]); A3 = np.where(zi[:, None] >= 0, D3[:, zi].T, 1); A2 = np.where(zi[:, None] >= 0, D2[:, zi].T, 1)
print("sans répartition", sans, "zone inconnue", int((zi < 0).sum())); np.savez("w/geo.npz", A3=A3.astype(np.int8), A2=A2.astype(np.int8), zi=zi)
