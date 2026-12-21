import cv2,numpy as np,json,sys
o=sys.argv[1]; t=json.load(open(o+'/truth.json')); rng=np.random.default_rng(3)
for k,v in t.items():
    p=f'{o}/{k}.png'; im=cv2.imread(p); h,w=im.shape[:2]
    if v['bad']:
        M=cv2.getRotationMatrix2D((w/2,h/2),1.2,1); im=cv2.warpAffine(im,M,(w,h),borderValue=(255,255,255)); im=cv2.GaussianBlur(im,(0,0),1.6)
        g=np.linspace(.72,1,w)[None,:,None]; im=im*g+rng.normal(0,7,im.shape)
    else: im=im+rng.normal(0,2,im.shape)
    cv2.imwrite(f'{o}/{k}.jpg',np.clip(im,0,255).astype('uint8'),[1,82])
