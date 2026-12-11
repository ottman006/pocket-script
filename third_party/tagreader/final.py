import numpy as np, sys, json, base64
sys.path.insert(0,'/tmp/dig')
from gen import *
from real import REAL
from sklearn.neural_network import MLPClassifier
X,Y=build(FONTS,150)
ra=[];rl=[]
for m,d in REAL:
    for _ in range(150):
        a=aug(m)
        if a is not None: ra.append(feat(a));rl.append(d)
X=np.vstack([X,np.array(ra)]);Y=np.concatenate([Y,rl])
print(X.shape)
clf=MLPClassifier((128,),activation='relu',max_iter=80,random_state=0,alpha=1e-4).fit(X,Y)
print('train acc',clf.score(X,Y))
W1,W2=clf.coefs_;b1,b2=clf.intercepts_
def q(W):
    s=float(np.abs(W).max()/127);return s,np.round(W/s).astype(np.int8)
s1,Q1=q(W1);s2,Q2=q(W2)
# quantized accuracy
def fwd(x):
    h=np.maximum(0,x@(Q1*s1)+b1);return h@(Q2*s2)+b2
print('quantized train acc',(fwd(X).argmax(1)==Y).mean())
out={'s1':s1,'s2':s2,'b1':[round(float(v),4) for v in b1],'b2':[round(float(v),4) for v in b2],
 'w1':base64.b64encode(Q1.T.tobytes()).decode(),   # row per hidden unit (128 x 560)
 'w2':base64.b64encode(Q2.T.tobytes()).decode()}   # row per class (10 x 128)
json.dump(out,open('/tmp/dig/model.json','w'));print(len(json.dumps(out)))
