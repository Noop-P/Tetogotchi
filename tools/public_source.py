"""Export a buildable source tree for the public JAR, without local Git history."""
import json
from hashlib import sha256
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / 'src/main/resources'
JAR = ROOT / 'build/libs/tetogotchi-1.0.0-public.jar'
CATALOG = 'tetogotchi-records.json'
FILES = ('README.md', 'SOUNDS.md', 'LICENSE', '.gitignore', 'build.gradle', 'settings.gradle',
         'gradle.properties', 'gradlew', 'gradlew.bat', 'gradle/wrapper/gradle-wrapper.jar',
         'gradle/wrapper/gradle-wrapper.properties', 'tools/verify/check.gradle',
         'tools/verify/winter_assets.py', 'tools/verify/check_countdown.py',
         'tools/sound_bank.py', 'tools/freeloid_countdown.py', 'tools/public_source.py')


def source_files(jar):
    paths = [ROOT / name for name in FILES]
    paths.extend((ROOT / 'src/main/java/com/tetogotchi').rglob('*.java'))
    paths.extend((ROOT / 'tools/verify').glob('*.java'))
    entries = set(jar.namelist())
    if len(entries) != len(jar.namelist()) or json.loads(jar.read(CATALOG)) != {}:
        raise ValueError('Expected unique entries and an empty record catalog')
    if any('tetogotchi_records/' in name or '/disc_' in name or '/jukebox_song/' in name for name in entries):
        raise ValueError('Music resources in public JAR')
    sounds = {name for name in entries if name.endswith('.ogg')}
    if len(sounds) != 54 or any(not name.startswith('assets/tetogotchi/sounds/teto/') for name in sounds):
        raise ValueError('Check the public sound bank before exporting')
    paths.extend(RES / name for name in entries if not name.endswith('/') and
                 (name.startswith(('assets/tetogotchi/', 'data/tetogotchi/'))
                  or name in ('fabric.mod.json', 'tetogotchi.mixins.json', CATALOG)))
    for path in sorted(paths):
        if path.is_symlink() or not path.resolve().is_relative_to(ROOT) or '..' in path.parts:
            raise ValueError(f'Unsafe source path: {path}')
        data = path.read_bytes()
        if path.is_relative_to(RES):
            name = path.relative_to(RES).as_posix()
            if path.suffix not in ('.json', '.ogg', '.png'):
                raise ValueError(f'Unexpected resource: {name}')
            if name == CATALOG:
                data = b'{\r\n}\r\n' if jar.read(name).endswith(b'\r\n') else b'{\n}\n'
            elif name.startswith('assets/tetogotchi/lang/'):
                expected = {k: v for k, v in json.loads(data).items() if not k.startswith('item.tetogotchi.disc_')}
                data = jar.read(name)
                if json.loads(data) != expected:
                    raise ValueError(f'Public translations differ: {name}')
            elif name != 'fabric.mod.json' and jar.read(name) != data:
                raise ValueError(f'Rebuild the public JAR: {name}')
        yield path.relative_to(ROOT).as_posix(), data


def main():
    with ZipFile(JAR) as jar:
        files = dict(source_files(jar))
    output = ROOT / 'build/github' / (JAR.stem + '-source.zip')
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(output, 'x', compression=ZIP_DEFLATED) as archive:
        for name, data in files.items():
            info = ZipInfo(name)
            info.create_system = 3
            info.external_attr = (0o100755 if name == 'gradlew' else 0o100644) << 16
            archive.writestr(info, data, compress_type=ZIP_DEFLATED)
    print(f'{output.name}: {len(files)} files, SHA-256 {sha256(output.read_bytes()).hexdigest()}')


if __name__ == '__main__':
    main()
