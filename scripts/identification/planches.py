"""Planches de contrôle : quelques photos Commons par produit, numérotées, pour vérifier à l'oeil les étiquettes douteuses."""
import gzip, io, json, os, sys, time, urllib.request
from PIL import Image, ImageDraw
from common import W, UA, load, square
M = json.load(gzip.open(os.path.join(W, "meta_produce.json.gz"), "rt")); out = sys.argv[1]; idx = {}
for k in "safou kola igname manioc taro gombo datte banane-plantain corossol goyave cacao aubergine-africaine mangoustan tamarin fruit-a-pain anacarde".split():
    L = [m for m in M if m["name"] == k and m["src"] == "commons"]
    L = L[:: max(1, len(L) // 48)][:48]; sheet = Image.new("RGB", (8 * 120, 6 * 120)); d = ImageDraw.Draw(sheet); idx[k] = []
    for i, m in enumerate(L):
        time.sleep(.25)
        try: im = square(load(urllib.request.urlopen(urllib.request.Request(m["url"], headers={"User-Agent": UA}), timeout=30).read())).resize((120, 120))
        except Exception: continue
        x, y = i % 8 * 120, i // 8 * 120; sheet.paste(im, (x, y)); d.rectangle((x, y, x + 20, y + 12), fill=0); d.text((x + 2, y), str(i), fill="white"); idx[k].append([i, m["id"]])
    sheet.save(os.path.join(out, f"planche_{k}.jpg"), quality=70)
json.dump(idx, open(os.path.join(out, "planches.json"), "w"), ensure_ascii=False)
