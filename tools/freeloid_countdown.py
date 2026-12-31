"""Render spoken Russian and English cues with the user's installed Freeloid UTAU voice.

The JA bank has no Russian syllable endings. Render the articulations at the
requested inflection, then join them at their oto.ini consonant/vowel boundaries.
Only the completed words belong in the mod; the voicebank stays on the user's PC.
"""
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
import wave

import numpy as np


# Kana, onset pitch, vowel duration in ms, final pitch offset in cents, gain.
# Negative durations stop BEFORE the vowel, keeping just the final consonant.
# A positive gap gives a stop its closure. Negative gaps are crossfades in ms.
T_END = (24, 'てぃ', 61, -2, 0, .72)
M_END = (-16, 'み', 61, -12, -88, .70)
S_END = (-8, 'す', 62, -18, 0, 1.30)
WORDS = {
    'ten': [(0, 'で', 64, 186, 92, 1), (-10, 'すぃ', 63, 92, -154, .76), T_END],
    'nine': [(0, 'で', 65, 194, 64, 1), (-12, 'ヴぃ', 63, 113, -125, .81), T_END],
    'eight': [(0, 'ヴぉ', 64, 202, 139, 1), (-11, 'すぃ', 63, 87, -105, .79), M_END],
    'seven': [(0, 'せ', 65, 254, -245, 1), M_END],
    'six': [(0, 'しぇ', 65, 211, -133, 1), S_END, T_END],
    'five': [(0, 'ぴゃ', 66, 292, -251, 1), T_END],
    'four': [(0, 'ちぇ', 62, 90, 120, .83), (9, 'とぅ', 66, 178, 64, 1),
             (-6, 'れ', 64, 105, -186, .79)],
    'three': [(0, 'て', 64, -2, 0, .88), (1, 'り', 66, 288, -173, 1)],
    'two': [(0, 'だ', 64, -2, 0, 1), (-4, 'ヴぁ', 66, 327, 120, 1)],
    'one': [(0, 'あ', 64, 117, 139, .80), (13, 'でぃ', 68, 293, -253, 1),
            (-13, 'ん', 65, 101, -155, .70)],
    'new_year': [(0, 'す', 64, -16, 0, 1.32), (-4, 'の', 67, 228, 98, 1),
                 (-12, 'ヴぃ', 65, 101, -100, .84), (-13, 'む', 64, -9, -96, .68),
                 (59, 'ご', 68, 268, -106, 1), (9, 'だ', 65, 180, -204, .85),
                 (-18, 'む', 63, -7, -146, .72)],
}


# English diphthongs and consonant releases, using the same installed CV bank.
N_END = (-16, 'ん', 63, 101, -148, .74)
ENGLISH = {
    'ten_en': [(0, 'て', 65, 258, -92, 1), N_END],
    'nine_en': [(0, 'な', 66, 180, 88, 1), (-21, 'い', 66, 108, -170, .81), N_END],
    'eight_en': [(0, 'え', 65, 207, 92, 1), (-17, 'い', 65, 103, -83, .78), T_END],
    'seven_en': [(0, 'せ', 66, 188, 31, 1), (-8, 'ヴぇ', 64, 85, -115, .78), N_END],
    'six_en': [(0, 'すぃ', 65, 178, -124, 1), (19, 'く', 63, -3, 0, .9), S_END],
    'five_en': [(0, 'ふぁ', 66, 188, 54, 1), (-16, 'い', 66, 139, -126, .83), (-8, 'ヴぃ', 63, -2, 0, .88)],
    'four_en': [(0, 'ふぉ', 65, 282, -126, 1), (-11, 'あ', 64, 69, -202, .57)],
    'three_en': [(0, 'す', 64, -38, 0, .68), (-4, 'り', 66, 317, -159, 1)],
    'two_en': [(0, 'とぅ', 67, 362, 125, 1)],
    'one_en': [(0, 'わ', 68, 288, -191, 1), (-14, 'ん', 65, 132, -149, .76)],
    'new_year_en': [(0, 'は', 67, 166, 96, 1), (37, 'ぴ', 66, 164, -104, .9),
                    (46, 'にゅ', 68, 280, 105, 1), (28, 'いぇ', 69, 212, -66, 1),
                    (-18, 'あ', 67, 222, -214, .77)],
}


def installed():
    exe = Path(os.getenv('FREELOID_EXE', Path.home() / 'Desktop' / 'фрилоид' / 'build' / 'freeloid.exe'))
    if not exe.is_file():
        raise FileNotFoundError('Set FREELOID_EXE to the local Freeloid executable with --render support')
    bank = os.getenv('TETO_UTAU_BANK')
    candidates = [Path(bank)] if bank else list((Path(os.environ['LOCALAPPDATA']) / 'Freeloid' / 'voicebanks')
                                                .glob('utau-Kasane Teto JA*/重音テト*'))
    if len(candidates) != 1 or not (candidates[0] / '重音テト単独音' / 'oto.ini').is_file():
        raise FileNotFoundError('Set TETO_UTAU_BANK to the Kasane Teto JA Integration Voicebank for OU folder')
    return exe.resolve(), candidates[0].resolve()


def prepare_bank(source, destination, words):
    # Keep renderer caches out of the installed library. Use one consistent CV tone.
    cv = '重音テト単独音'
    folder = destination / cv
    folder.mkdir(parents=True)
    for name in ('character.txt', 'character.yaml'):
        shutil.copyfile(source / name, destination / name)
    aliases = {part[1] for word in words.values() for part in word}
    offsets, rows = {}, []
    for row in (source / cv / 'oto.ini').read_text('cp932').splitlines():
        filename, sep, params = row.partition('=')
        fields = params.split(',')
        alias = fields[0].removeprefix('- ')
        if not sep or alias not in aliases:
            continue
        if Path(filename).name != filename or not filename.endswith('.wav') or len(fields) < 6:
            raise ValueError(f'Invalid oto.ini entry for {alias}')
        pre = float(fields[4])
        if not 0 <= pre <= 200 or offsets.setdefault(alias, pre) != pre:
            raise ValueError(f'Inconsistent onset for {alias}')
        for name in (filename, filename[:-4] + '_wav.frq'):
            if not (folder / name).exists():
                shutil.copyfile(source / cv / name, folder / name)
        rows.append(row)
    if aliases != offsets.keys():
        raise ValueError(f'Missing Teto aliases: {aliases - offsets.keys()}')
    (folder / 'oto.ini').write_text('\n'.join(rows) + '\n', 'cp932')
    return offsets


def render_articulations(exe, bank, folder, words):
    # 480 ticks per beat at 125 BPM gives one millisecond per UST tick.
    project = folder / 'articulation.ust'
    wav = folder / 'articulation.wav'
    parts = list(dict.fromkeys((sy, pitch) for word in words.values() for _, sy, pitch, *_ in word))
    lines = ['[#VERSION]', 'UST Version1.2', '[#SETTING]', 'Charset=UTF-8', 'Tempo=125', 'Tracks=1',
             'ProjectName=Tetogotchi spoken countdown']
    for i, (sy, pitch) in enumerate(parts):
        lines.extend([f'[#{2*i:04}]', 'Length=500', 'Lyric=R', 'NoteNum=60',
                      f'[#{2*i+1:04}]', 'Length=500', f'Lyric={sy}', f'NoteNum={pitch}', 'Intensity=100'])
    project.write_text('\n'.join(lines + ['[#TRACKEND]', '']), 'utf8')
    subprocess.run([str(exe), '--render', str(project), str(bank), str(wav)], cwd=folder,
                   check=True, timeout=120, stdin=subprocess.DEVNULL)
    with wave.open(str(wav), 'rb') as track:
        if track.getnchannels() != 1 or track.getsampwidth() != 2:
            raise ValueError('Freeloid must render 16-bit mono PCM')
        rate = track.getframerate()
        audio = np.frombuffer(track.readframes(track.getnframes()), dtype='<i2') / 32768.
    if abs(len(audio) / rate - len(parts)) > .04:
        raise ValueError('Unexpected Freeloid project timing')
    return rate, {part: audio[i*rate:(i+1)*rate] for i, part in enumerate(parts)}


def join_word(parts, offsets, sources, rate, output_rate):
    result = np.zeros(round(.022 * output_rate))
    for gap, sy, pitch, duration, cents, gain in parts:
        source = sources[sy, pitch]
        lead = offsets[sy]
        if lead + duration < 10:
            raise ValueError(f'No consonant left for {sy}')
        vowel = source[round(rate*.54):round(rate*.64)]
        level = np.sqrt(np.mean(vowel**2))
        if not .006 < level < .8:
            raise ValueError(f'Missing or overloaded vowel {sy} at {pitch}: {level}')
        # Keep the attack intact. Bend the vowel up slightly before settling on the ending.
        t = np.linspace(0, 1, round((lead + duration) * output_rate / 1000))
        u = np.maximum(0, (t * (lead + duration) - lead) / duration) if duration > 0 else t
        bend = cents * u**1.5 + 62 * np.sin(np.pi * u)
        position = (.5 - lead / 1000) * rate + np.cumsum(2 ** (bend/1200)) * rate / output_rate
        segment = np.interp(position, np.arange(len(source)), source) * gain * (.19 / level)
        if np.max(np.abs(segment)) < .01:
            raise ValueError(f'Silent articulation {sy}')
        # Release stops without an extra vowel; soften voiced endings over a longer interval.
        n = round(abs(gap) * output_rate / 1000)
        attack = max(n if gap < 0 else 0, round(.002 * output_rate))
        release = min(len(segment)//3, round((.023 if duration > 0 else .004) * output_rate))
        segment[:attack] *= np.sin(np.linspace(0, np.pi/2, attack))**2
        segment[-release:] *= np.cos(np.linspace(0, np.pi/2, release))**2
        if gap < 0:
            result[-n:] += segment[:n]
            segment = segment[n:]
        elif gap > 0:
            result = np.concatenate((result, np.zeros(n)))
        result = np.concatenate((result, segment))
    return result


def render_countdown(lengths, output_rate, out):
    words = ENGLISH if lengths.keys() == ENGLISH.keys() else WORDS if lengths.keys() == WORDS.keys() else WORDS | ENGLISH
    if words.keys() != lengths.keys():
        raise ValueError('Missing countdown key')
    exe, source = installed()
    with TemporaryDirectory(prefix='freeloid-', dir=out.resolve()) as path:
        folder = Path(path)
        offsets = prepare_bank(source, folder / 'voice', words)
        rate, sources = render_articulations(exe, folder / 'voice', folder, words)
        rendered = {}
        for key, parts in words.items():
            word = join_word(parts, offsets, sources, rate, output_rate)
            size = round(output_rate * lengths[key])
            if not .25 * output_rate < len(word) < size - .04 * output_rate:
                raise ValueError(f'Bad length: {key} ({len(word) / output_rate:.3f}s)')
            samples = np.pad(word, (0, size - len(word)))
            samples *= min(.63 / np.max(np.abs(samples)), 10 ** (-22 / 20) / np.sqrt(np.mean(samples**2)))
            rendered[key] = samples.astype('<f4').tobytes()
            print(f'Freeloid Kasane Teto JA: {key} {len(word) / output_rate:.3f}s')
    return rendered
