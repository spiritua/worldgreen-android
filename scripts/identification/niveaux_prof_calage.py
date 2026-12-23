import json,numpy as np,sys; sys.path.insert(0,'/tmp/ml/scr2/scripts/identification')
from niveaux import basse,Espace
E=Espace('/tmp/ml/M_essai','/tmp/ml/frequences.json.gz'); few={l.split('\t')[0] for l in open('/home/claude/wg-camera/app/src/main/assets/identification/plantes.tsv') if l.rstrip('\n').endswith('\t?')}; FEW=np.array([n in few for n in E.names])
M=json.load(open('/tmp/ml/fia_cal.json')); lot=np.array([m['lot'] for m in M]); kn=np.array([bool(m['connu']) for m in M]); c,v,s=lot=='connu',lot=='venant',lot=='sans'; pl=np.load('/tmp/ml/fia_cal_filtre.npy')[:,0]>.5
f=lambda k,n:f'{100*k/max(n,1):.2f} ({100*basse(int(k),int(n)):.1f}) n={n}'
from sklearn.metrics import roc_auc_score as auc
for geo in (0,1):
    z=np.load(f'/tmp/ml/pro_cal_{geo}.npz'); a=np.load(f'/tmp/ml/abs_cal_{geo}.npz'); p,gm,gn,r,sp,ok,okg,zt,zm=(z[k] for k in ('p','gm','gn','r','sp','ok','okg','zt','zm')); same=E.gid[sp]==gn; d=zt-a['b']; sg=a['g']==gn
    print('== geo',geo,'AUC connu/inconnu',round(auc(kn[v],d[v]),3),'| nom absent juste (venant inconnues)',round(100*a['okn'][v&~kn].mean(),1),'genre',round(100*a['okgen'][v&~kn].mean(),1))
    res=[]
    for ts in (.9,.95,.98,.995):
        for dm in (-1,0,.01,.02,.03,.04,.05,.06,.08):
            S=(p>=ts)&(d>=dm)&~FEW[sp]&pl
            for tg in (.95,.98,.995):
                for dg in (-1,0,.01,.02,.03,.04):
                    G=~S&(gm>=tg)&same&pl&(sg|(d>=dg)); T=[]
                    for q in (c,v): x,y=S&q,G&q; T.append((ok[x].sum(),x.sum(),okg[y].sum(),y.sum(),q.sum()))
                    res.append((T,ts,dm,tg,dg,int(((S|G)&s).sum())))
    def pr(x): 
        T=x[0]; print(' ',x[1:],*(f'{n}: esp {100*t[1]/t[4]:.1f}% {f(t[0],t[1])} | tout {100*(t[1]+t[3])/t[4]:.1f}% {f(t[0]+t[2],t[1]+t[3])} ||' for n,t in zip(('connus','venant'),T)))
    for cible in (.90,.93,.95,.97,.98,.99):
        okk=[x for x in res if (lambda t:t[1]+t[3]>50 and t[1]>30 and (t[0]+t[2])/(t[1]+t[3])>=cible and t[0]/t[1]>=cible-.01)(x[0][1]) and (lambda t:(t[0]+t[2])/(t[1]+t[3])>=.99 and basse(int(t[0]),int(t[1]))>=.985)(x[0][0])]
        print(' cible venant',cible,len(okk))
        for x in sorted(okk,key=lambda x:-(x[0][0][1]+.5*x[0][0][3])/x[0][0][4]-(x[0][1][1]+.5*x[0][1][3])/x[0][1][4])[:2]: pr(x)
    for dm in (.02,.04): # espèce absente nommée ?
        q=v&(d<=-dm); print('  nom absent devant de',dm,':',round(100*q.sum()/v.sum(),1),'% juste',round(100*a['okn'][q].mean(),1),'genre',round(100*a['okgen'][q].mean(),1),'| connus :',round(100*(c&(d<=-dm)).sum()/c.sum(),2),'%')
