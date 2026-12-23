"""Build the Snow Ladder stages: every step changes, adds or drops exactly one letter.

words.tsv holds the words, the first level each may appear in and a hand-written English clue. Levels come from the
CEFR-J Wordlist Version 1.5, compiled by Yukio Tono, Tokyo University of Foreign Studies (free also for commercial use
when cited; see README.md beside it). meanings.tsv holds the meaning in the learner's language, for words the bundled
glossaries lack or explain in another sense; every word needs one or the other.
Usage: python tooling/build_snow_ladders.py [--check]
"""
import argparse
import json
from pathlib import Path
import random

ROOT = Path(__file__).resolve().parents[1] / 'native-android'
WORDS = ROOT / 'backend/content/snow-ladder/words.tsv'
MEANINGS = WORDS.with_name('meanings.tsv')
GLOSSARY = ROOT / 'app/src/main/assets/glossary'
TARGET = ROOT / 'app/src/main/assets/ladders/snow.json'
LEVELS = ('A1', 'A2', 'B1', 'B2')
STAGES = 12
# Climbs in the first and in the second half of a level: long enough that three lives matter.
CLIMBS = {'A1': (8, 10), 'A2': (10, 12), 'B1': (12, 14), 'B2': (14, 16)}


def one_letter(a, b):
    """True when b is a with exactly one letter changed, added or dropped."""
    if len(a) == len(b):
        return sum(x != y for x, y in zip(a, b)) == 1
    short, long = sorted((a, b), key=len)
    return len(long) - len(short) == 1 and any(long[:i] + long[i + 1:] == short for i in range(len(long)))


def read_words():
    """The words with their level and clue, and the meanings written for the game, by language."""
    head, *rows = [line.split('\t') for line in MEANINGS.read_text('utf-8').splitlines()]
    assert all(len(row) == len(head) and all(row) for row in rows), 'meanings.tsv has an empty or missing column'
    meanings = {lang: {row[0]: row[i] for row in rows} for i, lang in enumerate(head) if i}
    words = {}
    for line in WORDS.read_text('utf-8').splitlines():
        word, level, clue = line.split('\t')
        assert word not in words, f'{word}: listed twice'
        assert word.isalpha() and word.islower() and 3 <= len(word) <= 6 and level in LEVELS and clue, line
        assert word not in ''.join(c if c.isalpha() else ' ' for c in clue.lower()).split(), f'{word}: its clue gives it away'
        words[word] = (LEVELS.index(level), clue)
    assert len({clue for _, clue in words.values()}) == len(words), 'Two words share a clue'
    glossaries = sorted(GLOSSARY.glob('*.json'))
    assert {file.stem for file in glossaries} == meanings.keys(), 'meanings.tsv and the glossaries have other languages'
    for file in glossaries:
        known = {e['lemma'] for e in json.loads(file.read_text('utf-8'))['entries'] if e['gloss'].strip()} | meanings[file.stem].keys()
        assert not words.keys() - known, f'{file.name} has no meaning for {sorted(words.keys() - known)}'
    return words, meanings


def ladders(words, level):
    """Words of the level itself first, and each as rarely as possible; the seed keeps the result stable."""
    rng = random.Random(f'snow-{level}')
    rank = LEVELS.index(level)
    allowed = sorted(w for w in words if words[w][0] <= rank)
    starts = [w for w in allowed if words[w][0] == rank]
    near = {w: [v for v in allowed if one_letter(w, v)] for w in allowed}
    used = {w: 0 for w in allowed}
    result = []
    for stage in range(STAGES):
        climbs = CLIMBS[level][stage * 2 // STAGES]
        best = None
        for _ in range(5000):
            path = [rng.choice(starts)]
            while len(path) <= climbs:
                # A step may not be a detour: the word two steps back must not already be one letter away.
                options = [v for v in near[path[-1]] if v not in path and not any(v in near[p] for p in path[-3:-1])]
                if not options:
                    break
                path.append(rng.choices(options, [(6 if words[v][0] == rank else 1) / (1 + 4 * used[v]) for v in options])[0])
            if len(path) <= climbs:
                continue
            # A level opens with two changes, the easiest move to understand.
            if stage == 0 and len({len(w) for w in path[:3]}) > 1:
                continue
            # How far a word lies below the level counts against it: "cat" teaches nothing at B2.
            score = sum(6 * used[w] + 1.5 * (rank - words[w][0]) for w in path)
            if best is None or score < best[0]:
                best = (score, path)
        assert best, f'{level} stage {stage + 1}: no ladder of {climbs} climbs'
        for w in best[1]:
            used[w] += 1
        result.append(best[1])
    return result


def build():
    """Every file the app needs, by its path."""
    words, meanings = read_words()
    levels = {level: ladders(words, level) for level in LEVELS}
    played = sorted({w for stages in levels.values() for path in stages for w in path})
    files = {TARGET: {'schemaVersion': 1, 'clues': {w: words[w][1] for w in played}, 'levels': levels}}
    for lang, glosses in meanings.items():
        files[TARGET.with_name(f'meanings-{lang}.json')] = {w: glosses[w] for w in played if w in glosses}
    return {path: json.dumps(data, ensure_ascii=False, indent=1) + '\n' for path, data in files.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    files = build()
    if parser.parse_args().check:
        for path, text in files.items():
            assert path.read_text('utf-8') == text, f'{path.name} is stale: python tooling/build_snow_ladders.py'
        print('Snow ladders are current')
    else:
        TARGET.parent.mkdir(parents=True, exist_ok=True)
        for path, text in files.items():
            path.write_text(text, 'utf-8')


if __name__ == '__main__':
    main()
