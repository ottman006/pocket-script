import cv2,numpy as np,sys
sys.path.insert(0,'/tmp')
# real digits from the photo using the prototype's mask logic (photo is nearly level: 0.8deg)
base=cv2.imread('/mnt/user-data/uploads/70c88312-image.jpg')[0:1530,:]
base=cv2.resize(base,None,fx=1000/2048*1.0,fy=1000/2048*1.0,interpolation=cv2.INTER_AREA)
hsv=cv2.cvtColor(base,cv2.COLOR_BGR2HSV);s=cv2.GaussianBlur(hsv[:,:,1],(5,5),0)
t,_=cv2.threshold(s,0,255,cv2.THRESH_BINARY+cv2.THRESH_OTSU);m=(s>t).astype(np.uint8)
n,lab,st,cen=cv2.connectedComponentsWithStats(m,8)
comps=[i for i in range(1,n) if st[i,4]>0.00025*m.size]
hs=sorted([max(st[i,2],st[i,3]) for i in comps],reverse=True);ref=np.median(hs[:4])
keep=[i for i in comps if 0.5*ref<=max(st[i,2],st[i,3])<=1.35*ref]
keep=[i for i in keep if st[i,4]>0.4*np.median([st[j,4] for j in keep])]
keep.sort(key=lambda i:st[i,0])
REAL=[]
for i,d in zip(keep,[3,2,1,4]):
    x,y,w,h=st[i,:4]; REAL.append(((lab[y:y+h,x:x+w]==i).astype(np.uint8),d))
if __name__=='__main__': print(len(keep),[(st[i,2],st[i,3]) for i in keep])
