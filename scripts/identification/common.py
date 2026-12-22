"""Outils communs : noms WCVP, API iNaturalist, images, modèles TFLite."""
import glob, gzip, io, json, os, re, sqlite3, time, unicodedata, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image, ImageOps

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
ASSETS = os.path.join(ROOT, "app/src/main/assets")
W = os.environ.get("WG_ML_DIR", "/tmp/wgml")
UA = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"
os.makedirs(W, exist_ok=True)


def fetch(url, tries=4, timeout=60):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=timeout) as r:
                return r.read()
        except Exception as e:
            if i == tries - 1:
                raise
            time.sleep(2 * (i + 1) ** 2 if "429" not in str(e) else 60)


def db(name, sub):
    out = os.path.join(W, name + ".db")
    if not os.path.exists(out):
        parts = sorted(glob.glob(os.path.join(ASSETS, sub, name + ".db.gz*")))
        data = b"".join(open(p, "rb").read() for p in parts)
        open(out, "wb").write(gzip.decompress(data))
    return sqlite3.connect(out, check_same_thread=False)


class Names:
    """Nom quelconque -> nom accepté du catalogue de l'appli (nom exact, hybride, puis synonyme WCVP complet, version Kew)."""
    def __init__(self):
        self.cat = {}
        for (n,) in db("catalogue", "catalogue").execute("SELECT name FROM species"):
            self.cat[self.norm(n)] = n
        self.syn = json.load(open(self._wcvp()))

    @staticmethod
    def norm(s):
        s = "".join(ch for ch in unicodedata.normalize("NFKD", s) if not unicodedata.combining(ch))
        return re.sub(r"[^0-9a-z]+", " ", re.sub(r"(^| )[x×] ", " ", s.lower()).replace("×", " ")).strip()

    def _wcvp(self):
        """Index synonyme (norme) -> nom accepté (norme), à partir du fichier complet de la WCVP (CC BY, Kew)."""
        out = os.path.join(W, "wcvp_syn.json")
        if not os.path.exists(out):
            import csv, zipfile
            z = zipfile.ZipFile(io.BytesIO(fetch("https://sftp.kew.org/pub/data-repositories/WCVP/wcvp.zip", timeout=600)))
            acc, syn = {}, []
            csv.field_size_limit(10 ** 9)
            rd = csv.DictReader(io.TextIOWrapper(z.open("wcvp_names.csv"), "utf-8"), delimiter="|", quoting=csv.QUOTE_NONE)
            for r in rd:
                if r["taxon_status"] == "Accepted" and r["genus"] and r["species"]:  # sous-espèce / variété acceptée -> son espèce
                    acc[r["plant_name_id"]] = r["taxon_name"] if r["taxon_rank"] == "Species" else r["genus"] + " " + r["species"]
                elif r["taxon_rank"] == "Species" and r["accepted_plant_name_id"]:
                    syn.append((r["taxon_name"], r["accepted_plant_name_id"], r["taxon_status"]))
            m, bad = {}, set()
            for n, a, st in sorted(syn, key=lambda t: t[2] != "Synonym"):
                if a in acc:
                    k, v = self.norm(n), self.norm(acc[a])
                    if m.setdefault(k, v) != v: bad.add(k)  # homonymes : ambigu, on n'invente pas
            for k in bad: m.pop(k)
            json.dump(m, open(out, "w"))
        return out

    def accepted(self, name):
        k = self.norm(name)
        return self.cat.get(k) or self.cat.get(self.syn.get(k, ""))


INAT = "https://api.inaturalist.org/v1/"
_last = [0.0]


def inat(path, **params):
    wait = _last[0] + 1.05 - time.time()  # ≤ 60 requêtes / minute (règle iNaturalist)
    if wait > 0:
        time.sleep(wait)
    _last[0] = time.time()
    return json.loads(fetch(INAT + path + "?" + urllib.parse.urlencode(params)))


def taxon_id(name):
    r = inat("taxa", q=name, rank="species,hybrid", is_active="true", iconic_taxa="Plantae", per_page=5)["results"]
    for t in r:
        if t["name"].lower() == name.lower() or (t.get("matched_term") or "").lower() == name.lower():
            return t["id"], t["name"], t["observations_count"]
    return None


def observations(tid, per_page=200, page=1, **kw):
    """Photos CC0 / CC BY, une par observation : (photo_id, ext, licence, auteur, obs_id, date de création)."""
    p = dict(taxon_id=tid, photo_license="cc0,cc-by", photos="true", quality_grade="research,casual",
             identifications="most_agree", per_page=per_page, page=page, order_by="created_at")
    p.update(kw)
    out = []
    for o in inat("observations", **p)["results"]:
        if o.get("captive") is False and o.get("quality_grade") == "casual":
            continue
        for ph in o.get("photos", []):
            if ph.get("license_code") in ("cc0", "cc-by"):
                ext = ph["url"].rsplit(".", 1)[-1].split("?")[0]
                out.append((ph["id"], ext, ph["license_code"], (o["user"].get("login") or "?"), o["id"], o["created_at"][:10]))
                break
    return out


def inat_url(pid, ext, size="medium"):
    return f"https://inaturalist-open-data.s3.amazonaws.com/photos/{pid}/{size}.{ext}"


def load(data):
    return ImageOps.exif_transpose(Image.open(io.BytesIO(data))).convert("RGB")


def square(im):
    s = min(im.size); l, t = (im.width - s) // 2, (im.height - s) // 2
    return im.crop((l, t, l + s, t + s))


def pre_iris(im):
    x = square(im)
    if x.width > 448:
        x = x.resize((448, 448), Image.BOX)
    x = x.resize((366, 366), Image.BILINEAR).crop((23, 23, 343, 343))
    return np.asarray(x, np.float32)[None]


MEAN, STD = np.array([.485, .456, .406], np.float32), np.array([.229, .224, .225], np.float32)


def pre_torch(im, size, resize, bicubic=True):
    k = resize / min(im.size)
    im = im.resize((round(im.width * k), round(im.height * k)), Image.BICUBIC if bicubic else Image.BILINEAR)
    l, t = (im.width - size) // 2, (im.height - size) // 2
    x = np.asarray(im.crop((l, t, l + size, t + size)), np.float32) / 255
    return ((x - MEAN) / STD).transpose(2, 0, 1)[None].astype(np.float32)


def pre_squash(im, size):
    x = np.asarray(im.resize((size, size), Image.BICUBIC), np.float32) / 255
    return ((x - MEAN) / STD).transpose(2, 0, 1)[None].astype(np.float32)


def pre_u8(im, size=224):
    return np.asarray(square(im).resize((size, size), Image.BILINEAR), np.uint8)[None]


def pmap(f, xs, n=16):
    with ThreadPoolExecutor(n) as ex:
        return list(ex.map(f, xs))
