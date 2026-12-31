"""Read-only winter integration checks. Run alongside build/iteration13/audit.py."""
from collections import Counter
from hashlib import file_digest
import json
from pathlib import Path
import re
from struct import unpack
from zipfile import BadZipFile, ZipFile


ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / 'src/main/resources'
JAR = ROOT / 'build/libs/tetogotchi-1.0.0.jar'
ASSETS = 'assets/tetogotchi/'
FEATURE = re.compile(r'[._](?:year|home|habit\w*|lantern|lunch|winter|snow\w*|rink|skat\w*|fireworks|cocoa|coat|burn|bandage|meal|departure)(?:[._]|$)')
ACTIONS = ('TRIM_TREE NEW_YEAR_GIFT SNOW_THROW SNOW_TUMBLE RINK_SHOVEL RINK_POUR '
           'SKATE_SOLO SKATE_PAIR LANTERN_WELCOME PACK_LUNCH SHARE_COCOA RINK_BUILD SNOW_SCOOP SNOW_DODGE SNOW_RUN_THROW '
           'BURN_FLINCH BURN_CRADLE BURN_WASH BURN_WRAP BURN_WATCH BURN_ACHE BURN_REST BURN_RISE BURN_RETURN BURN_CHEER FIREWORK_KISS RETCH REFUSE_MEAL').split()
CLASSES = ('WinterCalendar entity/TetoNewYear entity/NewYearJournal entity/WinterGames entity/IceRink '
           'entity/SnowRound entity/HomeHabits entity/SkatingTrack client/HolidayTree client/WinterEffects client/render/WinterClothes '
           'client/render/BreathPose client/render/WinterActivityPose client/render/WinterPartner item/HotChocolateItem '
           'client/render/CapMotion client/RinkDecor entity/RinkBuild entity/RinkSurface client/SkateTracks entity/FireworkAid entity/BurnHand '
           'entity/FireworkPath network/DeparturePage client/screen/DepartureScreen').split()
MIXINS = {'mixins': ('CelebrationRocketMixin', 'PlaySnowballMixin', 'RinkCellMixin'),
          'client': ('client.WinterWeatherMixin', 'client.WinterGroundMixin', 'client.MinecraftClientMixin',
                     'client.DanceCameraMixin', 'client.DanceModelMixin')}
RAW = ('.mp3', '.wav', '.flac', '.frq', '.ust', '.ustx', '.svp', '.ini', '.pmk',
       'character.txt', 'character.yaml', 'prefix.map')


def translations(data, label):
    # Preserve duplicate JSON members: a second stream can silently overwrite a key.
    result = {}
    for key, text in json.loads(data, object_pairs_hook=list):
        if not FEATURE.search(key):
            continue
        if key in result or not isinstance(text, str) or not text.strip() or text == key:
            raise ValueError(f'{label}: duplicate or invalid translation: {key}')
        result[key] = text
    return result


def required_keys():
    # Match the short TetoDialogue names, ternary choices and full diary/score keys.
    entity = ROOT / 'src/main/java/com/tetogotchi/entity'
    code = '\n'.join((entity / file).read_text('utf8') for file in ('WinterGames.java', 'RinkSurface.java'))
    intents = set(re.findall(r'diary\.exchange\("([a-z_]+)"', code))
    code = re.sub(r'diary\.exchange\("[a-z_]+"', 'diary.exchange(', code)
    code = re.sub(r'Tetogotchi\.id\("[a-z_]+"\)', '', code)
    names = re.findall(r'"((?:(?:talk|diary)\.tetogotchi\.)?(?:snow|rink|cocoa)_[a-z0-9_]+)"', code)
    for memory in ('rink_built', 'rink_pair', 'rink_solo', 'snow_play'):
        names = ['diary.tetogotchi.' + name if name == memory else name for name in names]
    keys = {n if '.' in n else 'talk.tetogotchi.' + n for n in names}
    keys.update('diary.tetogotchi.intent.' + key for key in intents)
    keys.update('talk.tetogotchi.coat_' + key for key in 'offer yes no full given returned'.split())
    keys.update('talk.tetogotchi.burn_' + key for key in
                'comfort dismiss endure shout_left shout_right chest cry kind rude silent washed helped quiet returned late your_turn finale refused both missed'.split())
    keys.update('talk.tetogotchi.burn_' + key for key in 'sit take_left take_right empty light ask yes no kissed'.split())
    keys.update('diary.tetogotchi.burn_' + key for key in 'rocket_1 rocket_2 rocket_3 rocket_4 silence walk_left walk_right together_2 together_3 together_4 home kissed no_kiss'.split())
    keys.update('screen.tetogotchi.departure.' + key for key in 'good soul game today crime abuse sweet can mod villain last'.split())
    keys.update('diary.tetogotchi.burn_' + key for key in
                'first left right left_bare right_bare kind rude silent washed helped quiet returned late finale refused both missed'.split())
    keys.update(f'{group}.tetogotchi.burn_day_{day}' for group in ('talk','diary')
                for day in 'one two three four five six seven'.split())
    keys.update(f'{group}.tetogotchi.burn_use_{task}' for group in ('talk','diary')
                for task in 'pick food pen cook tool grip carry cup throw left'.split())
    keys.update(f'{key}.tetogotchi.{prefix}burn{suffix}' for key,prefix in (('chat','memory_'),('diary','')) for suffix in ('','_care'))
    keys.update(('diary.tetogotchi.intent.burn', 'diary.tetogotchi.intent.meal_pressure', 'item.tetogotchi.bandage'))
    return keys | {'diary.tetogotchi.intent.winter_play', 'talk.tetogotchi.home_lantern', 'talk.tetogotchi.home_packed',
                   'talk.tetogotchi.year_button', 'talk.tetogotchi.year_done_quiet'}


def check(jar):
    errors = []
    counts = Counter(jar.namelist())
    originals = {p.read_bytes() for p in ROOT.glob('*.png') if p.is_file()}
    textures = {p.relative_to(RES).as_posix() for p in (RES / 'assets').rglob('*.png') if p.is_file()}
    for entry in jar.infolist():
        name = entry.filename
        if name.lower().endswith(RAW) or (name.lower().endswith('.png') and
                (name not in textures or jar.read(entry) in originals)):
            errors.append(f'unexpected source asset: {name}')

    keys = {}
    for locale in ('ru_ru', 'en_us'):
        path = f'{ASSETS}lang/{locale}.json'
        source = translations((RES / path).read_bytes(), path)
        packed = translations(jar.read(path), 'JAR ' + path)
        keys[locale] = source.keys()
        changed = sorted(k for k in source.keys() | packed.keys() if source.get(k) != packed.get(k))
        if changed or counts[path] != 1:
            errors.append(f'{locale}: JAR copies={counts[path]}, changed keys={len(changed)} {changed[:5]}')
        for key, arity in [('year_keepsake', 1), ('snow_score', 2)]:
            text = source.get('talk.tetogotchi.' + key, '').replace('%%', '')
            if len(re.findall(r'%(?:\d+\$)?s', text)) != arity:
                errors.append(f'{locale}: expected {arity} arguments for {key}')
    missing = keys['ru_ru'] ^ keys['en_us']
    if missing:
        errors.append(f'RU/EN winter key mismatch: {sorted(missing)}')
    missing = required_keys() - (keys['ru_ru'] | keys['en_us'])
    if missing:
        errors.append(f'missing from both locales ({len(missing)}): {sorted(missing)}')

    for skin in ('winter_knit', 'teto', 'teto_pink', 'teto_cold', 'teto_pink_cold'):
        path = f'{ASSETS}textures/entity/{skin}.png'
        png = (RES / path).read_bytes()
        if (len(png) < 24 or not png.startswith(b'\x89PNG\r\n\x1a\n') or unpack('>II', png[16:24]) != (128, 128)
                or counts[path] != 1 or jar.read(path) != png):
            errors.append(f'expected matching 128x128 winter layer: {path}')

    path = 'tetogotchi.mixins.json'
    source, packed = json.loads((RES / path).read_bytes()), json.loads(jar.read(path))
    classes = CLASSES.copy()
    for side, names in MIXINS.items():
        for name in names:
            classes.append('mixin/' + name.replace('.', '/'))
            if counts[path] != 1 or any(m[side].count(name) != 1 for m in (source, packed)):
                errors.append(f'expected one {side} registration in source and JAR: {name}')
    absent = [c for c in classes if counts[f'com/tetogotchi/{c}.class'] != 1]
    if absent:
        errors.append(f'missing or duplicate JAR classes: {absent}')
    for name, tokens in [('entity/TetoAction', ACTIONS), ('network/TetoActionPayload$Action', ['THROW_SNOW', 'SKATE_SPIN'])]:
        path = f'com/tetogotchi/{name}.class'
        data = jar.read(path)
        absent = [t for t in tokens if t.encode('ascii') not in data]
        if counts[path] != 1 or absent:
            errors.append(f'{name}: JAR copies={counts[path]}, missing action names={absent}')
    if errors:
        raise ValueError('\n'.join(errors))
    return len(keys['en_us'])


if __name__ == '__main__':
    try:
        with JAR.open('rb') as stream:
            print(f'{JAR.name} SHA-256 {file_digest(stream, "sha256").hexdigest()}')
            stream.seek(0)
            with ZipFile(stream) as jar:
                print(f'Winter resources: {check(jar)} RU/EN keys; feature assets and JAR entries checked')
    except (OSError, BadZipFile, ValueError, KeyError, TypeError) as error:
        raise SystemExit(f'Winter resources: {error}') from error
