"""Offline check of the bundled English clips. Only the Python standard library is needed."""
from collections import defaultdict
import json
from pathlib import Path
import re
import struct
import sys

ASSETS = Path(__file__).resolve().parents[1] / "native-android/app/src/main/assets"
MAX_BYTES = 25_000_000


def unique_fields(pairs):
    result = dict(pairs)
    if len(result) != len(pairs):
        raise ValueError("duplicate JSON field")
    return result


def source_keys(assets):
    # The bundled dictionary is global. Sentences and scene lines have explicit levels.
    groups = defaultdict(set)
    catalog = json.loads((assets / "catalog/v1.json").read_text(encoding="utf-8"))
    for word in catalog["words"]:
        groups["words"].add(("narrator", word["word"]))
    for story in catalog["stories"]:
        for sentence in story["sentences"]:
            groups[story["level"] + " sentences"].add(("narrator", sentence["english"]))
    for path in sorted((assets / "scenes").glob("*/episode.json")):
        episode = json.loads(path.read_text(encoding="utf-8"))
        if episode.get("assets", {}).get("video"):
            continue
        for node in episode["nodes"]:
            groups[episode["level"] + " scenes"].add((node["speaker"], node["text"]))
    for path in sorted((assets / "boards").glob("*/round.json")):
        game = json.loads(path.read_text(encoding="utf-8"))
        for step in game["steps"]:
            groups[game["level"] + " boards"].add((step["speaker"], step["cue"]["en"]))
    return groups


def boxes(data, start, end, required):
    """Walk ISO BMFF boxes within their parent, skipping payloads such as mdat."""
    result = {}
    while start < end:
        if end - start < 8:
            raise ValueError("truncated box header")
        size, kind = struct.unpack_from(">I4s", data, start)
        payload = start + 8
        if size == 1:
            if end - payload < 8:
                raise ValueError("truncated extended size")
            size, = struct.unpack_from(">Q", data, payload)
            payload += 8
        elif size == 0:
            size = end - start
        if not payload <= start + size <= end:
            raise ValueError("invalid box size")
        if kind in required:
            if kind in result:
                raise ValueError(f"duplicate {kind!r}")
            result[kind] = payload, start + size
        start += size
    if missing := required - result.keys():
        raise ValueError(f"missing {sorted(missing)}")
    return result


def check_m4a(path):
    data = path.read_bytes()
    try:
        top = boxes(data, 0, len(data), {b"ftyp", b"moov"})
        ftyp, limit = top[b"ftyp"]
        if limit - ftyp < 8:
            raise ValueError("truncated ftyp")
        movie, end = top[b"moov"]
        header, limit = boxes(data, movie, end, {b"mvhd"})[b"mvhd"]
        # Version 1 widens creation time, modification time and duration to 64 bits.
        if header == limit or data[header] not in (0, 1):
            raise ValueError("missing or unsupported mvhd version")
        offset, fmt = (12, ">II") if data[header] == 0 else (20, ">IQ")
        if header + offset + struct.calcsize(fmt) > limit:
            raise ValueError("truncated mvhd")
        scale, ticks = struct.unpack_from(fmt, data, header + offset)
        if not scale or not 0.15 <= ticks / scale <= 60:
            raise ValueError("expected mvhd duration of 0.15 to 60 seconds")
    except ValueError as error:
        raise ValueError(f"{path.name}: invalid m4a ({error})") from error


def check_size(total):
    if total > MAX_BYTES:
        raise ValueError(f"voice pack exceeds 25 MB: {total} bytes")


def verify(assets=ASSETS):
    folder = assets / "voice"
    index = folder / "index.json"
    if index.is_symlink() or not index.is_file():
        raise ValueError("missing or invalid index.json")
    index_bytes = index.stat().st_size
    check_size(index_bytes)
    root = json.loads(index.read_text(encoding="utf-8"), object_pairs_hook=unique_fields)
    if (not isinstance(root, dict) or set(root) != {"schemaVersion", "entries"}
            or type(root["schemaVersion"]) is not int or root["schemaVersion"] != 1
            or not isinstance(root["entries"], list)):
        raise ValueError("invalid voice index")
    groups = source_keys(assets)
    allowed = set().union(*groups.values())
    found = set()
    files = set()
    for i, row in enumerate(root["entries"]):
        if not isinstance(row, dict) or set(row) != {"speaker", "text", "file"}:
            raise ValueError(f"entry {i}: invalid fields")
        speaker, text, name = row["speaker"], row["text"], row["file"]
        if (not isinstance(speaker, str) or not re.fullmatch(r"[a-zA-Z0-9_-]+", speaker)
                or not isinstance(text, str) or not text.strip()
                or not isinstance(name, str) or not re.fullmatch(r"[a-zA-Z0-9_-]+\.m4a", name)):
            raise ValueError(f"entry {i}: invalid speaker, text or file")
        key = speaker, text
        if key in found or key not in allowed:
            raise ValueError(f"entry {i}: duplicate or orphan voice key {key!r}")
        found.add(key)
        if name in files:
            raise ValueError(f"entry {i}: duplicate file {name}")
        files.add(name)

    audio_bytes = 0
    for name in sorted(files):
        path = folder / name
        if path.is_symlink() or not path.is_file():
            raise ValueError(f"missing or invalid file {name}")
        audio_bytes += path.stat().st_size
        check_size(audio_bytes + index_bytes)
        check_m4a(path)
    orphans = {p.name for p in folder.iterdir()} - files - {"index.json"}
    if orphans:
        raise ValueError(f"orphan voice files: {sorted(orphans)}")
    for group, keys in sorted(groups.items()):
        print(f"{group}: {len(keys & found)}/{len(keys)}")
    print(f"Voice pack: {len(found)}/{len(allowed)} unique keys, {audio_bytes} audio bytes, "
          f"{audio_bytes + index_bytes} bytes total")


if __name__ == "__main__":
    try:
        verify()
    except (ValueError, OSError, struct.error) as error:
        sys.exit(f"Voice pack: {error}")
