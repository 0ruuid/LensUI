# /// script
# dependencies = ["jsonschema>=4.18,<5"]
# ///
"""List public component contracts without extracting ZIPs or loading scripts."""
import argparse
import json
from pathlib import Path
import re
import sys
from zipfile import ZipFile, BadZipFile

sys.dont_write_bytecode = True
from check import check_json, schema


def contracts(path, manifest, component):
    if path.is_symlink():
        raise ValueError(f'{path}: symbolic links are not packages')
    if path.is_dir():
        def read(name):
            file = path / name
            if file.is_symlink() or not file.is_file() or file.stat().st_size > 524288:
                raise ValueError(f'{file}: expected a regular JSON file up to 512 KiB')
            return file.read_bytes()
        folder = path / 'components'
        if folder.is_symlink():
            raise ValueError(f'{folder}: symbolic link')
        names = [f'components/{f.name}' for f in folder.glob('*.json')]
        yield from entries(path, names, read, manifest, component)
    else:
        with ZipFile(path) as archive:
            names = archive.namelist()
            if len(names) > 512 or len(names) != len(set(names)):
                raise ValueError(f'{path}: excessive or duplicate entries')

            def read(name):
                if name not in names or archive.getinfo(name).file_size > 524288:
                    raise ValueError(f'{path}:{name}: missing or oversized JSON')
                return archive.read(name)
            yield from entries(path, [n for n in names if n.startswith('components/') and n != 'components/'],
                               read, manifest, component)


def entries(path, names, read, manifest, component):
    meta = check_json(read('manifest.json'), path, manifest, quiet=True)
    if meta['id'] != path.name.removesuffix('.zip') or len(names) > 256:
        raise ValueError(f'{path}: incorrect package ID or too many components')
    for name in sorted(names):
        if not re.fullmatch(r'components/[a-z][a-z0-9_-]{0,47}\.json', name):
            raise ValueError(f'{path}: invalid component path {name}')
        spec = check_json(read(name), f'{path}:{name}', component, quiet=True)
        yield {'id': meta['id'] + ':' + Path(name).stem, 'version': meta['version'],
               'description': spec.get('description', ''), 'props': spec.get('props', {}),
               'slots': spec.get('slots', {}),
               'size': {k: spec['root'][k] for k in ('w', 'h') if k in spec['root']}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('path', type=Path, help='Package directory, ZIP or directory of packages')
    path = parser.parse_args().path
    paths = [path]
    if path.is_dir() and not (path / 'manifest.json').exists():
        paths = sorted(p for p in path.iterdir() if not p.name.startswith('.') and
                       (p.suffix == '.zip' or (p / 'manifest.json').is_file()))
    if not paths or len(paths) > 64 or len({p.name.removesuffix('.zip') for p in paths}) != len(paths):
        raise ValueError('Expected 1–64 packages with distinct IDs')
    manifest, component = schema('pack.schema.json'), schema('component.schema.json')
    result = [entry for p in paths for entry in contracts(p, manifest, component)]
    print(json.dumps({'format': 'lensui/catalog-v1', 'components': result}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError, RecursionError, BadZipFile) as exc:
        sys.exit(str(exc))
