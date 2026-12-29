# /// script
# dependencies = ["jsonschema>=4.18,<5"]
# ///
"""Validate screens or UI packages; --dist checks the exact ZIP before publishing it."""
import argparse
import json
import os
import re
import shutil
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import BadZipFile, ZipFile, ZipInfo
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


def check_json(raw, label, schema, *, quiet=False):
    if len(raw) > 524288:
        raise ValueError(f'{label}: over 512 KiB')
    document = json.loads(raw.decode('utf-8'), object_pairs_hook=unique_object, parse_constant=reject_constant)
    error = next(schema.iter_errors(document), None)
    if error:
        raise ValueError(f'{label} {error.json_path}: {error.message}')
    if not quiet:
        print('Schema OK:', label, flush=True)
    return document


def schema(name):
    file = Path(__file__).resolve().parents[1] / 'references' / name
    value = json.loads(file.read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(value)
    return Draft202012Validator(value)


def package_directory(source, output):
    """Only include LensUI inputs. Never ship the workspace, design sources or local secrets."""
    if not re.fullmatch(r'[a-z][a-z0-9_-]{0,47}', source.name):
        raise ValueError('The source folder must use the package ID')
    asset = re.compile(r'assets/(?:[a-z][a-z0-9_-]{0,47}/){0,8}'
                       r'(?:[a-z][a-z0-9_-]{0,47}(?:\.[1-9][0-9]?)?\.png|'
                       r'skin\.[a-z][a-z0-9_-]{0,47}\.png|[a-z][a-z0-9_-]{0,47}\.ttf)')
    total = 0
    screens = 0
    components = 0
    assets = 0
    with ZipFile(output, 'x') as archive:
        for parent, dirs, files in os.walk(source, onerror=raise_walk_error):
            dirs.sort()
            for name in dirs:
                folder = Path(parent) / name
                path = folder.relative_to(source).as_posix()
                if folder.is_symlink() or not re.fullmatch(r'screens|components|assets(?:/[a-z][a-z0-9_-]{0,47}){0,8}', path):
                    raise ValueError(f'Unexpected package directory: {path}')
            for name in sorted(files):
                file = Path(parent) / name
                path = file.relative_to(source).as_posix()
                if file.is_symlink() or not file.is_file() or len(path) > 512:
                    raise ValueError(f'Invalid package file: {path}')
                if path in ('manifest.json', 'LICENSE'):
                    limit = 65536
                elif path == 'shared.json' or re.fullmatch(r'(screens|components)/[a-z][a-z0-9_-]{0,47}\.json', path):
                    limit = 524288
                    if path.startswith('screens/'):
                        screens += 1
                    if path.startswith('components/'):
                        components += 1
                elif asset.fullmatch(path):
                    limit = 16 * 1024 * 1024
                    assets += 1
                else:
                    raise ValueError(f'Unexpected package file: {path}')
                limit = min(limit, 32 * 1024 * 1024 - total)
                with file.open('rb') as stream:
                    data = stream.read(limit + 1)
                if not 0 < len(data) <= limit or screens > 32 or components > 256 or assets > 256:
                    raise ValueError(f'Package file or size limit exceeded: {path}')
                total += len(data)
                if path == 'shared.json':
                    shared = json.loads(data.decode('utf-8'), object_pairs_hook=unique_object, parse_constant=reject_constant)
                    if not isinstance(shared, dict) or set(shared) - {'theme', 'components', 'scripts'}:
                        raise ValueError('Invalid shared.json tables')
                archive.writestr(ZipInfo(path), data)
    if not screens and not components:
        raise ValueError('Expected at least one screen or component for UI delivery')


def raise_walk_error(error):
    raise error


def check_pack(path, screens):
    manifest = schema('pack.schema.json')
    components = schema('component.schema.json')
    if path.is_dir():
        document = check_json((path / 'manifest.json').read_bytes(), path / 'manifest.json', manifest)
        if path.resolve().name != document['id']:
            raise ValueError(f'{path}: directory name must match manifest ID')
        for file in sorted((path / 'components').glob('*.json')):
            check_json(file.read_bytes(), file, components)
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
            is_component = name.startswith('components/') and name.endswith('.json') and name.count('/') == 1
            if name != 'manifest.json' and not is_screen and not is_component:
                continue
            if archive.getinfo(name).file_size > 524288:
                raise ValueError(f'{path}:{name}: over 512 KiB')
            document = check_json(archive.read(name), f'{path}:{name}', manifest if name == 'manifest.json' else components if is_component else screens)
            if name == 'manifest.json' and path.name != document['id'] + '.zip':
                raise ValueError(f'{path}: ZIP name must match manifest ID')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('screen', type=Path)
    parser.add_argument('--project', default=Path.cwd(), type=Path)
    parser.add_argument('--art', type=Path)
    parser.add_argument('--pack', action='store_true', help='Read an installable pack directory or ZIP')
    parser.add_argument('--dist', type=Path, help='Package a source directory as <id>.zip in this output directory')
    parser.add_argument('--dependencies', type=Path, help='Installed dependency packs directory')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--schema-only', action='store_true')
    mode.add_argument('--preview', action='store_true', help='Also build standalone layout reports')
    parser.add_argument('--strict', action='store_true', help='Fail on preview warnings')
    mode.add_argument('--audit', action='store_true', help='Generate HTML + audit JSON and fail on findings')
    args = parser.parse_args()
    if args.audit:
        args.preview = True
        args.strict = True
    if args.strict and not args.preview:
        parser.error('--strict requires --preview')
    if args.pack and args.art:
        parser.error('--art applies to loose screens only')
    if args.dependencies and not args.pack:
        parser.error('--dependencies requires --pack')
    if args.dist is None:
        return validate(args)
    if not args.pack or args.screen.is_symlink() or not args.screen.is_dir():
        parser.error('--dist requires --pack and a source directory')
    source = args.screen.resolve()
    dest = args.dist.resolve()
    if source.resolve() == dest or source.resolve() in dest.parents:
        parser.error('--dist must be outside the source directory')
    target = dest / (source.name + '.zip')
    if target.exists() or target.is_symlink():
        parser.error(f'{target} already exists; choose a new output directory')
    with TemporaryDirectory(prefix='lensui-') as temp:
        candidate = Path(temp) / target.name
        package_directory(source, candidate)
        args.screen = candidate
        status = validate(args)
        if status:
            return status
        dest.mkdir(parents=True, exist_ok=True)
        with candidate.open('rb') as input_file, target.open('xb') as output_file:
            try:
                shutil.copyfileobj(input_file, output_file)
                output_file.flush()
            except OSError:
                output_file.close()
                target.unlink()
                raise
        print('ZIP:', target, '(schema only)' if args.schema_only else '(engine validated)')
    return 0


def validate(args):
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
