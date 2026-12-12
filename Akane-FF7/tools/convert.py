import sys, json, base64, os
import xml.etree.ElementTree as ET
ns={'c':'http://www.collada.org/2005/11/COLLADASchema'}
Q=lambda t:'{%s}%s'%(ns['c'],t)
def conv(path):
    r=ET.parse(path).getroot()
    geoms={}
    for g in r.iter(Q('geometry')):
        m=g.find('c:mesh',ns)
        srcs={}
        for s in m.findall('c:source',ns):
            fa=s.find('c:float_array',ns); st=int(s.find('.//c:accessor',ns).get('stride'))
            srcs[s.get('id')]=(list(map(float,fa.text.split())),st)
        vert=m.find('c:vertices',ns); vpos=[i for i in vert.findall('c:input',ns) if i.get('semantic')=='POSITION'][0].get('source')[1:]
        vid=vert.get('id')
        groups=[]
        for t in m.findall('c:triangles',ns):
            ins=t.findall('c:input',ns); n=max(int(i.get('offset')) for i in ins)+1
            p=list(map(int,t.find('c:p',ns).text.split()))
            def src(sem):
                for i in ins:
                    if i.get('semantic')==sem:
                        s=i.get('source')[1:]
                        if s==vid: s=vpos
                        return int(i.get('offset')),srcs[s]
            op,(pa,ps)=src('VERTEX'); ot,(ta,ts)=src('TEXCOORD'); oc,(ca,cs)=src('COLOR')
            pos=[];uv=[];col=[]
            for k in range(len(p)//n):
                b=k*n
                i=p[b+op]; pos+=pa[i*ps:i*ps+3]
                i=p[b+ot]; uv+=ta[i*ts:i*ts+2]
                i=p[b+oc]; col+=ca[i*cs:i*cs+4]
            groups.append({'material':t.get('material'),'pos':[round(x,4) for x in pos],'uv':[round(x,5) for x in uv],'col':[round(x,4) for x in col]})
        geoms[g.get('id')]=groups
    def node(n):
        mt=n.find('c:matrix',ns)
        d={'name':n.get('name'),'matrix':list(map(float,mt.text.split())) if mt is not None else None,'meshes':[],'children':[]}
        for ig in n.findall('c:instance_geometry',ns):
            d['meshes'].append({'geom':ig.get('url')[1:],'mats':{x.get('symbol'):x.get('target')[1:] for x in ig.iter(Q('instance_material'))}})
        d['children']=[node(c) for c in n.findall('c:node',ns)]
        return d
    vs=r.find('.//c:visual_scene',ns)
    tree=[node(n) for n in vs.findall('c:node',ns)]
    # material -> texture
    eff={}
    for e in r.iter(Q('effect')):
        t=e.find('.//c:texture',ns); 
        s=e.find('.//c:init_from',ns)
        eff[e.get('id')]=s.text if s is not None else None
    mats={}
    for m in r.iter(Q('material')):
        ie=m.find('c:instance_effect',ns).get('url')[1:]; mats[m.get('id')]=eff.get(ie)
    imgs={}
    for i in r.iter(Q('image')):
        imgs[i.get('id')]=i.find('c:init_from',ns).text
    return {'tree':tree,'geoms':geoms,'mats':mats,'images':imgs}
out={}
for name,p in [('aerith','rip/Aerith_Gainsborough/Aerith/Aerith.dae'),('tifa','rip/Tifa_Lockhart/Tifa/Tifa.dae'),('cloud','rip/Cloud_Strife/Cloud/Cloud.dae')]:
    out[name]=conv(p)
    print(name,out[name]['mats'],out[name]['images'])
json.dump(out,open('models.json','w'))
print(os.path.getsize('models.json'))
