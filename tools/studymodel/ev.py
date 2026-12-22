# usage: ev.py model n [adapter] ; greedy generation on held-out docs + metrics
import sys,json,torch,re,collections,random,sentencepiece as spm
from transformers import Gemma3ForCausalLM
from rouge_score import rouge_scorer
import sacrebleu
from common import *
sp=spm.SentencePieceProcessor(model_file=(sys.argv[1] if len(sys.argv)>1 else '../p270')+'/tokenizer.model')
class Tk:
    def tokenize(s,t): return norm(t).split()
R=rouge_scorer.RougeScorer(['rouge1','rouge2','rougeL'],tokenizer=Tk())
def picks(n,seed=3):
    D=[json.loads(l) for l in open('test.jsonl')]; random.Random(seed).shuffle(D); g=collections.defaultdict(list)
    for e in D:
        k=(e['task'],e['lang']+('-'+e['src'] if e['task']=='check' else ''))
        if len(g[k])<n and len(sp.encode(e['inp']))<480: g[k].append(e)
    return g
def score(t,e,o):
    r=e['out']; d={}
    if t=='card':
        q,_,a=o.partition('\n'); rq,_,ra=r.partition('\n'); a=a.split('\n')[0]
        s=norm(e['sent']); d['fmt']=float(bool(a) and q[-1:] in '?؟'); d['ans_in_sent']=float(bool(norm(a)) and norm(a) in s); d['ans_leak']=float(bool(norm(a)) and norm(a) in norm(q))
        d['q_ground']=ground(q,e['inp']); d['q_chrf']=sacrebleu.sentence_chrf(q,[rq]).score/100; d['a_f1']=R.score(ra,a)['rouge1'].fmeasure
        d['usable']=float(d['fmt'] and d['ans_in_sent'] and not d['ans_leak'] and d['q_ground']>=.7)
    elif t=='title': d=dict(r1=R.score(r,o)['rouge1'].fmeasure,chrf=sacrebleu.sentence_chrf(o,[r]).score/100,ground=ground(o,e['text']),exact=float(norm(o)==norm(r)),short=float(nw(o)<=9))
    elif t=='check': d=dict(acc=float(o.strip()==r),false_no=float(o.strip()=='no' and r!='no'),no_hit=float(o.strip()=='no' and r=='no')/max(1e-9,1),said_no=float(o.strip()=='no'))
    else:
        L=[x.lstrip('- ') for x in o.split('\n') if x.strip()]; s=R.score(r.replace('- ',''),' '.join(L)); d=dict(r1=s['rouge1'].fmeasure,r2=s['rouge2'].fmeasure,ground=min([ground(x,e['text']) for x in L] or [0]),n=len(L),ratio=nw(' '.join(L))/nw(e['text']))
    return d
def table(res):
    for k,v in sorted(res.items()):
        ks=v[0].keys(); print(k,len(v),' '.join(f'{x}={sum(d[x] for d in v)/len(v):.3f}' for x in ks))
if __name__=='__main__':
    torch.set_num_threads(int(sys.argv[4]) if len(sys.argv)>4 else 4)
    m=Gemma3ForCausalLM.from_pretrained(sys.argv[1],dtype=torch.bfloat16)
    if len(sys.argv)>3 and sys.argv[3]!='-':
        from peft import PeftModel; m=PeftModel.from_pretrained(m,sys.argv[3]).merge_and_unload()
    m.eval(); G=picks(int(sys.argv[2])); res={};out=[];NL=sp.encode('\n')
    for k,es in G.items():
        for i in range(0,len(es),16):
            b=es[i:i+16]; P=[[2,105]+sp.encode('user\n'+e['inp'])+[106]+NL+[105]+sp.encode('model\n') for e in b]; L=max(map(len,P))
            ids=torch.tensor([[0]*(L-len(p))+p for p in P]); am=(ids!=0).long()
            with torch.no_grad(): g=m.generate(input_ids=ids,attention_mask=am,max_new_tokens={'title':24,'check':4,'card':90,'points':200}[k[0]],do_sample=False)
            for e,x in zip(b,g):
                x=x[L:].tolist(); x=[t for t in x if t not in(0,)]; 
                for q in(106,1): 
                    if q in x: x=x[:x.index(q)]
                o=sp.decode(x).strip(); d=score(k[0],e,o); res.setdefault(k,[]).append(d); out.append(dict(k=k,inp=e['inp'],ref=e['out'],out=o,**d))
    table(res); json.dump(out,open('ev_out.json','w'),ensure_ascii=False,indent=0)
