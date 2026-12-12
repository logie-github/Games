# Runs inside headless Blender (bpy). Builds Akane's hair (bob shell, bangs, side locks, side braid, accessories)
# in the head's local space, using Blender's bmesh, Shrinkwrap and Mirror-free explicit placement, then exports triangle soup.
import bpy, bmesh, math, json
from mathutils import Vector

bpy.ops.wm.read_factory_settings(use_empty=True)
sc=bpy.context.scene
def link(obj): sc.collection.objects.link(obj); return obj

# skull proxy that hugs Aerith's face mask
C=Vector((0,3.9,-0.1)); R=Vector((4.1,3.9,3.4))
def ellipsoid(name,scale,segs=24,rings=14):
    bm=bmesh.new(); bmesh.ops.create_uvsphere(bm,u_segments=segs,v_segments=rings,radius=1.0)
    for v in bm.verts: v.co=Vector((v.co.x*R.x*scale,v.co.y*R.y*scale,v.co.z*R.z*scale))+C
    me=bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    return link(bpy.data.objects.new(name,me))
proxy=ellipsoid('skull',1.0)

def eval_mesh(obj):
    dg=bpy.context.evaluated_depsgraph_get(); ev=obj.evaluated_get(dg)
    me=ev.to_mesh(); out=[(v.co.copy()) for v in me.vertices]; polys=[tuple(p.vertices) for p in me.polygons]
    ev.to_mesh_clear(); return out,polys

def wrap_to_proxy(verts,polys,offset,method='PROJECT'):
    """Lay card vertices onto the skull proxy: ray-cast along -z, fall back to the closest surface point; push out along the normal."""
    out=[]
    for v in verts:
        ok,loc,nrm,_=proxy.ray_cast(Vector((v.x,v.y,10.0)),Vector((0,0,-1)))
        if not ok:
            ok,loc,nrm,_=proxy.closest_point_on_mesh(Vector((v.x,v.y,3.0)))
        out.append(loc+nrm.normalized()*offset)
    return out,polys

def card(path,widths,segs_x=1):
    """tapered vertical ribbon in the xy plane: path=[(x,y)...], widths per point (last may be 0)."""
    verts=[];polys=[];idx=[]
    for (x,y),w in zip(path,widths):
        if w<=0.001: verts.append(Vector((x,y,10.0))); idx.append((len(verts)-1,len(verts)-1))
        else:
            verts.append(Vector((x-w/2,y,10.0))); verts.append(Vector((x+w/2,y,10.0))); idx.append((len(verts)-2,len(verts)-1))
    for i in range(len(idx)-1):
        a,b=idx[i]; c,d=idx[i+1]
        if a==b: continue
        if c==d: polys.append((a,b,c))
        else: polys.append((a,b,d,c))
    return verts,polys

hair_tris=[]   # (v0,v1,v2,shade)
acc_tris=[]    # (v0,v1,v2,(r,g,b))
def add_mesh(verts,polys,shade=None,color=None):
    bm=bmesh.new(); vs=[bm.verts.new(v) for v in verts]
    for p in polys:
        try: bm.faces.new([vs[i] for i in p])
        except ValueError: pass
    bmesh.ops.triangulate(bm,faces=bm.faces[:])
    for f in bm.faces:
        t=[v.co.copy() for v in f.verts]
        if color is None: hair_tris.append((t[0],t[1],t[2],shade))
        else: acc_tris.append((t[0],t[1],t[2],color))
    bm.free()

# ---- 1. bob shell (back + sides + crown), open at the face and at the jaw ----
shell=ellipsoid('shell',1.13,segs=16,rings=11)
bm=bmesh.new(); bm.from_mesh(shell.data)
kill=[]
for f in bm.faces:
    c=f.calc_center_median()
    if c.y<0.9: kill.append(f)                                          # bob cut near the jaw
    elif c.z>1.0 and abs(c.x)<2.95 and c.y<6.0: kill.append(f)           # face opening
bmesh.ops.delete(bm,geom=kill,context='FACES')
# pull the open lower rim inwards slightly so the bob curls under
for v in bm.verts:
    if v.is_boundary and v.co.y<2.5:
        v.co.x=(v.co.x*0.93); v.co.z=C.z+(v.co.z-C.z)*0.93; v.co.y+=0.15
bmesh.ops.triangulate(bm,faces=bm.faces[:])
for f in bm.faces:
    t=[v.co.copy() for v in f.verts]
    cy=sum(p.y for p in t)/3
    s=1.0 if cy>5.6 else 0.9 if cy>3.2 else 0.78
    hair_tris.append((t[0],t[1],t[2],s))
bm.free()

# ---- 2. bangs: staggered tapered cards laid onto the forehead, parted slightly toward +x ----
bangs=[(-2.35,5.2,.95),(-1.55,4.95,1.0),(-0.75,5.05,1.0),(0.05,4.85,1.0),(0.85,5.0,1.0),(1.65,5.2,1.0),(2.4,5.45,.95)]
for k,(x,tip,w) in enumerate(bangs):
    lean=(x*0.12)
    path=[(x-lean*0.0,7.3),(x+lean*0.2,6.5),(x+lean*0.5,5.8),(x+lean*0.8,(5.8+tip)/2),(x+lean,tip)]
    v,p=card(path,[w*1.15,w*1.15,w,w*0.7,0])
    v,p=wrap_to_proxy(v,p,0.55)
    add_mesh(v,p,shade=1.12 if k%2 else 0.96)

# ---- 3. side locks framing the cheeks (both sides), chin length ----
for s in (-1,1):
    path=[(s*3.05,6.2),(s*3.1,4.9),(s*3.15,3.3),(s*3.05,1.7),(s*2.8,0.55)]
    v,p=card(path,[1.0,1.15,1.1,0.95,0.0])
    v,p=wrap_to_proxy(v,p,0.5)
    add_mesh(v,p,shade=0.9)

# ---- 4. side braid on +x: stacked diamonds hanging from the temple, tie at the end ----
def octa(c,rx,ry,rz):
    top=c+Vector((0,ry,0)); bot=c-Vector((0,ry,0))
    ring=[c+Vector((rx,0,0)),c+Vector((0,0,rz)),c-Vector((rx,0,0)),c-Vector((0,0,rz))]
    tr=[]
    for i in range(4):
        a,b=ring[i],ring[(i+1)%4]; tr+= [(top,b,a),(bot,a,b)]
    return tr
bx,bz=3.9,1.15
for i in range(6):
    c=Vector((bx+(0.3 if i%2 else -0.3)+i*0.03,4.7-i*1.5,bz+i*0.03))
    for t in octa(c,0.85,1.0,0.85): hair_tris.append((*t,1.0 if i%2==0 else 0.84))
def box(c,sx,sy,sz,color):
    x0,x1,y0,y1,z0,z1=c.x-sx,c.x+sx,c.y-sy,c.y+sy,c.z-sz,c.z+sz
    P=lambda x,y,z:Vector((x,y,z))
    faces=[(P(x0,y0,z1),P(x1,y0,z1),P(x1,y1,z1),P(x0,y1,z1)),(P(x1,y0,z0),P(x0,y0,z0),P(x0,y1,z0),P(x1,y1,z0)),
           (P(x0,y1,z1),P(x1,y1,z1),P(x1,y1,z0),P(x0,y1,z0)),(P(x0,y0,z0),P(x1,y0,z0),P(x1,y0,z1),P(x0,y0,z1)),
           (P(x1,y0,z1),P(x1,y0,z0),P(x1,y1,z0),P(x1,y1,z1)),(P(x0,y0,z0),P(x0,y0,z1),P(x0,y1,z1),P(x0,y1,z0))]
    for a,b,c2,d in faces:
        acc_tris.append((a,b,c2,color)); acc_tris.append((a,c2,d,color))
TIE=(0.227,0.149,0.188); CLIP=(0.42,0.23,0.19)
box(Vector((bx+0.04,-3.95,bz+0.15)),0.75,0.3,0.7,TIE)
for t in octa(Vector((bx-0.72,-4.6,bz+0.15)),0.38,0.55,0.28): acc_tris.append((*t,TIE))
for t in octa(Vector((bx+0.8,-4.6,bz+0.15)),0.38,0.55,0.28): acc_tris.append((*t,TIE))
# temple band where the braid starts
box(Vector((3.75,5.5,1.65)),0.6,0.34,0.6,CLIP)
# hair clip on the crown, located with a ray cast on the shell proxy
hit=proxy.ray_cast(Vector((1.1,12,1.3)),Vector((0,-1,0)))
if hit[0]:
    p=hit[1]+Vector((0,0.45,0))
    box(p,0.5,0.26,0.5,CLIP)

def pack(tris,col):
    pos=[];c=[]
    for t in tris:
        for v in t[:3]: pos+= [round(v.x,4),round(v.y,4),round(v.z,4)]; c+= ([t[3]]*3 if not col else list(t[3]))
    return pos,c
hp,hc=pack(hair_tris,False); ap,ac=pack(acc_tris,True)
json.dump({'hair':{'pos':hp,'shade':hc},'acc':{'pos':ap,'col':ac}},open('hair.json','w'))
print('hair tris',len(hair_tris),'acc tris',len(acc_tris))
