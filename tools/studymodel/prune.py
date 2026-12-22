# Keep Arabic, symbols, Greek and the most common ASCII pieces; drop the other languages' vocabulary.
# usage: prune.py hf_dir tokenizer.model out_dir n_ascii
import sys,os,json,torch,sentencepiece as spm
from sentencepiece import sentencepiece_model_pb2 as pb
from transformers import Gemma3ForCausalLM
src,tok,out,N=sys.argv[1],sys.argv[2],sys.argv[3],int(sys.argv[4])
m=pb.ModelProto(); m.ParseFromString(open(tok,'rb').read())
def keep(i,p):
    global n
    if i<494: return True          # control, turn, whitespace and byte pieces keep their ids
    if p.type!=1: return False
    s=p.piece.replace('▁','')
    if not s: return True
    if all(ord(c)<128 for c in s):
        if any(c.isalpha() for c in s): n+=1; return n<=N
        return True
    if any('\u0600'<=c<='\u06ff' or '\u0750'<=c<='\u077f' or '\ufb50'<=c<='\ufdff' or '\ufe70'<=c<='\ufeff' for c in s): return True
    if not any(c.isalpha() for c in s): return True
    return len(s)==1 and ord(s)<0x250 or all('\u0370'<=c<='\u03ff' for c in s)
n=0; ids=[i for i,p in enumerate(m.pieces) if keep(i,p)]
while len(ids)%64: ids.append(next(i for i in range(len(m.pieces)-1,0,-1) if i not in set(ids)))
ps=[m.pieces[i] for i in ids]; q=pb.ModelProto(); q.CopyFrom(m); del q.pieces[:]; q.pieces.extend(ps); q.trainer_spec.vocab_size=len(ids)
os.makedirs(out,exist_ok=True); open(out+'/tokenizer.model','wb').write(q.SerializeToString())
g=Gemma3ForCausalLM.from_pretrained(src,dtype=torch.bfloat16); e=g.model.embed_tokens.weight.data[ids].clone()
g.config.vocab_size=len(ids); h=Gemma3ForCausalLM(g.config).to(torch.bfloat16); sd=g.state_dict(); sd['model.embed_tokens.weight']=e; sd['lm_head.weight']=e; h.load_state_dict(sd); h.tie_weights(); h.save_pretrained(out)
a=spm.SentencePieceProcessor(model_file=tok); b=spm.SentencePieceProcessor(model_file=out+'/tokenizer.model'); print('vocab',len(ids),'ascii',min(n,N))
A=B=same=bad=0
for l in list(open('train.jsonl'))[:3000]:
    t=json.loads(l)['inp']; x,y=a.encode(t),b.encode(t); A+=len(x);B+=len(y);same+=[ids[i] for i in y]==x; bad+=b.decode(y)!=a.decode(x)
print('tokens',A,'->',B,'identical',same/3000,'decode diff',bad)
def ask(t):
    i=[2,105]+b.encode('user\n'+t)+[106]+b.encode('\n')+[105]+b.encode('model\n'); o=h.generate(torch.tensor([i]),max_new_tokens=40,do_sample=False); print(b.decode(o[0][len(i):].tolist()))
ask('ما هي عاصمة فرنسا؟'); ask('What is photosynthesis? One sentence.')
