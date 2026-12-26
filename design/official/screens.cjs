// Units are 480 x 270 logical pixels. Bindings stay live; labels are not baked into textures.
const bind=k=>'$'+'{'+k+'}',row=k=>bind('item.'+k)
const node=(type,id,x,y,w,h,extra={})=>({type,id,x,y,w,h,...extra})
const stack=(id,x,y,w,h,children,extra)=>node('stack',id,x,y,w,h,{children,...extra})
const image=(id,x,y,w,h,src=id,extra)=>node(src.startsWith('$')?'icon':'image',id,x,y,w,h,{src,...extra})
const text=(id,x,y,w,h,text,size=.9,color='#ffffff',align='center',extra)=>node('text',id,x,y,w,h,{text,size,color,align,...extra})
const meter=(id,x,y,w,h,key,color,extra)=>node('slider',id,x,y,w,h,{meter:bind(key),color,background:'#292d40',...extra})
const intro=(x,y,t=5)=>[{tick:0,x,y,alpha:0},{tick:t,x:0,y:0,alpha:1,easing:'out'}]
const lift={hover:[{tick:0},{tick:2,y:-1,easing:'out'}],press:[{tick:0,y:1},{tick:2,y:0}]}
const screen=(data,children)=>({format:'lensui/v1',font:'lensui:pixel',requiresPack:true,initial:'main',data,
 exit:[{tick:0},{tick:4,y:5,alpha:0,easing:'in'}],pages:{main:stack('root',0,0,480,270,children)}})
exports.augments=({offers})=>{
 const stats=[]
 for(let i=0;i<3;i++){
  const y=120-i*10
  stats.push(stack('line'+i,3,y,70,9,[
   text('stat'+i,0,0,31,9,row('stat'+i),.62,'#ffffff','left'),
   text('old'+i,28,0,18,9,row('before'+i),.58,'#ffffff','right'),
   text('arrow'+i,44,0,11,9,'>',.75),
   text('new'+i,52,0,18,9,row('after'+i),.58,'#fff354','right')
  ],{visible:row('stat'+i)}))
 }
 const card=stack('offer',3,4,76,137,[
  image('key',28,0,19,19,'number'),text('number',28,0,19,16,row('number'),1.07),
  image('plate',0,23,76,114,row('card')),
  text('rarity',2,25,20,9,row('rarity'),.58),text('lv',54,25,20,9,'LV. '+row('lv'),.55),
  image('picture',14,30,48,48,row('picture')),text('name',1,76,74,13,row('name'),1.0),
  text('info',1,105,74,11,row('info'),.69,'#ffffff','center',{visible:row('info')}),...stats
 ],{action:'emit:choose',actionContext:row('id'),selectOnEmit:false,hover:[{tick:0},{tick:3,y:-3,easing:'out'}],press:lift.press})
 const button=(id,x,w,title,count,extra)=>stack(id,x,196,w,42,[
  image(id+'-counter',Math.floor(w/2)-8,0,17,12,'counter'),
  text(id+'-amount',Math.floor(w/2)-9,0,19,11,count,.88,'#ffe955'),
  image(id+'-metal',0,13,w,28,id,id==='roll'?{visible:bind('remaining')}:{}),
  ...(id==='roll'?[image('spent',0,13,w,28,'spent',{visible:'!'+bind('remaining')})]:[]),
  text(id+'-text',id==='roll'?24:21,16,id==='roll'?w-28:w-24,18,title,1.02,'#141829')
 ],{action:'emit:'+id,...lift,...extra})
 return screen({preset:'augments',level:11,remaining:2,round:1,offers:offers[0],second:offers[1],third:offers[2]},[
  text('title-shadow',183,19,82,22,'LEVEL UP!',1.42,'#333443','center',{bold:true}),
  text('title',183,17,82,22,'LEVEL UP!',1.42,'#ffffff','center',{bold:true}),
  text('level',264,16,39,23,bind('level'),1.7,'#ffe32b','left',{bold:true}),
  text('instruction',160,37,160,11,'选择一项强化',.71),
  stack('deal',115,48,249,144,[
   node('grid','choices',0,0,249,144,{items:'offers',columns:3,template:card,keyframes:intro(0,8,6)})
  ],{replayOn:bind('round'),keyframes:intro(0,8)}),
  button('roll',177,68,'重抽',bind('remaining'),{enabled:bind('remaining'),actionContext:bind('round')}),
  button('skip',251,52,'跳过','1')
 ])
}
exports.profile=()=>{
 const children=[
  text('name',77,13,177,28,bind('player'),1.76,'#ffffff','right'),
  text('level',255,15,112,24,'Lv. '+bind('level'),1.36,'#ffe136','left'),
  node('player','avatar',184,40,112,167,{inheritEquipment:true}),
  image('close',397,22,18,19,'close',{action:'close',...lift})
 ]
 const data={preset:'profile',level:34,xp:'103 / 148',progress:70,
  life:'18/20',lifeRatio:90,food:'14/20',foodRatio:70,armor:'15/20',armorRatio:75,
  time:'128 小时 32 分',step:'46.8 km',blades:'2,416',skull:'12'}
 ;[['life','生命值','#ffceca'],['food','饥饿值','#ffe5a1'],['armor','护甲值','#c4ecff']].forEach(([key,name,color],i)=>{
  children.push(stack(key,65,58+i*42,102,39,[
   image(key+'-plate',0,0,102,39,'profile-panel-'+key),image(key+'-icon',6,5,24,24,'profile-'+key),
   text(key+'-title',33,5,34,14,name,.87,'#ffffff','left'),text(key+'-value',61,5,37,14,bind(key),.8,'#ffffff','right'),
   meter(key+'-fill',36,22,58,3,key+'Ratio',color),image(key+'-frame',35,21,60,5,'gauge')
  ],{keyframes:intro(-7,0,5+i)}))
 })
 const records=[image('plate',0,0,102,123,'profile-records')]
 ;[['time','游玩时长'],['step','步行距离'],['blades','击杀生物'],['skull','死亡次数']].forEach(([key,name],i)=>{
  const y=7+28*i
  records.push(image(key+'-icon',8,y+2,16,16,'profile-'+key),
   text(key+'-label',29,y,70,10,name,.68,'#cddbf5','left'),
   text(key+'-value',29,y+10,70,12,bind(key),.82,'#ffe368','left'))
 })
 children.push(stack('records',313,58,102,123,records,{keyframes:intro(7,0,6)}),
  stack('experience',184,180,112,19,[
   text('progress',0,0,50,11,'升级进度',.75,'#ffffff','left'),text('xp',47,0,65,11,bind('xp'),.75,'#c0f77a','right'),
   meter('xp-fill',1,13,109,3,'progress','#79c633'),image('xp-frame',0,12,111,5,'xp')
  ],{keyframes:intro(0,3,6)}))
 const slots=[]
 for(let i=0;i<6;i++){
  const id='gear'+i
  const parts=[image(id+'-well',0,0,27,29,'profile-well'),
   node('item',id+'-item',3,2,21,21,{src:bind(id),tooltipItem:bind(id),visible:bind(id),surface:'flat',...lift})]
  for(const [k,color] of [['good','#79df32'],['mid','#ffce27'],['low','#ff4545']])
   parts.push(meter(id+'-'+k,5,22,17,2,id+'-left',color,{visible:bind(id+'-'+k)}))
  slots.push(stack(id,31*i+(i>3?8:0),0,27,29,parts))
 }
 children.push(stack('equipment',145,212,190,29,slots,{keyframes:intro(0,6,8)}))
 return screen(data,children)
}
exports.skills=({graph})=>{
 // In-game overlay uses the same pixel masters as the authoring preview.
 const caption=(id,x,y,w,h,label,size=.8,color='#fffdf4',extra={})=>
  text(id,x,y,w,h,label,size,color,'center',{outline:'#0d0e15',...extra})
 const tool=(id,x,y,action,tooltip,w,h)=>stack(id,x-7,y-7,14,14,[
  image(id+'-glyph',Math.round((14-w)/2),Math.round((14-h)/2),w,h,id)
 ],{action,tooltip,...lift})
 const heading=stack('heading',9,8,115,16,[
  image('tree-icon',0,0,16,16,'skill-tree'),
  caption('heading-text',16,0,36,16,'技能树',1),
  image('point',56,1,14,14,'skill-point'),
  caption('points-label',70,0,29,16,'技能点',.8,'#e1e4f0'),
  caption('count',98,0,17,16,bind('points'),1,'#ffd059')
 ],{blockInput:true})
 const guide=[
  image('hint-shade',4,212,140,40,'hint-shade',{blockInput:true}),
  stack('primary',8,214,131,16,[
   image('mouse-left',3,2,9,12),caption('view-hint',13,0,36,16,'查看技能'),
   image('mouse-right',54,2,9,12),caption('or',63,0,8,16,'/',.7,'#c1c5d4'),
   image('key-space',72,2,22,12),text('key-space-label',72,2,22,11,'空格',.78),
   caption('pan-hint',95,0,36,16,'按住拖动',.8,'#fffdf4',{visible:'!'+bind('tree.dragging')}),
   caption('release-hint',95,0,36,16,'松开停止',.8,'#ffd059',{visible:bind('tree.dragging')})
  ],{blockInput:true}),
  stack('secondary',8,230,41,16,[
   image('mouse-wheel',3,2,14,12),caption('zoom-hint',19,0,20,16,'缩放')
  ],{blockInput:true}),
  stack('exit-key',52,230,73,16,[
   image('key-f',2,2,12,12),text('key-f-label',2,2,12,11,'F',.8),
   caption('either',15,0,8,16,'/',.7,'#c1c5d4'),
   image('key-shift',24,2,26,12),text('key-shift-label',24,2,26,11,'SHIFT',.8),
   caption('exit-label',51,0,20,16,'退出')
  ],{action:'close',tooltip:'默认 F 或 Shift 退出',...lift})
 ]
 const navigation=[
  image('nav-shade',393,221,81,40,'hint-shade',{blockInput:true}),
  image('overview',334,218,58,39,'overview',{action:'canvas-map:tree',visible:'!'+bind('focus'),tooltip:'跳转到此处'}),
  tool('minus',406,233,'canvas-out:tree','缩小',9,4),
  image('zoom-track',413,230,40,7),
  stack('rail',413,226,40,14,[
   image('zoom-ember',-3,2,7,9)
  ],{action:'canvas-zoom:tree'}),
  tool('plus',460,233,'canvas-in:tree','放大',9,9),
  tool('center',406,249,'canvas-home:tree','回到营火',12,12),
  tool('fit',423,249,'canvas-fit:tree','查看全树',12,12),
  stack('actual',438,242,32,14,[
    caption('scale',0,0,32,14,bind('tree.multiplier')+'×',.82)
  ],{action:'canvas-actual:tree',tooltip:'原始大小',...lift})
 ]
 const detail=stack('detail',337,47,131,179,[
  image('drawer',0,0,131,179,'drawer',{blockInput:true}),
  text('status',6,5,96,17,bind('status'),.86,'#ffd059','left'),
  stack('dismiss',110,4,17,17,[image('dismiss-glyph',3,3,11,11,'exit')],{action:'emit:dismiss',...lift}),
  image('picture',10,34,30,30,bind('picture')),
  text('title',45,38,81,20,bind('title'),1.14,'#ffffff','left'),
  ...[0,1,2].map(i=>text('line'+i,8,76+i*13,115,13,bind('line'+i),.89,'#ffffff','left')),
  text('parent',8,124,115,14,bind('requirement'),.88,'#c5c8d6','left'),
  node('button','learn',8,146,115,24,{text:bind('command'),enabled:bind('canAct'),action:'emit:apply',
   actionContext:bind('revision'),size:.94,background:'#ffd059',color:'#202028',states:{hover:'#ffe7a3'}})
 ],{visible:bind('focus'),enter:{ticks:4,preset:'slide-left',distance:9},leave:{ticks:3,preset:'slide-right',distance:7}})
 const tree=screen({preset:'skills',points:4,focus:'',graph},[
  image('slate',-240,-135,960,540),
  node('canvas','tree',0,0,480,270,{items:'graph',capacity:128,focusOn:bind('focus'),focusAnchor:[.346,.5],onReset:'emit:dismiss',
   template:node('icon','tile',0,0,'100%','100%',{src:row('src'),text:row('name'),size:1,
    action:'emit:inspect',selectOnEmit:false,actionContext:row('id'),anchor:[.5,.5],pivot:[.5,.5],
    hover:[{tick:0},{tick:2,scale:1.1,easing:'out'}],contentTransition:{ticks:4,preset:'scale'}})}),
  heading,...guide,...navigation,
  tool('exit',462,15,'close','关闭',11,11),detail
 ])
 return {...tree,fullscreen:true}
}
