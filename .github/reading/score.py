# يقارن الناتج بالنص الصحيح: خطأ الحروف (مع الترتيب)، خلايا الجداول، الأسهم، المعادلات، العناوين والبنود
import json,sys,re,os,unicodedata
d=sys.argv[1]; T=json.load(open(d+'/truth.json'))
def lev(a,b):
    p=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        q=[i]
        for j,y in enumerate(b,1): q.append(min(q[-1]+1,p[j]+1,p[j-1]+(x!=y)))
        p=q
    return p[-1]
n=lambda s:re.sub(r'\s+','',re.sub('[\u2063\u200b-\u200f#•|]','',s.replace('ـ','')))
fm=json.load(open(d+'/formula_text.json')) if os.path.exists(d+'/formula_text.json') else {}
def flat(b,o):
    for x in b:
        if x['k']=='c': [flat(c,o) for c in x['c']]
        else: o.append(x)
    return o
def grade(name,kind):
    f=f'{d}/{name}.{kind}.txt'
    if not os.path.exists(f): return None
    s=open(f).read(); bl=[x for x in s.split('\n\n')]; t=flat(T[name]['b'],[]); r={}
    txt=''.join(x['t'] if x['k'] in 'hp' else ''.join(x['i']) if x['k']=='l' else '' for x in t)
    if not any(x['k'] in 'aft' for x in t): r['cer']=round(lev(n(s),n(txt))/len(n(txt)),3)
    else: # النص وحده دون الجداول والمعادلات والأسهم
        body='\n\n'.join(b for b in bl if '|' not in b and not (b.startswith('\u2063') and '•' not in b)) if 'new' in kind else None
        if body is not None and txt: r['cer']=round(lev(n(body),n(txt))/len(n(txt)),3)
    H=[n(x['t']) for x in t if x['k']=='h']; g=[n(b) for b in bl if b.startswith('# ')]
    r['head']=f"{sum(any(lev(a,b)<=.3*len(b) for a in g) for b in H)}/{len(H)}"+(f"+{len(g)-len(H)}" if len(g)>len(H) else '')
    I=[n(i) for x in t if x['k']=='l' for i in x['i']]
    if I: g=[n(b) for b in bl]; r['items']=f"{sum(any(lev(a,b)<=.3*len(b) for a in g) for b in I)}/{len(I)}"
    for x in t:
        if x['k']=='t':
            g=[[n(c) for c in l.split('|')] for b in bl if '|' in b for l in b.split('\n')]; ok=tot=0
            for i,row in enumerate(x['rows']):
                for j,c in enumerate(row): tot+=1; ok+= i<len(g) and j<len(g[i]) and g[i][j]==n(c)
            r['cells']=f'{ok}/{tot}'
        if x['k']=='a':
            E=set()
            for b in bl:
                for sep,rev in (('→',0),('←',0)):
                    q=[n(z) for z in b.split(sep)]
                    if len(q)>1: E|={(a,c) for a,c in zip(q,q[1:])}
            G={(n(a),n(b)) for a,b in x['links']}; near=lambda e:any(lev(e[0],g[0])<=.3*len(g[0]) and lev(e[1],g[1])<=.3*len(g[1]) for g in G)
            hit=sum(any(lev(e[0],g[0])<=.3*len(g[0]) and lev(e[1],g[1])<=.3*len(g[1]) for e in E) for g in G); r['arrows']=f'{hit}/{len(G)}'+(f' wrong {sum(not near(e) for e in E)}' if any(not near(e) for e in E) else '')
    F=[x['x'] for x in t if x['k']=='f']
    if F: r['formulas']=f"{sum(any(n(fm.get(x,'?'))==n(b) for b in bl) for x in F)}/{len(F)}"
    return r
kinds=['image.old','image.new','typed.old','typed.new']
for name in T:
    for k in kinds:
        g=grade(name,k)
        if g: print(f'{name:16}{k:11}',' '.join(f'{a}={b}' for a,b in g.items()))
