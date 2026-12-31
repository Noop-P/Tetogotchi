"""Verify the finished Freeloid lines, their timing, and their packaging without a voicebank."""
from array import array
from hashlib import sha256
from math import log10, sqrt
import sys
from pathlib import Path
import json
import wave
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'build/iteration13'
RATE = 48000
KEYS = 'ten nine eight seven six five four three two one new_year'.split()


def mouth(clip):
    # Every 25 ms, measure the voiced part (a low pass suppresses sibilants).
    filtered = 0.
    energy = []
    for i in range(0, len(clip), RATE // 40):
        total = 0.
        for sample in clip[i:i+RATE//40]:
            filtered += .14 * (sample / 32768. - filtered)
            total += filtered ** 2
        energy.append(sqrt(total / (RATE // 40)))
    high = max(energy)
    if high <= .002:
        raise ValueError('Missing voiced syllables')
    levels = [round(255 * max(0., (x - .002) / (high - .002)) ** .72) for x in energy]
    if not 0 <= levels[0] <= 80 or levels[-1] != 0:
        raise ValueError(f'Open mouth at clip boundary: {levels}')
    return [0, *levels, 0]


def check(suffix, digests, lips):
    with wave.open(str(OUT / f'teto-countdown{suffix}.wav'), 'rb') as wav:
        if (wav.getnchannels(), wav.getsampwidth(), wav.getframerate(), wav.getnframes()) != (1, 2, RATE, 12 * RATE):
            raise ValueError('Expected a 12-second mono 48 kHz PCM16 preview. Run tools/sound_bank.py --check first.')
        samples = array('h', wav.readframes(wav.getnframes()))
    rows = ['cue\tonset_ms\tlast_ms\tpeak_dBFS\togg_sha256']
    with ZipFile(ROOT / 'build/libs/tetogotchi-1.0.0.jar') as jar:
        raw = [name for name in jar.namelist() if name.lower().endswith(('.wav', '.frq', '.ust', '.ini', '.pmk'))]
        if raw:
            raise ValueError(f'Unpackaged source audio or configuration in mod: {raw}')
        manifest = json.loads(jar.read('assets/tetogotchi/sounds.json'))
        for i, base in enumerate(KEYS):
            key = base + suffix
            sound, = manifest['teto.' + key]['sounds']
            if sound['name'] != f'tetogotchi:teto/{key}_1' or sound['attenuation_distance'] != 24:
                raise ValueError(f'Unexpected sound definition: {key}')
            path = f'assets/tetogotchi/sounds/teto/{key}_1.ogg'
            data = jar.read(path)
            digest = sha256(data).hexdigest()
            if (ROOT / 'src/main/resources' / path).read_bytes() != data or digest in digests:
                raise ValueError(f'Stale or duplicate voice: {key}')
            digests.add(digest)
            clip = samples[i*RATE:(i + (2 if base == 'new_year' else 1))*RATE]
            lips['teto.'+key] = mouth(clip)
            active = [j for j, value in enumerate(clip) if abs(value) > .007 * 32768]
            if not active:
                raise ValueError(f'Silent voice: {key}')
            first, last = (active[j] * 1000 // RATE for j in (0, -1))
            peak = 20 * log10(max(map(abs, clip)) / 32768)
            if not (5 < first < 60 and 260 < last < (1900 if base == 'new_year' else 940) and peak < -2):
                raise ValueError(f'{key}: onset={first}ms end={last}ms peak={peak:.1f}dBFS')
            rows.append(f'{key}\t{first}\t{last}\t{peak:.1f}\t{digest}')
    (OUT / f'teto-countdown{suffix}.tsv').write_text('\n'.join(rows) + '\n', 'utf8')


if __name__ == '__main__':
    voices = set()
    lips = {}
    for suffix in ('', '_en'):
        check(suffix, voices, lips)
    resource = 'assets/tetogotchi/countdown_mouth.json'
    path = ROOT / 'src/main/resources' / resource
    if sys.argv[1:] == ['--generate-lips']:
        path.write_text(json.dumps(lips, separators=(',', ':'))+'\n', 'utf8')
    elif sys.argv[1:]:
        raise ValueError('Expected --generate-lips or no arguments')
    else:
        with ZipFile(ROOT / 'build/libs/tetogotchi-1.0.0.jar') as jar:
            if json.loads(path.read_bytes()) != lips or path.read_bytes() != jar.read(resource):
                raise ValueError('Stale countdown mouth movements')
    print(f'Countdown: {len(voices)} distinct RU/EN packaged lines; timing and peaks OK; no source bank files')
