"""Essai rapide sur émulateur : ajout sans compte, connexion, lien de retour, plante interdite, espèce protégée."""
import subprocess, time, re, os, glob, sys
import xml.etree.ElementTree as ET
os.makedirs('essai/out', exist_ok=True)
S = {}
for lang in ('values', 'values-en'):
    for f in glob.glob(f'app/src/main/res/{lang}/strings*.xml'):
        for e in ET.parse(f).getroot().iter('string'): S.setdefault(e.get('name'), []).append((''.join(e.itertext())).replace("\\'", "'"))
def K(k): return '^(' + '|'.join(re.escape(x) for x in S[k]) + ')$'   # texte français ou anglais, selon la langue de l'appareil
def adb(*a, b=False):
    try: r = subprocess.run(['adb', *a], capture_output=True, timeout=60).stdout
    except subprocess.TimeoutExpired: print('adb bloqué', a, flush=True); r = b''
    return r if b else r.decode(errors='replace')
n = 0; manques = 0
def shot(name):
    global n; n += 1; open(f'essai/out/{n:02d}-{name}.png', 'wb').write(adb('exec-out', 'screencap', '-p', b=True))
def nodes():
    for _ in range(3):
        adb('shell', 'rm', '-f', '/sdcard/u.xml'); adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml'); t = adb('shell', 'cat', '/sdcard/u.xml')
        try: return [x.attrib for x in ET.fromstring(t[t.index('<'):]).iter('node')]
        except Exception: time.sleep(2)
    return []
def texts(): return [x.get('text') or x.get('content-desc') for x in nodes() if x.get('text') or x.get('content-desc')]
def fin(code):
    log = adb('logcat', '-d'); crash = [l for l in log.splitlines() if 'FATAL EXCEPTION' in l or 'ANR in com.worldgreen' in l or 'E AndroidRuntime' in l]
    mort = [l for l in log.splitlines() if 'com.worldgreen' in l and re.search(r'has died|Killing|Fatal signal|am_kill|am_proc_died|lowmemorykiller|Force finishing|Displayed|START u0', l)]
    print('PROCESSUS :', *mort[:30], sep='\n  ')
    print('PLANTAGES :', len(crash)); print('\n'.join(crash[:60])); print('ÉTAPES MANQUÉES :', manques); sys.exit(1 if crash else code)
def tap(what, wait=30, nth=0, must=True):
    global manques
    end = time.time() + wait
    while time.time() < end:
        hit = [x for x in nodes() if re.search(what, x.get('text') or '') or re.search(what, x.get('content-desc') or '')]
        if len(hit) > nth:
            a, b, c, d = map(int, re.findall(r'\d+', hit[nth]['bounds'])); adb('shell', 'input', 'tap', str((a+c)//2), str((b+d)//2)); time.sleep(2); return True
        time.sleep(2)
    if must:
        manques += 1; print('INTROUVABLE :', what[:80], '\n  écran :', texts()[:30], flush=True); shot('introuvable')
        if manques > 4: fin(3)
    return False
def say(t): print('==', t, '\n  ', ' | '.join(texts())[:1500], flush=True)
def cherche(q, nom): adb('shell', 'input', 'text', q.replace(' ', '%s')); time.sleep(6); tap('^' + nom + '$', nth=1, wait=8, must=False) or tap('^' + nom + '$')

import urllib.request
P = 'com.worldgreen.app'
I = "https://inaturalist-open-data.s3.amazonaws.com/photos/"; O = "https://open-images-dataset.s3.amazonaws.com/"
IMG = dict(gloriosa=I+"775871646/large.jpg", moringa=I+"763822327/large.jpg", mangue=O+"validation/521d40004c99ac64.jpg", papaye=O+"validation/6a31b50e248ad2ec.jpg", nerium=I+"775478461/large.jpg")
os.makedirs('/tmp/img', exist_ok=True)
for k, u in IMG.items(): open(f'/tmp/img/{k}.jpg', 'wb').write(urllib.request.urlopen(urllib.request.Request(u, headers={'User-Agent': 'WorldGreen/1.0'}), timeout=60).read())
# Réponse attendue : même modèle, calculé en Python.
sys.path.insert(0, 'essai')
import attendu
for k in IMG: print('PYTHON', k, attendu.run(f'/tmp/img/{k}.jpg'), flush=True)
adb('install', '-g', glob.glob('app/build/outputs/apk/release/*.apk')[0])
adb('shell', 'cmd', 'locale', 'set-app-locales', P, '--locales', 'fr')
adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1'); adb('logcat', '-c'); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(40)
for _ in range(4):
    if not tap('^Wait$', wait=6, must=False): break
adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(10); tap('^Wait$', wait=4, must=False)
def pick(k):
    adb('push', f'/tmp/img/{k}.jpg', f'/sdcard/Pictures/{k}.jpg'); adb('shell', 'touch', f'/sdcard/Pictures/{k}.jpg')
    adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', f'file:///sdcard/Pictures/{k}.jpg'); adb('shell', 'content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary'); time.sleep(4)
    tap(K('idn_gallery')); time.sleep(4)
    if k == 'gloriosa': shot('selecteur')
    tap(r'^Photo (taken|prise)|^Photo'); time.sleep(9)
for i in range(3):
    if P in adb('shell', 'dumpsys', 'activity', 'activities').split('topResumedActivity')[-1][:300]: break
    print('RELANCE', i, 'pid', adb('shell', 'pidof', P).strip() or 'aucun', flush=True); adb('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(20)
tap(K('tab_identify'), wait=60); time.sleep(6); shot('camera'); say('caméra')
pick('gloriosa'); shot('gloriosa'); say('APPLI gloriosa')
for i in range(3): adb('shell', 'input', 'swipe', '540', '1900', '540', '700', '300'); time.sleep(1.5); shot(f'gloriosa-{i}')
tap(r"^Envoyer la photo$", must=False, wait=6); time.sleep(6); shot('plantnet-panne'); say('Pl@ntNet injoignable (relais fictif)')
tap(K('idn_new_photo'), must=False, wait=5) or adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
pick('moringa'); shot('moringa'); say('APPLI moringa'); adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
pick('nerium'); shot('nerium'); say('APPLI nerium'); adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
tap(K('idn_mode_produce')); shot('mode-fruit')
pick('mangue'); shot('mangue'); say('APPLI mangue'); adb('shell', 'input', 'swipe', '540', '1900', '540', '900', '300'); time.sleep(1); shot('mangue-bas')
tap(K('idn_open_food'), must=False, wait=6); time.sleep(4); shot('fiche-aliment'); say('fiche aliment'); adb('shell', 'input', 'keyevent', '4'); time.sleep(2); adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
pick('papaye'); say('APPLI papaye'); adb('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(4); shot('papaye-nuit'); adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
tap(K('idn_history')); time.sleep(3); shot('historique'); say('historique'); adb('shell', 'input', 'keyevent', '4'); time.sleep(2)
tap(K('idn_shutter')); time.sleep(9); shot('declencheur'); say('photo prise avec la caméra virtuelle')
fin(0)
