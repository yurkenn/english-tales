"""Reel sesi: kaynak konuşmalar bir kez, özgün Re majör fon, efektler. Çıktı: build/mix.wav
Kaynakta temiz müzik kanalı yoktur; hiçbir parçası döngüye alınmaz (13,98-14,98 Pip'in gülüşüdür)."""
import array, math, os, random, subprocess as sp, wave
from pathlib import Path
import sys as _s; os.chdir(_s.argv[1]); OUT=_s.argv[2]
SR=48000; DUR=19.0; N=int(SR*DUR)
HOOK_END=4.47                 # "me?" biter, "You mean fun" 4,50'de başlar
VOICE_AT,VOICE=9.90,(4.417,8.292)
TAP,CHIME=9.40,13.767
random.seed(4)
def load(path,a,b):
    raw=sp.check_output(['ffmpeg','-v','error','-i',path,'-vn','-ac','1','-ar',str(SR),'-af',f'atrim={a}:{b},asetpts=PTS-STARTPTS','-f','f32le','-'])
    x=array.array('f'); x.frombytes(raw); return x
def fade(x,i,o):
    n=len(x); i=int(i*SR); o=int(o*SR)
    for k in range(min(i,n)): x[k]*=.5-.5*math.cos(math.pi*k/i)
    for k in range(min(o,n)): x[n-1-k]*=.5-.5*math.cos(math.pi*k/o)
    return x
def put(dst,x,t,g=1.0):
    s=int(t*SR)
    for k,v in enumerate(x):
        if 0<=s+k<N: dst[s+k]+=v*g
def note(m,length,tau,g,bell=False):
    f=440*2**((m-69)/12); n=int(length*SR); out=array.array('f',bytes(4*n))
    parts=[(1,1,1),(2,.18,.5),(3.93,.10,.22)] if not bell else [(1,1,1),(2,.25,.6),(3,.07,.35)]
    for r,a,d in parts:
        w=2*math.pi*f*r/SR
        for k in range(n):
            out[k]+=g*a*math.exp(-k/SR/(tau*d))*math.sin(w*k)
    return fade(out,.006,.05)
bed=array.array('f',bytes(4*N))
B=.6
D,G,Bm,A=(50,57,62,66),(43,55,59,62),(47,54,59,62),(45,57,61,64)
def section(start,chords,tune):
    for i,ch in enumerate(chords):
        t=start+i*2*B
        put(bed,note(ch[0],1.6,.75,.30),t)
        for j,m in enumerate(ch[1:]): put(bed,note(m,1.4,.5,.12),t+B+j*.018)
    for b,m,g in tune: put(bed,note(m,1.3,.42,g),start+b*B)
section(4.5,[D,G,Bm,A,D],[(0,74,.16),(1,78,.2),(1.5,76,.15),(2,74,.2),(3,71,.17),(3.5,74,.15),
    (4,78,.2),(5,81,.2),(5.5,78,.15),(6,76,.2),(7,73,.17),(7.5,76,.15),(8,74,.2)])
for k in range(int(9.35*SR),N):                       # uygulama sesi kendi müziğini taşıyor
    bed[k]*=max(0,.5+.5*math.cos(math.pi*min(1,(k/SR-9.35)/.5)))
section(14.4,[G,A],[(0,79,.17),(1,78,.18),(1.5,76,.15),(2,73,.18),(3,76,.18),(3.5,78,.15)])
for j,(m,g) in enumerate([(38,.26),(50,.24),(57,.14),(62,.14),(66,.14),(74,.2)]):
    put(bed,note(m,2.15,.8,g),16.8+j*.03)              # çözülen son akor
fx=array.array('f',bytes(4*N))
n=int(.42*SR); lp=0; hp=0; w=array.array('f')          # yumuşak geçiş
for k in range(n):
    p=k/n; lp+=(.05+.16*math.sin(math.pi*p))*(random.uniform(-1,1)-lp); hp+=.03*(lp-hp)
    w.append((lp-hp)*math.sin(math.pi*p)**2)
put(fx,w,5.40,.16)
put(fx,note(81,.09,.018,.22),TAP)
put(fx,note(81,.9,.28,.15,True),CHIME); put(fx,note(86,1.2,.38,.15,True),CHIME+.15)
voice=array.array('f',bytes(4*N))
put(voice,fade(load('kaynak/fun-funny.mp4',0,HOOK_END),.004,.2),0)
put(voice,fade(load('kaynak/uygulama-sahne.mp4',*VOICE),.03,.18),VOICE_AT)
def rms(x,a,b):
    s=x[int(a*SR):int(b*SR)]; return 20*math.log10(math.sqrt(sum(v*v for v in s)/len(s))+1e-9)
dlg=rms(voice,0,4.2); g=10**((dlg-13-rms(bed,5,9))/20)
mix=array.array('f',(v+b*g+e for v,b,e in zip(voice,bed,fx)))
def wav(path,x):
    with wave.open(path,'wb') as f:
        f.setparams((1,2,SR,0,'NONE','')); f.writeframes(array.array('h',(int(max(-1,min(1,v))*32767) for v in x)).tobytes())
pk=max(map(abs,mix)); wav('build/mix-ham.wav',array.array('f',(v*.9/pk for v in mix)))

r=sp.run(['ffmpeg','-hide_banner','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-af','ebur128','-f','null','-'],input=array.array('f',(v*.9/pk for v in mix)).tobytes(),capture_output=True)
I=float(r.stderr.decode().split('I:')[-1].split('LUFS')[0]); gain=-15-I
print('I',I,'gain',gain,'g',g,'pk',pk)
def out(name,x):
    sp.run(['ffmpeg','-v','error','-y','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-af',f'volume={gain}dB,aresample=192000,alimiter=limit=0.78:attack=4:release=70:level=false,aresample=44100','-ac','2','-c:a','pcm_s16le',OUT+'/'+name],input=array.array('f',(v*.9/pk for v in x)).tobytes(),check=True)
out('fun-funny_full-mix-check.wav',mix)
out('fun-funny_voice+sfx.wav',array.array('f',(v+e for v,e in zip(voice,fx))))
out('fun-funny_voice.wav',voice)
out('fun-funny_sfx.wav',fx)

