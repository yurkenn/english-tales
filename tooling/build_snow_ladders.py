"""Build the Snow Ladder stages: every step changes, adds or drops exactly one letter.

words.tsv (word, first level it may appear in, English clue) is the hand-written source. Every word must also be in
all bundled glossaries, because the clue for beginners is its meaning in the learner's own language.
Usage: python tooling/build_snow_ladders.py [--check]
"""
import argparse
import json
from pathlib import Path
import random

ROOT = Path(__file__).resolve().parents[1] / 'native-android'
SOURCE = ROOT / 'backend/content/snow-ladder/words.tsv'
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
    words = {}
    for line in SOURCE.read_text('utf-8').splitlines():
        word, level, clue = line.split('\t')
        assert word not in words, f'{word}: listed twice'
        assert word.isalpha() and word.islower() and 3 <= len(word) <= 6 and level in LEVELS and clue, line
        assert word not in ''.join(c if c.isalpha() else ' ' for c in clue.lower()).split(), f'{word}: its clue gives it away'
        words[word] = (LEVELS.index(level), clue)
    assert len({clue for _, clue in words.values()}) == len(words), 'Two words share a clue'
    for file in sorted(GLOSSARY.glob('*.json')):
        known = {e['lemma'] for e in json.loads(file.read_text('utf-8'))['entries'] if e['gloss'].strip()}
        assert not words.keys() - known, f'{file.name} has no meaning for {sorted(words.keys() - known)}'
    return words


def ladders(words, level):
    """The least-used words first, so a level keeps meeting new ones; the seed keeps the result stable."""
    rng = random.Random(f'snow-{level}')
    rank = LEVELS.index(level)
    allowed = sorted(w for w in words if words[w][0] <= rank)
    near = {w: [v for v in allowed if one_letter(w, v)] for w in allowed}
    used = {w: 0 for w in allowed}
    pairs = set()
    result = []
    for stage in range(STAGES):
        climbs = CLIMBS[level][stage * 2 // STAGES]
        best = None
        for _ in range(20000):
            path = [rng.choice(allowed)]
            while len(path) <= climbs:
                # A step may not be a detour: the word two steps back must not already be one letter away.
                options = [v for v in near[path[-1]] if v not in path and not any(v in near[p] for p in path[-3:-1])]
                if not options:
                    break
                path.append(rng.choice(options))
            if len(path) <= climbs:
                continue
            lengths = len({len(w) for w in path})
            own = sum(words[w][0] == rank for w in path)
            steps = [frozenset(pair) for pair in zip(path, path[1:])]
            score = 3 * sum(used[w] ** 2 + used[w] for w in path) + 6 * sum(step in pairs for step in steps) - own - lengths
            if best is None or score < best[0]:
                best = (score, path, steps)
        assert best, f'{level} stage {stage + 1}: no ladder of {climbs} climbs'
        for w in best[1]:
            used[w] += 1
        pairs.update(best[2])
        result.append(best[1])
    return result


def build():
    words = read_words()
    levels = {level: ladders(words, level) for level in LEVELS}
    played = sorted({w for stages in levels.values() for path in stages for w in path})
    return {'schemaVersion': 1, 'clues': {w: words[w][1] for w in played}, 'levels': levels}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    text = json.dumps(build(), ensure_ascii=False, indent=1) + '\n'
    if parser.parse_args().check:
        assert TARGET.read_text('utf-8') == text, 'Snow ladders are stale: python tooling/build_snow_ladders.py'
        print('Snow ladders are current')
    else:
        TARGET.parent.mkdir(parents=True, exist_ok=True)
        TARGET.write_text(text, 'utf-8')


if __name__ == '__main__':
    main()
