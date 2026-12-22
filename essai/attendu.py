import json, struct, numpy as np
from PIL import Image, ImageOps
from ai_edge_litert.interpreter import Interpreter
A = 'app/src/main/assets/identification/'
raw = open(A + 'tetes.bin', 'rb').read(); pos = 0; H = []
for _ in range(2):
    n, d, fr, t = struct.unpack_from('<iiif', raw, pos); pos += 16
    s = np.frombuffer(raw, '<f4', n, pos); pos += 4*n; b = np.frombuffer(raw, '<f4', n, pos); pos += 4*n
    q = np.frombuffer(raw, np.int8, n*d, pos).reshape(n, d); pos += n*d; H.append((q * s[:, None], b, fr, t))
P = [l.rstrip('\n').split('\t') for l in open(A + 'plantes.tsv')]; F = [l.split('\t')[0] for l in open(A + 'aliments.tsv')]
it = Interpreter(A + 'tronc.tflite'); it.allocate_tensors()
def run(f):
    im = ImageOps.exif_transpose(Image.open(f)).convert('RGB'); m = min(im.size); l, t = (im.width-m)//2, (im.height-m)//2; x = im.crop((l, t, l+m, t+m))
    if m > 448: x = x.resize((448, 448), Image.BOX)
    x = np.asarray(x.resize((366, 366), Image.BILINEAR).crop((23, 23, 343, 343)), np.float32)[None]
    it.set_tensor(it.get_input_details()[0]['index'], x); it.invoke(); v = it.get_tensor(it.get_output_details()[0]['index'])[0]; out = []
    for (w, b, fr, t), names in zip(H, ([p[1] if len(p) > 1 and p[1] != '-' else p[0] for p in P], F)):
        z = w @ v + b
        if fr: z[:fr] -= z[:fr].max() + np.log(np.exp(z[:fr] - z[:fr].max()).sum())
        z = z / t; p = np.exp(z - z.max()); p /= p.sum(); o = np.argsort(-p)[:3]; out.append([(names[i] if i < len(names) else '∅', round(100*float(p[i]))) for i in o])
    return out
