import sys, json, array, wave, subprocess as sp, importlib.util
src,name,OUT=sys.argv[1],sys.argv[2],sys.argv[3]
sys.argv=['oyun.py',name]
spec=importlib.util.spec_from_file_location('oyun',src+'/oyun.py'); O=importlib.util.module_from_spec(spec); spec.loader.exec_module(O)
ses=O.ses; SR=O.SR; K=O.K; END,CARD,RECAP,SEG,TITLES,out=O.END,O.CARD,O.RECAP,O.SEG,O.TITLES,O.out
N=int(END*SR); fx=array.array('f',bytes(4*N)); vo=array.array('f',bytes(4*N)); n,put=ses.note,ses.put; root=ses.STYLE[K['muzik']][1]
ev=[]
for x in K.get('dokun',[]):
    try: put(fx,n(root+29,.09,.018,.2),out(x)); ev.append(('tap',out(x)))
    except StopIteration: pass
for x in K['hit']:
    for j,iv in enumerate((12,16,19,24)): put(fx,n(root+12+iv,1.1,.33,.17,True),out(x)+j*.08)
    ev.append(('hit',out(x)))
for x in K['miss']: put(fx,n(root+3,.3,.09,.32),out(x)); put(fx,n(root-1,.4,.13,.32),out(x)+.15); ev.append(('miss',out(x)))
for st,x in TITLES:
    if x.get('tur')=='soru':
        for j in range(3): put(fx,n(root+24,.12,.03,.15),st+j*SEG[x['kesim']][3]/3)
        ev.append(('question_ticks',st))
put(fx,n(root+24,1.2,.35,.14,True),RECAP); put(fx,n(root+31,1.2,.35,.1,True),CARD); ev+= [('recap_chime',RECAP),('card_chime',CARD)]
m=ses.bed(END,CARD,K['muzik']); g=.07/ses.rms(m)
say=[(w,SEG[i][0]+d) for w,i,d in K.get('ses',[])]+([(w,RECAP+.05+i*K['ara']) for i,(w,*_) in enumerate(K['kelime'])] if K.get('ses') else [])
lines=[]
for w,at in say:
    x=array.array('f',(q/32768 for q in array.array('h',wave.open(src+'/kaynak/ses/'+f'{w}.wav').readframes(10**7))))
    for q in range(1440): x[-1-q]*=q/1440; x[q//6]*=(q//6)/240 if q%6==0 else 1
    put(vo,x,at,.24/ses.rms([q for q in x if abs(q)>.02])); lines.append(dict(start=round(at,3),end=round(at+len(x)/SR,3),speaker='narrator',text=w))
    a,b=int(at*SR),int(at*SR)+len(x); f=int(.12*SR)
    for q in range(max(0,a-f),min(N,b+f)): m[q]*=1-.65*min(1,(q-a+f)/f,(b+f-q)/f)
o=array.array('f',(a+v+b*g for a,v,b in zip(fx,vo,m))); k=min(1,.9/max(map(abs,o)))
qz=lambda x: array.array('f',(int(v*k*32767)/32767 for v in x)).tobytes()
r=sp.run(['ffmpeg','-hide_banner','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-af','ebur128','-f','null','-'],input=qz(o),capture_output=True)
gain=-16-float(r.stderr.decode().split('I:')[-1].split('LUFS')[0])
def w(nm,x): sp.run(['ffmpeg','-v','error','-y','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-af',f'volume={gain}dB,aresample=192000,alimiter=limit=0.75:attack=4:release=70:level=false,aresample=44100','-ac','2','-c:a','pcm_s16le',f'{OUT}/{name}_{nm}.wav'],input=qz(x),check=True)
w('full-mix-check',o); w('voice+sfx',array.array('f',(a+v for a,v in zip(fx,vo)))); w('voice',vo)
json.dump(dict(video=name,end=round(END,3),recap=round(RECAP,3),card=round(CARD,3),gain_db=round(gain,2),peak_norm=round(k,4),music_gain=round(g,4),
  lines=lines,events=[dict(kind=a,t=round(b,3)) for a,b in sorted(ev,key=lambda e:e[1])]),open(f'{OUT}/{name}_timing.json','w'),indent=1,ensure_ascii=False)
print(name,round(END,3),'gain',round(gain,2),'lines',len(lines))
