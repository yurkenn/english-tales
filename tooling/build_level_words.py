"""Build the level words: about 2,000 words from A1 to B2 in themed sets, each with a meaning and an example sentence.

cefrj.tsv holds each word's level and theme (see README.md beside it for the source and its licence). The meaning comes from
the bundled glossary or a learning word; words.tsv and the Snow Ladder's meanings fill in the rest. The example comes from
words.tsv or examples.tsv, else from the glossary, the learning word or the shortest story sentence that uses the word.
Usage: python tooling/build_level_words.py [--check]
"""
import argparse
from collections import Counter
import json
from pathlib import Path
import re

from build_snow_ladders import GLOSSARY, LEVELS, MEANINGS, ROOT

SOURCE = ROOT / 'backend/content/level-words'
TARGET = ROOT / 'app/src/main/assets/levels'
THEMES = ('people', 'home', 'food', 'clothes', 'body', 'school', 'work', 'town', 'travel', 'nature', 'leisure',
          'actions', 'describing', 'things', 'small')
SET = 10
SMALLEST = 6
# These explain a noun or adjective in the sets; in a story the word is nearly always the verb, which the glossary explains.
SETS_ONLY = set('''beginning climbing dancing fishing living meeting painting reading shopping smoking swimming
    camping cooking ending heating running sailing singing skiing training writing
    advanced bored broken closed confused dressed excited pleased relaxed retired
    annoyed concerned confusing delighted depressed divorced engaged farming frozen hearing involved leading limited
    opening parking prepared qualified recording relaxing satisfied scared setting shocked spelling talented teaching
    found related united fixed detailed educated impressed planning hunting clothing marketing'''.split())
# Snow Ladder words whose meaning there also fits the stories. The others were written for one clue only.
READER = set('''add bad bake bay bet boast bold bow cab calm car charm chin clap dive east farm fence fill fit fold fool fur hall hate
    hit hot lane late lawn less list lock lost low main mile mill mind mud pale pan park part pet port pot rare rise roar rope rude
    rule sack sail seem shock side sir spoil start stuck suit twin wide yawn'''.split())
# Irregular forms of the new words; the regular ones are found by the app's Lemmatizer.
FORMS = {'laid': 'lay', 'lying': 'lie', 'rang': 'ring', 'fishermen': 'fisherman', 'controlled': 'control', 'risen': 'rise',
         'rose': 'rise', 'whom': 'who', 'mice': 'mouse',
         # Regular ones that would be taken for "car", "dye" and "tub".
         'cared': 'care', 'dying': 'die', 'tubes': 'tube'}
LIMIT = 90
GRIM = re.compile(r'\b(dead|die[ds]?|death|kill\w*|murder\w*|blood\w*|hang(ed)?|stab\w*|corpse|cut off|her body|beat her)\b', re.I)


def rows(path):
    return [line.split('\t') for line in path.read_text('utf-8').splitlines()]


def build():
    head, *written = rows(SOURCE / 'words.tsv')
    langs = head[3:]
    assert all(len(r) == len(head) and all(r) for r in written), 'words.tsv has an empty or missing column'
    assert len({r[0] for r in written}) == len(written), 'words.tsv lists a word twice'
    snow_head, *snow = rows(MEANINGS)
    levels = {word: (level, theme) for word, level, theme in rows(SOURCE / 'cefrj.tsv')}
    assert all(level in LEVELS and theme in THEMES for level, theme in levels.values())
    catalog = json.loads((ROOT / 'app/src/main/assets/catalog/v2.json').read_text('utf-8'))
    learning = {}
    for item in catalog['words']:
        learning.setdefault(item['word'].lower(), item)
    master = json.loads((ROOT / 'backend/content/glossary/tr.json').read_text('utf-8'))
    glossary = {e['lemma'] for e in json.loads((GLOSSARY / 'tr.json').read_text('utf-8'))['entries']}
    own = {r[0] for r in written} | {r[0] for r in snow}

    # Examples, best source first.
    def uses(word, text):
        forms = {word} | {form for form, lemma in {**master['forms'], **FORMS}.items() if lemma == word}
        return any(token in forms or token in (word + 's', word + 'es', word + 'd', word + 'ed', word + 'ing')
                   for token in re.findall('[a-z]+', text.lower()))
    examples = {r[0]: r[2] for r in written} | {r[0]: r[1] for r in rows(SOURCE / 'examples.tsv')}
    drafts = {e['lemma']: e.get('example', '') for e in master['entries']}
    sentences = sorted((s['english'] for story in catalog['stories'] for s in story['sentences'] if len(s['english']) <= LIMIT),
                       key=lambda text: (abs(len(text) - 40), text))

    def example(word):
        if word in examples:
            return examples[word]
        first = [t for t in (learning.get(word, {}).get('example', ''), drafts.get(word, '')) if t and len(t) <= LIMIT]
        found = [text for text in first + sentences if uses(word, text)]
        # The word as it is listed and a calm sentence make the better card; the earlier source wins a tie.
        return min(found, key=lambda t: (bool(GRIM.search(t)), not re.search(rf'\b{word}\b', t.lower()), len(t) > 70), default=None)

    # A theme with only a few words at a level is no set of its own; its words join the general one.
    sizes = Counter(levels.values())
    levels = {w: (level, theme if sizes[level, theme] >= SMALLEST else 'things') for w, (level, theme) in levels.items()}
    sets = {}
    for level in LEVELS:
        sets[level] = []
        for theme in THEMES:
            words = sorted(w for w, place in levels.items() if place == (level, theme))
            # Alphabetical neighbours look alike; a stride mixes them, always in the same way.
            count = max(1, round(len(words) / SET))
            for i in range(count if words else 0):
                sets[level].append({'theme': theme, 'words': words[i::count]})
    missing = [w for w in levels if w not in own and w not in glossary and w not in learning]
    assert not missing, f'No meaning for {missing}'
    without = [w for w in levels if not example(w)]
    assert not without, f'No example for {without}'

    extra = {r[0] for r in written} | {r[0] for r in snow if r[0] in levels}
    extra -= glossary | learning.keys()
    reader = sorted(w for w in extra if w not in SETS_ONLY and (w in READER or w not in {r[0] for r in snow}))
    assert not READER - own, f'Unknown reader words {READER - own}'
    explained = glossary | learning.keys() | set(reader)
    forms = {form: lemma for form, lemma in FORMS.items() if lemma in explained and form not in master['forms'] and form not in explained}
    files = {TARGET / 'words.json': {'schemaVersion': 1, 'sets': sets, 'examples': {w: example(w) for w in sorted(levels)},
                                     'reader': reader, 'forms': forms}}
    for lang in langs:
        meanings = {r[0]: r[snow_head.index(lang)] for r in snow} | {r[0]: r[head.index(lang)] for r in written}
        files[TARGET / f'{lang}.json'] = {w: meanings[w] for w in sorted(extra)}
    return {path: json.dumps(data, ensure_ascii=False, indent=1) + '\n' for path, data in files.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    files = build()
    if parser.parse_args().check:
        for path, text in files.items():
            assert path.read_text('utf-8') == text, f'{path.name} is stale: python tooling/build_level_words.py'
        print('Level words are current')
    else:
        TARGET.mkdir(parents=True, exist_ok=True)
        for path, text in files.items():
            path.write_text(text, 'utf-8')


if __name__ == '__main__':
    main()
