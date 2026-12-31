"""Outils communs des essais sur émulateur (captures JPEG, textes affichés, gestes, mesures)."""
import subprocess, time, re, os, glob, sys, io, traceback
import xml.etree.ElementTree as ET
from PIL import Image
P = 'com.worldgreen.app'
OUT = os.environ.get('SORTIE', 'essai/out'); os.makedirs(OUT, exist_ok=True)
CONF = os.environ.get('CONF', 'courant-clair')
S = {}
for lang in ('values', 'values-en'):
    for f in glob.glob(f'app/src/main/res/{lang}/strings*.xml'):
        for e in ET.parse(f).getroot().iter('string'): S.setdefault(e.get('name'), []).append((''.join(e.itertext())).replace("\\'", "'"))
def K(k): return '^(' + '|'.join(re.escape(x) for x in S[k]) + ')$'
def log(*a):
    print(*a, flush=True)
    with open(f'{OUT}/journal.txt', 'a') as f: print(*a, file=f)
def adb(*a, b=False, t=60):
    try: r = subprocess.run(['adb', *a], capture_output=True, timeout=t).stdout
    except subprocess.TimeoutExpired: log('adb bloqué', a); r = b''
    return r if b else r.decode(errors='replace')
def sh(c, t=60): return adb('shell', c, t=t)
n = 0; manques = 0; W, H = 1080, 2400
def shot(name):
    global n; n += 1
    d = adb('exec-out', 'screencap', '-p', b=True)
    try:
        im = Image.open(io.BytesIO(d)).convert('RGB'); im.thumbnail((620, 1400)); im.save(f'{OUT}/{n:02d}-{name}.jpg', quality=78)
    except Exception as e: log('capture ratée', name, e)
def nodes():
    for _ in range(4):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1'); t = sh('cat /sdcard/u.xml')
        try: return [x.attrib for x in ET.fromstring(t[t.index('<'):]).iter('node')]
        except Exception: time.sleep(1)
    return []
APK = (glob.glob('apk/' + ('avant' if 'avant' in CONF else 'exact' if 'exact' in CONF else 'avec') + '-release.apk') or ['absent'])[0]
def label(x): return x.get('text') or x.get('content-desc') or ''
def texts(): return [label(x) for x in nodes() if label(x)]
def say(t): r = ' | '.join(texts()); log('==', t, '\n   ', r[:3500]); return r
def box(x): return tuple(map(int, re.findall(r'\d+', x['bounds'])))
def find(what, ns=None):
    r = [x for x in (ns if ns is not None else nodes()) if re.search(what, x.get('text') or '') or re.search(what, x.get('content-desc') or '')]
    return [x for x in r if box(x)[2] > box(x)[0] and box(x)[3] > box(x)[1]]
def stop():
    if manques >= 5: raise RuntimeError('trop d\'étapes manquées')
def tapxy(x, y): sh(f'input tap {int(x)} {int(y)}')
def centre(x): a, b, c, d = box(x); return (a+c)//2, (b+d)//2
def tap(what, wait=20, nth=0, must=True, pause=2):
    global manques
    end = time.time() + wait
    while True:
        h = find(what)
        if len(h) > nth: tapxy(*centre(h[nth])); time.sleep(pause); return True
        if time.time() > end: break
        time.sleep(1)
    if must: manques += 1; log('INTROUVABLE :', what[:90], '\n   écran :', texts()[:40]); shot('introuvable'); stop()
    return False
def attend(what, wait=60):
    end = time.time() + wait
    while time.time() < end:
        if find(what): return True
        time.sleep(1)
    return False
def swipe(x1, y1, x2, y2, ms=400): sh(f'input swipe {int(W*x1)} {int(H*y1)} {int(W*x2)} {int(H*y2)} {ms}')
def bas(k=.45, ms=500): swipe(.5, .64, .5, .64 - k, ms); time.sleep(1.2)
def haut(): [swipe(.94, .36, .94, .7, 260) for _ in range(9)]; time.sleep(1)
def cherche_bas(what, m=25, k=.4):
    for _ in range(m):
        h = [x for x in find(what) if box(x)[1] < H*.8 and box(x)[3] > H*.1]
        if h: return h[0]
        bas(k)
    return None
def tap_bas(what, m=25, must=True):
    global manques
    h = cherche_bas(what, m)
    if h: tapxy(*centre(h)); time.sleep(2); return True
    if must: manques += 1; log('INTROUVABLE en défilant :', what[:90]); shot('introuvable'); stop()
    return False
def pages(name, m=12, k=.5):
    """Capture tout l'écran en défilant, jusqu'au bas."""
    prev = None; allt = []
    for i in range(m):
        time.sleep(1.2); shot(f'{name}-{i}'); ns = nodes(); t = [label(x) for x in ns if label(x)]; allt += [x for x in t if x not in allt]
        etat = [(label(x), x['bounds']) for x in ns if label(x)]
        if etat == prev: break
        prev = etat; bas(k)
    log('== PAGE', name, '\n   ', ' | '.join(allt)[:9000]); return allt
def ecrit(q): sh("input text '%s'" % q.replace(' ', '%s'))
def efface(k=40): sh('input keyevent 123'); sh('input keyevent ' + ' '.join(['67']*k))
def back(): sh('input keyevent 4'); time.sleep(1.5)
def pid(): return sh(f'pidof {P}').strip()
def devant(): return P in (sh('dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"') or '')
def lance(): return sh(f'am start -W -n {P}/.MainActivity', t=90)
def mem(t):
    m = sh(f'dumpsys meminfo {P}'); g = lambda k: (re.search(k + r':?\s+(\d+)', m) or [0, '?'])[1]
    log(f'MÉMOIRE {t} : TOTAL PSS {g("TOTAL PSS")} Ko · Java {g("Java Heap")} · natif {g("Native Heap")} · graphique {g("Graphics")} · code {g("Code")}')
def incidents(t=''):
    l = adb('logcat', '-d', '-b', 'all', t=90)
    k = [x for x in l.splitlines() if re.search(r'FATAL EXCEPTION|ANR in com\.worldgreen|am_anr.*worldgreen|am_crash.*worldgreen|am_proc_died.*worldgreen|am_kill.*worldgreen|Fatal signal|Force finishing.*worldgreen|has died.*worldgreen|worldgreen.*has died|Skipped \d{3,} frames|Not showing ANR|Killing .*worldgreen', x)]
    log(f'INCIDENTS {t} :', len(k)); [log('  ', x[:260]) for x in k[:40]]
    open(f'{OUT}/logcat-{t or "fin"}.txt', 'w').write('\n'.join(x for x in l.splitlines() if re.search(r'worldgreen|AndroidRuntime|ANR|WorldGreen|ActivityManager|am_|Choreographer| DEBUG |chromium|cr_|FATAL|libc ', x))[-900000:])
    if any('Fatal signal' in x for x in k):
        adb('root'); time.sleep(3); open(f'{OUT}/tombstone-{t}.txt', 'w').write(sh('for f in /data/tombstones/tombstone_*; do case $f in *.pb) ;; *) head -c 14000 $f; echo; echo =====; esac; done')[:60000])
    return k
def regle():
    """Taille d'écran, police, thème et langue selon CONF."""
    global W, H
    if CONF.startswith('petit'): sh('wm size 720x1280'); sh('wm density 320')
    if '1.3' in CONF: sh('settings put system font_scale 1.3')
    sh('cmd uimode night ' + ('yes' if 'sombre' in CONF else 'no')); time.sleep(3)
    if 'tablette' in CONF: sh('wm size 1600x2560'); sh('wm density 320')
    m = re.findall(r'(\d+)x(\d+)', sh('wm size')); W, H = map(int, m[-1]); log('ÉCRAN', W, H, sh('wm density').strip(), 'langue', sh('getprop persist.sys.locale').strip())
def langue(l='fr-FR'):
    if sh('getprop persist.sys.locale').strip() != l or l not in sh('settings get system system_locales'):
        adb('root'); time.sleep(4); adb('wait-for-device'); sh(f'settings put system system_locales {l}; setprop persist.sys.locale {l.split(",")[0]}; setprop ctl.restart zygote')
        time.sleep(15); end = time.time() + 150
        while time.time() < end and 'Service package: found' not in sh('service check package'): time.sleep(3)
        time.sleep(25); sh('input keyevent 82')
def installe(langues='fr-FR'):
    langue(langues); adb('logcat', '-G', '16M'); adb('install', '-r', '-g', APK, t=240)
    sh('settings put global hide_error_dialogs 0'); regle(); adb('logcat', '-c')
def pret(wait=75):
    ok = attend(r'espèces ·|species ·', wait); log('catalogue prêt' if ok else 'CATALOGUE PAS PRÊT'); return ok
def depart(langues='fr-FR'):
    installe(langues); t = time.time(); lance(); pret(); log(f'premier lancement → catalogue prêt : {time.time()-t:.0f} s'); time.sleep(20)
def onglet(k): tap(K(k), wait=15); time.sleep(1.5)
def video(nom, sec, gestes):
    p = subprocess.Popen(['adb', 'shell', 'screenrecord', '--size', '540x1200' if not CONF.startswith('petit') else '540x960', '--bit-rate', '3000000', '--time-limit', str(sec), '/sdcard/v.mp4']); time.sleep(1.5); gestes(); p.wait(); adb('pull', '/sdcard/v.mp4', f'{OUT}/{nom}.mp4')
def joue(f):
    try: f()
    except Exception: log('ERREUR DU SCRIPT\n', traceback.format_exc()); shot('erreur')
    k = incidents('fin'); log('ÉTAPES MANQUÉES :', manques, '· appli vivante :', bool(pid()))
