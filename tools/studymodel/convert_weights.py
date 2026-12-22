# Orbax (official Google bucket) -> HF safetensors, text-only Gemma 3
import sys,re,orbax.checkpoint as ocp,jax,numpy as np,torch
from transformers import Gemma3TextConfig,Gemma3ForCausalLM
src,out,size=sys.argv[1:4]
C={'270m':dict(hidden_size=640,intermediate_size=2048,num_hidden_layers=18,num_attention_heads=4,num_key_value_heads=1,head_dim=256,query_pre_attn_scalar=256,sliding_window=512),
   '1b':dict(hidden_size=1152,intermediate_size=6912,num_hidden_layers=26,num_attention_heads=4,num_key_value_heads=1,head_dim=256,query_pre_attn_scalar=256,sliding_window=512)}[size]
cfg=Gemma3TextConfig(vocab_size=262144,max_position_embeddings=32768,rms_norm_eps=1e-6,tie_word_embeddings=True,attention_bias=False,bos_token_id=2,eos_token_id=[1,106],pad_token_id=0,**C)
t=ocp.PyTreeCheckpointer().restore(src)
sd={}
T=lambda x: torch.from_numpy(np.asarray(x).astype(np.float32))
for k,v in t.items():
    if 'vision' in k or 'siglip' in k.lower(): continue
    k=k.replace('transformer/','')
    if k=='embedder': sd['model.embed_tokens.weight']=T(v['input_embedding']); continue
    if k=='final_norm': sd['model.norm.weight']=T(v['scale']); continue
    m=re.match(r'layer_(\d+)/(.*)',k)
    if not m: print('skip',k); continue
    p=f'model.layers.{m[1]}.';n=m[2]
    if n=='attn/_key_norm': sd[p+'self_attn.k_norm.weight']=T(v['scale'])
    elif n=='attn/_query_norm': sd[p+'self_attn.q_norm.weight']=T(v['scale'])
    elif n=='attn/attn_vec_einsum': w=T(v['w']); sd[p+'self_attn.o_proj.weight']=w.permute(2,0,1).reshape(w.shape[2],-1)
    elif n=='attn/kv_einsum':
        w=T(v['w']); sd[p+'self_attn.k_proj.weight']=w[0].permute(0,2,1).reshape(-1,w.shape[2]); sd[p+'self_attn.v_proj.weight']=w[1].permute(0,2,1).reshape(-1,w.shape[2])
    elif n=='attn/q_einsum': w=T(v['w']); sd[p+'self_attn.q_proj.weight']=w.permute(0,2,1).reshape(-1,w.shape[1])
    elif n=='mlp/gating_einsum': w=T(v['w']); sd[p+'mlp.gate_proj.weight']=(w[0] if w.shape[2]==cfg.hidden_size else w[0].T); sd[p+'mlp.up_proj.weight']=(w[1] if w.shape[2]==cfg.hidden_size else w[1].T)
    elif n=='mlp/linear': sd[p+'mlp.down_proj.weight']=T(v['w']).T
    elif n in('post_attention_norm','post_ffw_norm','pre_attention_norm','pre_ffw_norm'):
        sd[p+{'post_attention_norm':'post_attention_layernorm','post_ffw_norm':'post_feedforward_layernorm','pre_attention_norm':'input_layernorm','pre_ffw_norm':'pre_feedforward_layernorm'}[n]+'.weight']=T(v['scale'])
    else: print('skip',k)
model=Gemma3ForCausalLM(cfg); r=model.load_state_dict({k:v.contiguous() for k,v in sd.items()},strict=False); print(r)
model.to(torch.bfloat16).save_pretrained(out)
import sentencepiece as spm
sp=spm.SentencePieceProcessor(model_file='dl/tok/tokenizer.model')
def ask(q):
    ids=[2,105]+sp.encode('user\n'+q)+[106]+sp.encode('\n')+[105]+sp.encode('model\n')
    o=model.generate(torch.tensor([ids]),max_new_tokens=90,do_sample=False)
    print(repr(sp.decode(o[0][len(ids):].tolist())))
ask('What is photosynthesis? Answer in two sentences.'); ask('ما هي عاصمة فرنسا؟')
