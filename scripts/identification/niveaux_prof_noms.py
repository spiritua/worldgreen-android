# professeur + noms des espèces absentes : à quel point un nom absent bat-il l'espèce proposée ?
exec(open('/tmp/ml/g3.py').read().split("for geo in (0,1):\n    parts")[0])
rows=sum((json.load(open(f'/tmp/ml/np/np_{i}.json')) for i in range(4)),[]); ZA=np.concatenate([np.load(f'/tmp/ml/np/np_{i}.npz')['z'] for i in range(4)]).astype(np.float32); ZA/=np.linalg.norm(ZA,axis=1,keepdims=True); an=sorted({a for a,_ in rows}); ai={a:i for i,a in enumerate(an)}; ra=np.array([ai[a] for a,_ in rows]); o2=np.argsort(ra,kind='stable'); ZA=ZA[o2]; ra=ra[o2]; st=np.flatnonzero(np.r_[True,ra[1:]!=ra[:-1]]); print('absentes nommées',len(an),'noms',len(rows))
import sqlite3
con=sqlite3.connect('/tmp/ml/w/catalogue.db'); Z3=np.zeros((len(an),len(cs)),bool); ci={c:i for i,c in enumerate(cs)}
for i,a in enumerate(an):
    r=con.execute('select native,introduced from species where name=?',(a,)).fetchone()
    for x in ((r[0] or '')+','+(r[1] or '')).split(','):
        if x in ci: Z3[i,ci[x]]=1
Z2=np.stack([Z3[:,R2==R2[j]].any(1) for j in range(len(cs))],1); GA=np.array([GI.get(a.split(' ')[0],-1) for a in an]); ag=[a.split(' ')[0] for a in an]; tn=[m['name'] or '' for m in M]
for geo in (0,1):
    B_,I_,GB=[],[],[]
    for a in range(0,len(M),1000):
        s=np.maximum.reduceat(X[a:a+1000]@ZA.T,st,axis=1)
        if geo:
            for i,m in enumerate(M[a:a+1000]):
                z=zones(m)
                if z: s[i]+=np.where(Z3[:,z].any(1),0,np.where(Z2[:,z].any(1),np.log(.4),np.log(.1)))/120
        j=np.argmax(s,1); B_.append(s[np.arange(len(s)),j]); I_.append(j)
    b=np.concatenate(B_); j=np.concatenate(I_); np.savez(f'/tmp/ml/abs_{which}_{geo}.npz',b=b,j=j,okn=np.array([an[x]==t for x,t in zip(j,tn)]),okgen=np.array([ag[x]==t.split(' ')[0] for x,t in zip(j,tn)]),g=GA[j])
json.dump(an,open('/tmp/ml/absentes.json','w'))
