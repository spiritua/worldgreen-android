"""Open Images V7 : nombre d'images à étiquette vérifiée par un humain, par classe et par lot (annotations CC BY 4.0, images CC BY 2.0)."""
import collections, json, os, urllib.request
from common import W, UA, fetch
B = "https://storage.googleapis.com/openimages/"
desc = dict(l.split(",", 1) for l in fetch(B + "v7/oidv7-class-descriptions.csv").decode().splitlines()[1:])
res = {}
for sp, u in (("train", "v7/oidv7-train-annotations-human-imagelabels.csv"), ("validation", "v7/oidv7-val-annotations-human-imagelabels.csv"),
              ("test", "v7/oidv7-test-annotations-human-imagelabels.csv")):
    c = collections.Counter(); n = 0
    with urllib.request.urlopen(urllib.request.Request(B + u, headers={"User-Agent": UA}), timeout=300) as r:
        next(r)
        for line in r:
            p = line.decode().rstrip().split(","); n += 1
            if p[3] in ("1", "1.0"): c[p[2]] += 1
    print(sp, n, len(c)); res[sp] = c
out = {desc.get(k, k).strip('"'): [k] + [res[s].get(k, 0) for s in ("train", "validation", "test")] for k in set().union(*res.values())}
json.dump(out, open(os.path.join(W, "oi_counts.json"), "w"))
