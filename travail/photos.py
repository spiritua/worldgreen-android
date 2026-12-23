"""Vignettes de contrôle : travail/demande.tsv = « u<TAB>id<TAB>url<TAB>page<TAB>auteur<TAB>licence » ou « q<TAB>id<TAB>recherche Commons ». Débit poli."""
import json,os,sys,time,urllib.parse,urllib.request,urllib.error
sys.path.insert(0,'scripts')
from photo_complements import commons_license
UA={'User-Agent':'WorldGreen/1.0 (github.com/spiritua/worldgreen-android)'}
OUT=sys.argv[1]; os.makedirs(OUT+'/v',exist_ok=True); N=int(os.environ.get('PAR','4'))
def get(u,data=None):
    w=5
    for i in range(6):
        try:
            with urllib.request.urlopen(urllib.request.Request(u,data=data,headers=UA),timeout=60) as r: return r.read()
        except urllib.error.HTTPError as e:
            if e.code in (400,404): print('absent',e.code,u,flush=True); return None
            ra=e.headers.get('Retry-After'); time.sleep(min(120,float(ra) if ra and ra.isdigit() else w)); w*=2
        except Exception as e: print(type(e).__name__,u,flush=True); time.sleep(w); w*=2
    print('abandon',u,flush=True)
def api(**p):
    p.update(format='json',formatversion='2',maxlag='5')
    for i in range(8):
        d=get('https://commons.wikimedia.org/w/api.php',urllib.parse.urlencode(p).encode()); j=json.loads(d) if d else {}
        if d and 'error' not in j: return j
        print('API',j.get('error',{}).get('code'),flush=True); time.sleep(min(60,5*(i+1)))
    return {}
res=[]; T0=time.time()
def garde(i,url,**k):
    time.sleep(.5); d=get(url)
    if d:
        open(f'{OUT}/v/{i}.img','wb').write(d); res.append(dict(id=i,url=url,**k))
    return bool(d)
for line in open('travail/demande.tsv',encoding='utf-8'):
    r=line.rstrip('\n').split('\t')
    if r[0]=='u': garde(r[1],r[2],page=r[3],author=r[4],license=r[5]); continue
    q=api(action='query',generator='search',gsrnamespace='6',gsrsearch=r[2]+' filetype:bitmap',gsrlimit=str(N*2),prop='imageinfo',iiprop='url|extmetadata|size',iiurlwidth='330',iiextmetadatafilter='LicenseShortName|Artist|Credit|NonFree|UsageTerms|ImageDescription')
    n=0
    for p in sorted(q.get('query',{}).get('pages',[]),key=lambda p:p.get('index',99)):
        ii=(p.get('imageinfo') or [{}])[0]; m=ii.get('extmetadata') or {}; ok=commons_license(m)
        if not ok or not ii.get('thumburl') or ii.get('width',0)<500: continue
        n+=garde(f'{r[1]}-{n}',ii['thumburl'].split('?')[0],page=ii['descriptionurl'],author=ok[1],license=ok[0],title=p['title'],desc=(m.get('ImageDescription') or {}).get('value','')[:300])
        if n>=N: break
    time.sleep(2); print(r[1],n,flush=True)
    if time.time()-T0>140*60: print('arrêt : temps'); break
json.dump(res,open(OUT+'/liste.json','w'),ensure_ascii=False)
with open(OUT+'/ATTRIBUTIONS.tsv','w',encoding='utf-8') as f:
    f.write('vignette\tfichier\tauteur\tlicence\n')
    for x in res: f.write('\t'.join([x['id'],x['page'] or x['url'],' '.join(x['author'].split()),x['license']])+'\n')
print(len(res),'vignettes')
