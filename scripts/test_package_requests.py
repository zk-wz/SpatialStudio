"""Deterministic JSON corpus checked by Python's parser and v5 field shapes."""
import json
import random
from pathlib import Path

rng = random.Random(0x5A71A1)
root = Path(__file__).resolve().parent.parent
keys = {'v', 'id', 'op', 'query', 'offset', 'generation', 'epoch', 'name', 'tx', 'planHash', 'packages'}
integers = {'v', 'offset', 'generation'}

def pairs(items):
    result = {}
    for key, value in items:
        if key in result:
            raise ValueError('duplicate')
        result[key] = value
    return result

def text(value, capacity):
    if type(value) is not str or '\0' in value:
        return False
    try:
        return len(value.encode('utf-8', errors='strict')) < capacity
    except UnicodeError:
        return False

def accepts(raw):
    try:
        obj = json.loads(raw, object_pairs_hook=pairs, parse_constant=lambda _: (_ for _ in ()).throw(ValueError()))
        if type(obj) is not dict or len(raw.encode('utf-8')) > 65534:
            return False
        for key, value in obj.items():
            if key not in keys:
                return False
            if key in integers:
                if type(value) is not int or not -(2**31) <= value < 2**31:
                    return False
            elif key == 'packages':
                if type(value) is not list or not 1 <= len(value) <= 16 or not all(text(item, 64) for item in value):
                    return False
            elif not text(value, 96):
                return False
        return True
    except (ValueError, UnicodeError, RecursionError):
        return False

alphabet = ['a', '中', '🙂', '"', '\\', '/', '\t', '\n', '\r', '\b', '\f']
samples = []
for i in range(2000):
    obj = {}
    for key in rng.sample(sorted(keys), rng.randrange(12)):
        if key in integers:
            obj[key] = rng.choice([-2**31, 2**31 - 1, rng.randrange(-100000, 100000)])
        elif key == 'packages':
            obj[key] = [''.join(rng.choices(alphabet, k=rng.randrange(18))) for _ in range(rng.randrange(1, 17))]
        else:
            obj[key] = ''.join(rng.choices(alphabet, k=rng.randrange(28)))
    samples.append(json.dumps(obj, ensure_ascii=True, separators=(',', ':')))
for i in range(2000):
    key = rng.choice(sorted(keys))
    value = rng.choice([None, True, False, {}, [], 1.5, 1e100, 'x' * 96, '\0', '\ud800', '\udc00', ['x'] * 17])
    raw = json.dumps({key: value}, ensure_ascii=True, separators=(',', ':'))
    if i % 4 == 0:
        raw = raw[:-1] + ',' + raw[1:]  # duplicates, including valid typed fields
    elif i % 4 == 1:
        raw += rng.choice(['{}', 'false', 'junk', ','])
    elif i % 4 == 2:
        raw = rng.choice([raw[:-1], raw.replace(':', ' '), raw.replace('"', "'")])
    samples.append(raw)
output = root / 'tmp/package-request-test/json-corpus.txt'
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(''.join(f'{int(accepts(raw))}\t{raw}\n' for raw in samples), encoding='utf-8')
print('request JSON: 4000 reference corpus cases prepared')
