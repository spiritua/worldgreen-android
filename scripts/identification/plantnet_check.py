"""Test ponctuel de la clé Pl@ntNet (à la main) : n'affiche que le code HTTP, l'espèce et le quota. Ni URL, ni clé, ni message d'erreur brut."""
import json, os, sys, urllib.error, urllib.request, uuid
KEY = os.environ.get("PLANTNET_API_KEY", "").strip()
if not KEY:
    print("Secret PLANTNET_API_KEY absent."); sys.exit(1)
UA = "WorldGreen/1.0"
# Photo CC0 / CC BY d'iNaturalist (Bellis perennis), choisie par l'API au moment du test.
q = "https://api.inaturalist.org/v1/observations?taxon_name=Bellis%20perennis&quality_grade=research&photo_license=cc0&per_page=1&order_by=votes"
o = json.load(urllib.request.urlopen(urllib.request.Request(q, headers={"User-Agent": UA}), timeout=60))["results"][0]
p = [x for x in o["photos"] if x["license_code"] == "cc0"][0]
img = urllib.request.urlopen(p["url"].replace("square", "large"), timeout=60).read()
print("Photo d'essai : iNaturalist", p["id"], "CC0, espèce attendue :", o["taxon"]["name"])
b = uuid.uuid4().hex
body = (f'--{b}\r\nContent-Disposition: form-data; name="organs"\r\n\r\nauto\r\n--{b}\r\nContent-Disposition: form-data; name="images"; '
        f'filename="photo.jpg"\r\nContent-Type: image/jpeg\r\n\r\n').encode() + img + f"\r\n--{b}--\r\n".encode()
req = urllib.request.Request("https://my-api.plantnet.org/v2/identify/all?nb-results=3&lang=fr&api-key=" + KEY, data=body,
                             headers={"Content-Type": "multipart/form-data; boundary=" + b, "User-Agent": UA})
try:
    with urllib.request.urlopen(req, timeout=90) as r:
        d = json.load(r); code = r.status
    print("HTTP", code)
    print("Espèce renvoyée :", d["results"][0]["species"]["scientificNameWithoutAuthor"], "score", round(d["results"][0]["score"], 3))
    print("Requêtes restantes aujourd'hui :", d.get("remainingIdentificationRequests"))
except urllib.error.HTTPError as e:
    print("HTTP", e.code); sys.exit(1)
except Exception as e:
    print("Échec :", type(e).__name__); sys.exit(1)
