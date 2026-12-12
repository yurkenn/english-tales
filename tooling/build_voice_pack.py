"""Build one AAC-LC clip per line. Maintainers only: requires ffmpeg on PATH."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import re
import subprocess
import tempfile

from verify_voice_pack import ASSETS, check_m4a, check_size, unique_fields

RATE = 32000
MARGIN_MS = 40
PCM = ["-f", "f32le", "-ar", str(RATE), "-ac", "1"]


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def manifest(folder):
    rows = json.loads((folder / "manifest.json").read_text("utf-8"), object_pairs_hook=unique_fields)
    if not isinstance(rows, list):
        raise ValueError("manifest.json must be a list")
    seen = set()
    for i, row in enumerate(rows):
        if not isinstance(row, dict) or set(row) != {"speaker", "text", "source", "startMs", "endMs"}:
            raise ValueError(f"line {i}: expected speaker, text, source, startMs and endMs")
        speaker, text, source = row["speaker"], row["text"], row["source"]
        start, end = row["startMs"], row["endMs"]
        if (not isinstance(speaker, str) or not re.fullmatch(r"[a-zA-Z0-9_-]+", speaker)
                or not isinstance(text, str) or not text.strip() or not isinstance(source, str)
                or type(start) is not int or type(end) is not int or not 0 <= start < end <= start + 60000):
            raise ValueError(f"line {i}: invalid key, source or times")
        path = (folder / source).resolve()
        if Path(source).is_absolute() or not path.is_relative_to(folder) or not path.is_file():
            raise ValueError(f"line {i}: missing or invalid source {source}")
        name = hashlib.sha256(f"{speaker}\0{text}".encode()).hexdigest()[:24] + ".m4a"
        if name in seen:
            raise ValueError(f"line {i}: duplicate key {speaker!r}, {text!r}")
        seen.add(name)
        yield dict(speaker=speaker, text=text, file=name), path, start, end


def ffmpeg(*args):
    result = subprocess.run(["ffmpeg", "-nostdin", "-hide_banner", "-nostats", "-y", *args],
                            stderr=subprocess.PIPE, text=True)
    if result.returncode:
        raise ValueError(result.stderr.strip())
    return result.stderr


def trim(source, start, end, pcm):
    left = max(0, start - MARGIN_MS)
    length = end + MARGIN_MS - left
    # Seek in the source, then fade the actual endpoints even if the right margin hits EOF.
    ffmpeg("-ss", f"{left / 1000:.3f}", "-i", source, "-map", "0:a:0",
           "-t", f"{length / 1000:.3f}", *PCM, pcm)
    samples = pcm.stat().st_size // 4
    if samples < (end - left) * RATE // 1000:
        raise ValueError(f"{source.name}: endMs {end} exceeds recording")
    if not 0.15 * RATE <= samples <= 60 * RATE:
        raise ValueError(f"{source.name}: clip including margins must be 0.15 to 60 seconds")
    return samples / RATE


def measure(inputs, filters=""):
    # EBU R128 needs a 400 ms block. Pad the measurement only, never the delivered clip.
    stats = ffmpeg(*inputs, "-af", filters + "apad=whole_dur=0.4,loudnorm=I=-18:TP=-2:print_format=json",
                   "-f", "null", "-")
    values = json.loads(stats[stats.rindex("{"):stats.rindex("}") + 1])
    loudness, peak = float(values["input_i"]), float(values["input_tp"])
    if not math.isfinite(loudness) or not math.isfinite(peak):
        raise ValueError("silent or unmeasurable clip")
    return loudness, peak


def encode(pcm, seconds, target, kbps):
    inputs = [*PCM, "-i", pcm]
    fades = f"afade=t=in:d=0.01,afade=t=out:st={seconds - 0.01:.6f}:d=0.01,"
    loudness, _ = measure(inputs, fades)
    gain = -18 - loudness
    # Limit transients before encoding. AAC can add overshoot, so check the decoded signal too.
    ceiling = -2.5
    for _ in range(4):
        filters = (f"{fades}volume={gain:.3f}dB,aresample=192000,"
                   f"alimiter=limit={10 ** (ceiling / 20):.6f}:level=false:latency=true")
        ffmpeg(*inputs, "-af", filters, "-ar", str(RATE), "-ac", "1",
               "-c:a", "aac", "-profile:a", "aac_low", "-b:a", f"{kbps}k", target)
        actual, peak = measure(["-i", target])
        if peak < -1.5 and abs(actual + 18) <= 1:
            check_m4a(target)
            return
        if peak >= -1.5:
            ceiling -= peak + 2
        gain += -18 - actual
    raise ValueError(f"check source levels: {actual} LUFS, {peak} dBTP")


def build(folder, output, kbps=48):
    folder, output = folder.resolve(), output.resolve()
    if folder.is_relative_to(output):
        raise ValueError("keep the source folder outside the voice pack")
    rows = list(manifest(folder))
    index = (json.dumps(dict(schemaVersion=1, entries=[row[0] for row in rows]),
                        ensure_ascii=False, separators=(",", ":")) + "\n").encode()
    # Keep fingerprints with the recordings, outside APK assets.
    cache_path = folder / ".voice-pack-cache.json"
    cache = json.loads(cache_path.read_text("utf-8")) if cache_path.exists() else {}
    sources, updated = {}, {}
    total, encoded = len(index), 0
    output.mkdir(parents=True, exist_ok=True)
    existing = {p.name for p in output.iterdir()}
    for name in existing:
        if name != "index.json" and not re.fullmatch(r"[a-f0-9]{24}\.m4a", name):
            raise ValueError(f"unexpected file in output folder: {name}")
        if (output / name).is_symlink() or not (output / name).is_file():
            raise ValueError(f"invalid output file: {name}")

    # Finish all conversions and size checks before changing the previous pack.
    with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        stage = Path(tmp)
        pcm = stage / "line.f32le"
        for entry, source, start, end in rows:
            name = entry["file"]
            clip = output / name
            if source not in sources:
                sources[source] = digest(source)
            signature = [sources[source], start, end, MARGIN_MS, RATE]
            old = cache.get(name, {})
            intact = clip.is_file() and old.get("output") == digest(clip) and old.get("kbps") == kbps
            if intact and old.get("source") == signature:
                updated[name] = old
            else:
                seconds = trim(source, start, end, pcm)
                samples = digest(pcm)
                # An edit elsewhere in a long recording need not invalidate every clip.
                if not intact or old.get("samples") != samples:
                    clip = stage / name
                    encode(pcm, seconds, clip, kbps)
                    encoded += 1
                updated[name] = dict(source=signature, samples=samples, output=digest(clip), kbps=kbps)
            total += clip.stat().st_size
        check_size(total)
        for clip in stage.glob("*.m4a"):
            clip.replace(output / clip.name)
        if not (output / "index.json").exists() or (output / "index.json").read_bytes() != index:
            (stage / "index.json").write_bytes(index)
            (stage / "index.json").replace(output / "index.json")
        for name in existing - updated.keys() - {"index.json"}:
            (output / name).unlink()
        if updated != cache:
            cache_path.write_text(json.dumps(updated, sort_keys=True), encoding="utf-8")
    print(f"{len(rows)} clips, {encoded} encoded, {total} bytes total")
    return encoded


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path, help="folder containing manifest.json and source recordings")
    parser.add_argument("output", type=Path, nargs="?", default=ASSETS / "voice")
    parser.add_argument("--kbps", type=int, default=48, help="AAC target in kbit/s (default 48)")
    args = parser.parse_args()
    try:
        build(args.folder, args.output, args.kbps)
    except (OSError, ValueError) as error:
        parser.exit(1, f"Voice pack: {error}\n")
