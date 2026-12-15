import contextlib
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest

from verify_voice_pack import MAX_BYTES, verify


def box(kind, data):
    return struct.pack(">I4s", len(data) + 8, kind) + data


FTYP = box(b"ftyp", b"M4A " + bytes(4))


def movie(ticks=500, scale=1000, version=0):
    times = bytes(19 if version else 11) + struct.pack(">IQ" if version else ">II", scale, ticks)
    return box(b"moov", box(b"mvhd", bytes([version]) + times))



class VoicePackTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.voice = self.root / "voice"
        self.voice.mkdir()
        (self.root / "catalog").mkdir()
        (self.root / "catalog/v1.json").write_text(json.dumps({
            "words": [{"word": "cat"}],
            "stories": [{"level": "A2", "sentences": [{"english": "A cat."}]}]
        }))
        scene = self.root / "scenes/one"
        scene.mkdir(parents=True)
        (scene / "episode.json").write_text(json.dumps({
            "level": "A1", "nodes": [{"speaker": "ann", "text": "A cat."}]
        }))
        self.index = self.voice / "index.json"
        self.word = dict(speaker="narrator", text="cat", file="one.m4a")
        self.line = dict(speaker="ann", text="A cat.", file="two.m4a")
        self.audio = self.voice / self.word["file"]

    def check(self, *entries):
        self.index.write_text(json.dumps(dict(schemaVersion=1, entries=entries)))
        with contextlib.redirect_stdout(io.StringIO()) as output:
            verify(self.root)
        return output.getvalue()

    def test_empty_and_coverage_at_duration_limits(self):
        self.assertIn("0/3 unique keys, 0 audio bytes", self.check())
        size = self.audio.write_bytes(FTYP + movie(150))
        size += (self.voice / self.line["file"]).write_bytes(FTYP + movie(60 * 48000, 48000, 1))
        report = self.check(self.line, self.word)
        self.assertIn("A1 scenes: 1/1", report)
        self.assertIn("A2 sentences: 0/1", report)
        self.assertIn("words: 1/1", report)
        self.assertIn(f"{size} audio bytes, {size + self.index.stat().st_size} bytes total", report)
        self.assertIn("A2 sentences: 1/1", self.check(self.word, dict(self.line, speaker="narrator")))

    def test_video_needs_no_recordings(self):
        scene = self.root / "scenes/movie"
        scene.mkdir()
        (scene / "episode.json").write_text(json.dumps({
            "level": "A2", "assets": {"video": "scene.mp4"},
            "nodes": [{"speaker": "pip", "text": "Hi!"}, {"text": "Pip laughs."}]
        }))
        self.assertIn("0/3 unique keys", self.check())

    def test_board_cues_use_only_the_exact_english_line_and_actor(self):
        board = self.root / "boards/post"
        board.mkdir(parents=True)
        (board / "round.json").write_text(json.dumps({
            "level": "B1", "steps": [{"speaker": "ece", "cue": {"en": "Both.", "tr": "İkisi de."}}]
        }))
        self.assertIn("B1 boards: 0/1", self.check())
        self.audio.write_bytes(FTYP + movie())
        cue = dict(self.word, speaker="ece", text="Both.")
        self.assertIn("B1 boards: 1/1", self.check(cue))
        for wrong in [dict(cue, speaker="can"), dict(cue, text="İkisi de.")]:
            with self.assertRaisesRegex(ValueError, "orphan"):
                self.check(wrong)

    def test_missing_orphan_and_shared_files(self):
        with self.assertRaisesRegex(ValueError, "missing"):
            self.check(self.word)
        self.audio.write_bytes(FTYP + movie())
        with self.assertRaisesRegex(ValueError, "orphan"):
            self.check()
        with self.assertRaisesRegex(ValueError, "duplicate file"):
            self.check(self.word, dict(self.line, file=self.word["file"]))

    def test_invalid_boxes_and_duration(self):
        for data in [b"bad file", FTYP, movie(), FTYP + movie()[:-1], FTYP + movie() * 2,
                     box(b"mdat", FTYP + movie()), FTYP + box(b"moov", box(b"mvhd", bytes(12))),
                     FTYP + movie(149), FTYP + movie(60001, version=1), FTYP + movie(scale=0),
                     FTYP + movie(version=2), FTYP + struct.pack(">I4s", 1, b"moov"),
                     FTYP + struct.pack(">I4s", 7, b"moov")]:
            self.audio.write_bytes(data)
            with self.subTest(data=data), self.assertRaisesRegex(ValueError, "m4a"):
                self.check(self.word)

    def test_size_includes_index_and_all_files(self):
        self.audio.write_bytes(FTYP + movie())
        second = self.voice / self.line["file"]
        second.write_bytes(FTYP + movie() + box(b"mdat", b""))
        self.check(self.word, self.line)
        # A final zero-sized box extends to EOF. Add padding up to the exact budget.
        with second.open("r+b") as stream:
            stream.seek(-8, 2)
            stream.write(bytes(4))
            stream.truncate(MAX_BYTES - self.index.stat().st_size - self.audio.stat().st_size)
        self.check(self.word, self.line)
        with second.open("ab") as stream:
            stream.write(b"x")
        with self.assertRaisesRegex(ValueError, "25 MB"):
            self.check(self.word, self.line)

    def test_rejects_stale_text_wrong_actor_bad_fields_and_keys(self):
        self.audio.write_bytes(FTYP + movie())
        for change in [dict(text="Cat"), dict(text="cat "), dict(speaker="ann"), dict(text=3),
                       dict(file="../one.m4a"), dict(file="one.wav"), dict(extra=3),
                       dict(startMs=0, endMs=100)]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                self.check(dict(self.word, **change))
        with self.assertRaisesRegex(ValueError, "duplicate"):
            self.check(self.word, dict(self.word, file="other.m4a"))

    def test_strict_root(self):
        for raw in ['{}', '{"schemaVersion":true,"entries":[]}', '{"schemaVersion":1,"entries":[],"entries":[]}']:
            self.index.write_text(raw)
            with self.assertRaises(ValueError):
                verify(self.root)


if __name__ == "__main__":
    unittest.main()
