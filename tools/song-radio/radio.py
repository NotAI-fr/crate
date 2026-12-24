import sys,json,re,math,os,random,itertools,numpy as np
from collections import Counter,defaultdict
D=sys.argv[1];mode=sys.argv[2]
T={x['path']:x for x in json.load(open(D+'/tags.json'))}
R=[x for x in json.load(open(D+'/all.json')) if 'v' in x and x['path'] in T]
V=np.array([x['v'] for x in R]);N=len(R);path=[x['path'] for x in R];tag=[T[p]['tags'] for p in path]
A=[p.split('/')[0] for p in path];B=[t.get('album',p) for t,p in zip(tag,path)]
bpm=(V[:,0]+1)/2*206;fold=np.array([b if b<=0 else 2**(math.log2(b/80)%1) for b in bpm])  # 1..2, half and double count as the same
ang=2*np.pi*np.log2(np.maximum(fold,1));Z=lambda x:(x-x.mean(0))/(x.std(0)+1e-9)
G={'tempo':np.c_[np.cos(ang),np.sin(ang)]*1.0,'tone':Z(V[:,1:8])/7**.5,'loud':Z(V[:,8:10])/2**.5,'chroma':Z(V[:,10:])/13**.5}
year=np.array([int((re.findall(r'\d{4}',t.get('date',''))or['0'])[0]) for t in tag])
simple=lambda s:re.sub(r'[^a-z0-9]','',s.lower())
def base(t):
    t=re.sub(r'\s*[\(\[].*','',t.get('title',''));return simple(re.sub(r'\b(v\d+|og|remix|demo|sped up|slowed|alt)\b.*','',t,flags=re.I))
S=[base(t) or p for t,p in zip(tag,path)]
split=lambda s:{simple(x) for x in re.split(r'[,;&/]| feat\.? | and ',s or '') if len(simple(x))>2}
cred=[split(t.get('artist','')+','+t.get('album_artist','')+','+','.join(re.findall(r'(?:feat|with|ft)\.?\s+([^\)\]]+)',t.get('title',''),re.I))) for t in tag]
comp=[split(t.get('composer','')) for t in tag]
na=Counter(A);own=Counter((A[i],c) for i in range(N) for c in comp[i]);nc=Counter(a for a,c in zip(A,comp) if c)
drop={c for (a,c),k in own.items() if nc[a]>=4 and k/nc[a]>.3}   # the performers themselves
prod=[c-drop for c in comp]
def dist(w,hub):
    X=np.hstack([G[k]*w[i] for i,k in enumerate(('tempo','tone','loud','chroma'))])
    q=(X**2).sum(1);d=np.sqrt(np.maximum(q[:,None]+q-2*X@X.T,0))
    if hub:
        r=np.sort(d,1)[:,1:11].mean(1);d=d/np.sqrt(r[:,None]*r)
    return d
same=np.array([[a==b for b in S] for a in S]);AA=np.array(A);BB=np.array(B);sA=AA[:,None]==AA;sB=BB[:,None]==BB
cr=np.array([[bool((x-{simple(b)})&(y))and a!=b or bool((y-{simple(a)})&x)and a!=b for y,b in zip(cred,A)] for x,a in zip(cred,A)])
sP=np.array([[bool(x&y) for y in prod] for x in prod])
hasP=np.array([bool(p) for p in prod]);dy=np.abs(year[:,None]-year);dy[(year==0)[:,None]|(year==0)]=4
dA=S and na
def bonus(d,wy,wc,wa):
    return d*(1+wy*np.minimum(dy,5)/5-wc*cr-wa*(sA|sB))
def score(d):
    # other artists only: do nearest songs share a producer more than any other artist's song does?
    e=d.copy();np.fill_diagonal(e,9e9);e[same]=9e9
    x=e.copy();x[sA]=9e9;x[:,~hasP]=9e9
    I=np.where(hasP)[0];top=np.argsort(x[I],1)[:,:10]
    p=np.mean(sP[I[:,None],top]);ok=(~sA)&hasP&hasP[:,None];ch=sP[ok].mean()
    ver=[];ch2=[]
    f=d.copy();np.fill_diagonal(f,9e9);rk=np.argsort(f,1)[:,:10]
    for i in range(N):
        o=[j for j in np.where(same[i])[0] if j!=i and A[j]==A[i]]
        if o: ver.append(any(j in rk[i] for j in o));ch2.append(1-(1-10/N)**len(o))
    t10=np.argsort(e,1)[:,:10];h=Counter(t10.ravel().tolist())
    return dict(producer=p/ch,producer_n=len(I),version=100*np.mean(ver),version_n=len(ver),album=sB[np.arange(N)[:,None],t10].mean()/((sB&~same).sum()/(N*N)),artist=100*sA[np.arange(N)[:,None],t10].mean(),hub=max(h.values()),never=N-len(h),yr=dy[np.arange(N)[:,None],t10].mean())
fmt=lambda s:'producer x%.2f (%d) version %.0f%% (%d) album x%.2f artist %.0f%% worst-repeat %d never %d year-gap %.1f'%(s['producer'],s['producer_n'],s['version'],s['version_n'],s['album'],s['artist'],s['hub'],s['never'],s['yr'])
if mode=='eval':
    print('songs',N,'chance year-gap %.1f'%dy.mean(),'producer names',len(set().union(*prod)),'bpm quartiles',np.percentile(bpm,[5,25,50,75,95]).round())
    ev=Z(V)/23**.5;q=(ev**2).sum(1);r1=np.sqrt(np.maximum(q[:,None]+q-2*ev@ev.T,0));print('ROUND ONE  ',fmt(score(r1)))
    res=[]
    for w in itertools.product((0,.5,1),(1,),(0,.5,1),(0,.5,1)):
        for hub in (0,1): res.append((w,hub,score(dist(w,hub))))
    res.sort(key=lambda r:-(r[2]['producer']/2+r[2]['version']/50+r[2]['album']/4))
    for w,h,s in res[:8]+res[-3:]: print(w,h,fmt(s))
    print('one group at a time');[print(' ',k,fmt(score(dist([float(i==j) for j in range(4)],0)))) for i,k in enumerate(G)]
    w,h,_=res[0];d=dist(w,1)
    for b in ((0,0,0),(.2,0,0),(.4,0,0),(.2,.15,0),(.2,.15,.1),(.4,.3,.1)): print('tags year,credits,artist',b,fmt(score(bonus(d,*b))))
else:
    w=[float(x) for x in sys.argv[3].split(',')];b=[float(x) for x in sys.argv[4].split(',')];out=sys.argv[5];os.makedirs(out,exist_ok=True)
    d=bonus(dist(w,1),*b);raw=dist([1]+w[1:],0);np.fill_diagonal(raw,0);unit=np.median(raw[raw>0])  # neighbours should also have a similar tempo
    en=Z(.6*Z(V[:,8])+.4*Z(V[:,2]))  # loudness and brightness
    arc=np.array([0,.1,.3,.5,.8,1,.9,.6,.3,0,-.3])*.9
    def pool(i,n,cap):
        o=[];c=Counter();s={S[i]}
        for j in np.argsort(d[i]):
            if j==i or S[j] in s or c[A[j]]>=cap or not 75<T[path[j]]['duration']<420: continue
            o.append(int(j));c[A[j]]+=1;s.add(S[j])
            if len(o)==n: break
        return o
    def cost(q,i):
        e=en[q]-en[i];climb=min(1,max(.35,(1.6-en[i])/.9));jump=raw[q[:-1],q[1:]]/unit
        same2=sum(A[a]==A[b]==A[c] for a,b,c in zip(q,q[1:],q[2:]))
        c=Counter(A[j] for j in q[1:])
        return 1.0*((e-arc*climb)**2).sum()+1.2*(jump**2).sum()+.5*np.maximum(np.abs(np.diff(e))-.6,0).sum()*2+1.5*d[i,q[1:]].sum()/d[i][np.argsort(d[i])[1:31]].mean()+1.5*same2+5*sum(max(0,k-3) for k in c.values())
    def order(i):
        P=pool(i,30,6);rng=random.Random(7);best=None
        for _ in range(12):
            q=[i]+rng.sample(P,10);c=cost(q,i)
            better=True
            while better:
                better=False
                for a in range(1,11):
                    for x in P:
                        r=q[:]
                        if x in r: k=r.index(x);r[k],r[a]=r[a],r[k]
                        else: r[a]=x
                        k=cost(r,i)
                        if k<c-1e-9: q,c,better=r,k,True
            if best is None or c<best[0]: best=(c,q)
        return best[1]
    ev=Z(V)
    def round1(i):
        o=[i];c=Counter();s={S[i]}
        for j in np.argsort(((ev-ev[i])**2).sum(1)):
            if j==i or S[j] in s or c[A[j]]>=3: continue
            o.append(int(j));c[A[j]]+=1;s.add(S[j])
            if len(o)==11: return o
    def stats(q):
        return 'neighbour jump %.2f, biggest energy step %.1f, energy '%((raw[q[:-1],q[1:]]/unit).mean(),np.abs(np.diff(en[q])).max())+' '.join('%+.1f'%x for x in en[q]-en[q[0]])
    rng=random.Random(3);J=lambda q:(raw[q[:-1],q[1:]]/unit).mean()
    print('neighbour jump, average over 100 starts: random songs %.2f, same artist shuffled %.2f'%(np.mean([J(rng.sample(range(N),11)) for _ in range(100)]),np.mean([J(rng.sample([j for j in range(N) if A[j]==A[i]],11)) for i in rng.sample(range(N),100)])))
    some=rng.sample(range(N),25);print('  the same for 25 starts: round 1 %.2f, round 2 %.2f'%(np.mean([J(round1(i)) for i in some]),np.mean([J(order(i)) for i in some])))
    hand=['Let It Go - Playboi','wokeuplikethis','LUV Tape/Do What I Want','You Was Right','3/Digits','Mexico/Pull Up','Usopp','Rockstar Lifestyle','Die Lit/Foreign','Unreleased/Tick-Tock','Carti/Location']
    h=[next((i for i in range(N) if x in path[i]),None) for x in hand]
    if None not in h: print('  handpicked Let It Go:',stats(h),'bpm',[round(80*fold[j]) for j in h],'rank of each from the start',[int((d[h[0]]<d[h[0],j]).sum()) for j in h[1:]])
    for a in sys.argv[6:]:
        name,part=a.split('=',1);m=[i for i in range(N) if part.lower() in path[i].lower()]
        if not m: print('NO SEED',a);continue
        i=m[0];q=order(i);print('\nSEED',path[i]);print(' round 1:',stats(round1(i)));print(' round 2:',stats(q))
        near=set(pool(i,10,3));print(' overlap with round 1:',len(set(q)&set(round1(i)))-1)
        for j in q: print('   %3.0f bpm %+.1f  %s  %s'%(80*fold[j],en[j]-en[i],year[j],path[j]))
        open(f'{out}/Radio 2 - {name}.m3u','w').write('#EXTM3U\n'+''.join(f'/storage/emulated/0/Music/{path[j]}\n' for j in q))
