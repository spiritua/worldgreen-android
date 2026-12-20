#!/usr/bin/env python3
"""Vérifie un échantillon d'adresses de photos du catalogue (même construction que CataloguePhotos.kt).

Usage : python3 scripts/check_photo_urls.py catalogue.db [n par source]
Affiche le code HTTP de chaque vignette / grande image ; échoue si moins de 80 % répondent 200.
"""
import hashlib
import sqlite3
import sys
import urllib.parse
import urllib.request
import time

UA = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"


def urls(src, pid, ref, w):
    if src == 0:
        ext = ref or "jpg"
        b = f"https://inaturalist-open-data.s3.amazonaws.com/photos/{pid}/"
        return b + f"small.{ext}", b + f"large.{ext}"
    if src in (1, 2):
        f = ref.strip().replace(" ", "_")
        h = hashlib.md5(f.encode()).hexdigest()
        enc = urllib.parse.quote(f, safe="_-.~")
        base = "https://upload.wikimedia.org/wikipedia/commons/"
        def sized(px):
            return f"{base}{h[0]}/{h[:2]}/{enc}" if w and w <= px else f"{base}thumb/{h[0]}/{h[:2]}/{enc}/{px}px-{enc}"
        return sized(330), sized(960)
    if src == 3:
        b = "https://api.gbif.org/v1/image/cache/"
        return f"{b}200x/occurrence/{pid}/media/{ref}", f"{b}occurrence/{pid}/media/{ref}"


def code(u):
    try:
        req = urllib.request.Request(u, headers={"User-Agent": UA}, method="GET")
        with urllib.request.urlopen(req, timeout=30) as r:
            r.read(2048)
            return r.status
    except urllib.error.HTTPError as e:
        return e.code
    except Exception as e:
        return type(e).__name__


def main():
    db = sqlite3.connect(sys.argv[1])
    n = int(sys.argv[2]) if len(sys.argv) > 2 else 6
    ok = tot = 0
    for src in range(4):
        rows = db.execute("SELECT pid, ref, w FROM photo WHERE src = ? ORDER BY random() LIMIT ?", (src, n)).fetchall()
        for pid, ref, w in rows:
            for u in urls(src, pid, ref, w):
                time.sleep(1.5 if src in (1, 2) else 0.2)   # upload.wikimedia.org limite les rafales
                c = code(u)
                tot += 1
                ok += c == 200
                print(f"  src={src} {c} {u}")
    print(f"Adresses vérifiées : {ok}/{tot} répondent 200")
    if tot and ok < 0.8 * tot:
        sys.exit(1)


if __name__ == "__main__":
    main()
