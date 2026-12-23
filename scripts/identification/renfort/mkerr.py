import sys; sys.path.insert(0, "/home/claude/wg-renfort/scripts/identification")
from renfort_base import *
ref = np.load("w/ref.npy"); r = rank(ref); pred = ref.argmax(1); e = np.where(B & (r > 0))[0]; print("erreurs banc", len(e), "sur", B.sum())
rng = np.random.default_rng(7); s = rng.choice(e, 120, replace=False)
L = [dict(url=M[i]["url"].replace("/large.", "/medium."), id=M[i]["id"], obs=M[i]["obs"], vrai=cname[T[i]], rep=cname[pred[i]], note=f"rang {r[i]+1} {'meme genre' if gid[T[i]]==gid[pred[i]] else ('meme famille' if fid[T[i]]==fid[pred[i]] else 'autre famille')} {M[i]['g']}") for i in s]
json.dump(L, open("/home/claude/wg-renfort/scripts/identification/renfort_erreurs.json", "w"), indent=0, ensure_ascii=False); print(L[0])
