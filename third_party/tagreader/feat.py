import numpy as np, cv2
GW,GH=20,28; MAXW,MAXH=16,24
def feat(mask):
    """mask: 2D uint8 (0/1) of one digit. -> float vector GW*GH"""
    ys,xs=np.where(mask>0)
    if len(xs)==0: return None
    c=mask[ys.min():ys.max()+1, xs.min():xs.max()+1].astype(np.float32)
    h,w=c.shape; s=min(MAXH/h, MAXW/w)
    nw,nh=max(1,int(round(w*s))),max(1,int(round(h*s)))
    r=cv2.resize(c,(nw,nh),interpolation=cv2.INTER_AREA)
    g=np.zeros((GH,GW),np.float32); y0=(GH-nh)//2; x0=(GW-nw)//2
    g[y0:y0+nh,x0:x0+nw]=r
    return g.ravel()
