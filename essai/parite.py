"""Écart entre la chaîne Python et l'appli (LiteRT 1.4.1, Kotlin) sur des photos du lot de calage (jamais du banc). Photos lues à la volée, jamais gardées."""
import glob, gzip, json, os, subprocess, sys, time
import numpy as np
sys.path[:0] = ['scripts/identification/precision', 'essai']
from exporter import get, moteur
from lire import prepare
import attendu
P = 'com.worldgreen.app'; N = int(os.environ.get('N', '150'))
def adb(*a, t=600): return subprocess.run(['adb', *a], capture_output=True, text=True, timeout=t)
def sh(c, t=600): r = adb('shell', c, t=t); return r.stdout + r.stderr
def tete():
    import struct
    r = open('/tmp/pack/tete.bin', 'rb').read(); assert r[:4] == b'WGP2'; n, d, share, T = struct.unpack_from('<iiff', r, 4); p = 32; sc = np.frombuffer(r, '<f4', n, p); p += 4*n; b = np.frombuffer(r, '<f4', n, p); p += 4*n; w = np.frombuffer(r, np.int8, n*d, p).reshape(n, d) * sc[:, None]; p += n*d
    return w, b, share, T, np.frombuffer(r, '<f4', 3*(d+1), p).reshape(3, d+1)
W, B, SH, T, FL = tete(); G = moteur('/tmp/pack/tour.tflite', 4)
from PIL import Image, ImageOps
def quick(im):
    w, h = im.size; m = min(w, h); z = lambda s: im.crop(((w-s)//2, (h-s)//2, (w-s)//2+s, (h-s)//2+s)); c = z(m); v = [c, z(int(m*.76)), z(m//2), c.transpose(0) if m > .95*max(w, h) else im.crop((0, 0, m, m))]
    H, lam, gam = attendu.H, attendu.lam, attendu.gam; o = []
    for x in v: f = attendu.vec(x); I, J = attendu.sm(H[0][0] @ f + H[0][1]), attendu.sm(H[1][0] @ f + H[1][1]); a = lam * J[:len(I)].sum() ** gam; p = (1-a)*J; p[:len(I)] += a*I; o.append(p)
    p = np.mean(o, 0); first = {}; q = np.zeros_like(p)
    for i, x in enumerate(p): q[first.setdefault(attendu.NOMS[i], i) if i < len(attendu.NOMS) else i] += x
    return q
def python(f):
    im = Image.open(f).convert('RGB'); q = quick(im); z = G(prepare(im)); P_ = attendu.sm((W @ z + B + SH * np.log(q + 1e-4)) / T); return P_, q, attendu.sm(FL[:, :-1] @ z + FL[:, -1]), elargie(P_, q, z)
import struct
def noms():
    r = open('/tmp/pack/noms.bin', 'rb').read(); n, d, D_, nz, nf, sharp, _, _ = struct.unpack_from('<iiiiifff', r, 4); p = 36 + 4*nz; o = []
    for t, m in (('<f4', D_), ('<f4', d*D_), ('<f4', nf), ('<f4', nf), ('<f4', 2*nf), ('<f4', 1), ('<f4', n), ('<i2', n), ('<i4', n+1)): o.append(np.frombuffer(r, t, m, p)); p += o[-1].nbytes
    p += 2*int(o[8][-1]); na = np.frombuffer(r, '<i4', n+1, p); p += na.nbytes; nb = r[p:p+int(na[-1])]; p += len(nb); return n, d, D_, sharp, o, na, nb, np.frombuffer(r, np.int8, n*d, p).reshape(n, d)
NN, ND, DD, SHARP, NO_, NA, NB, NQ = noms(); lg = lambda x: float(np.log(np.clip(x, 1e-6, 1)))
def elargie(p, q, z):
    """Sans lieu : meilleur nom et son score, part donnée à la tête (mêmes calculs que WideNames.kt)."""
    mo, ax, mu, sd, co, bi, sc, kn, _ = NO_; z = z / np.linalg.norm(z); s = (NQ @ (ax.reshape(ND, DD) @ z).astype(np.float32)) * sc + mo @ z; c = np.full(len(p), -9.); c[kn[kn >= 0]] = s[kn >= 0]; i = np.where(kn < 0)[0]; i = i[np.argsort(-s[i])[:25]]; u = attendu.sm(SHARP * s[i]); t = int(p[:-1].argmax()); b = np.sort(c[:-1])[::-1]; pu = s[i[0]]
    f = np.array([b[0], c[t], pu, pu, b[0]-pu, c[t]-pu, lg(p[t]), lg(1-p[t]), lg(q[t]), lg(q.max()), lg(u[0]), b[0]-b[5]]); x = (f - mu) / sd; g = 1 / (1 + np.exp(-(np.r_[x, np.clip(x, -4, 4)**2] @ co + bi[0]))); a = (attendu.NOMS[t], g*p[t]); w = (NB[NA[i[0]]:NA[i[0]+1]].decode(), (1-g)*u[0]); return max(a, w, key=lambda y: y[1])
os.makedirs('/tmp/ph', exist_ok=True); L = [m for m in json.load(gzip.open('scripts/identification/precision/lecture.json.gz', 'rt')) if m['s'] == 'cal'][:N]
for m in L:
    try: open(f"/tmp/ph/{m['id']}.jpg", 'wb').write(subprocess.run(['curl', '-sfL', m['url']], capture_output=True, timeout=40, check=True).stdout)
    except Exception: pass
print('photos', len(os.listdir('/tmp/ph')))
print(adb('install', '-r', '-g', glob.glob('app/build/outputs/apk/debug/*.apk')[0]).stdout, adb('install', '-r', glob.glob('app/build/outputs/apk/androidTest/debug/*.apk')[0]).stdout)
sha = [l.split('\t')[2] for l in open('app/src/main/assets/precision/pack.tsv') if l.count('\t') == 3]
open('/tmp/p.xml', 'w').write(f"<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map><string name=\"verified\">{','.join(sha)}</string></map>")
subprocess.run('tar cf /tmp/ph.tar -C /tmp/ph .', shell=True, check=True)
for f in ('/tmp/p.xml', '/tmp/ph.tar', '/tmp/pack/tour.tflite', '/tmp/pack/tete.bin', '/tmp/pack/noms.bin'): adb('push', f, '/data/local/tmp/')
sh('chmod 644 /data/local/tmp/*'); D = f'/data/data/{P}'
print(sh(f"run-as {P} sh -c 'mkdir -p {D}/no_backup/precision {D}/shared_prefs {D}/files/parite; cp /data/local/tmp/tour.tflite /data/local/tmp/tete.bin /data/local/tmp/noms.bin {D}/no_backup/precision/; cp /data/local/tmp/p.xml {D}/shared_prefs/worldgreen_precision.xml; tar xf /data/local/tmp/ph.tar -C {D}/files/parite; ls {D}/files/parite | wc -l'"))
sh('rm /data/local/tmp/tour.tflite /data/local/tmp/ph.tar')
print(sh(f'am instrument -w -e class {P}.PrecisionParity {P}.test/androidx.test.runner.AndroidJUnitRunner', t=1800)[-1500:])
R = [l.split('\t') for l in sh(f"run-as {P} cat files/parite/sortie.tsv").splitlines() if l.count('\t') == 9]; e = []; name = lambda i: attendu.NOMS[i] if i < len(attendu.NOMS) else '-'
for x in R: p, q, k, el = python(f'/tmp/ph/{x[0]}.jpg'); i = int(x[1]); e.append((i == p.argmax(), abs(float(x[2]) - p[i]), int(x[3]) == q.argmax(), abs(float(x[4]) - q[int(x[3])]), abs(float(x[5]) - k[0]), float(x[6]), p.max(), x[7] == el[0], abs(float(x[8]) - el[1]), float(x[9])))
e = np.array(e, float); print('photos comparées', len(e)); print('mode précision : même première réponse', int(e[:, 0].sum()), '| écart de score moyen %.4f, 95e centile %.4f, max %.4f' % (e[:, 1].mean(), np.quantile(e[:, 1], .95), e[:, 1].max()))
print('modèle embarqué : même première réponse', int(e[:, 2].sum()), '| écart moyen %.4f, max %.4f' % (e[:, 3].mean(), e[:, 3].max()), '| filtre, écart moyen %.4f' % e[:, 4].mean()); print('temps précis par photo sur émulateur : médiane %.0f ms, 1re %.0f ms' % (np.median(e[:, 5]), e[0, 5])); print('confiance quand les réponses diffèrent :', np.round(e[e[:, 0] == 0][:, 6], 2))
print('catalogue élargi : même première réponse', int(e[:, 7].sum()), '| écart moyen %.4f, 95e centile %.4f, max %.4f' % (e[:, 8].mean(), np.quantile(e[:, 8], .95), e[:, 8].max()), '| recherche des noms : médiane %.0f ms' % np.median(e[:, 9]))
