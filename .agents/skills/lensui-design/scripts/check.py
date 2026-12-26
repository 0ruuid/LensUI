# /// script
# dependencies = ["jsonschema>=4.18,<5"]
# ///
"""Run from the LensUI root. Without --schema-only also run the real plugin parser."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
from zipfile import BadZipFile, ZipFile
from jsonschema import Draft202012Validator


def unique_object(pairs):
    fields = {}
    for name, value in pairs:
        if name in fields:
            raise ValueError(f'Duplicate JSON key: {name}')
        fields[name] = value
    return fields


def reject_constant(value):
    raise ValueError(f'Not a finite JSON number: {value}')


def check_json(raw, label, schema):
    if len(raw) > 524288:
        raise ValueError(f'{label}: over 512 KiB')
    document = json.loads(raw.decode('utf-8'), object_pairs_hook=unique_object, parse_constant=reject_constant)
    error = next(schema.iter_errors(document), None)
    if error:
        raise ValueError(f'{label} {error.json_path}: {error.message}')
    print('Schema OK:', label, flush=True)


def schema(name):
    file = Path(__file__).resolve().parents[1] / 'references' / name
    value = json.loads(file.read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(value)
    return Draft202012Validator(value)


def check_pack(path, screens):
    manifest = schema('pack.schema.json')
    if path.is_dir():
        check_json((path / 'manifest.json').read_bytes(), path / 'manifest.json', manifest)
        for file in sorted((path / 'screens').glob('*.json')):
            check_json(file.read_bytes(), file, screens)
        return
    with ZipFile(path) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)):
            raise ValueError(f'{path}: duplicate archive entry')
        if 'manifest.json' not in names:
            raise ValueError(f'{path}: manifest.json missing at ZIP root')
        for name in sorted(names):
            is_screen = name.startswith('screens/') and name.endswith('.json') and name.count('/') == 1
            if name != 'manifest.json' and not is_screen:
                continue
            if archive.getinfo(name).file_size > 524288:
                raise ValueError(f'{path}:{name}: over 512 KiB')
            check_json(archive.read(name), f'{path}:{name}', manifest if name == 'manifest.json' else screens)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('screen', type=Path)
    parser.add_argument('--project', default=Path.cwd(), type=Path)
    parser.add_argument('--art', type=Path)
    parser.add_argument('--pack', action='store_true', help='Read an installable pack directory or ZIP')
    parser.add_argument('--dependencies', type=Path, help='Installed dependency packs directory')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--schema-only', action='store_true')
    mode.add_argument('--preview', action='store_true', help='Also build standalone layout reports')
    parser.add_argument('--strict', action='store_true', help='Fail on preview warnings')
    args = parser.parse_args()
    if args.strict and not args.preview:
        parser.error('--strict requires --preview')
    if args.pack and args.art:
        parser.error('--art applies to loose screens only')
    if args.dependencies and not args.pack:
        parser.error('--dependencies requires --pack')
    validator = schema('screen.schema.json')
    if args.pack:
        check_pack(args.screen, validator)
    else:
        inputs = sorted(args.screen.glob('*.json')) if args.screen.is_dir() else [args.screen]
        if not inputs:
            raise ValueError('No .json files')
        for path in inputs:
            check_json(path.read_bytes(), path, validator)
    if args.schema_only:
        return 0
    command = [str(args.project.resolve()/('gradlew.bat' if os.name=='nt' else 'gradlew')), '--console=plain']
    if args.pack:
        command.extend(['validateLensUiPack', '-PuiPack='+str(args.screen.resolve())])
        if args.dependencies:
            command.append('-PuiPackDependencies='+str(args.dependencies.resolve()))
        if args.preview:
            command.append('previewLensUiPack')
    else:
        command.extend(['validateLensUi', '-Pscreen='+str(args.screen.resolve())])
        if args.art:
            command.append('-Part='+str(args.art.resolve()))
        if args.preview:
            command.append('previewLensUi')
    if args.preview:
        command.append('-Pstrict='+str(args.strict).lower())
    return subprocess.run(command, cwd=args.project).returncode


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (OSError, ValueError, RecursionError, BadZipFile) as exc:
        sys.exit(str(exc))
