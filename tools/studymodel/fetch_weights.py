import json,urllib.request,urllib.parse,os,sys
pre,out=sys.argv[1:3]
u=f"https://storage.googleapis.com/storage/v1/b/gemma-data/o?prefix={pre}/&fields=items(name,size)"
for o in json.load(urllib.request.urlopen(u))["items"]:
    if "$folder$" in o["name"]: continue
    p=os.path.join(out,o["name"][len(pre)+1:]); os.makedirs(os.path.dirname(p),exist_ok=True)
    urllib.request.urlretrieve("https://storage.googleapis.com/gemma-data/"+urllib.parse.quote(o["name"]),p)
    assert os.path.getsize(p)==int(o["size"]),p
print("ok",out)
