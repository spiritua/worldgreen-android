"""Compare des modèles candidats sur des photos iNaturalist publiées APRÈS leur entraînement (observations créées depuis le 2026-10-01)."""
import json, os, sys, traceback, zipfile, tarfile, io
import numpy as np
from common import *

HF = "https://huggingface.co/"
AFRICA = """Garcinia kola;Tabernanthe iboga;Combretum micranthum;Cola acuminata;Cola nitida;Moringa oleifera;Gymnanthemum amygdalinum;
Ricinodendron heudelotii;Gnetum africanum;Prunus africana;Dacryodes edulis;Adansonia digitata;Vitellaria paradoxa;Parkia biglobosa;
Hibiscus sabdariffa;Abelmoschus esculentus;Manihot esculenta;Elaeis guineensis;Tamarindus indica;Kigelia africana;Spathodea campanulata;
Aframomum melegueta;Xylopia aethiopica;Monodora myristica;Irvingia gabonensis;Blighia sapida;Ceiba pentandra;Khaya senegalensis;
Balanites aegyptiaca;Vachellia nilotica;Senna alata;Senna occidentalis;Ocimum gratissimum;Bryophyllum pinnatum;Calotropis procera;
Catharanthus roseus;Ricinus communis;Jatropha curcas;Datura metel;Gloriosa superba;Strophanthus gratus;Rauvolfia vomitoria;Alstonia boonei;
Milicia excelsa;Bidens pilosa;Chromolaena odorata;Ageratum conyzoides;Corchorus olitorius;Solanum aethiopicum;Solanum macrocarpon;
Dioscorea bulbifera;Phyllanthus amarus;Harungana madagascariensis;Newbouldia laevis;Annona senegalensis;Ziziphus mauritiana"""
COMMON = """Mangifera indica;Persea americana;Carica papaya;Psidium guajava;Musa acuminata;Ananas comosus;Cocos nucifera;Citrus sinensis;
Citrus limon;Annona muricata;Artocarpus heterophyllus;Theobroma cacao;Coffea arabica;Solanum lycopersicum;Solanum melongena;Capsicum annuum;
Zea mays;Ipomoea batatas;Colocasia esculenta;Arachis hypogaea;Phaseolus vulgaris;Vigna unguiculata;Cucurbita pepo;Zingiber officinale;
Malus domestica;Pyrus communis;Prunus persica;Prunus avium;Vitis vinifera;Ficus carica;Punica granatum;Olea europaea;Fragaria vesca;
Rubus idaeus;Daucus carota;Brassica oleracea;Allium ursinum;Mentha spicata;Salvia rosmarinus;Lavandula angustifolia;Urtica dioica;
Taraxacum officinale;Bellis perennis;Papaver rhoeas;Digitalis purpurea;Conium maculatum;Convallaria majalis;Nerium oleander;
Atropa bella-donna;Aconitum napellus;Quercus robur;Ginkgo biloba;Aloe vera;Monstera deliciosa;Hedera helix;Ilex aquifolium"""
SINCE = "2026-10-01"
names = Names()


def testset(per=14):
    f = os.path.join(W, "test.json")
    if os.path.exists(f):
        return json.load(open(f))
    out = []
    for grp, lst in (("afrique", AFRICA), ("courantes", COMMON)):
        for n in [x.strip() for x in lst.split(";")]:
            t = taxon_id(n)
            if not t:
                print("taxon introuvable", n); continue
            obs = observations(t[0], created_d1=SINCE)
            seen, sel = {}, []
            for o in obs:  # au plus 2 photos par auteur
                if seen.get(o[3], 0) < 2:
                    seen[o[3]] = seen.get(o[3], 0) + 1; sel.append(o)
            acc = names.accepted(t[1]) or names.accepted(n)
            for o in sel[:per]:
                out.append(dict(group=grp, name=acc or t[1], pid=o[0], ext=o[1], lic=o[2], by=o[3], obs=o[4], date=o[5]))
            print(grp, n, "->", acc, len(sel[:per]))
    json.dump(out, open(f, "w"))
    return out


def tfl(path):
    from ai_edge_litert.interpreter import Interpreter
    it = Interpreter(model_path=path, num_threads=4); it.allocate_tensors()
    i, o = it.get_input_details()[0], it.get_output_details()[0]
    print(path, os.path.getsize(path), i["shape"], i["dtype"], o["shape"], o["dtype"])
    def run(x):
        it.set_tensor(i["index"], x); it.invoke()
        y = it.get_tensor(o["index"])[0].astype(np.float32)
        s, z = o["quantization"]
        return (y - z) * s if s else y
    return run


def onnx(path):
    import onnxruntime as ort
    s = ort.InferenceSession(path); n = s.get_inputs()[0].name
    print(path, os.path.getsize(path), s.get_inputs()[0].shape)
    return lambda x: s.run(None, {n: x})[0][0]


def dl(url, name):
    p = os.path.join(W, name)
    if not os.path.exists(p):
        open(p, "wb").write(fetch(url, timeout=300))
    return p


def models():
    def iris():
        b = HF + "brunopaiva15/iris/resolve/main/"
        m = json.load(open(dl(b + "model.json", "iris_model.json")))
        labs = [m["species"].get(l, l) for l in open(dl(b + "labels.txt", "iris_labels.txt")).read().split()]
        return labs, tfl(dl(b + "plants.tflite", "iris9.tflite")), pre_iris
    def aiy():
        p = os.path.join(W, "aiy.tflite")
        if not os.path.exists(p):
            for u in ("https://www.kaggle.com/api/v1/models/google/aiy/tfLite/vision-classifier-plants-v1/3/download",
                      "https://www.kaggle.com/api/v1/models/google/aiy/tfLite/vision-classifier-plants-v1/1/download",
                      "https://storage.googleapis.com/tfhub-lite-models/google/lite-model/aiy/vision/classifier/plants_V1/3.tflite",
                      "https://tfhub.dev/google/lite-model/aiy/vision/classifier/plants_V1/3?lite-format=tflite"):
                try:
                    d = fetch(u, tries=1); print("AIY", u, len(d))
                    if d[4:8] != b"TFL3":
                        tf = tarfile.open(fileobj=io.BytesIO(d)); d = tf.extractfile([m for m in tf.getmembers() if m.name.endswith("tflite")][0]).read()
                    open(p, "wb").write(d); break
                except Exception as e:
                    print("AIY", u, repr(e)[:150])
        csv = open(dl("https://www.gstatic.com/aihub/tfhub/labelmaps/aiy_plants_V1_labelmap.csv", "aiy.csv")).read().splitlines()[1:]
        labs = [n for _, n in sorted((int(l.split(",", 1)[0]), l.split(",", 1)[1].strip().strip('"')) for l in csv)]
        return labs, tfl(p), pre_u8
    def clef():
        b = HF + "PlantNet/mobilenetv4-conv-s-plantclef2024/resolve/main/"
        labs = json.load(open(dl(b + "labels.json", "clef_labels.json")))
        labs = [" ".join(l["species"].replace("×", "× ").split()[: 3 if "×" in l["species"] else 2]) for l in labs]
        print(json.load(open(dl(b + "onnx/metadata.json", "clef_meta.json"))))
        return labs, onnx(dl(b + "onnx/model.onnx", "clef.onnx")), lambda im: pre_squash(im, 512)
    def pn300():
        b = HF + "cpoisson/plantnet300k-mobilenetv3-small/resolve/main/"
        j = json.load(open(dl(HF + "litert-community/PlantNet-300K-ResNet18-LiteRT/resolve/main/plantnet300K_species_id_2_name.json", "pn_labels.json")))
        labs = [" ".join(j[k].replace("_", " ").split()[:2]) for k in sorted(j)]
        return labs, tfl(dl(HF + "litert-community/PlantNet-300K-ResNet18-LiteRT/resolve/main/plantnet.tflite", "pn.tflite")), lambda im: pre_torch(square(im), 224, 224, False)
    return dict(iris9=iris, aiy_plants_v1=aiy, plantclef_mnv4s=clef, plantnet300k_r18=pn300)


def aar():
    for v in ("litert:1.4.0", "litert:1.4.1", "litert:2.1.0", "litert:2.3.0", "litert:2.5.0"):
        a, ver = v.split(":")
        try:
            d = fetch(f"https://dl.google.com/android/maven2/com/google/ai/edge/litert/{a}/{ver}/{a}-{ver}.aar", tries=1)
            z = zipfile.ZipFile(io.BytesIO(d)); print(v, len(d), [(i.filename, i.file_size, i.compress_size) for i in z.infolist() if i.filename.endswith((".so", ".jar"))])
        except Exception as e:
            print(v, repr(e)[:100])


if __name__ == "__main__":
    T = testset()
    def get(t):
        try: return load(fetch(inat_url(t["pid"], t["ext"], "large")))
        except Exception as e: print("img", t["pid"], repr(e)[:80]); return None
    ims = pmap(get, T)
    T = [t for t, i in zip(T, ims) if i]; ims = [i for i in ims if i]
    res = {"n": len(T), "since": SINCE, "models": {}, "items": T}
    for k, mk in models().items():
        try:
            labs, run, pre = mk()
            acc = [names.accepted(l) for l in labs]
            print(k, len(labs), "classes ; rattachées WCVP", sum(a is not None for a in acc), "distinctes", len(set(acc) - {None}))
            print("  non rattachées", [l for l, a in zip(labs, acc) if a is None][:80])
            known = set(acc); pr = []
            for im in ims:
                y = run(pre(im)); top = np.argsort(-y)[:12]
                u = []
                for j in top:
                    nm = acc[j] or labs[j]
                    if nm not in u: u.append(nm)
                pr.append(u[:5])
            r = {}
            for g in ("afrique", "courantes", "tout"):
                ix = [i for i, t in enumerate(T) if g in (t["group"], "tout")]
                ic = [i for i in ix if T[i]["name"] in known]
                f = lambda s, n: round(100 * sum(T[i]["name"] in pr[i][:n] for i in s) / max(1, len(s)), 1)
                r[g] = dict(n=len(ix), top1=f(ix, 1), top5=f(ix, 5), n_cat=len(ic), top1_cat=f(ic, 1), top5_cat=f(ic, 5),
                            especes=len({T[i]["name"] for i in ix}), especes_cat=len({T[i]["name"] for i in ic}))
                print("  ", k, g, r[g])
            res["models"][k] = dict(metrics=r, labels=labs, accepted=acc, pred=pr)
        except Exception:
            traceback.print_exc()
    json.dump(res, open(os.path.join(W, "eval.json"), "w"))
