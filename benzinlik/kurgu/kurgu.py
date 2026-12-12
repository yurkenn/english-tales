#!/usr/bin/env python3
"""Benzinlik bölüm kurgusu: Flow kliplerini birleştirir, tarih etiketi, pompa sayacı,
EN+TR altyazı, kalıp kartı ve ses katmanlarını (kapı zili, pompa tıkırtısı, oda tonu) ekler.
Kullanım: python3 kurgu.py bolum.json
"""
import json, subprocess, sys, os, math, wave
import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H, FPS, SR = 1080, 1920, 24, 48000
FB = "/usr/share/fonts/opentype/inter/Inter-Bold.otf"
FS = "/usr/share/fonts/opentype/inter/Inter-SemiBold.otf"
FM = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf"

def font(p, s): return ImageFont.truetype(p, s)

def run(cmd): subprocess.run(cmd, check=True)

def wrap(d, text, f, maxw):
    words, lines, cur = text.split(), [], ""
    for w in words:
        t = (cur + " " + w).strip()
        if d.textlength(t, font=f) <= maxw: cur = t
        else: lines.append(cur); cur = w
    if cur: lines.append(cur)
    return lines

def outlined(d, xy, text, f, fill, stroke=7, anchor="mm"):
    d.text(xy, text, font=f, fill=fill, stroke_width=stroke, stroke_fill=(15, 12, 10), anchor=anchor)

# ---------- ses ----------
def bell(dur=1.6):
    t = np.arange(int(SR * dur)) / SR
    s = np.zeros_like(t)
    for hit in (0.0, 0.11):           # zil iki kez çarpar
        tt = np.clip(t - hit, 0, None); on = (t >= hit)
        for f0, a, dec in ((2093, 1.0, 3.2), (3136, .55, 4.5), (4700, .35, 6), (6270, .18, 8)):
            s += on * a * np.sin(2 * np.pi * f0 * tt) * np.exp(-dec * tt)
    return s / np.abs(s).max() * 0.5

def click(dur=0.25):
    t = np.arange(int(SR * dur)) / SR
    n = np.random.default_rng(1).standard_normal(len(t))
    return 0.4 * n * np.exp(-60 * t) + 0.2 * np.sin(2 * np.pi * 900 * t) * np.exp(-40 * t)

def roomtone(dur):
    n = np.random.default_rng(2).standard_normal(int(SR * dur))
    # kalın uğultu: düşük geçiren basit filtre + 60 Hz buzdolabı vınlaması
    k = np.ones(400) / 400
    low = np.convolve(n, k, mode="same") * 6
    t = np.arange(len(n)) / SR
    return 0.04 * low + 0.012 * np.sin(2 * np.pi * 60 * t)

def write_wav(path, x):
    x = np.clip(x, -1, 1)
    st = (np.stack([x, x], 1) * 32767).astype(np.int16)
    with wave.open(path, "wb") as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(st.tobytes())


def probe_dur(p):
    return float(subprocess.check_output(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", p]))

def measure_lufs(src, bas=None, bit=None):
    cut = (["-ss", str(bas)] if bas else []) + (["-to", str(bit)] if bit else [])
    out = subprocess.run(["ffmpeg", "-nostats", "-i", src] + cut + ["-af", "ebur128", "-f", "null", "-"], capture_output=True, text=True).stderr
    vals = [float(l.split("I:")[1].split("LUFS")[0]) for l in out.splitlines() if l.strip().startswith("I:")]
    return vals[-1] if vals else -20.0

def static_stats(a):
    """Sabit kalan bölgelerin (tavan + iki kenar raf) kanal ortalaması/sapması: karakterlerden etkilenmez."""
    h, w = a.shape[:2]
    m = np.zeros((h, w), bool); m[: int(h * .14)] = True; m[:, : int(w * .07)] = True; m[:, int(w * .93):] = True
    px = a[m].astype(float)
    return px.mean(0), px.std(0) + 1e-3

def color_match_filter(src, t, refst):
    fr = subprocess.check_output(["ffmpeg", "-v", "error", "-ss", str(t + 0.1), "-i", src, "-frames:v", "1",
                                  "-vf", f"scale={W}:{H}:force_original_aspect_ratio=increase,crop={W}:{H}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"])
    a = np.frombuffer(fr, np.uint8).reshape(H, W, 3)
    mu, sd = static_stats(a); rm, rs = refst
    parts = []
    for ch, i in (("r", 0), ("g", 1), ("b", 2)):
        g = float(np.clip(rs[i] / sd[i], 0.85, 1.15)); o = float(rm[i] - g * mu[i])
        parts.append(f"{ch}='clip(val*{g:.4f}+({o:.2f}),0,255)'")
    return "lutrgb=" + ":".join(parts)

# ---------- overlay ----------
def overlay(t, cfg, dur, F):
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    # tarih etiketi (hep)
    outlined(d, (W // 2, 270), cfg["tarih"], F["date"], (255, 244, 225), stroke=6)
    outlined(d, (W // 2, 330), cfg.get("yer", ""), F["place"], (230, 214, 190), stroke=5)
    # pompa sayacı
    p = cfg.get("pompa")
    if p and p["bas"] <= t <= p["bit"] + 2.0:
        k = min(1.0, max(0.0, (t - p["bas"]) / (p["bit"] - p["bas"])))
        k = 1 - (1 - k) ** 2
        litre, tutar = p["litre"] * k, p["litre"] * p["fiyat"] * k
        a = int(255 * min(1, (t - p["bas"]) / 0.3, (p["bit"] + 2.0 - t) / 0.3))
        x0, y0, x1, y1 = 250, 400, 830, 600
        d.rounded_rectangle((x0, y0, x1, y1), 22, fill=(18, 20, 24, int(a * .88)), outline=(255, 190, 60, a), width=4)
        d.text((x0 + 30, y0 + 22), "BENZİN  L", font=F["lab"], fill=(255, 190, 60, a))
        d.text((x1 - 30, y0 + 22), f"{p['fiyat']:.2f} ₺/L".replace(".", ","), font=F["lab"], fill=(200, 200, 200, a), anchor="ra")
        d.text((x1 - 30, y0 + 58), f"{litre:6.2f}".replace(".", ","), font=F["dig"], fill=(120, 255, 140, a), anchor="ra")
        d.text((x0 + 30, y0 + 128), "TUTAR  ₺", font=F["lab"], fill=(255, 190, 60, a))
        d.text((x1 - 30, y0 + 116), f"{tutar:8.2f}".replace(".", ","), font=F["dig"], fill=(120, 255, 140, a), anchor="ra")
    # altyazılar
    for s in cfg.get("altyazi", []):
        if s["bas"] <= t <= s["bit"]:
            y = 1250
            for line in wrap(d, s["en"], F["en"], 880):
                outlined(d, (W // 2, y), line, F["en"], (255, 255, 255)); y += 64
            y += 6
            for line in wrap(d, s["tr"], F["tr"], 880):
                outlined(d, (W // 2, y), line, F["tr"], (255, 214, 64), stroke=6); y += 54
    # kalıp kartı
    k = cfg.get("kalip")
    if k and t >= dur - k["sure"]:
        a = int(255 * min(1, (t - (dur - k["sure"])) / 0.4))
        d.rounded_rectangle((90, 760, 990, 1110), 30, fill=(20, 16, 12, int(a * .82)))
        d.text((W // 2, 815), "Bugünün kalıbı", font=F["lab"], fill=(255, 190, 60, a), anchor="mm")
        yy = 890
        for line in wrap(d, k["en"], F["en"], 820):
            d.text((W // 2, yy), line, font=F["en"], fill=(255, 255, 255, a), anchor="mm"); yy += 64
        d.text((W // 2, yy + 20), k["tr"], font=F["tr"], fill=(255, 214, 64, a), anchor="mm")
    return im

def main(cfgp):
    cfg = json.load(open(cfgp)); base = os.path.dirname(os.path.abspath(cfgp))
    tmp = os.path.join(base, "_tmp"); os.makedirs(tmp, exist_ok=True)
    # 1) klipleri ortak biçime getir: renk eşleme + ses seviyesi eşleme, sonra yumuşak geçişle birleştir
    ref = cfg.get("renk_referans")
    refst = static_stats(np.asarray(Image.open(os.path.join(base, ref)).convert("RGB").resize((W, H)))) if ref else None
    norm, durs = [], []
    for i, c in enumerate(cfg["klipler"]):
        c = c if isinstance(c, dict) else {"dosya": c}
        src = os.path.join(base, c["dosya"]); o = f"{tmp}/n{i}.mov"
        cut = (["-ss", str(c["bas"])] if "bas" in c else []) + (["-to", str(c["bit"])] if "bit" in c else [])
        vf = f"scale={W}:{H}:force_original_aspect_ratio=increase,crop={W}:{H},fps={FPS}"
        if refst is not None and c.get("renk", True):
            vf += "," + color_match_filter(src, c.get("bas", 0), refst)
        hedef = c.get("lufs", cfg.get("lufs", -20))
        gain = hedef - measure_lufs(src, c.get("bas"), c.get("bit")) + c.get("gain_db", 0)
        af = f"aresample={SR},volume={gain:.2f}dB"
        if c.get("goruntu_bit") is not None:
            # görüntüyü erken dondur (ör. kadraja fazladan biri girmeden), ses kaldığı yerden devam etsin
            vb = c["goruntu_bit"] - c.get("bas", 0); full = (c.get("bit") or probe_dur(src)) - c.get("bas", 0)
            vf += f",trim=end={vb},setpts=PTS-STARTPTS,tpad=stop_mode=clone:stop_duration={full - vb:.3f}"
        if c.get("kuyruk"):
            vf += f",tpad=stop_mode=clone:stop_duration={c['kuyruk']}"; af += f",apad=pad_dur={c['kuyruk']}"
        run(["ffmpeg", "-v", "error", "-y", "-i", src] + cut + ["-vf", vf, "-af", af, "-ac", "2",
             "-c:v", "libx264", "-crf", "16", "-c:a", "pcm_s16le", "-ar", str(SR), o])
        norm.append(o); durs.append(probe_dur(o))
    xf = cfg.get("gecis", 0.25)
    if len(norm) == 1 or xf <= 0:
        with open(f"{tmp}/list.txt", "w") as f:
            for n_ in norm: f.write(f"file '{n_}'\n")
        run(["ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", f"{tmp}/list.txt", "-c", "copy", f"{tmp}/cat.mov"])
    else:
        inp, fc, off, lv, la = [], [], 0.0, "[0:v]", "[0:a]"
        for n_ in norm: inp += ["-i", n_]
        for k in range(1, len(norm)):
            off += durs[k - 1] - xf
            fc.append(f"{lv}[{k}:v]xfade=transition=fade:duration={xf}:offset={off:.3f}[v{k}]")
            fc.append(f"{la}[{k}:a]acrossfade=d={xf}[a{k}]")
            lv, la = f"[v{k}]", f"[a{k}]"
        run(["ffmpeg", "-v", "error", "-y"] + inp + ["-filter_complex", ";".join(fc), "-map", lv, "-map", la,
             "-c:v", "libx264", "-crf", "16", "-c:a", "pcm_s16le", f"{tmp}/cat.mov"])
    dur = probe_dur(f"{tmp}/cat.mov")
    # 2) ses katmanları
    n = int(SR * dur); fx = roomtone(dur)
    for e in cfg.get("sesler", []):
        snd = bell() if e["tur"] == "zil" else click()
        i0 = int(e["t"] * SR); seg = snd[: max(0, n - i0)] * e.get("gain", 1.0)
        fx[i0:i0 + len(seg)] += seg
    write_wav(f"{tmp}/fx.wav", fx)
    run(["ffmpeg", "-v", "error", "-y", "-i", f"{tmp}/cat.mov", "-i", f"{tmp}/fx.wav", "-filter_complex",
         f"[0:a]volume={cfg.get('klip_ses', 1.0)}[a0];[1:a]volume={cfg.get('efekt_ses', 0.8)}[a1];[a0][a1]amix=inputs=2:normalize=0,alimiter=limit=0.95[a]",
         "-map", "[a]", "-ar", str(SR), f"{tmp}/mix.wav"])
    # 3) görüntü + overlay
    F = dict(date=font(FB, 46), place=font(FS, 32), lab=font(FB, 30), dig=font(FM, 64), en=font(FB, 52), tr=font(FS, 44))
    dec = subprocess.Popen(["ffmpeg", "-v", "error", "-i", f"{tmp}/cat.mov", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], stdout=subprocess.PIPE)
    out = os.path.join(base, cfg["cikti"])
    enc = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
                            "-i", f"{tmp}/mix.wav", "-c:v", "libx264", "-crf", "19", "-preset", "medium", "-pix_fmt", "yuv420p",
                            "-c:a", "aac", "-b:a", "192k", "-shortest", "-movflags", "+faststart", out], stdin=subprocess.PIPE)
    # yamalar: camdaki tutarsız bölgeyi (ör. içerideyken dışarıda görünen ikinci müşteri) aynı videonun
    # temiz bir anından alınan görüntüyle kapatır. {"bas","bit","ofset","kutu":[x0,y0,x1,y1]}
    yamalar = []
    for y_ in cfg.get("yamalar", []):
        x0, y0, x1, y1 = y_["kutu"]
        m = Image.new("L", (x1 - x0, y1 - y0), 0); md = ImageDraw.Draw(m)
        md.rectangle((18, 18, x1 - x0 - 18, y1 - y0 - 18), fill=255)
        for ex, ey, rx, ry in y_.get("haric", []):   # dokunulmayacak elips (ör. kasiyerin başı)
            md.ellipse((ex - x0 - rx, ey - y0 - ry, ex - x0 + rx, ey - y0 + ry), fill=0)
        from PIL import ImageFilter
        m = m.filter(ImageFilter.GaussianBlur(12))
        src = subprocess.Popen(["ffmpeg", "-v", "error", "-ss", str(y_["bas"] + y_["ofset"]), "-i", f"{tmp}/cat.mov",
                                "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], stdout=subprocess.PIPE)
        yamalar.append(dict(y_, mask=m, src=src))
    fr = 0
    while True:
        buf = dec.stdout.read(W * H * 3)
        if len(buf) < W * H * 3: break
        im = Image.frombytes("RGB", (W, H), buf).convert("RGBA")
        t = fr / FPS
        for y_ in yamalar:
            if y_["bas"] <= t < y_["bit"]:
                sb = y_["src"].stdout.read(W * H * 3)
                if len(sb) == W * H * 3:
                    x0, y0, x1, y1 = y_["kutu"]
                    clean = Image.frombytes("RGB", (W, H), sb).crop((x0, y0, x1, y1)).convert("RGBA")
                    im.paste(clean, (x0, y0), y_["mask"])
        im.alpha_composite(overlay(fr / FPS, cfg, dur, F))
        enc.stdin.write(im.convert("RGB").tobytes()); fr += 1
    enc.stdin.close(); enc.wait(); dec.wait()
    print(out, f"{dur:.1f}s", fr, "kare")

if __name__ == "__main__":
    main(sys.argv[1])
