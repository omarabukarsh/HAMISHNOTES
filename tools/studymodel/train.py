import sys,json,random,time,math,torch,argparse,sentencepiece as spm
from transformers import Gemma3ForCausalLM
from peft import LoraConfig,get_peft_model,PeftModel
a=argparse.ArgumentParser(); a.add_argument('--base');a.add_argument('--out');a.add_argument('--steps',type=int);a.add_argument('--lr',type=float,default=4e-4);a.add_argument('--r',type=int,default=32);a.add_argument('--tok',type=int,default=2600);a.add_argument('--bench',action='store_true');a.add_argument('--wp',type=int,default=4);a.add_argument('--data',default='train.jsonl');a.add_argument('--resume')
a=a.parse_args(); torch.set_num_threads(4); random.seed(1); torch.manual_seed(1)
TOK=a.base+'/tokenizer.model'
sp=spm.SentencePieceProcessor(model_file=TOK); NL=sp.encode('\n')
def enc(e):
    p=[2,105]+sp.encode('user\n'+e['inp'])+[106]+NL+[105]+sp.encode('model\n'); o=sp.encode(e['out'])+[106]; return p,o
D=[json.loads(l) for l in open(a.data)]
w={'points':a.wp}; X=[]
for e in D:
    p,o=enc(e)
    if len(p)+len(o)<=520: X+= [(p,o,6. if e['task']=='check' else 1.)]*w.get(e['task'],1)
def batches():
    while True:
        random.shuffle(X)
        for i in range(0,len(X),2000):
            ch=sorted(X[i:i+2000],key=lambda x:len(x[0])+len(x[1])); bs=[];b=[];m=0
            for x in ch:
                l=len(x[0])+len(x[1])
                if b and max(m,l)*(len(b)+1)>a.tok: bs.append(b);b=[];m=0
                b.append(x);m=max(m,l)
            if b: bs.append(b)
            random.shuffle(bs); yield from bs
print('examples',len(X),'tokens/ep',sum(len(p)+len(o) for p,o,_ in X),flush=True)
m=Gemma3ForCausalLM.from_pretrained(a.base,dtype=torch.bfloat16,attn_implementation='sdpa')
if a.resume: m=PeftModel.from_pretrained(m,a.resume,is_trainable=True)
else: m=get_peft_model(m,LoraConfig(r=a.r,lora_alpha=a.r*2,lora_dropout=0.0,target_modules=['q_proj','k_proj','v_proj','o_proj','gate_proj','up_proj','down_proj']))
P=[p for p in m.parameters() if p.requires_grad]
for p in P: p.data=p.data.float()
opt=torch.optim.AdamW(P,lr=a.lr,weight_decay=0.01); base=m.base_model.model
t0=time.time();tl=0;tn=0;tk=0
for st,b in enumerate(batches()):
    if st>=a.steps: break
    for g in opt.param_groups: g['lr']=a.lr*min(1,(st+1)/60)*(0.5+0.5*math.cos(math.pi*st/a.steps)*0.95+0.0)
    L=-(-max(len(p)+len(o) for p,o,_ in b)//16)*16; ids=torch.zeros(len(b),L,dtype=torch.long); lab=torch.full((len(b),L),-100); wt=torch.ones(len(b),L)
    for i,(p,o,ww) in enumerate(b): s=p+o; ids[i,:len(s)]=torch.tensor(s); lab[i,len(p):len(s)]=torch.tensor(o); wt[i]=ww
    with torch.autocast('cpu',dtype=torch.bfloat16):
        h=base.model(input_ids=ids,use_cache=False).last_hidden_state[:,:-1]; y=lab[:,1:]; k=y!=-100
        lg=base.lm_head(h[k])
    ws=wt[:,1:][k]; loss=(torch.nn.functional.cross_entropy(lg.float(),y[k],reduction='none')*ws).sum()/ws.sum(); loss.backward(); torch.nn.utils.clip_grad_norm_(P,1.0); opt.step(); opt.zero_grad()
    tl+=loss.item();tn+=1;tk+=ids.numel()
    if (st+1)%(5 if a.bench else 25)==0: print(f'step {st+1}/{a.steps} loss {tl/tn:.3f} {tk/(time.time()-t0):.0f} tok/s {time.time()-t0:.0f}s',flush=True);tl=tn=0
    if (st+1)%250==0 and not a.bench: m.save_pretrained(a.out+'-ck')
if not a.bench:
    import shutil; m.save_pretrained(a.out); mm=m.merge_and_unload(); mm.save_pretrained(a.out+'-merged'); shutil.copy(TOK,a.out+'-merged/'); print('DONE',flush=True)
