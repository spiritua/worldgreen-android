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
def run(f):
    im = ImageOps.exif_transpose(Image.open(f)).convert('RGB'); m = min(im.size); l, t = (im.width-m)//2, (im.height-m)//2; x = im.crop((l, t, l+m, t+m))
    if m > 448: x = x.resize((448, 448), Image.BOX)
    x = np.asarray(x.resize((366, 366), Image.BILINEAR).crop((23, 23, 343, 343)), np.float32)[None]
    it.set_tensor(it.get_input_details()[0]['index'], x); it.invoke(); v = it.get_tensor(it.get_output_details()[0]['index'])[0]; out = []
    sm = lambda z: np.exp(z - z.max()) / np.exp(z - z.max()).sum()
    I, J, G = (sm(w @ v + b) for w, b in H); a = lam * J[:len(I)].sum() ** gam; p = (1 - a) * J; p[:len(I)] += a * I
    for p, names in ((p, [q[1] if len(q) > 1 and q[1] not in ('', '-') else q[0] for q in P]), (G, F)):
        o = np.argsort(-p)[:3]; out.append([(names[i] if i < len(names) else '∅', round(100*float(p[i]))) for i in o])
    return out
