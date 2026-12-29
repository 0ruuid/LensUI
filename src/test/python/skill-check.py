# /// script
# dependencies = ["jsonschema>=4.18,<5"]
# ///
"""From the project root: uv run src/test/python/skill-check.py"""
from pathlib import Path
import json
import runpy
import subprocess
import sys
import tempfile

skill = Path('.agents/skills/lensui-design')
generated = runpy.run_path(str(skill/'scripts/schema.py'))
for name, key in [('screen', 'root'), ('component', 'component_schema')]:
    assert generated[key] == json.loads((skill/f'references/{name}.schema.json').read_text()), name
catalog = subprocess.check_output([sys.executable, str(skill/'scripts/catalog.py'), str(skill/'assets/library')])
assert [c['id'] for c in json.loads(catalog)['components']] == ['common-ui:stat']
source_text = Path('src/test/fixtures/screens/studio.json').read_text()
with tempfile.TemporaryDirectory() as folder:
    screen = Path(folder)/'sample.json'
    for old,new in [('', ''), ('"type": "slider"','"type":"slider","extra":1'),
                    ('"action": "close"','"action":"cmd:op"'),
                    ('"initial": "camp"','"initial":"camp","initial":"camp"'),
                    ('"src": "CLOCK"','"src":"clock"'),
                    ('"align": "left"','"align":"top"'), ('"step": 4','"step":0')]:
        assert old in source_text
        screen.write_text(source_text.replace(old,new,1))
        result = subprocess.run([sys.executable,str(skill/'scripts/check.py'),str(screen),'--schema-only'],capture_output=True,text=True)
        assert result.returncode == (1 if old else 0), (new,result.stderr)
for source in (Path('src/test/fixtures/screens/catalog.json'),Path('src/test/fixtures/screens/kether.json'),Path('src/test/fixtures/screens/motion.json'),skill/'assets/patterns.json',skill/'assets/journey.json'):
    subprocess.run([sys.executable,str(skill/'scripts/check.py'),str(source),'--schema-only'],check=True)
for name in ('hub', 'folio'):
    source = Path('src/test/fixtures/screens') / (name + '.json')
    subprocess.run([sys.executable, str(skill/'scripts/check.py'), str(source), '--schema-only'], check=True)
    content = source.read_text()
    assert '"kind": "${category}"' in content
    with tempfile.TemporaryDirectory() as folder:
        screen = Path(folder)/'broken.json'
        for invalid in ('"kind": "category"', '"kind": "${category}", "other": "${kind}"'):
            screen.write_text(content.replace('"kind": "${category}"', invalid, 1))
            result = subprocess.run([sys.executable,str(skill/'scripts/check.py'),str(screen),'--schema-only'],capture_output=True,text=True)
            assert result.returncode == 1 and 'broken.json' in result.stderr, result.stderr
wardrobe = Path('src/test/fixtures/screens/wardrobe.json')
subprocess.run([sys.executable,str(skill/'scripts/check.py'),str(wardrobe),'--schema-only'],check=True)
with tempfile.TemporaryDirectory() as folder:
    screen = Path(folder)/'invalid.json'
    for old,new in [('"mainhand"','"body"'),('"${pilot}"','"file:/skin.png"'),
                    ('"reset:outfit"','"back:outfit"'),('"${coat}"','"invalid"')]:
        text = wardrobe.read_text()
        assert old in text
        screen.write_text(text.replace(old,new,1))
        result = subprocess.run([sys.executable,str(skill/'scripts/check.py'),str(screen),'--schema-only'],capture_output=True,text=True)
        assert result.returncode == 1 and 'invalid.json' in result.stderr, result.stderr

schema = json.loads((skill/'references/screen.schema.json').read_text())
node_schema = schema['$defs']['node']['oneOf'][0]
scroll_props = node_schema['properties']
assert scroll_props['direction']['default'] == 'column'
assert scroll_props['rowHeight'] == {'type': 'integer', 'minimum': 8, 'maximum': 270, 'default': 20}
assert scroll_props['itemWidth'] == {'type': 'integer', 'minimum': 8, 'maximum': 480, 'default': 20}
assert scroll_props['smoothTicks'] == {'type': 'integer', 'minimum': 0, 'maximum': 12, 'default': 0}
assert scroll_props['snapToItems'] == {'type': 'boolean', 'default': False}
assert scroll_props['onEnd']['pattern'] == '^emit:[a-z][a-z0-9_-]{0,47}$'
assert scroll_props['scrollbar']['properties']['width']['default'] == 1
assert scroll_props['scrollbar']['properties']['thumb']['default'] == '@accent'
assert scroll_props['scrollbar']['properties']['autoHideTicks']['default'] == 0

scroll_template = {'id': 'row', 'type': 'button', 'text': '${item.name}', 'action': 'emit:inspect'}
base_scroll = {
    'id': 'list',
    'type': 'scroll',
    'items': 'rows',
    'template': scroll_template,
}
static_scroll = {
    'id': 'static-list',
    'type': 'scroll',
    'smoothTicks': 3,
    'snapToItems': True,
    'children': [
        {'id': 'one', 'type': 'button', 'text': 'One', 'action': 'emit:inspect'},
    ],
}

def check_scroll(name, patch, valid, base=base_scroll):
    document = {
        'format': 'lensui/v1',
        'initial': 'home',
        'data': {'rows': [{'id': 'one', 'name': 'One'}]},
        'pages': {'home': base | patch},
    }
    with tempfile.TemporaryDirectory() as folder:
        screen = Path(folder) / (name + '.json')
        screen.write_text(json.dumps(document, ensure_ascii=False))
        result = subprocess.run(
            [sys.executable, str(skill/'scripts/check.py'), str(screen), '--schema-only'],
            capture_output=True, text=True,
        )
        assert (result.returncode == 0) is valid, (name, result.stderr)

for name, patch in {
    'animated': {'layoutTransition': {'ticks': 4}, 'stateTransition': False, 'contentTransition': {'preset': 'scale'},
                 'enter': {'preset': 'slide-up', 'distance': 48}, 'leave': {'preset': 'slide-down'}, 'sharedKey': 'marker'},
    'vertical-defaults': {},
    'vertical-options': {
        'rowHeight': 8,
        'smoothTicks': 12,
        'snapToItems': True,
        'onEnd': 'emit:load-more',
        'scrollbar': {'width': 0, 'thumb': '@accent', 'track': '#101010', 'autoHideTicks': 200},
    },
    'horizontal-options': {
        'direction': 'row',
        'itemWidth': 480,
        'smoothTicks': 4,
        'scrollbar': {'thumb': '#909196', 'track': '@surface'},
    },
}.items():
    check_scroll(name, patch, True)
check_scroll('static-smooth-and-snap', {}, True, static_scroll)

for name, patch in {
    'retired-drawer': {'drawerTicks': 4},
    'bad-sort-switch': {'sort':'price','descending':'field.reverse'},
    'bad-motion': {'layoutTransition': {'ticks': 0}},
    'bad-preset': {'enter': {'preset': 'jump'}},
    'bad-easing': {'leave': {'easing': 'custom'}},
    'vertical-wrong-axis': {'itemWidth': 20},
    'horizontal-wrong-axis': {'direction': 'row', 'rowHeight': 20},
    'both-axes': {'direction': 'row', 'rowHeight': 20, 'itemWidth': 20},
    'bad-on-end': {'onEnd': 'page:more'},
    'bad-smooth-low': {'smoothTicks': -1},
    'bad-smooth-high': {'smoothTicks': 13},
    'bad-scrollbar-width': {'scrollbar': {'width': 13}},
    'bad-scrollbar-auto-hide': {'scrollbar': {'autoHideTicks': 201}},
    'bad-scrollbar-color': {'scrollbar': {'thumb': '#fff'}},
}.items():
    check_scroll(name, patch, False)

check_scroll('static-row-height', {'rowHeight': 20}, False, static_scroll | {'smoothTicks': 0, 'snapToItems': False})
check_scroll('static-on-end', {'onEnd': 'emit:load-more'}, False, static_scroll | {'smoothTicks': 0, 'snapToItems': False})

print('Schema synchronized: 14 valid documents accepted, 30 mutations rejected; scroll and transition contracts verified')
