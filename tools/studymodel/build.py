import json,random,re,collections,hashlib,glob
import pandas as pd,pyarrow.parquet as pq
from common import *
D='../dl/data/'; random.seed(7)
ex=collections.defaultdict(list)
def fixq(q): return re.sub(r'[\s؟?.:!]+$','',q)+('؟' if isar(q) else '?')
JOIN=lambda t: re.sub(r'(?<![.!?؟:])\s*\n(?!\s*\n)\s*',' ',t)
def add(split,task,src,doc,inp,out,sent=None):
    out=out.strip()
    if task=='card' and ground(out.split('\n')[0],inp)<0.6: return
    if task=='card' and set(re.findall(r'\d+',out))-set(re.findall(r'\d+',inp)): return
    if out: ex[split].append(dict(task=task,src=src,doc=doc,lang='ar' if isar(inp) else 'en',inp=prompt(task,inp,sent),text=inp,sent=sent,out=out))
# ---------- TyDi (Apache-2.0): headings/titles + question for the answer sentence
GEN=set(norm(x) for x in 'مراجع|المراجع|انظر أيضا|وصلات خارجية|المصادر|مصادر|هوامش|ملاحظات|روابط خارجية|معرض صور|التاريخ|تاريخ|أخرى|See also|References|External links|Notes|History|Overview|Further reading|Background|Description|Gallery|Bibliography|معلومات|نبذة|مقدمة|طالع أيضا|معرض الصور'.split('|'))
def tydi(df,split,seen):
    for d in df.itertuples():
        b=d.document_plaintext.encode(); key=d.document_title
        c=d.passage_answer_candidates
        if isinstance(c,dict): cand=list(zip(c['plaintext_start_byte'],c['plaintext_end_byte']))
        else: cand=[(x['plaintext_start_byte'],x['plaintext_end_byte']) for x in c]
        ps=[clean(b[s:e].decode('utf8','ignore')) for s,e in cand]
        a=d.annotations
        if isinstance(a,dict): ann=[(i,s,e) for i,s,e in zip(a['passage_answer_candidate_index'],a['minimal_answers_start_byte'],a['minimal_answers_end_byte'])]
        else: ann=[(x['passage_answer']['candidate_index'],x['minimal_answer']['plaintext_start_byte'],x['minimal_answer']['plaintext_end_byte']) for x in a]
        for i,s,e in ann:
            if i<0 or s<0 or i>=len(cand): continue
            ans=clean(b[s:e].decode('utf8','ignore')); p=ps[i]
            if not(1<=nw(ans)<=25) or not(12<=nw(p)<=260): continue
            q=clean(d.question_text); q=fixq(q)
            hit=[x for x in sents(p) if ans in x]
            if not hit or nw(q)<3: continue
            # context: sentences around the target
            ss=sents(p); k=ss.index(hit[0]); lo=max(0,k-2); ctx=' '.join(ss[lo:k+2])
            add(split,'card','tydi',key,ctx,q+'\n'+ans,hit[0]); break
        if key in seen: continue
        seen.add(key)
        # headings = short lines lying outside every passage candidate
        n=0
        for j,(s,e) in enumerate(cand):
            p=ps[j]
            if not(25<=nw(p)<=170): continue
            if j==0: h=re.sub(r'\s*\(.*?\)','',key)
            else:
                gap=b[cand[j-1][1]:s].decode('utf8','ignore').strip().split('\n')
                h=clean(gap[-1]) if gap and gap[-1].strip() else ''
            if not h or norm(h) in GEN or nw(h)>9 or len(h)<4 or '{' in h or '|' in h: continue
            if ground(h,p)<0.6: continue
            add(split,'title','tydi',key,p,h.rstrip(' :.')); n+=1
            if n>=4: break
def load_tydi():
    tr=[]
    for f in sorted(glob.glob(D+'tydi1_0*.parquet')):
        for lg in('arabic','english'): tr.append(pq.read_table(f,filters=[('language','=',lg)]).to_pandas())
    tr=pd.concat(tr); dv=pd.DataFrame([json.loads(l) for l in open(D+'tydi1_ar_dev.jsonl')])
    import ast
    dvd=set(dv.document_title); 
    if isinstance(dv.annotations.iloc[0],str):
        dv['annotations']=dv.annotations.map(ast.literal_eval); dv['passage_answer_candidates']=dv.passage_answer_candidates.map(ast.literal_eval)
    tr=tr[~tr.document_title.isin(dvd)]
    en=tr[tr.language=='english']; t=sorted(set(en.document_title)); random.shuffle(t); held=set(t[:len(t)//10])
    tydi(tr[~tr.document_title.isin(held)],'train',set()); tydi(en[en.document_title.isin(held)],'test',set()); tydi(dv,'test',set())
load_tydi(); print('tydi1')
testdocs={e['doc'] for e in ex['test']}
# TyDi secondary (gold passage), more Arabic questions
for f,split in(('tydi2_train.parquet','train'),):
    t=pd.read_parquet(D+f); t=t[t.id.str.startswith(('arabic','english'))]
    have={(e['out'].split('\n')[0]) for e in ex['train']}
    for r in t.itertuples():
        if r.title in testdocs: continue
        ans=clean(r.answers['text'][0]); p=clean(r.context); q=clean(r.question); q=fixq(q)
        ss=sents(p); hit=[x for x in ss if ans in x]
        if q in have or not hit or nw(p)<12 or nw(ans)>25 or nw(q)<3: continue
        k=ss.index(hit[0]); add('train','card','tydi2',r.title,' '.join(ss[max(0,k-2):k+2]),q+'\n'+ans,hit[0])
# ---------- ARCD (MIT)
arcd=json.load(open(D+'arcd.json'))['data']; 
for i,a in enumerate(arcd):
    sp='test' if i%10==0 else 'train'
    if a.get('title') in testdocs: sp='test'
    for p in a['paragraphs']:
        c=clean(p['context']); ss=sents(c)
        for q in p['qas']:
            ans=clean(q['answers'][0]['text']); hit=[x for x in ss if ans in x]
            if not hit or nw(ans)>25: continue
            k=ss.index(hit[0]); qq=fixq(clean(q['question'])).lstrip('- ')
            add(sp,'card','arcd',a.get('title','a%d'%i),' '.join(ss[max(0,k-2):k+2]),qq+'\n'+ans,hit[0])
# ---------- MedQuAD (CC-BY-4.0)
m=pd.read_parquet(D+"medquad.parquet"); m=m[m.answer.notna()&m.question_focus.notna()]
def sp_of(doc): return 'test' if int(hashlib.md5(str(doc).encode()).hexdigest(),16)%12==0 else 'train'
seenq=set()
for r in m.itertuples():
    sp=sp_of(r.question_focus); ans=r.answer
    if ans.lstrip().startswith('Key Points'):
        blocks=[re.sub(r'\s+',' ',b).strip() for b in re.split(r'\n\s*\n?\s*',ans)]
        blocks=[b for b in blocks if b][1:]
        kp=[re.sub(r'\s+',' ',x).strip() for x in re.split(r'(?:^|\s)-\s{1,3}(?=[A-Z])',blocks[0]) if x.strip()]
        ks=set(norm(k) for k in kp); secs=[];cur=None
        for b in blocks[1:]:
            if norm(b) in ks: cur=[b,''];secs.append(cur)
            elif cur is not None: cur[1]=(cur[1]+' '+re.sub(r'\s+-\s+',' ',b)).strip()
        secs=[(h,' '.join(sents(clean(t))[:6])) for h,t in secs]
        secs=[(h,t) for h,t in secs if nw(t)>=18 and 4<=nw(h)<=32 and ground(h,t)>=.6]
        i=0
        while i<len(secs):
            n=random.choice([1,1,2,3]); g=[]
            while i<len(secs) and len(g)<n and sum(nw(t) for _,t in g)<130: g.append(secs[i]); i+=1
            t='\n'.join(t if random.random()<.75 else h+' '+t for h,t in g); t=' '.join(t.split(' ')[:210])
            add(sp,'points','medquad',r.question_focus,t,'\n'.join('- '+h for h,_ in g))
        continue
    q=fixq(clean(r.question)).replace('What is (are)','What is'); q=q[0].upper()+q[1:]
    ss=sents(clean(re.sub(r'\s*\n\s*',' ',ans)))
    if (q in seenq) or not ss or not(6<=nw(ss[0])<=38) or r.question_type in('support groups','exams and tests') or 'http' in ss[0] or ss[0].endswith('?') or 'Phenotype Ontology' in ans[:400] or 'following' in ss[0] or ss[0].endswith(':'): continue
    if ground(r.question_focus,ss[0])<.6: continue
    if r.document_source=='GHR' and random.random()<.72: continue
    seenq.add(q); add(sp,'card','medquad',r.question_focus,' '.join(ss[:3]),q+'\n'+ss[0].rstrip('.'),ss[0])
# ---------- EASC (CC-BY-4.0): majority-voted sentences
for f,sp in(('EASC_train.csv','train'),('EASC_val.csv','train'),('EASC_test.csv','test')):
    for r in pd.read_csv(D+f).itertuples():
        ss=[s for s in sents(clean(JOIN(r.article_text.replace('\r','')))) if nw(s)>=4]
        S=[norm(str(getattr(r,'summary_'+c))) for c in'ABCDE']
        v=[sum(norm(s)[:60] in x for x in S) for s in ss]
        for width in((110,160,70) if sp=='train' else (120,)):
            i=0
            while i<len(ss):
                j=i;w=0
                while j<len(ss) and (w==0 or w+nw(ss[j])<=width): w+=nw(ss[j]); j+=1
                idx=list(range(i,j)); i=j
                if len(idx)<3: continue
                k=max(1,min(3,round(len(idx)/3))); best=sorted(idx,key=lambda x:(-v[x],x))[:k]
                best=[x for x in best if v[x]>=3 and nw(ss[x])<=45]
                if not best: continue
                add(sp,'points','easc',str(r.article_id),' '.join(ss[x] for x in idx),'\n'.join('- '+ss[x].rstrip('.').lstrip('-*ـ• ') for x in sorted(best)))
tr,te=ex['train'],ex['test']; td={e['doc'] for e in te}
tr=[e for e in tr if e['doc'] not in td or e['src']=='easc']
seen=set();u=[]
for e in tr:
    k=e['inp']+e['out']
    if k not in seen: seen.add(k);u.append(e)
tr=u
random.shuffle(tr);random.shuffle(te)
n=collections.Counter();u=[]
for e in tr:
    k=(e['task'],e['lang'])
    if e['task']=='title' and n[k]>=(5000 if k[1]=='ar' else 2500): continue
    n[k]+=1;u.append(e)
tr=u
for n,x in(('train',tr),('test',te)):
    open(n+'.jsonl','w').write('\n'.join(json.dumps(e,ensure_ascii=False) for e in x))
    print(n,len(x),collections.Counter((e['task'],e['lang'],e['src']) for e in x))
for t in('title','points','card'):
    for l in('ar','en'):
        for e in [e for e in tr if e['task']==t and e['lang']==l][:3]: print('=====',t,l,e['src'],'\n',e['inp'][:700],'\n--->',e['out'])
