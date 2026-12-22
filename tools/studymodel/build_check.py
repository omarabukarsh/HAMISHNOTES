"""مهمة check: هل يوافق المصدر الجملة؟ yes / no / unknown.
الإنجليزية: VitaminC (CC-BY-SA 3.0). العربية (وبعض الإنجليزية): جمل TyDi نفسها بعد تغيير رقم أو اسم أو نفي بالكود."""
import json,random,re,collections
from common import *
random.seed(11); D='../dl/vitc/'
out={'train':[],'test':[]}
def add(sp,src,doc,ev,cl,lab): out[sp].append(dict(task='check',src=src,doc=doc,lang='ar' if isar(cl) else 'en',inp=prompt('check',ev,cl),text=ev,sent=cl,out=lab))
L={'SUPPORTS':'yes','REFUTES':'no','NOT ENOUGH INFO':'unknown'}
ptb=lambda s: clean(re.sub(r"\s+(n't|'s|'re|'ve)\b",r'\1',s.replace('-LRB- ','(').replace(' -RRB-',')').replace('-LRB-','(').replace('-RRB-',')').replace('``','"').replace("''",'"')))
pages=set()
for f,sp,cap in(('dev','test',250),('train','train',2700)):
    n=collections.Counter(); rows=[json.loads(l) for l in open(D+f+'.jsonl') if l.startswith('{')]; random.shuffle(rows)
    for r in rows:
        lab=L[r['label']]; c=ptb(r['claim']); e=ptb(r['evidence'])
        if n[lab]>=cap or not 4<=nw(c)<=35 or not 6<=nw(e)<=90: continue
        if sp=='test': pages.add(r['page'])
        elif r['page'] in pages: continue
        n[lab]+=1; add(sp,'vitaminc',r['page'],e,c,lab)
NUM=re.compile(r'(?<![\w.,])\d{1,4}(?:[.,]\d+)?(?![\w.,]*\d)')
AI=str.maketrans('0123456789','٠١٢٣٤٥٦٧٨٩')
def othernum(x):
    v=float(x.replace(',','.')); 
    if len(x)==4 and x.isdigit(): return str(int(x)+random.choice([-1,1])*random.choice([1,2,3,5,9,10,20,50,100]))
    if '.' in x or ',' in x: return f'{max(.1,v*random.choice([.5,1.5,2,3])):.1f}'
    return str(max(1,int(v*random.choice([2,3,.5]))+random.choice([0,1,3])))
def neg(s):
    for a,b in((r' هي ',' ليست '),(r' هو ',' ليس '),(r' (?=(?:ي)[\u0621-\u064A]{3,} )',' لا '),(r' كان ',' لم يكن '),(r'\b(is|are|was|were|can|has been) ',r'\1 not ')):
        t=re.sub(a,b,s,count=1)
        if t!=s: return t
def para(s):
    # صياغة أقصر للجملة نفسها
    s=re.sub(r'\s*\([^)]*\)','',s)
    if random.random()<.5:
        p=re.split(r'[،,؛;]\s',s)
        if len(p)>1 and nw(p[0])>=5: s=p[0]
    if random.random()<.25: s=s.translate(AI) if isar(s) else s
    return s.rstrip(' .')
for sp,cap in(('train',{'ar':1700,'en':450}),('test',{'ar':150,'en':60})):
    docs=collections.defaultdict(list); seen=set()
    for l in open(sp+'.jsonl'):
        e=json.loads(l)
        if e['src'] in('tydi','tydi2','arcd') and e['text'] not in seen: seen.add(e['text']); docs[e['doc']].append((e['text'],e['lang']))
    items=[(d,t,lg) for d,ts in docs.items() for t,lg in ts]; random.shuffle(items); n=collections.Counter()
    for d,t,lg in items:
        ss=[s for s in sents(t) if 5<=nw(s)<=40]
        if not ss or nw(t)>110 or all(n[lg,k]>=cap[lg] for k in('yes','no','unknown')): continue
        s=random.choice(ss); lab=min(('yes','no','unknown'),key=lambda k:(n[lg,k],random.random()))
        if lab=='yes': c=para(s)
        elif lab=='no':
            c=para(s); m=list(NUM.finditer(c)); ents=[a for a in ( ' '.join(w) for w in zip(c.split(),c.split()[1:])) ]
            if m and random.random()<.7:
                x=random.choice(m); y=othernum(x.group())
                if y==x.group() or y in t: continue
                c=c[:x.start()]+y+c[x.end():]
            else:
                c=neg(' '+c+' '); 
                if not c or re.search(r'(لا|لم|ليس|ليست|لن|not|no)\s+(لا|لم|ليس|not|no)\b',c): continue
                c=c.strip()
        else:
            o=[x for x,l2 in docs[d] if x!=t and l2==lg] or [random.choice(items)[1]]
            cs=[x for x in sents(random.choice(o)) if 5<=nw(x)<=35 and x not in t]
            if not cs: continue
            c=para(random.choice(cs))
            if ground(c,t)>.75 or isar(c)!=(lg=='ar'): continue
        n[lg,lab]+=1; add(sp,'swap',d,t,c,lab)
for sp in out:
    old=[l for l in open(sp+'.jsonl').read().split('\n') if l and '"task": "check"' not in l]
    new=[json.dumps(e,ensure_ascii=False) for e in out[sp]]; al=old+new; random.shuffle(al); open(sp+'.jsonl','w').write('\n'.join(al))
    print(sp,len(al),collections.Counter((e['lang'],e['src'],e['out']) for e in out[sp]))
for e in random.sample([e for e in out['train'] if e['lang']=='ar'],7)+random.sample([e for e in out['train'] if e['lang']=='en'],3): print('----',e['out'],e['src'],'\n',e['text'][:330],'\n>>',e['sent'])
