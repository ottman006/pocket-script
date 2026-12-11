import numpy as np, cv2, random, os, sys
from PIL import Image, ImageDraw, ImageFont
sys.path.insert(0,'/tmp/dig')
from fonts import FONTS
from feat import feat
rng=np.random.default_rng(1); random.seed(1)
def glyph(path,d,size=260):
    f=ImageFont.truetype(path,size); im=Image.new('L',(size*2,size*2),0); dr=ImageDraw.Draw(im); dr.text((size//2,size//2),str(d),font=f,fill=255)
    a=np.array(im); ys,xs=np.where(a>128); return (a[ys.min():ys.max()+1,xs.min():xs.max()+1]>128).astype(np.uint8)
def aug(m):
    h,w=m.shape
    sx=rng.uniform(0.5,1.1) if rng.random()<0.8 else 1.0   # condensed look
    m=cv2.resize(m,(max(8,int(w*sx)),h),interpolation=cv2.INTER_LINEAR)
    k=int(rng.integers(-9,10))                              # weight
    if k>0: m=cv2.dilate(m,np.ones((k,k),np.uint8))
    elif k<0: m=cv2.erode(m,np.ones((-k,-k),np.uint8))
    if m.sum()<50: return None
    p=60; m=cv2.copyMakeBorder(m,p,p,p,p,cv2.BORDER_CONSTANT,value=0); H,W=m.shape
    ang=rng.normal(0,2.5); sh=rng.normal(0,0.04)           # leftover tilt and slant
    M=np.array([[1,sh,0],[0,1,0]],np.float32)
    M2=cv2.getRotationMatrix2D((W/2,H/2),ang,1.0)
    m=cv2.warpAffine(m,M,(W,H)); m=cv2.warpAffine(m,M2,(W,H))
    if rng.random()<0.5:                                    # rough edges
        n=rng.normal(0,1,m.shape).astype(np.float32); b=cv2.GaussianBlur(m.astype(np.float32),(0,0),rng.uniform(1,4))
        m=((b+0.25*cv2.GaussianBlur(n,(0,0),3)*3)>0.5).astype(np.uint8)
    if rng.random()<0.12:                                   # part of the digit washed out
        ys,xs=np.where(m>0)
        if len(xs)>0:
            cx,cy=rng.integers(xs.min(),xs.max()),rng.integers(ys.min(),ys.max()); cv2.circle(m,(int(cx),int(cy)),int(rng.integers(8,40)),0,-1)
    return m
def build(fonts,n_per):
    X=[];Y=[]
    for f in fonts:
        gl={d:glyph(f,d) for d in range(10)}
        for d in range(10):
            for _ in range(n_per):
                m=aug(gl[d])
                if m is None: continue
                v=feat(m)
                if v is not None: X.append(v);Y.append(d)
    return np.array(X,np.float32),np.array(Y)
if __name__=='__main__':
    X,Y=build(FONTS,40); print(X.shape)
