from PIL import Image, ImageDraw, ImageFont
import os, sys
out = sys.argv[1]
S = 1024
img = Image.new("RGBA", (S, S), (0,0,0,0))
d = ImageDraw.Draw(img)
navy, amber, white = (30,58,95,255), (245,158,11,255), (255,255,255,255)
# rounded-square background
d.rounded_rectangle([40,40,S-40,S-40], radius=200, fill=navy)
# pocket: rectangle top with pointed bottom
L, R, T, B = 230, S-230, 300, 830
mid = S//2
pocket = [(L,T),(R,T),(R,700),(mid,B),(L,700)]
d.polygon(pocket, fill=amber)
# pocket flap stitching line
for x in range(L+40, R-40, 56):
    d.line([(x,T+50),(x+30,T+50)], fill=navy, width=14)
# </> glyph in navy
w = 34
cy = 545
d.line([(400,cy-80),(320,cy),(400,cy+80)], fill=navy, width=w, joint="curve")
d.line([(624,cy-80),(704,cy),(624,cy+80)], fill=navy, width=w, joint="curve")
d.line([(545,cy-110),(479,cy+110)], fill=navy, width=w)
# card sticking out of pocket (script page)
d.rounded_rectangle([330,170,694,300], radius=24, fill=white)
for i,yy in enumerate([205,245]):
    d.line([(370,yy),(654 - i*90,yy)], fill=navy, width=16)
img.save(os.path.join(out,"icon-1024.png"))
for name,px in [("mdpi",48),("hdpi",72),("xhdpi",96),("xxhdpi",144),("xxxhdpi",192)]:
    p = os.path.join(out,"res","mipmap-"+name); os.makedirs(p, exist_ok=True)
    img.resize((px,px), Image.LANCZOS).save(os.path.join(p,"ic_launcher.png"))
img.resize((512,512), Image.LANCZOS).save(os.path.join(out,"play-icon-512.png"))
