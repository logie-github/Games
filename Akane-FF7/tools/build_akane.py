import json, math, base64, io, copy
from PIL import Image, ImageDraw
M=json.load(open('models.json'))['aerith']
atlas=Image.open('rip/Aerith_Gainsborough/Aerith/VTX Bake.png').convert('RGBA'); W,H=atlas.size
def samp(u,v):
    return atlas.getpixel((min(W-1,max(0,int(u*W))),min(H-1,max(0,int((1-v)*H)))))[:3]
def hx(s): s=s.lstrip('#'); return tuple(int(s[i:i+2],16)/255 for i in (0,2,4))

SKIN=hx('fbbea2'); CARDI=hx('c9a0b0'); CARDI_D=hx('b0869a'); BLOUSE=hx('fbf1e4'); SKIRT=hx('6c4b5c'); SHOE=hx('4a3022'); TIE=hx('3a2630')
SRC={'f8a787':'skin','990f0f':'cardi','969696':'cardi_d','dc9100':'cuff','d59c9c':'dress','59350c':'hair','4f341d':'shoe'}

tree=copy.deepcopy(M['tree'])
geoms={}
def find(n,name):
    if name in n['name']: return n
    for c in n['children']:
        r=find(c,name)
        if r: return r
root=tree[0]
def part(name): return find(root,name)

# ---- per-mesh colour rules --------------------------------------------------
def color_for(meshname,kind):
    if kind=='hair': return None
    if 'uparm' in meshname or 'foarm' in meshname:
        if kind in ('cardi','cardi_d','skin','cuff'):
            if meshname.endswith('foarm') and kind in('cuff',): return CARDI_D
            if kind=='cardi_d': return CARDI_D
            return CARDI
    if 'chest' in meshname:
        return {'cardi':CARDI,'dress':BLOUSE,'skin':SKIN}.get(kind,SKIN)
    if 'head' in meshname:
        return {'skin':SKIN,'dress':TIE}.get(kind,SKIN)
    if 'hand' in meshname: return SKIN
    if 'hip' in meshname and 'l_hip' not in meshname and 'r_hip' not in meshname: return SKIRT
    if 'femur' in meshname: return SKIRT
    if 'tibia' in meshname:
        return {'dress':SKIRT,'skin':SKIN,'shoe':SHOE}.get(kind,SKIN)
    if 'foot' in meshname: return SHOE
    return {'skin':SKIN}.get(kind,SKIN)

HAIR_CLAMP=0.15
def shade_hair(y):  # mild vertical two-tone like the hand-painted originals
    return 1.0 if y>3.0 else 0.9 if y>0.8 else 0.78

def convert_mesh(nodename,geom):
    out=[]
    for g in M['geoms'][geom]:
        pos,uv=g['pos'],g['uv']; nt=len(pos)//9
        mat=g['material']
        if not mat.startswith('vertex'):
            out.append({'mat':{'auha':'eyeA','auhb':'eyeB','auhc':'mouth'}[mat[:4]],'pos':pos,'uv':uv,'col':[1,1,1]*(len(pos)//3),'tag':[0]*(len(pos)//3)}); continue
        P=[];U=[];C=[];T=[]
        for t in range(nt):
            u=sum(uv[t*6+k*2] for k in range(3))/3; v=sum(uv[t*6+k*2+1] for k in range(3))/3
            key='%02x%02x%02x'%samp(u,v); kind=SRC.get(key,'skin')
            tri=[list(pos[t*9+k*3:t*9+k*3+3]) for k in range(3)]
            if 'head' in nodename and kind in ('dress','hair'): continue   # Aerith's bow and hair are replaced by Blender-built hair
            if kind=='hair':
                for p in tri:
                    if p[1]<HAIR_CLAMP: p[1]=HAIR_CLAMP
                col=None
            else: col=color_for(nodename,kind)
            for k,p in enumerate(tri):
                P+=p; U+=uv[t*6+k*2:t*6+k*2+2]
                if kind=='hair': s=shade_hair(p[1]); C+=[s,s,s]; T.append(1)
                else: C+=list(col); T.append(0)
        out.append({'mat':'body','pos':[round(x,4) for x in P],'uv':U,'col':[round(x,4) for x in C],'tag':T})
    return out

def tri(a,b,c): return list(a)+list(b)+list(c)
def add_solid(P,C,T,tris,col,tag=0,shade=1.0):
    for t in tris:
        P+=t
        for _ in range(3):
            C+=([shade]*3 if tag else list(col)); T.append(tag)

def octa(cx,cy,cz,rx,ry,rz):
    top=(cx,cy+ry,cz); bot=(cx,cy-ry,cz)
    ring=[(cx+rx,cy,cz),(cx,cy,cz+rz),(cx-rx,cy,cz),(cx,cy,cz-rz)]
    t=[]
    for i in range(4):
        a,b=ring[i],ring[(i+1)%4]
        t.append(tri(top,b,a)); t.append(tri(bot,a,b))
    return t
def box(cx,cy,cz,sx,sy,sz):
    x0,x1,y0,y1,z0,z1=cx-sx,cx+sx,cy-sy,cy+sy,cz-sz,cz+sz
    v=lambda x,y,z:(x,y,z)
    f=[((x0,y0,z1),(x1,y0,z1),(x1,y1,z1),(x0,y1,z1)),((x1,y0,z0),(x0,y0,z0),(x0,y1,z0),(x1,y1,z0)),
       ((x0,y1,z1),(x1,y1,z1),(x1,y1,z0),(x0,y1,z0)),((x0,y0,z0),(x1,y0,z0),(x1,y0,z1),(x0,y0,z1)),
       ((x1,y0,z1),(x1,y0,z0),(x1,y1,z0),(x1,y1,z1)),((x0,y0,z0),(x0,y0,z1),(x0,y1,z1),(x0,y1,z0))]
    t=[]
    for a,b,c,d in f: t.append(tri(a,b,c)); t.append(tri(a,c,d))
    return t

HJ=json.load(open('hair.json'))
hp=HJ['hair']['pos']; hs=HJ['hair']['shade']
body_extra={'mat':'body','pos':hp+HJ['acc']['pos'],'uv':[0,0]*((len(hp)+len(HJ['acc']['pos']))//3),
            'col':[v for x in hs for v in (x,x,x)]+HJ['acc']['col'],
            'tag':[1]*len(hs)+[0]*(len(HJ['acc']['pos'])//3)}
def quad(pts,uvs=((0,0),(1,0),(1,1),(0,1))):
    a,b,c,d=pts; ua,ub,uc,ud=uvs
    return list(a)+list(b)+list(c)+list(a)+list(c)+list(d), list(ua)+list(ub)+list(uc)+list(ua)+list(uc)+list(ud)
def zf(x): return 3.12-0.5*abs(x)+0.06
# cheek blush decals bent along the face mask (3 columns)
bp=[];bu=[]
for cx in (-1.45,1.45):
    xs=[cx-0.75,cx,cx+0.75]
    for i in range(2):
        x0,x1=xs[i],xs[i+1]; y0,y1=1.0,2.35
        q,u=quad([(x0,y0,zf(x0)),(x1,y0,zf(x1)),(x1,y1,zf(x1)),(x0,y1,zf(x0))],((i/2,0),((i+1)/2,0),((i+1)/2,1),(i/2,1)))
        bp+=q; bu+=u
blush={'mat':'blush','pos':bp,'uv':bu,'col':[1,1,1]*(len(bp)//3),'tag':[0]*(len(bp)//3)}
# sweat drop at the temple (her left = +x)
sx=[(2.15,5.7,zf(2.15)),(3.1,5.7,2.0),(3.1,7.5,2.0),(2.15,7.5,zf(2.15))]
sp,su=quad(sx)
sweat={'mat':'sweat','pos':sp,'uv':su,'col':[1,1,1]*(len(sp)//3),'tag':[0]*(len(sp)//3)}

def walk(n):
    n['meshes']=[]
    return n
# convert meshes
def conv(n):
    meshes=[]
    src=find(root,n['name'])
    return
# rebuild tree with converted geoms
srcnodes={}
def collect(n):
    srcnodes[n['name']]=n
    for c in n['children']: collect(c)
collect(M['tree'][0])
for name,n in srcnodes.items():
    for me in n['meshes']:
        if 'kami' in name: continue   # Aerith's top tuft/bow piece is not used
        key=name
        gs=convert_mesh(name,me['geom'])
        if 'head' in name: gs+= [body_extra,blush,sweat]
        geoms[key]=gs
def clean(n):
    n['meshes']=[{'geom':n['name']}] if n['name'] in geoms else []
    n['children']=[clean(c) for c in n['children']]
    return n
tree=[clean(t) for t in tree]
json.dump({'tree':tree,'geoms':geoms},open('akane.json','w'))
tris=sum(len(g['pos'])//9 for gs in geoms.values() for g in gs if g['mat']=='body')
print('body tris',tris, 'size',len(json.dumps({'tree':tree,'geoms':geoms})))

# ---- face textures (Akane: dark grey-brown irises, reddish brows) ------------
FD='rip/Aerith_Gainsborough/Aerith/Faces/'
def tint_eye(im):
    im=im.convert('RGBA'); px=im.load()
    for y in range(im.height):
        for x in range(im.width):
            r,g,b,a=px[x,y]
            if a==0: continue
            if b>r+10 or (g>r+12 and b>r):        # teal iris
                l=(r*.3+g*.59+b*.11)/255
                px[x,y]=(int(40+85*l),int(32+72*l),int(36+70*l),a)
            elif r>110 and g>90 and b<g-10 and r>b+25:   # tan ring around the iris
                l=(r*.3+g*.59+b*.11)/255
                px[x,y]=(int(70+60*l),int(55+50*l),int(56+50*l),a)
            elif r<110 and r>=g and g>=b-5 and a>0:       # brows / lashes: warm dark brown
                px[x,y]=(min(255,int(r*0.95+30)),int(g*0.7+14),int(b*0.7+10),a)
    return im
tex={}
def b64(im):
    buf=io.BytesIO(); im.save(buf,'PNG'); return 'data:image/png;base64,'+base64.b64encode(buf.getvalue()).decode()
for i in range(1,6): tex['eye%d'%i]=b64(tint_eye(Image.open(FD+'eye%d.png'%i)))
for i in range(1,4): tex['mouth%d'%i]=b64(Image.open(FD+'mouth%d.png'%i).convert('RGBA'))
# blush: pink ellipse with diagonal hatch lines, pixel-art style
bl=Image.new('RGBA',(32,16),(0,0,0,0)); d=ImageDraw.Draw(bl)
d.ellipse((1,1,30,14),fill=(255,125,125,120))
for x in range(-8,40,4): d.line((x,15,x+10,1),fill=(255,80,95,190),width=1)
tex['blush']=b64(bl)
sw=Image.new('RGBA',(16,24),(0,0,0,0)); d=ImageDraw.Draw(sw)
d.polygon([(8,1),(13,13),(13,17),(10,22),(6,22),(3,17),(3,13)],fill=(160,215,255,255),outline=(70,130,200,255))
d.rectangle((5,14,6,18),fill=(255,255,255,255))
tex['sweat']=b64(sw)
json.dump(tex,open('tex.json','w'))
