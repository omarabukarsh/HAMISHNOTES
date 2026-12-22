import re
AR=re.compile(r'[\u0621-\u064A]')
TASHKEEL=re.compile(r'[\u064B-\u0652\u0670\u0640]')
def norm(s):
    s=TASHKEEL.sub('',s.lower()); s=re.sub('[أإآٱ]','ا',s).replace('ى','ي').replace('ة','ه')
    return re.sub(r'[^\w\u0621-\u064A]+',' ',s).strip()
def isar(s): a=len(AR.findall(s)); return a*2>=len(re.findall('[A-Za-z]',s)) and a>0
def clean(s):
    s=re.sub(r"<[^>\n]{0,200}>",'',s); s=re.sub(r'\[(?:\d+|[a-z]|بحاجة[^\]]*|citation needed|note \d+)\]','',s)
    s=re.sub(r'[\u200b-\u200f\u202a-\u202e\u2060-\u206f\ufeff]','',s); s=re.sub(r'[ \t\u00a0]+',' ',s); s=re.sub(r' +([,.;:،؛؟!)])',r'\1',s)
    return s.strip()
ABBR=re.compile(r'(?:\b(?:e\.g|i\.e|Dr|Mr|Mrs|Ms|St|vs|etc|Fig|No|U\.S|Inc|al|approx)|\b[A-Za-z]|(?<!\w)[\u0621-\u064A]|\d)$')
def sents(t):
    out=[];st=0
    for m in re.finditer(r'[.!?؟…]+["”»)]*(?=\s|$)|\n+|(?<=[\u0621-\u064A"»)])\.(?=[\u0621-\u064A])',t):
        if m.group()[0]=='.' and m.end()<len(t) and t[m.end()]!='\n' and ABBR.search(t[st:m.start()]) and not (t[m.start()-1].isdigit() and t[m.end():m.end()+2].strip()[:1].isalpha()): continue
        s=t[st:m.end()].strip(); st=m.end()
        if s: out.append(s)
    if t[st:].strip(): out.append(t[st:].strip())
    return out
def nw(s): return len(s.split())
STOP=set(norm('في من على إلى عن مع أن إن هو هي هذا هذه التي الذي ما كان كانت و أو ثم لا لم قد كل بين بعد قبل عند the a an of in on to and or for is are was were by with as at from that this it its be what who when where which how').split())
def cw(s):
    r=[]
    for w in norm(s).split():
        if w in STOP or len(w)<2: continue
        for p in ('وال','بال','كال','فال','ال','لل'):
            if w.startswith(p) and len(w)-len(p)>=3: w=w[len(p):]; break
        r.append(w)
    return r
def ground(out,src):
    a=cw(out); 
    if not a: return 0.
    b=set(cw(src)); pre={x[:4] for x in b if len(x)>=4}
    return sum(x in b or (len(x)>=5 and x[:4] in pre) for x in a)/len(a)
def prompt(task,text,sent=None):
    return f"{task}\n{text}" + (f"\n>> {sent}" if sent else '')
