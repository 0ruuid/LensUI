"""Regenerate references/screen.schema.json using the Python standard library."""
import json
from pathlib import Path


def number(lo, hi, kind='integer', default=None):
    value = dict(type=kind, minimum=lo, maximum=hi)
    if default is not None:
        value['default'] = default
    return value


def ref(name):
    return {'$ref': '#/$defs/' + name}


def closed(props, required=()):
    return dict(type='object', properties=props, required=list(required), additionalProperties=False)


def frames(motion):
    props = dict(alpha=number(0,1,'number'), tick=number(0, 600), x=number(-960, 960, 'number'), y=number(-540, 540, 'number'),
                 easing={'enum': ['linear', 'in', 'out', 'in-out']})
    if motion:
        props['scale'] = number(.1, 2, 'number')
    return dict(type='array', minItems=2, maxItems=32, items=closed(props, ['tick']),
                prefixItems=[dict(properties={'tick': {'const': 0}})])


identifier = '[a-z][a-z0-9_-]{0,47}'
caption = 'text font size color align bold translate'
flow = 'background children padding'
fields = {
    'stack': flow+' clip fitContent action', 'panel': flow+' clip action', 'flex': flow+' clip gap direction fitContent', 'grid': flow+' clip gap columns rows items template filter searchFields match sort sortType descending',
    'canvas': 'background items template capacity minZoom maxZoom focusOn focusAnchor onReset',
    'scroll': flow+' gap direction rowHeight itemWidth smoothTicks snapToItems onEnd scrollbar fitContent resetOn items template filter searchFields match sort sortType descending', 'text': caption+' outline wrap runs maxLines lineHeight overflow valign', 'button': caption+' action background',
    'input': caption+' placeholder background onInput debounceTicks', 'checkbox': caption+' checked background',
    'slider': 'min max value step color background meter', 'image nine': 'src action', 'icon': 'src action text color size font',
    'item': 'src action', 'player': 'action chest skin model equipment inheritEquipment', 'tooltip': caption+' target background',
}
need = {'canvas':['items','template'],'text': ['text'], 'button': ['text','action'], 'tooltip': ['text','target'],
        'image nine': ['src'], 'icon': ['src'], 'item': ['src']}
common = 'sounds variants visibleIf enabledIf hint blockInput id type x y w h anchor pivot z grow tooltip tooltipItem actionContext selectOnEmit layoutTransition stateTransition contentTransition tooltipTransition enter leave sharedKey keyframes replayOn visible enabled hover press loop states surface on condition denied cooldown'.split()
text = dict(type='string', maxLength=96, pattern=r'^[^\u0000-\u001f\u007f-\u009f§]*$')
props = dict(id=ref('id'), w=ref('extent'), h=ref('extent'), anchor=ref('point'), pivot=ref('point'),
             grow=number(0,100,'number'), tooltip=ref('text'), keyframes=ref('motion'),
             background=ref('color'), color=ref('color'), outline=ref('color'), padding=number(0,240), clip={'type':'boolean'},
             gap=number(0,480), columns=number(1,32), direction={'enum':['column','row'], 'default':'column'},
             children=dict(type='array',maxItems=127,items=ref('node')), text=ref('text'),
             font=ref('id'), size=number(.5,4,'number'), checked={'type':'boolean'}, placeholder=ref('text'),
             step=number(1,2000000), target=ref('id'), src=ref('id'),
             action=dict(type='string',pattern='^(close|select|back|dismiss|toggle:'+identifier+'|set:'+identifier+':[^:]{1,96}|(modal|popover|resolve|page|replace|reset|retry|emit|prev|next|clear|focus|kether|canvas-(home|fit|in|out|actual|map|zoom)):'+identifier+'|scroll-to:'+identifier+'/'+identifier+')$'))
expr = r'\$\{[a-zA-Z0-9_.-]+\}'
condition = {'anyOf':[{'type':'boolean'},dict(type='string', pattern='^!?'+expr+'$')]}
token = dict(type='string',pattern='^@[a-zA-Z0-9_.-]+$')
asset = dict(type='string',pattern='^('+identifier+':)?'+identifier+'$')
props.update({'on':closed({key:ref('id') for key in ('change','submit','cancel','select','clear','focus','blur','input','hoverEnter','hoverLeave','doubleClick','scrollStart','scrollEnd','reachStart','reachEnd','dragStart','dragEnd')}),
              'replayOn':dict(type='string',pattern='^'+expr+'$'), 'selectOnEmit':{'type':'boolean'}, 'condition':ref('id'), 'denied':ref('id'), 'cooldown':number(0,1200),
              'tooltipItem':dict(type='string',pattern='^'+expr+'$'), 'actionContext':dict(type='string',pattern='^'+expr+'$')})
props.update(skin=dict(type='string',pattern='^([a-zA-Z0-9_]{1,16}|[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}|pack:'+identifier+'|'+expr+')$'),
    model={'enum':['wide','slim']},inheritEquipment={'type':'boolean'},
    equipment=closed({k:dict(type='string',pattern='^([A-Z][A-Z0-9_]{0,79}|'+expr+')$') for k in ('head','chest','legs','feet','mainhand','offhand')}))
timing = dict(ticks=number(1,40,default=4), easing={'enum':['linear','in','out','in-out']})
visual = dict(**timing, preset={'enum':['fade','slide-up','slide-down','slide-left','slide-right','scale','expand','collapse']},
              distance=number(0,480),fromAlpha=number(0,1,'number'))
for field in ('layoutTransition','stateTransition','tooltipTransition','enter','leave','contentTransition'):
    props[field] = {'oneOf': [{'const':False}, closed(visual if field in ('enter','leave','contentTransition') else timing)]}
props['sharedKey'] = ref('id')
scrollbar = closed({
    'width': number(0,12,default=1),
    'thumb': {**ref('color'), 'default':'@accent'},
    'track': ref('color'),
    'autoHideTicks': number(0,200,default=0),
})
props.update(align={'enum':['left','center','right']},bold={'type':'boolean'},translate={'type':'boolean'},surface={'enum':['flat','inset','raised']},
    chest={'enum':['IRON_CHESTPLATE','GOLDEN_CHESTPLATE','NETHERITE_CHESTPLATE','CHAINMAIL_CHESTPLATE']}, visible=condition,enabled=condition,hover=ref('motion'),press=ref('motion'),loop={'type':'boolean'},
    blockInput={'type':'boolean'},onReset={'type':'string','pattern':'^emit:'+identifier+'$'},
    capacity=number(1,160,default=64),minZoom=number(.1,1,'number',.28),maxZoom=number(1,4,'number',2.4),
    focusOn=dict(type='string',pattern='^'+expr+'$'),focusAnchor=ref('point'),
    items=dict(type='string',pattern='^('+expr+'|[a-zA-Z_][a-zA-Z0-9_.-]{0,63})$'),template=ref('node'),
    match=dict(type='object',minProperties=1,maxProperties=1,propertyNames=ref('id'),additionalProperties=dict(type='string',pattern=r'^\$\{'+identifier+r'\}$')),
    searchFields=dict(type="array",minItems=1,maxItems=64,uniqueItems=True,items=dict(type="string",pattern="^[a-zA-Z_][a-zA-Z0-9_.-]{0,63}$")),
    sortType={"enum":["auto","string","number","decimal","timestamp"]},
    filter=ref('id'),sort=ref('id'),descending={'anyOf':[{'type':'boolean'},dict(type='string',pattern=r'^!?\$\{field\.'+identifier+r'\}$')]},rows=number(1,32),
    rowHeight=number(8,270,default=20), itemWidth=number(8,480,default=20),
    smoothTicks=number(0,12,default=0), snapToItems={'type':'boolean','default':False},
    onInput={'type':'string','pattern':'^emit:'+identifier+'$'},debounceTicks=number(1,40,default=3),
    onEnd={'type':'string','pattern':'^emit:'+identifier+'$'}, scrollbar=scrollbar,
    fitContent={'type':'boolean'}, resetOn=dict(type='string', pattern='^'+expr+'$'),
    font=asset,states=closed({k:ref('color') for k in 'normal hover pressed selected disabled focus'.split()}),
    meter={'anyOf':[dict(type='string',pattern='^'+expr+'$'),{'type':'number'}]})
for k in ('x','y','z'):
    props[k] = ref('offset')
for k in ('min','max','value'):
    props[k] = ref('value')
props['type'] = {'enum': ' '.join(fields).split()}
for k in 'x y w h gap padding z columns rows grow size value min max step'.split():
    props[k]={'anyOf':[props[k],token]}
long_text = dict(type='string',maxLength=1024,pattern=r'^[^\u0000-\u0009\u000b-\u001f\u007f-\u009f§]*$')
rgb = dict(type='string',pattern='^#?[a-fA-F0-9]{6}$')
runs = dict(type='array',minItems=1,maxItems=32,items=closed({
    'text':long_text,'bold':{'type':'boolean'},'color':rgb},['text']))
scalar={'type':['string','boolean','number']}
pair=dict(type='array',minItems=2,maxItems=2,items=scalar)
logic=dict(type='array',minItems=1,maxItems=16,items=ref('predicate'))
predicate={**closed({'all':logic,'any':logic,'not':ref('predicate'),
    **{op:pair for op in ('eq','ne','gt','gte','lt','lte')}}),'minProperties':1,'maxProperties':1}
sound_id=dict(type='string',maxLength=128,pattern=r'^(?:[a-z0-9._-]+:)?[a-z0-9_./-]{1,100}$')
cue={'oneOf':[sound_id,closed({'id':sound_id,'volume':number(0,1,'number'),
     'pitch':number(.5,2,'number'),'cooldown':number(0,200)},['id'])]}
sounds=closed({k:ref('cue') for k in ('hover','click','page','success','failure')})
hint=closed({'title':text,'lines':runs,'compareItem':dict(type='string',pattern='^'+expr+'$'),
             'compareTitle':text,'background':rgb,'color':rgb,'border':rgb,
             'size':number(.5,1.5,'number'),'delay':number(0,40),'maxWidth':number(48,320)})
variants=dict(type='array',minItems=1,maxItems=12,items={**closed({
    'when':ref('predicate'),'text':text,'color':rgb,'background':rgb},['when']),'minProperties':2})
props.update(text=long_text,wrap={'type':'boolean'},maxLines=number(1,24),
    lineHeight=number(9,40),overflow={'enum':['clip','ellipsis']},valign={'enum':['top','center','bottom']},
    runs=ref('runs'),hint=ref('hint'),sounds=ref('sounds'),enabledIf=ref('predicate'),
    visibleIf=ref('predicate'),variants=ref('variants'))
overrides = {**closed({key:props[key] for key in
    'x y w h anchor pivot gap padding grow columns direction size align visible maxLines lineHeight valign wrap'.split()}),
    'minProperties':1}
thresholds = {prefix+axis:number(.01,65535,'number') for prefix in ('min','max')
              for axis in ('Width','Height','GuiScale','Aspect')}
breakpoint = {**closed({'id':ref('id'),**thresholds,'overrides':dict(type='object',minProperties=1,
    maxProperties=128,propertyNames=ref('id'),additionalProperties=overrides)},['id','overrides']),'minProperties':3}
node = closed(props, ['id','type'])
node['allOf'] = [{'if': {'anyOf':[{'required':[k]} for k in ('wrap','maxLines','lineHeight','valign','overflow','runs')]},
                  'then': {'not':{'anyOf':[{'required':['outline']},{'required':['translate'],'properties':{'translate':{'const':True}}}]}}}]
for group, attrs in fields.items():
    rule = {'propertyNames': {'enum':common + attrs.split()}}
    if group in need:
        rule['required'] = need[group]
    if group == 'text':
        rule.pop('required')
        rule['oneOf'] = [{'required':['text']},{'required':['runs']}]
    if group == 'input':
        rule['properties'] = {'text': {'maxLength':50}}
    if group == 'item':
        rule['properties'] = {'src': {'pattern':'^([A-Z][A-Z0-9_]{0,79}|'+expr+')$'}}
    if group == 'icon':
        rule['properties'] = {'src': {'anyOf':[asset,dict(type='string',pattern='^'+expr+'$')]}}
    if 'src' in attrs and group not in ('item','icon'):
        rule['properties'] = {'src':asset}
    if 'text' in need.get(group,[]):
        rule['properties'] = {'text': {'pattern':r'\S'}}
    if group == 'flex':
        rule.setdefault('properties', {})['direction'] = {'enum':['column','row'], 'default':'row'}
    if group == 'scroll':
        rule.setdefault('properties', {})['direction'] = {'enum':['column','row'], 'default':'column'}
    if group != 'text' and 'text' in attrs.split():
        rule.setdefault('properties',{}).setdefault('text',{})['maxLength']=50 if group=='input' else 96
    node['allOf'].append({'if': {'properties':{'type':{'enum':group.split()}}}, 'then':rule})

node['allOf'].append({
    'if': {'required': ['fitContent'], 'properties': {'fitContent': {'const': True}}},
    'then': {
        'not': {'anyOf': [{'required': [field]} for field in ('h', 'grow')]},
        'properties': {'direction': {'const': 'column'}},
        'allOf': [
            {'if': {'properties': {'type': {'const': 'flex'}}}, 'then': {'required': ['direction']}},
            {'if': {'properties': {'type': {'const': 'scroll'}}}, 'then': {
                'required': ['items'],
                'not': {'anyOf': [{'required': [field]} for field in ('smoothTicks', 'snapToItems', 'onEnd', 'scrollbar', 'resetOn')]},
            }},
        ],
    },
})

# These fields describe a dynamic scroll window.  Keeping the constraints in
# the generated schema makes wrong-axis authoring fail before the real parser
# or preview task runs.  Component definitions may omit `items` so a reusable
# scroll component can supply it at the instance site; the real parser applies
# the same rules after component expansion when it has enough information.
dynamic_scroll = {
    'required': ['type', 'items'],
    'properties': {'type': {'const': 'scroll'}},
}
for field in ('onEnd',):
    node['allOf'].append({'if': {'required': [field]}, 'then': dynamic_scroll})
node['allOf'].append({
    'if': {'required': ['rowHeight']},
    'then': {'allOf': [dynamic_scroll, {
        'not': {'required': ['direction'], 'properties': {'direction': {'const': 'row'}}}
    }]},
})
node['allOf'].append({
    'if': {'required': ['itemWidth']},
    'then': {'allOf': [dynamic_scroll, {
        'required': ['direction'], 'properties': {'direction': {'const': 'row'}}
    }]},
})
props['src'] = {'type':'string'}
node['dependentSchemas']={
    'hint':{'if':{'properties':{'hint':{'required':['compareItem']}}},'then':{'required':['tooltipItem']}},
    'replayOn':{'required':['keyframes'],'properties':{'loop':{'const':False}}},
    'model':{'required':['skin'],'properties':{'skin':{'pattern':'^pack:'}}},
    'selectOnEmit':{'required':['action'],'properties':{'action':{'pattern':'^emit:'+identifier+'$'}}},
    'actionContext':{'required':['action'],'properties':{'action':{'pattern':'^(emit|kether|modal|popover|resolve):'+identifier+'$'}}},
}
node['dependentRequired']={'sortType':['sort','items'],'searchFields':['filter','items'],'debounceTicks':['onInput'],'denied':['condition'],'match':['items'],'items':['template'],'template':['items']}

props['color'] = {'anyOf':[ref('color'), dict(type='string',pattern='^'+expr+'$')]}
prop_id = dict(type='string',pattern='^[A-Za-z_][A-Za-z0-9_-]{0,47}$')
arguments = dict(type='object',maxProperties=64,propertyNames=prop_id,additionalProperties=scalar)
slots = dict(type='object',maxProperties=32,propertyNames=ref('id'),
             additionalProperties=dict(type='array',maxItems=127,items=ref('node')))
instance = closed({**props,'use':asset,'props':arguments,'slots':slots},['id','use'])
description = {'type':'string'}
contract = closed({'type':{'enum':['string','number','boolean','item','color']},
                   'required':{'type':'boolean'},'default':scalar,'description':description},['type'])
contract['not'] = {'required':['required','default'],'properties':{'required':{'const':True}}}
# Component bodies can contain compile-time values in place of concrete fields.
# The engine applies the ordinary node rules to the lowered tree.
body_fields = dict.fromkeys(props, {})
body_fields.update(id=ref('id'), type=props['type'], use=asset, props=arguments,
                   children=dict(type='array',maxItems=127,items=ref('part')), template=ref('part'),
                   slots=dict(type='object',propertyNames=ref('id'),
                              additionalProperties=dict(type='array',items=ref('part'))))
body = {**closed(body_fields),'oneOf':[{'required':['type']},{'required':['use']}]}
marker = closed({'type':{'const':'slot'},'name':ref('id'),'children':body_fields['children']},['type'])
part = {'oneOf':[{'allOf':[ref('body'),{'required':['id']}]},marker]}
component = closed({
    'description':description,
    'props':dict(type='object',maxProperties=64,propertyNames=prop_id,additionalProperties=contract),
    'slots':dict(type='object',maxProperties=32,propertyNames=ref('id'),
                 additionalProperties=closed({'required':{'type':'boolean'}, 'description':description})),
    'preview':closed({'props':arguments,'slots':body_fields['slots'],'data':{'type':'object'}}),
    'root':ref('body')},['root'])
row=dict(type='object',required=['id'],maxProperties=64,additionalProperties=scalar)
model={'anyOf':[scalar,dict(type='array',items=row,maxItems=10000)]}
def overlays(popover):
    fields = {
        'content': {**ref('node'), 'properties': {
            'type': {'enum': ['stack','panel','grid','flex','scroll','canvas']},
            'w': number(1,480), 'h': number(1,270),
            'x': {'const':0}, 'y': {'const':0}, 'visible': {'const':True},
            'anchor': {'const':[0,0]}, 'pivot': {'const':[0,0]}},
            'anyOf': [{'required':['use']}, {'required':['w','h']}]},
        'dismissOnOutside': dict(type='boolean', default=popover),
        'onConfirm': dict(type='string',pattern='^emit:'+identifier+'$'),
        'enter': ref('motion'), 'leave': ref('motion')
    }
    if popover:
        fields.update(anchor=ref('id'), placement={'enum':['bottom-start','bottom-end','top-start','top-end','left','right']},
                      offset=dict(type='array',minItems=2,maxItems=2,prefixItems=[number(-480,480),number(-270,270)]))
    else:
        fields['backdrop'] = dict(type='string',pattern='^#[0-9a-fA-F]{8}$')
    return dict(type='object',maxProperties=16,propertyNames=ref('id'),additionalProperties=closed(fields,['content']))


root = {'$schema':'https://json-schema.org/draft/2020-12/schema','title':'LensUI screen v1', **closed({
    'state':dict(type='object',maxProperties=64,propertyNames=ref('id'),additionalProperties=scalar),
    'breakpoints':dict(type='array',minItems=1,maxItems=8,items=breakpoint),'sounds':ref('sounds'),
    'clientInterpolation':dict(type='boolean',default=True),
    'overlayLimit':number(1,3,default=3), 'modals':overlays(False), 'popovers':overlays(True),
    'scripts':dict(type='object',maxProperties=128,propertyNames=ref('id'),additionalProperties={
        'oneOf':[dict(type='string',minLength=1,maxLength=16384),dict(type='array',minItems=1,maxItems=128,items={'type':'string'})]}),
    'on':closed({key:ref('id') for key in ('open','page','close','sourceLoading','sourceLoaded','sourceFailed','sourceCancelled','pageAppended','rowsChanged','overlayOpen','overlayClose','overlayResult')}),
    'sources':dict(type='object',maxProperties=16,propertyNames=ref('id'),additionalProperties=closed({
        'type':{'const':'paged'},'search':ref('id'),'mode':{'enum':['cursor','offset']},
        'pageSize':number(1,256,default=32),'prefetch':number(0,256,default=8),
        'debounce':number(0,5000,default=250),'timeout':number(50,120000,default=8000),
        'cachePages':number(2,32,default=5),'cacheBytes':number(4096,16777216,default=2097152)},['type'])),
    'format':{'const':'lensui/v1'},'initial':ref('id'), 'font':asset, 'requiresPack':{'type':'boolean','default':False}, 'fullscreen':{'type':'boolean','default':False}, 'scale':number(.5,1.3,'number'),
    'sensitivity':number(1,16,'number'), 'localSensitivity':number(7,16,default=10), 'transition':frames(False),'exit':frames(False),
    'data':dict(type='object',additionalProperties=model), 'theme':dict(type='object',additionalProperties=scalar),
    'components':dict(type='object',propertyNames=ref('id'),additionalProperties={'oneOf':[closed(props,['type']),ref('component')]}),
    'pages':dict(type='object',minProperties=1,maxProperties=16,propertyNames=ref('id'),
                 additionalProperties={**ref('node'),'properties':{'type':{'enum':['stack','panel','grid','flex','scroll','canvas']}}})
}, ['format','initial','pages'])}
root['allOf'] = [{'if': {'required':['fullscreen'], 'properties':{'fullscreen':{'const':True}}}, 'then': {'not': {'required':['scale']}}}]
root['$defs'] = dict(id=dict(type='string',pattern='^'+identifier+'$'), text=text,
    extent={'anyOf':[number(1,2048),dict(type='string',pattern='^([1-9][0-9]?|100)%$')]},offset=number(-2048,2048),value=number(-1000000,1000000),
    point=dict(type='array',minItems=2,maxItems=2,items=number(0,1,'number')),
    color={'anyOf':[dict(type='string',pattern='^#?[a-fA-F0-9]{6}$'),token]},motion=frames(True),node={'oneOf':[node,instance]})
root['$defs'].update(body=body,part=part,component=component,cue=cue,sounds=sounds,
                     hint=hint,runs=runs,predicate=predicate,variants=variants)
component_schema = {'$schema':root['$schema'],'title':'LensUI component',**component,
                    '$defs':{key:root['$defs'][key] for key in ('id','body','part')}}
if __name__ == '__main__':
    path = Path(__file__).resolve().parents[1]/'references/screen.schema.json'
    path.write_text(json.dumps(root, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    path.with_name('component.schema.json').write_text(json.dumps(component_schema, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
