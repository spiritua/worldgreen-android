# professeur : indices à trois niveaux
exec(open('/tmp/ml/g1.py').read().split("if __name__")[0])
which,FB=sys.argv[4],sys.argv[5]; import math
M0=json.load(open(sys.argv[6])); H_=np.load('/tmp/ml/prof_tete.npz'); W_,b_,zt,rc_,used_=H_['w'],H_['b'],H_['z'].astype(np.float32),H_['rc'],H_['used']
fb=sorted(glob.glob(FB)); X=np.concatenate([np.load(f)['b'] for f in fb]).astype(np.float32); ids=sum((J(f.replace('.npz','.json.gz')) for f in fb),[]); pos={m['id']:i for i,m in enumerate(ids)}
sel=[i for i,m in enumerate(M0) if m['id'] in pos]; M=[M0[i] for i in sel]; X=X[[pos[m['id']] for m in M]]; X/=np.linalg.norm(X,axis=1,keepdims=True); print(which,len(M),'sur',len(M0))
o=np.argsort(rc_); rs=rc_[o]; st=np.searchsorted(rs,np.arange(K)); has=np.bincount(rc_,minlength=K)>0
def probs(x):
    a=x@W_+b_; a[:,~used_]=-1e3; lp=a-a.max(1,keepdims=True); lp-=np.log(np.exp(lp).sum(1,keepdims=True)); s=(x@zt.T)[:,o]; Z=np.full((len(x),K),-1.,np.float32); idx=np.unique(rs); Z[:,idx]=np.maximum.reduceat(s,np.searchsorted(rs,idx),axis=1); return np.maximum(lp,-20.72)+4*30*Z, Z
def lieu(P,M):
    for i,m in enumerate(M):
        z=zones(m)
        if z: a,b=IN[:,z].any(1),NE[:,z].any(1); w=np.where(a,1,np.where(b,np.where(cu,.8,.4),np.where(cu,.3,.1))); w[NONE]=1; q=P[i]*w; P[i]=q/q.sum()
    return P
TEMP=float(os.environ.get('WG_T','1'))
for geo in (0,1):
    parts=[]
    for a in range(0,len(M),2000):
        L,Z=probs(X[a:a+2000]); L=L/TEMP; L[:,~used_]=-1e3; P=np.exp(L-L.max(1,keepdims=True)); P/=P.sum(1,keepdims=True); mm=M[a:a+2000]
        if geo: P=lieu(P,mm)
        d=indices(P,mm,geo); t=d['sp']; d['zm']=Z.max(1); d['zt']=Z[np.arange(len(t)),t]; s=np.sort(P,1)[:,::-1]; d['m']=s[:,1].astype(float); pt=np.where(d['T']>=0,P[np.arange(len(t)),np.maximum(d['T'],0)],0); d['rang']=np.where(d['T']>=0,(P>pt[:,None]).sum(1),9999); parts.append(d)
    np.savez(f'/tmp/ml/pro_{which}_{geo}.npz',**{k:np.concatenate([p[k] for p in parts]) for k in parts[0]})
json.dump(M,open(f'/tmp/ml/pro_{which}.json','w'))
