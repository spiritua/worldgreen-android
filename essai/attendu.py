import json, struct, numpy as np
from PIL import Image, ImageOps
from ai_edge_litert.interpreter import Interpreter
A = 'app/src/main/assets/identification/'
raw = open(A + 'tetes.bin', 'rb').read(); lam, gam = struct.unpack_from('<ff', raw, 4); pos = 12; H = []
for _ in range(3):
    n, d = struct.unpack_from('<ii', raw, pos); pos += 8
    s = np.frombuffer(raw, '<f4', n, pos); pos += 4*n; b = np.frombuffer(raw, '<f4', n, pos); pos += 4*n
    H.append((np.frombuffer(raw, np.int8, n*d, pos).reshape(n, d) * s[:, None], b)); pos += n*d
P = [l.rstrip('\n').split('\t') for l in open(A + 'plantes.tsv')]; F = [l.split('\t')[0] for l in open(A + 'aliments.tsv')]
it = Interpreter(A + 'tronc.tflite'); it.allocate_tensors()
ZO = {l.split('\t')[0]: l.rstrip('\n').split('\t')[1:] for l in open(A + 'zones.tsv')}; RE = dict(l.split() for l in open(A + 'regions.tsv')); PA = {l.split('\t')[0]: set(l.rstrip('\n').split('\t')[1].split()) for l in open(A + 'pays.tsv')}
FI = np.frombuffer(open(A + 'filtre.bin', 'rb').read(), '<f4').reshape(3, 961)
NOMS = [q[1] if len(q) > 1 and q[1] not in ('', '-') else q[0] for q in P]
def facteur(n, lieu):
    if n not in ZO: return 1
    c, z = ZO[n][0] == 'c', set(ZO[n][1].split())
    if z & lieu: return 1
    return (.8 if c else .4) if {RE[x] for x in z} & {RE[x] for x in lieu} else (.3 if c else .1)
sm = lambda z: np.exp(z - z.max()) / np.exp(z - z.max()).sum()
def vec(x):
    m = x.width
    if m > 448: x = x.resize((448, 448), Image.BOX)
    x = np.asarray(x.resize((366, 366), Image.BILINEAR).crop((23, 23, 343, 343)), np.float32)[None]
    it.set_tensor(it.get_input_details()[0]['index'], x); it.invoke(); return it.get_tensor(it.get_output_details()[0]['index'])[0].copy()
def run(f, pays=None):
    im = ImageOps.exif_transpose(Image.open(f)).convert('RGB'); w, h = im.size; m = min(w, h)
    def z(s): return im.crop(((w-s)//2, (h-s)//2, (w-s)//2+s, (h-s)//2+s))
    c, z76, z50 = z(m), z(int(m*.76)), z(m//2); q = c.transpose(0) if m > .95*max(w, h) else im.crop((0, 0, m, m)); out = []
    def plantes(v): I, J = sm(H[0][0] @ v + H[0][1]), sm(H[1][0] @ v + H[1][1]); a = lam * J[:len(I)].sum() ** gam; p = (1 - a) * J; p[:len(I)] += a * I; return p
    V = [vec(x) for x in (c, z76, z50, q)]; p = np.mean([plantes(v) for v in V], 0); G = np.mean([sm(H[2][0] @ v + H[2][1]) for v in V[:2]], 0)
    if pays: p = p * np.array([facteur(n, PA[pays]) for n in NOMS] + [1]); p /= p.sum()
    for p, names in ((p, NOMS), (G, F)):
        o = np.argsort(-p)[:3]; out.append([(names[i] if i < len(names) else '∅', round(100*float(p[i]))) for i in o])
    z = np.mean(V, 0); out.append(['filtre plante/autre/champignon', [round(100*float(x)) for x in sm(FI[:, :960] @ z + FI[:, 960])]])
    return out
