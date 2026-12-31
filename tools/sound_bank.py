"""Render original one-shots, or audit the packaged bank without regenerating it."""
from array import array
import json
from math import cos, exp, log10, pi, sin, sqrt, tau
import os
from pathlib import Path
from random import Random
import subprocess
import sys
import wave
from zipfile import ZipFile

RATE = 48000
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/tetogotchi'
OUT = ROOT / 'build/iteration13'
FFMPEG = os.environ.get('FFMPEG', 'ffmpeg')
# Variants, attenuation in blocks, length, target RMS dBFS, source description.
COUNTDOWN = dict(zip('ten nine eight seven six five four three two one new_year'.split(),
                     'Десять Девять Восемь Семь Шесть Пять Четыре Три Два Один'.split() + ['С Новым годом!'], strict=True))
ENGLISH = dict(zip((key+'_en' for key in COUNTDOWN),
                   'Ten Nine Eight Seven Six Five Four Three Two One'.split()+['Happy New Year!'],strict=True))
SPOKEN = COUNTDOWN | ENGLISH
BANK = {
    'unlock': (3, 24, 1.65, -21, 'Felt strike, rising glass and resonant air'),
    'level': (2, 24, 1.12, -21, 'Paired wooden tines, high glass overtone'),
    'claim': (2, 24, .52, -22, 'Latch click and muted bell'),
    'vow': (1, 24, 2.45, -21, 'Slow layered glass, low resonant tail'),
    'gift': (2, 24, 1.04, -22, 'Paper brush, two soft tines'),
    'kiss': (2, 24, .96, -22, 'Rounded pop, air release and glass dust'),
    'sigh': (3, 24, 1.24, -23, 'Cloth, bandpass noise and descending breath'),
    'chuckle': (3, 24, .76, -22, 'Two short pitched air pulses with a trailing puff'),
    'breath': (3, 24, 1.45, -23, 'Filtered inhale and longer exhale'),
    'notice': (2, 24, .64, -22, 'Curious soft upward chirp'),
    'sob': (3, 24, 2.16, -23, 'Прерывистый вдох, дрожащий голос и тихий выдох'),
    'protest': (2, 24, .62, -22, 'Soft descending puff and low pluck'),
    'shout': (2, 24, 1.08, -23, 'Резкий окрик с шипением и смычкой или два отрывистых слога'),
    'breakdown': (1, 24, 1.86, -23, 'Сдавленный вдох, надлом голоса и затихающий крик'),
    'relief': (1, 24, 1.58, -24, 'Два лёгких всхлипа и тёплый выдох с улыбкой'),
    **{key: (1, 24, 1.95 if key.removesuffix('_en') == 'new_year' else .94, -22, 'Freeloid · Kasane Teto JA · ' + word)
       for key, word in SPOKEN.items()},
}


def render(name, variant, length, target):
    rng = Random(f'tetogotchi/{name}/{variant}')
    samples = [0.] * round(length * RATE)
    shift = [1., .945, 1.062][variant]

    def tone(start, hz, amplitude, decay, attack=.005, bend=0, finish=0):
        # Integrate a pitch glide with a short transient and a slower exponential fall.
        phase = 0.
        for i in range(round(start * RATE), min(len(samples), round((start + decay * 8) * RATE))):
            t = i / RATE - start
            phase += tau * hz * shift * (1 + bend * exp(-32 * t) + finish * (1 - exp(-6 * t))) / RATE
            samples[i] += sin(phase) * amplitude * (1 - exp(-t / attack)) * exp(-t / decay)

    def glass(start, hz, gain, tail):
        for ratio, amp, life in [(1, 1, 1), (2.008, .23, .63), (3.023, .09, .44), (4.19, .035, .23)]:
            tone(start, hz * ratio, gain * amp, tail * life, .004, .008)
        tone(start + .024, hz * 1.004, gain * .24, tail * 1.1, .037)
        tone(start, hz / 2, gain * .53, tail * .52, .011)

    def air(start, duration, gain, center, width):
        # A two-pole resonator driven by seeded white noise, swept by a soft envelope.
        radius = exp(-pi * width / RATE)
        a = 2 * radius * cos(tau * center * shift / RATE)
        b = radius ** 2
        x = y = 0.
        for i in range(round(start * RATE), min(len(samples), round((start + duration) * RATE))):
            u = (i / RATE - start) / duration
            x, y = a * x - b * y + rng.uniform(-1, 1) * (1 - radius), x
            samples[i] += x * gain * sin(pi * u) ** 2 * (1 + .11 * sin(29 * u))

    def puff(start, duration, gain, base, fall):
        air(start, duration, gain * .53, 940, 510)
        air(start, duration, gain * .46, 2650, 950)
        for k, amp in enumerate((.31, .17, .065, .035), 1):
            tone(start, base * k, amp * gain, duration * .26, duration * .14, -.13, fall)

    def syllable(start, duration, gain, pitch, vowel, tremor, attack, release):
        # Sweep the first two vocal resonances independently of the glottal pulses.
        offset = round(start * RATE)
        phase = 0.
        onset, crest, end = pitch
        f1, f2, last1, last2 = vowel
        for j in range(round(duration * RATE)):
            t = j / RATE
            u = t / duration
            shake = tremor * sin(tau * (5.9 * t + 1.6 * t * t))
            hz = onset + (crest - onset) * min(1., 4 * u) + (end - crest) * max(0., (4 * u - 1) / 3)
            hz *= shift * (1 + .06 * shake + .009 * sin(131 * t) + rng.uniform(-.014, .014))
            phase += tau * hz / RATE
            low = f1 + (last1 - f1) * u
            high = f2 + (last2 - f2) * u
            pulse = .32 * sin(phase)
            for k in range(1, 12):
                freq = k * hz
                weight = .82 / (1 + ((freq - low) / 165) ** 2) + .42 / (1 + ((freq - high) / 220) ** 2)
                pulse += weight * sin(k * phase)
            envelope = min(1., t / attack, (duration - t) / release)
            samples[offset + j] += .18 * gain * envelope * (1 + .32 * shake) * pulse
        air(start, duration, .13 * gain, 1810, 820)

    if name in ('unlock', 'level', 'claim', 'vow', 'gift'):
        tones = {
            'unlock': [(0, 440, .78, .21), (.105, 660, .76, .26), (.245, 1100, .48, .32), (.27, 550, .45, .37)],
            'level': [(0, 494, .85, .16), (.128, 741, .65, .24)],
            'claim': [(0, 332, .9, .048), (.05, 996, .4, .085)],
            'vow': [(0, 330, .8, .46), (.04, 495, .6, .53), (.28, 825, .44, .53), (.54, 1320, .2, .42)],
            'gift': [(.026, 587, .62, .19), (.105, 881, .42, .21)]
        }
        for args in tones[name]:
            glass(*args)
        air(0, .075 if name == 'claim' else .23, .13, 2100, 1100)
        tone(0, 175, .54, .034, .002, .38)
    elif name == 'kiss':
        tone(.015, 370, .73, .033, .004, 1.25, -.45)
        air(.003, .065, .28, 1750, 850)
        puff(.05, .48, .33, 298, -.18)
        glass(.092, 988, .093, .19)
        glass(.17, 1482, .043, .13)
    elif name == 'chuckle':
        puff(0, .202, 1, 382, -.25)
        puff(.194 + variant * .013, .25, .82, 339, -.32)
        air(.36, .31, .14, 1480, 770)
    elif name == 'sigh':
        air(0, .22, .21, 1750, 1150)
        puff(.056, .88 + .07 * variant, .79, 305, -.33)
        air(.22, .94, .26, 1230, 690)
    elif name == 'breath':
        air(0, .42, .24, 2050, 900)
        air(.48, .91, .33, 1160, 680)
        air(.48, .88, .12, 2920, 1180)
    elif name == 'sob':
        # Broken inhalations, irregular glottal pulses and a breathy release.
        gap = (.24, .32, .19)[variant]
        air(0, .22, .29, 2100, 850)
        air(gap, .29, .41, 1750, 800)
        for start, length, pitch, gain in [(.09, .17, 286, .43), (gap + .12, .27, 318, .61),
                                            (.79, 1.04, 274, .86)]:
            phase = 0.
            for i in range(round(start * RATE), round((start + length) * RATE)):
                t = i / RATE - start
                u = t / length
                flutter = sin(tau * (5.2 * t + .81 * t * t) + .3 * variant)
                phase += tau * pitch * shift * (1.09 - .34 * u + .042 * flutter + rng.uniform(-.012, .012)) / RATE
                envelope = max(0., sin(pi * u)) ** 1.4 * (1 + .23 * flutter) * (1 - .57 * u)
                voice = sin(phase) + .49 * sin(phase * 2) + .21 * sin(phase * 3) + .09 * sin(phase * 5)
                samples[i] += gain * envelope * voice * .21
            air(start, length, .4 * gain, 920, 430)
        air(1.29, .74, .27, 1620, 790)
    elif name == 'shout' and variant == 0:
        # /s/ hiss, /t/ burst, abruptly closed rounded vowel and a final lip release.
        air(.01, .19, .75, 6250, 2550)
        air(.21, .047, .56, 3900, 1650)
        syllable(.24, .46, 1., (330, 495, 298), (720, 1240, 520, 960), .22, .026, .051)
        air(.752, .068, .32, 1360, 620)
    elif name == 'shout':
        # Two clipped syllables, closing into a front vowel on the second attack.
        air(.01, .136, .33, 2250, 1200)
        syllable(.098, .365, .93, (335, 446, 322), (510, 1660, 330, 2350), .18, .034, .066)
        air(.496, .052, .44, 3250, 1250)
        syllable(.525, .361, .85, (394, 418, 239), (425, 2520, 330, 2780), .23, .019, .11)
        air(.709, .26, .14, 1980, 880)
    elif name == 'breakdown':
        air(.012, .262, .44, 1720, 930)
        syllable(.208, .305, .94, (277, 418, 505), (615, 1660, 930, 1490), .57, .085, .031)
        air(.434, .246, .35, 2350, 1120)
        syllable(.587, .965, .89, (453, 519, 242), (960, 1480, 520, 1260), .95, .045, .45)
        air(1.18, .55, .25, 1330, 760)
    elif name == 'relief':
        for start, duration, pitch in [(.054, .16, (254, 331, 378)), (.327, .21, (292, 411, 350))]:
            air(start - .05, duration + .09, .28, 2140, 940)
            syllable(start, duration, .53, pitch, (360, 2560, 535, 2200), .54, .07, .049)
        air(.563, .88, .26, 1540, 860)
        syllable(.61, .693, .46, (318, 357, 234), (655, 2080, 405, 2280), .39, .105, .42)
    elif name == 'notice':
        tone(0, 285, .48, .105, .029, .14, .49)
        tone(.03, 570, .21, .11, .032, .05, .49)
        air(.004, .28, .13, 1630, 550)
    else:
        puff(0, .39, .8, 268, -.34)
        tone(.008, 204, .3, .11, .012, .27, -.23)

    # Diffuse early reflections; keep the mono direct attack clear for spatial playback.
    direct = samples.copy()
    for ms, gain in [(31, .081), (53, -.057), (79, .048), (113, .032), (157, -.025), (213, .016)]:
        delay = round(ms * RATE / 1000)
        for i in range(delay, len(samples)):
            samples[i] += gain * direct[i - delay]
    for i in range(len(samples)):
        samples[i] *= min(1., i / 96, (len(samples) - i - 1) / 3400) ** 2
    gain = min(.63 / max(map(abs, samples)), 10 ** (target / 20) / rms(samples))
    return array('f', (v * gain for v in samples)).tobytes()


def rms(values):
    return sqrt(sum(v * v for v in values) / len(values))


def ff(*args, data=None):
    return subprocess.run([FFMPEG, '-hide_banner', '-loglevel', 'error', *args],
                          input=data, check=True, stdout=subprocess.PIPE).stdout


def main(generate, winter=False, english=False):
    OUT.mkdir(parents=True, exist_ok=True)
    folder = ASSETS / 'sounds/teto'
    if generate:
        folder.mkdir(parents=True, exist_ok=True)
        from freeloid_countdown import render_countdown
        words = render_countdown({key: BANK[key][2] for key in (ENGLISH if english else SPOKEN)}, RATE, OUT)
    manifest = {}
    rows = ['# Tetogotchi · звуковой банк', '',
            'Эффекты: tools/sound_bank.py, синтез из шума и осцилляторов. Отсчёт и поздравление на русском и английском: Freeloid, '
            'Kasane Teto JA Integration Voicebank for OU (重音テト, 小山乃舞世, TWINDRILL). '
            'Оба варианта собраны из японских слогов, возможен акцент. В JAR входят только готовые реплики. '
            'Условия некоммерческого использования: https://kasaneteto.jp/guideline/vltu.html. '
            'Ogg Vorbis q6, 48 кГц, моно. Измерения по декодированным отсчётам до игрового микшера: '
            'среднеквадратичный уровень за весь файл и пик в dBFS. Радиус указан в блоках.', '',
            '| Файл | Синтез | с | RMS | Пик | Радиус |', '|---|---|---:|---:|---:|---:|']
    preview = array('h')
    previews = {'': array('h'), '_en': array('h')}
    files = set()
    for key, (count, radius, length, target, method) in BANK.items():
        variants = []
        for n in range(count):
            stem = f'{key}_{n + 1}'
            path = folder / (stem + '.ogg')
            files.add(path)
            variants.append({'name': 'tetogotchi:teto/' + stem, 'attenuation_distance': radius})
            if generate and (key in words or not winter and not english):
                blob = ff('-f', 'f32le', '-ar', str(RATE), '-ac', '1', '-i', 'pipe:0', '-map_metadata', '-1',
                          '-c:a', 'libvorbis', '-q:a', '6', '-fflags', '+bitexact', '-f', 'ogg', 'pipe:1',
                          data=words[key] if key in SPOKEN else render(key, n, length, target))
                path.write_bytes(blob)
            blob = path.read_bytes()
            header = blob.index(b'\x01vorbis')
            assert blob.startswith(b'OggS') and blob[header + 11] == 1
            assert int.from_bytes(blob[header + 12:header + 16], 'little') == RATE
            samples = array('f', ff('-xerror', '-i', str(path), '-f', 'f32le', 'pipe:1'))
            peak = 20 * log10(max(map(abs, samples)))
            level = 20 * log10(rms(samples))
            # Vorbis decoders can return a partial extra block. Verify the exact EOS granule separately.
            eos = blob.rindex(b'OggS')
            frames = int.from_bytes(blob[eos + 6:eos + 14], 'little')
            assert blob[eos + 5] & 4 and frames == round(length * RATE) and abs(len(samples) - frames) <= 1024, stem
            assert -40 < level < -19 and peak < -2, (stem, level, peak)
            assert max(abs(samples[0]), abs(samples[-1])) < .01, stem
            if key in SPOKEN:
                countdown = previews['_en' if key in ENGLISH else '']
                assert max(map(abs, samples[:RATE // 8])) > .015, stem
                assert max(map(abs, samples[frames - RATE // 40:])) < .005, stem
                countdown.extend(round(x * 32767) for x in samples[:frames])
                countdown.extend([0] * ((2 if key.removesuffix('_en') == 'new_year' else 1) * RATE - min(frames, len(samples))))
            rows.append(f'| {stem} | {method} | {len(samples) / RATE:.2f} | {level:.1f} | {peak:.1f} | {radius} |')
            if n == 0:
                preview.extend(round(x * 32767) for x in samples)
                preview.extend([0] * (RATE // 3))
        manifest['teto.' + key] = {'subtitle': 'subtitles.tetogotchi.' + key.removesuffix('_en'), 'sounds': variants}
    assert files == set(folder.glob('*.ogg'))
    sound_json = ASSETS / 'sounds.json'
    report = ROOT / 'SOUNDS.md'
    table = '\n'.join(rows) + '\n'
    if generate:
        sound_json.write_text(json.dumps(manifest, indent=2) + '\n', 'utf8')
        report.write_text(table, 'utf8')
    else:
        assert json.loads(sound_json.read_text('utf8')) == manifest
        assert report.read_text('utf8') == table
        with ZipFile(ROOT / 'build/libs/tetogotchi-1.0.0.jar') as jar:
            for path in files | {sound_json}:
                assert jar.read('assets/tetogotchi/' + path.relative_to(ASSETS).as_posix()) == path.read_bytes()
        for lang in ('ru_ru', 'en_us'):
            translations = json.loads((ASSETS / 'lang' / (lang + '.json')).read_text('utf8'))
            assert all(translations[e['subtitle']].strip() for e in manifest.values())
    with wave.open(str(OUT / 'preview.wav'), 'wb') as wav:
        wav.setparams((1, 2, RATE, 0, 'NONE', 'NONE'))
        wav.writeframes(preview.tobytes())
    for suffix, countdown in previews.items():
        with wave.open(str(OUT / f'teto-countdown{suffix}.wav'), 'wb') as wav:
            wav.setparams((1, 2, RATE, 0, 'NONE', 'NONE'))
            wav.writeframes(countdown.tobytes())
    print(f'{len(files)} Vorbis files, {len(manifest)} events, mono {RATE} Hz, preview {len(preview)/RATE:.2f}s')


if __name__ == '__main__':
    if sys.argv[1:] not in (['--generate'], ['--winter'], ['--english'], ['--check']):
        raise SystemExit('Expected --generate, --winter, --english or --check; set FFMPEG to the local executable')
    main(sys.argv[1] != '--check', sys.argv[1] == '--winter', sys.argv[1] == '--english')
