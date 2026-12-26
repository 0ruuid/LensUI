# /// script
# dependencies = ["jsonschema>=4.18,<5"]
# ///
"""Check manifest fixtures and Harbor source files with uv run --offline src/test/python/pack-skill-check.py."""

import json
import runpy
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from pathlib import Path

from jsonschema import Draft202012Validator


ROOT = Path(__file__).resolve().parents[3]
SKILL = ROOT / ".agents/skills/lensui-design"
HARBOR = ROOT / "src/test/fixtures/packs/harbor"
CHECKER = runpy.run_path(str(SKILL / "scripts/check.py"))
SHARED_TABLES = ("theme", "components", "scripts")


def strict_json(source):
    return json.loads(
        source,
        object_pairs_hook=CHECKER["unique_object"],
        parse_constant=CHECKER["reject_constant"],
    )


def read_json(path):
    return strict_json(path.read_text(encoding="utf-8"))


def validator_for(name):
    schema = read_json(SKILL / "references" / name)
    Draft202012Validator.check_schema(schema)
    return Draft202012Validator(schema)


def check_manifests():
    validator = validator_for("pack.schema.json")
    base = {"format": "lensui/pack-v1", "id": "shop", "version": "1.0.0"}
    positives = {
        "harbor": read_json(HARBOR / "manifest.json"),
        "no dependencies": base,
        "empty dependencies": base | {"dependencies": {}},
        "exact and wildcard dependencies": base | {"dependencies": {"common": "1.0.0", "maps": "*"}},
        "literal release labels": base | {"version": "release_1-rc.2+paper"},
        "maximum lengths": base | {"id": "p" * 48, "version": "v" * 64},
    }
    for label, document in positives.items():
        error = next(validator.iter_errors(document), None)
        assert error is None, (label, error)

    negatives = {
        f"missing {key}": {field: value for field, value in base.items() if field != key}
        for key in base
    }
    negatives.update({
        "unknown key": base | {"entrypoint": "home"},
        "wrong format": base | {"format": "lensui/v1"},
        "non-object": [base],
        "uppercase id": base | {"id": "Shop"},
        "leading digit": base | {"id": "1shop"},
        "empty id": base | {"id": ""},
        "id too long": base | {"id": "p" * 49},
        "id with colon": base | {"id": "shop:home"},
        "id with trailing newline": base | {"id": "shop\n"},
        "empty version": base | {"version": ""},
        "version too long": base | {"version": "v" * 65},
        "numeric version": base | {"version": 1},
        "wildcard version": base | {"version": "*"},
        "version with trailing newline": base | {"version": "1.0.0\n"},
        "dependencies as array": base | {"dependencies": ["common"]},
        "null dependencies": base | {"dependencies": None},
        "bad dependency id": base | {"dependencies": {"Common": "*"}},
        "numeric dependency version": base | {"dependencies": {"common": 1}},
        "dependency range": base | {"dependencies": {"common": "^1.0.0"}},
        "partial wildcard": base | {"dependencies": {"common": "1.*"}},
    })
    for name in ("ui", "skin", "lensui", "minecraft", "xerr"):
        negatives[f"reserved id {name}"] = base | {"id": name}
        negatives[f"reserved dependency {name}"] = base | {"dependencies": {name: "*"}}
    for label, document in negatives.items():
        assert not validator.is_valid(document), label

    malformed = {
        "duplicate manifest key": '{"format":"lensui/pack-v1","id":"shop","id":"other","version":"1.0.0"}',
        "duplicate dependency": '{"dependencies":{"common":"*","common":"1.0.0"}}',
        "trailing comma": '{"format":"lensui/pack-v1","id":"shop","version":"1.0.0",}',
        "comment": '/* comment */ {"format":"lensui/pack-v1","id":"shop","version":"1.0.0"}',
        "non-JSON constant": '{"version":NaN}',
    }
    for label, source in malformed.items():
        try:
            strict_json(source)
        except ValueError:
            continue
        raise AssertionError(f"Strict JSON accepted {label}")

    print(f"Manifest: {len(positives)} valid, {len(negatives)} invalid, {len(malformed)} malformed JSON rejected")


def check_harbor():
    manifest = read_json(HARBOR / "manifest.json")
    assert manifest["id"] == HARBOR.name and not manifest.get("dependencies"), manifest
    shared = read_json(HARBOR / "shared.json")
    assert shared.keys() == set(SHARED_TABLES)
    assert all(isinstance(shared[key], dict) and shared[key] for key in SHARED_TABLES)
    home = read_json(HARBOR / "screens/home.json")
    validator = validator_for("screen.schema.json")
    validator.validate(home)
    effective = home | {key: shared[key] | home.get(key, {}) for key in SHARED_TABLES}
    validator.validate(effective)

    board, sheet = home["pages"]["log"]["children"]
    compass = next(node for node in board["children"] if node["id"] == "bearing")
    well = next(node for node in board["children"] if node["id"] == "beacon-bed")
    book = next(node for node in sheet["children"] if node["id"] == "ledger")
    note_input = next(node for node in sheet["children"] if node.get("type") == "input")
    assert "&value" in " ".join(effective["scripts"][note_input["on"]["submit"]])
    assert note_input["on"]["cancel"] in effective["scripts"]
    assert effective["theme"]["accent"] == home["theme"]["accent"] != shared["theme"]["accent"]

    assets = [
        f'navigation/signals/{compass["src"]}.png',
        f'stationery/{book["src"]}.png',
        f'fixtures/{effective["components"][well["use"]]["src"]}.4.png',
    ]
    for asset in assets:
        assert (HARBOR / "assets" / asset).read_bytes().startswith(b"\x89PNG\r\n\x1a\n"), asset
    print("Harbor: screen and merged tables match the screen schema, three nested PNGs present")


def check_delivery():
    with TemporaryDirectory() as tmp:
        root = Path(tmp)
        source = shutil.copytree(HARBOR, root / 'harbor')
        dist = root / 'dist'
        target = dist / 'harbor.zip'

        def deliver(folder=source, output=dist, *, success=False):
            result = subprocess.run(
                [sys.executable, str(SKILL / 'scripts/check.py'), str(folder), '--pack',
                 '--schema-only', '--dist', str(output)],
                cwd=root, capture_output=True, text=True,
            )
            assert (result.returncode == 0) == success, (result.stdout, result.stderr)

        deliver(success=True)
        expected = target.read_bytes()
        with ZipFile(target) as archive:
            originals = {f.relative_to(source).as_posix(): f.read_bytes() for f in source.rglob('*') if f.is_file()}
            assert {k: archive.read(k) for k in archive.namelist()} == originals
        deliver()  # never overwrite an earlier delivery
        assert target.read_bytes() == expected
        deliver(output=root / 'second', success=True)
        assert (root / 'second/harbor.zip').read_bytes() == expected
        deliver(output=source / 'output')
        assert not (source / 'output').exists()
        deliver(folder=shutil.copytree(source, root / 'wrong-id'), output=root / 'mismatch')
        assert not (root / 'mismatch').exists()
        for name, content in [('.env', 'private'), ('screens/broken.json', '{}'),
                              ('shared.json', '{"unrecognized":{}}')]:
            bad = shutil.copytree(source, root / name.replace('/', '-') / 'harbor')
            (bad / name).write_text(content, encoding='utf-8')
            deliver(bad, root / 'rejected')
            assert not (root / 'rejected').exists()
    print('Delivery: ready-to-install ZIP layout, deterministic output and failure cases passed')


if __name__ == "__main__":
    check_manifests()
    check_harbor()
    check_delivery()
