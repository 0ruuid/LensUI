// The illustrated explorer is just the mannequin stand-in for the review.
function explorer(){
 const pal={
  k:'#191824',o:'#482929',b:'#78382a',h:'#a8542d',H:'#db8241',a:'#4c292a',
  v:'#bc6146',p:'#df875e',s:'#ffc38e',S:'#ffdeb2',w:'#fff4d6',
  n:'#202336',N:'#323954',B:'#435884',Z:'#627cac',d:'#505b78',r:'#842731',
  R:'#cf3b27',T:'#ff702b',g:'#db8b2f',G:'#ffda60',Y:'#ffefa1',l:'#a0adc6',L:'#d7e0e9',W:'#ffffff',
  i:'#274491',I:'#548bec',j:'#a3ddff'
 }
 const vertex=(u,v,z)=>[Math.round(40+u*3-z*1.45),Math.round(9+v*3+u*.34+z*.76)]
 function face(start,across,down,tiles,shade=0){
  function p(a,b){return vertex(...start.map((x,i)=>x+across[i]*a+down[i]*b))}
  tiles.forEach((row,y)=>[...row].forEach((val,x)=>{
   if(!pal[val])return
   poly([p(x,y),p(x+1,y),p(x+1,y+1),p(x,y+1)],color(pal[val],shade))
  }))
 }
 const solid=(w,h,c)=>Array(h).fill(c.repeat(w))
 function cube(u,v,z,d,front,side,top){
  const w=front[0].length,h=front.length
  face([u,v,z],[1,0,0],[0,0,1],solid(w,d,top),12)
  face([u+w,v,z],[0,0,1],[0,1,0],side.map(a=>a.repeat(d).slice(0,d)),-19)
  face([u,v,z+d],[1,0,0],[0,1,0],front)
 }
 const legs=['lllll','ddddl','lllLl','Lllld','lddld','dddld','ZBBBZ','nnnnn','lllll','dlLLl','lllll','ddddd']
 const arm=['WLLLL','LWWLl','LLLLl','dddlN','BBZBB','NNBBN','nNNNN','hggbh','LYGll','dlllZ','psspv','pvspv']
 const armSide=['l','l','d','d','B','N','N','b','l','d','v','v']
 cube(0,24,-2,5,legs,legs.map(a=>a[0]),'n')
 cube(-5,24,0,5,legs,legs.map(a=>a[0]),'n')
 cube(5,12,-3,5,arm,armSide,'l')
 cube(-5,12,-2,5,[
 'ddddddlddd','llLLLLLlld','llWLLlLLld','dllllllldd','lddllllldl','dllllllldd','lLLlLLLlll','llldddllld','dddddddddd','bbbbGGbbbb','ooooYgoooo','NNBBNNBBNN'
 ],['B','g','l','N','B','B','B','N','N','b','o','N'],'N')
 cube(-6,11,-3,7,['rrRRRRTTTTTT','RRTTTTTTTTTR','TRRRRTTTRRRr','rRRRRRRRRrrr'],['r','R','R','r'],'R')
 cube(-5,15,3,1,['RRTr','RTTr','RTTr','RRTr','RRRr','TRTr','RTr.'],['r','r','r','r','r','r','r'],'T')
 cube(-10,12,0,5,arm,armSide,'L')
 cube(-6,0,-5,11,[
 'bbhhhhbbhbbb','bhHbhhbhhhhb','oobbbboobboo','oGGGgoGgggoo','oYwGgoYwGgbo','obbbboobbboo',
 'bhbpphhbbvbh','bohssssppssh','obpWksssWksh','oopWIsssWIsp','bopsssssssps','bvpsspvvpssp'
 ],['bhhb','bbbh','boob','kk','oa','obbo','bbho','bbho','oboo','oob','oob','oob'],'b')
 face([-6,0,-5],[1,0,0],[0,0,1],['bboooobbbboo','bbbbbbbbbhbb','boobboobbhbo','bbohbbhhhhbo','bbohbbhhbhbb','bbohbbbhhhbb','hboobhhhhhbb','hhbbbhbbbhhb','hbbbhhbbbhhb','bhhhbhhbbbhh','bhhhHhhbhbbb'],7)
 {
   cube(-6.5,0,-5.5,12,['dllLLLLLLLLld','lLLLLLLLWWLLl','lLLLLLLLLLLLl','llllldldlllll','lldddddddddll','dl.........ld','ld.........ld','ld.........ld'],['d','l','l','d','d','N','l','d'],'L')
   g.save();g.translate(24,51);g.scale(-1,1);img('iron-blade',0,0,34);g.restore()
   img('oak-guard',44,51,41)
 }
}
art('explorer',110,128,()=>{g.translate(17,0);explorer()})
const armor=[
 ['..kkkkkkkk..','.kwwwwwwwwk.','kwwllllllldk','kwllllldlldk','kllldlldlddk','kldkkkkkkddk','kldk....kddk','kldk....kddk','.kk......kk.'],
 ['.kkk....kkk.','kwwwk..kwwwk','kwllwkkwlllk','kllllwwllldk','kdlllllllllk','.klwldldldk.','..klwllldk..','..kllllldk..','..kdlddldk..','..kkkkkkkk..'],
 ['.kkkkkkkkkk.','.kwwwwwwllk.','.kwlllllldk.','.kllllllldk.','.klllddlldk.','.kllkkklddk.','.kllk.klddk.','.kllk.klddk.','.kddk.kdddk.','.kkkk.kkkk..'],
 ['.kkkk..kkkk.','.kwwk..kwwk.','.kllk..kllk.','.kldk..kldk.','kwllk..klllk','kwldk..klllk','kdddk..kdddk','kkkkk..kkkkk']
]
for(let i=0;i<4;i++)sprite('steel'+i,16,()=>matrix(2,Math.floor((16-armor[i].length)/2),armor[i],{k:'#242235',w:'#fffdf2',l:'#adbdda',d:'#616e8b',g:'#ffc652'}))
// A single read-only inventory snapshot. The armor total, bars and hover text
// come from the same slots. The presentation never modifies the equipment.
const worn=[
 {slot:'头部',name:'铁头盔',art:'steel0',left:144,max:165,armor:2},
 {slot:'躯干',name:'铁胸甲',art:'steel1',left:213,max:240,armor:6},
 {slot:'腿部',name:'铁护腿',art:'steel2',left:136,max:225,armor:5},
 {slot:'脚部',name:'铁靴子',art:'steel3',left:54,max:195,armor:2},
 {slot:'主手',name:'铁剑',art:'iron-blade',left:183,max:250,extra:['6 攻击伤害','1.6 攻击速度']},
 {slot:'副手',name:'盾牌',art:'oak-guard',left:278,max:336}
]

// A player card, not an inventory. One read-only snapshot drives all the numbers.
const traveler={
 name:'Alex',level:34,xp:103,next:148,
 life:18,maxLife:20,food:14,gear:worn,
 records:[['time','游玩时长','128 小时 32 分'],['step','步行距离','46.8 km'],
          ['blades','击杀生物','2,416'],['skull','死亡次数','12']]
}

// The same 16 px scale used for the items on the level-up cards.
const profilePalette={
 k:'#1b1723',P:'#ffd4b1',p:'#ff9893',R:'#ff645e',r:'#fc323d',h:'#b61a2b',a:'#80132b',
 w:'#fffdf4',l:'#dce4f2',d:'#8392a6',s:'#485775',m:'#b4c0d3',b:'#6c351e',o:'#b15223',
 t:'#e8812d',g:'#ffbf36',y:'#ffe577',n:'#362138',B:'#286fc2',L:'#71c7fd',T:'#31355b'
}
function profileTile(key,rows){
 const w=Math.max(...rows.map(t=>t.length))
 if(w>16||rows.length>16)throw new Error('Invalid profile tile '+key)
 art('profile-'+key,16,16,()=>matrix(Math.floor((16-w)/2),Math.floor((16-rows.length)/2),rows,profilePalette))
}
profileTile('life',[
 '..kkkkk..kkkkk..','.kRRRRRkkRRRRRk.','kRppppRRRRpppRRk','kRwwwpRrrrrrrRRk',
 'kRwwpRrrrrrrrRrk','kRppRrrrrrrrrhrk','kRrrrrrrrrrrhhrk','.krrrrrrrrrhhak.',
 '..krrrrrrrhhak..','...krrrrrhhak...','....krrrhhak....','.....krhhak.....',
 '......khak......','.......kk.......'
])
profileTile('food',[
 '..........kkkk..','........kkgttok.','.......kgyygtook','......kgwwggtook',
 '......kywggttoob','.....kgggttoobbk','.....ktttoooobbk','.....ktoooobbkk.',
 '.....kboobbkk...','..kkkkbbkkk.....','.kwwllkk........','kwwllk..........',
 'klmlmk..........','.kklmk..........','..kmk...........','...k............'
])
profileTile('armor',[
 '.kkkk......kkkk.','kwwwlk....klwwlk','kwllwlkkkkllllmk','kwlllwwwwwwllmmk',
 'klllllllllllmmmk','kmlllllmmmmmmmdk','kkkdllllllmmdkkk','..kwlllllllmkk..',
 '..kwlllllllmkk..','..klmmmmmmmdkk..','..klwwlllllmkk..','..kdllllllllkk..',
 '..kddddddddddk..','...kkkkkkkkkk...'
])
profileTile('time',[
 '.....kkkkkk.....','...kkyyyyyykk...','..kyggggggggyk..','.kyggklllkkgggk.',
 '.kggkwwklllkgtk.','kygkwwwklllmkgtk','kygkwwwklllmkgtk','kygkwwwklllmkgtk',
 'kggklllwkkkmkgtk','kgtkmlllllmmkgtk','ktgtkmlllmmdkgtk','.ktgtkkmmkkggtk.',
 '.kottggkkggttok.','..koottggttooh..','...kkookookkk...','.....kkkkkk.....'
])
profileTile('step',[
 '.......kkkkkkk..','......kyyyyyyyk.','......kbtttoobk.','......kbboooobk.',
 '......kbtootobk.','......kbaatttbk.','.....kbbtttoobk.','...kkbttbggoobk.',
 '.kkttttbbggoobk.','ktttttooooooobk.','ktoooooobbbbnnk.','kbbbbbbnnkkkkkk.',
 'kkkkkkkkk.......'
])
art('profile-blades',16,16,()=>{
 mirror(8,()=>img('iron-blade',0,0))
 img('iron-blade',0,0)
})
profileTile('skull',[
 '...kkkkkkkk...','..kwwwwwwllk..','.kwwwwwwllmdk.','.kwllllllllmk.',
 '.klllllllmmmk.','.klkkkllkkkmk.','.klknkllknkmk.','.klkkkmmkkkmk.',
 '.klmmmkklmmmk.','..kllmkkmllk..','...kllllmmk...','...klklklmk...',
 '...kkkkkkkk...'
])
const profileTints={
 life:['#7a2038','#b52a42','#df3c4c','#ff7979','#ffceca'],
 food:['#7a361b','#b8561d','#e57924','#ffae42','#ffe5a1'],
 armor:['#104479','#0871bc','#068ee8','#44b2ff','#c4ecff']
}
function profilePlate(w,h,tint){
 const [rim,lip,face,lit]=tint
 cut(0,3,w,h+1,'#10111a',6);cut(0,0,w,h,rim,6)
 cut(2,2,w-4,h-6,lip,5);cut(4,4,w-8,h-11,face,3)
 box(7,3,w-14,2,lit);box(5,6,1,h-16,lit)
}
for(const [k,tint] of Object.entries(profileTints)){
 art('profile-panel-'+k,204,78,()=>{
   profilePlate(204,74,tint)
   // Small silhouettes are printed into the face, not floating particles.
   const stamp=sprites.get('profile-'+k).getContext('2d').getImageData(0,0,16,16).data
   fx(.12,()=>{
     for(const [x,y] of [[9,10],[49,48],[178,7],[116,34]]){
       for(let j=0;j<16;j++)for(let i=0;i<16;i++)if(stamp[(j*16+i)*4+3])dot(x+i,y+j,white)
     }
   })
 })
}
art('profile-records',204,246,()=>{
 profilePlate(204,242,['#0c101b','#242e43','#303c58','#586886'])
 for(let i=0;i<4;i++){
   const y=8+i*56
   if(i%2===1)box(5,y,194,56,'#29354f')
   if(i>0){box(13,y,178,1,'#172339');box(13,y+1,178,1,'#40506e')}
 }
})
art('profile-well',54,58,()=>{
 cut(0,3,54,55,'#0b0e18',3)
 cut(0,0,54,54,'#141824',3);cut(2,2,50,50,'#7e8fac',2)
 cut(2,2,50,47,'#c7d3e6',2);box(5,2,44,2,'#f7faff')
 box(5,5,44,43,'#111724');box(6,8,42,40,'#36435e')
})
function profileText(t,x,y,size=12,ink=white,align='center',shadow='#192235'){
 center(x,y,size/12,()=>label(t,x,y,ink,12,align,shadow))
}
function profileSlot(i,x,y){
 const it=traveler.gear[i],key='slot'+i
 img('profile-well',x,y)
 if(!it)return
 if(hover===key){box(x+6,y+8,42,40,'#657894');edge(x+1,y+1,52,52,white,2)}
 icon(it.art,x+27,y+25,36)
 if(it.left<it.max){
   const ratio=it.left/it.max
   box(x+10,y+42,34,5,'#111014')
   box(x+10,y+42,Math.max(1,Math.round(34*ratio)),3,'hsl('+Math.round(ratio*120)+' 92% 51%)')
 }
 const attributes=it.armor?['+'+it.armor+' 护甲值']:it.extra
 const lore=[it.name,...(attributes?['装备在'+it.slot+'时：',...attributes]:[])]
 if(it.left<it.max)lore.push('耐久度：'+it.left+' / '+it.max)
 hit(key,x/2,y/2,27,27,null,lore.join('|'))
}
function profileGauge(x,y,w,value,total,fill,light,divisions){
 box(x,y,w,10,'#111422')
 box(x+2,y+2,w-4,6,'#30374b')
 const length=Math.round((w-4)*clamp(value/total,0,1))
 box(x+2,y+2,length,6,fill);box(x+2,y+2,length,2,light)
 for(let i=1;i<divisions;i++)box(x+1+(w-3)*i/divisions,y+1,1,8,'#111422')
}
function vital(key,name,current,total,x,y,ratio){
 const tint=profileTints[key]
 img('profile-panel-'+key,x,y)
 fx(.26,()=>icon('profile-'+key,x+37,y+38,48))
 icon('profile-'+key,x+36,y+34,48)
 profileText(name,x+70,y+25,16,white,'left',tint[0])
 profileText(current+'/'+total,x+189,y+25,18,white,'right',tint[0])
 profileGauge(x+70,y+43,119,current*ratio,total,tint[4],white,10)
}
function records(x,y){
 img('profile-records',x,y)
 traveler.records.forEach(([key,name,value],i)=>{
    const row=y+i*56+35
    icon('profile-'+key,x+33,row,32)
    profileText(name,x+63,row-10,12,'#cddbf5','left')
    profileText(value,x+63,row+10,16,'#ffe368','left')
 })
}
function profileClose(x,y){
 cut(x,y,36,38,'#0b0e18',3);cut(x+2,y+2,32,34,'#66718a',2)
 cut(x+2,y+2,32,29,hover==='exit'?'#fffdf4':'#c7d3e6',2)
 box(x+4,y+2,28,2,white)
 center(x+18,y+16,2,()=>cross(x+18,y+16,'#1a2232'))
 hit('exit',x/2,y/2,18,19,()=>state.closed=true)
}
function identity(p){
 // Keep the player's case. Reserve space for the number before scaling long names.
 const amount=String(p.level)
 const levelWidth=amount.length*18-3, badge=levelWidth+50
 g.save();g.font='12px '+font(12);g.letterSpacing='1px'
 const nameWidth=g.measureText(p.name).width
 const scale=Math.min(3.5,(442-badge)/(nameWidth+1))
 const left=480-Math.round(((nameWidth+1)*scale+badge)/2)
 const x=left+Math.round((nameWidth+1)*scale)+13
 center(left,60,scale,()=>label(p.name,left,60,white,12,'left','#222635'))
 g.restore()
 profileText('Lv.',x,63,20,'#ffdc51','left','#572d18')
 block(amount,x+34+Math.round(levelWidth/2),49,3,'#ffe136','#925516')
}
function section(t,dx,dy,draw){
 if(t<=0)return
 g.save();g.globalAlpha=t;g.translate(Math.round((1-t)*dx),Math.round((1-t)*dy))
 draw();g.restore()
}
function drawProfile(){
 // The scene (if supplied) is only a review underlay, never part of the character.
 if(battle.naturalWidth){img(battle,0,0,960,540);fx(.81,()=>box(0,0,960,540,'#090c18'))}
 const p=traveler,armor=p.gear.reduce((a,it)=>a+(it?.armor||0),0)
 const intro=enter(0,230)
 section(intro,0,-9,()=>identity(p))
 section(intro,0,8,()=>img('explorer',370,101,220,256))
 const rows=[['life','生命值',p.life,p.maxLife],['food','饥饿值',p.food,20],['armor','护甲值',armor,20]]
 rows.forEach((row,i)=>{
    const t=enter(65+i*45,245)
    section(t,-13,0,()=>vital(...row,131,117+i*84,t))
 })
 section(enter(90,250),13,0,()=>records(625,117))
 section(enter(160,220),0,6,()=>{
   profileText('升级进度',369,372,14,white,'left')
   profileText(p.xp+' / '+p.next,591,372,14,'#c0f77a','right')
   profileGauge(369,385,222,p.xp,p.next,'#79c633','#baf568',20)
 })
 section(enter(210,215),0,10,()=>{
   for(let i=0;i<6;i++)profileSlot(i,290+62*i+(i>3?16:0),425)
 })
 profileClose(794,45)
}
