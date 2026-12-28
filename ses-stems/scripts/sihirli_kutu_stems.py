import sys, json, array, math, subprocess as sp, importlib.util, types
src=sys.argv[1]; OUT=sys.argv[2]; sys.path.insert(0,src)
spec=importlib.util.spec_from_file_location('sahne',src+'/sahne.py'); M=importlib.util.module_from_spec(spec); spec.loader.exec_module(M)
import ses
SR=ses.SR
for vid in M.VIDEOS:
    V=M.VIDEOS[vid]; EP=json.loads((M.HERE/V['dir']/'episode.json').read_text()); NODES={n['id']:n for n in EP['nodes']}
    CH={c['id']:c for c in NODES[V['q']]['choices']}
    M.V,M.EP,M.NODES,M.CH=V,EP,NODES,CH
    BEATS,CLIPS,RECAP,CARD,END=M.build(); BEATS[-1]['end']=RECAP
    ok=[CH[k]['correct'] for k in V['order']]; k=list(M.VIDEOS).index(vid)
    # same as ses.mix, but keep the parts
    N=int(END*SR); voice=array.array('f',bytes(4*N)); fx=array.array('f',bytes(4*N)); root=ses.STYLE[k][1]; note,put,rms=ses.note,ses.put,ses.rms
    lines=[]
    for t,x in CLIPS:
        loud=sorted((rms(x[i:i+2400]) for i in range(0,len(x),2400)),reverse=True); g=.16/max(1e-4,rms(loud[:max(1,len(loud)*3//5)]))
        x=array.array('f',(v*g for v in x))
        for i in range(240): x[i]*=i/240; x[-1-i]*=i/240
        put(voice,x,t); lines.append((t,t+len(x)/SR))
    for b in BEATS:
        if b['kind']=='quiz':
            for j in range(3): put(fx,note(root+24,.12,.03,.10),b['end']-3.4+j*1.1333)
        if b['kind']=='tap':
            a=b['start']+b['tap']; put(fx,note(root+24,.09,.018,.22),a)
            if ok[b['pick']]:
                for j,iv in enumerate((12,16,19,24)): put(fx,note(root+iv+12,1.0,.3,.10,True),a+.12+j*.08)
            else: put(fx,note(root+3,.3,.09,.26),a+.12); put(fx,note(root-1,.4,.13,.26),a+.27)
    put(fx,note(root+24,1.2,.35,.12,True),RECAP); put(fx,note(root+31,1.2,.35,.1,True),RECAP+.12)
    m=ses.bed(END,CARD,k); g=.16*10**(-14/20)/rms(m)
    duck=array.array('f',bytes(4*N))
    for t,x in CLIPS:
        for i in range(int((t-.12)*SR),min(N,int(t*SR)+len(x)+int(.2*SR))):
            if i>=0: duck[i]=1
    d=0; music=array.array('f',bytes(4*N)); out=array.array('f',bytes(4*N))
    for i in range(N):
        d+=(duck[i]-d)*(.0004 if duck[i]>d else .00008); music[i]=m[i]*g*(1.35-.8*d); out[i]=voice[i]+fx[i]+music[i]
    pk=max(map(abs,out)); h=min(1,.95/pk)
    q=lambda x: array.array('f',(max(-1,min(1,int(v*h*32767)/32767)) for v in x)).tobytes()
    r=sp.run(['ffmpeg','-hide_banner','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-af','ebur128','-f','null','-'],input=q(out),capture_output=True)
    gain=-15-float(r.stderr.decode().split('I:')[-1].split('LUFS')[0])
    def w(name,x):
        sp.run(['ffmpeg','-v','error','-y','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-af',f'volume={gain}dB,aresample=192000,alimiter=limit=0.78:attack=4:release=70:level=false,aresample=44100','-ac','2','-c:a','pcm_s16le',f'{OUT}/{vid}_{name}.wav'],input=q(x),check=True)
    w('full-mix-check',out); w('voice+sfx',array.array('f',(a+b for a,b in zip(voice,fx)))); w('voice',voice); w('sfx',fx)
    def txt(a):
        for b in BEATS:
            if b['kind']=='scene' and abs(b['voice']-a)<1e-6: n=NODES[b['node']]; return dict(speaker=n['speaker'],text=n['text'])
        return dict(speaker='player',text=NODES[V['q']]['text'])
    info=dict(video=vid,end=END,recap=RECAP,card=CARD,gain_db=gain,peak_norm=h,music_gain=g,
      lines=[dict(start=round(a,3),end=round(b,3),**txt(a)) for a,b in lines],
      beats=[{k2:(round(v,3) if isinstance(v,float) else v) for k2,v in b.items() if k2 in('kind','node','start','end','voice','voice_end','tap','pick')} for b in BEATS])
    json.dump(info,open(f'{OUT}/{vid}_timing.json','w'),indent=1,ensure_ascii=False); print(vid,END,gain)
