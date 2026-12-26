// Browser reference plate. Coordinates are at 2x the 480 x 270 logical stage.
// The optional still comes from the reviewer's own clip, not the game pack.
const battle=new Image()


// Original, deliberately coarse item silhouettes; same scale as a 16 px item.
function itemArt(id,rows,palette){
  const colors={k:'#17151a',w:'#fffdf4',g:'#f5be51',...palette}
  if(rows.some(row=>row.length!==16))throw Error(id+' width')
  art(id,16,16,()=>matrix(0,0,rows,colors))
}
itemArt('edge-book',[
 '................',
 '.........kk.....',
 '.......kkrrkk...',
 '.....kkrrbbbkk..',
 '...kkrrbbbbbrkk.',
 '..krrrbbgbbwwbk.',
 '.krbbbgbrwwdprk.',
 '.krrrbbgwdprrrk.',
 '.kwwwrrbbprrkkk.',
 '.kpddwwgrrkkwdk.',
 '..kbppdgrwdpkk..',
 '...krrrgrpkk....',
 '....kkrrrk......',
 '......kkk.......',
 '................',
 '................'
],{b:'#701423',r:'#a12935',p:'#906e73',d:'#e7d9ce'})
itemArt('iron-legs',[
 '................',
 '..kkkkkkkkkkkk..',
 '..kwwwwwwwwwwk..',
 '..kwlllhhllhlk..',
 '..kwlllhhhhlmk..',
 '..kwlhkkkkhlmk..',
 '..klmhk..khlmk..',
 '..klmhk..khlmk..',
 '..klmhk..khlmk..',
 '..klmhk..khmmk..',
 '..klmhk..khmmk..',
 '..kmhhk..kmhdk..',
 '..kmdmk..kdhdk..',
 '..kdddk..kdddk..',
 '..kkkkk..kkkkk..',
 '................'
],{l:'#e6e0d5',m:'#918e87',h:'#bdb9b5',d:'#58565b'})
itemArt('oak-guard',[
 '................',
 '......dddd......',
 '...dddwwwwddd...',
 '..dwwooaooowwd..',
 '.dworaaobabrbwd.',
 '.dworaaobabrbld.',
 '.dworaabbabrbld.',
 '.dloraabbabrbld.',
 '.dlbraabbabrbld.',
 '..dlraabbabrld..',
 '..dllrabbarlld..',
 '...dsllrrrlls...',
 '....dsllllsd....',
 '.....dsllsd.....',
 '......dssd......',
 '................'
],{a:'#e28a4d',b:'#bb6037',r:'#82412d',o:'#ffaf68',d:'#39313b',l:'#b3b3c0',s:'#747381'})
itemArt('iron-blade',[
 '.............kkk','............kwwk','...........kwlmk','..........kwlmk.',
 '.........kwlmk..','........kwlmk...','...kk..kwlmk....','...klkkwlmk.....',
 '....klwlmk......','....kdlmk.......','...khkkldk......','..khbk.kkk......',
 '.khbk...........','kgbk............','kdk.............','kk..............'
],{l:'#cdcdc9',m:'#807d79',d:'#52505a',h:'#be8650',b:'#6e412a'})
itemArt('pick',[
 '................','.....kkkkkkk....','....kwwwwwwlk...','....klllllllhk..',
 '.....kkkkdlbhwk.','........kbhklwk.','.......kbhk.klk.','......kbhk..klk.',
 '.....kbhk...klk.','....kbhk....klk.','...kbhk.....kk..','..kbhk..........',
 '.kbhk...........','kbhk............','kbk.............','kk..............'
],{l:'#babbbd',h:'#b88b48',b:'#65472d',d:'#6d6d7a'})
itemArt('carrot',[
 '................','.........b......','.........bb..bb.','......bb.obbbho.',
 '.......bgobbb...','......oggygobbb.','.....oywwyybo.bb','.....oywyyogob..',
 '....ogygyoob.bb.','...byyygobb.....','...oyygoob......','..oyggobb.......',
 '.oyyobb.........','.ooob...........','.bbb............','................'
],{b:'#64310e',h:'#9a6c16',o:'#d77a0e',y:'#fff02f'})
itemArt('hammer',[
 '................','.........kk.....','.......kkllkk...','.....kkwwwllmk..',
 '.....kllwwlmmmk.','.....kmdllmddsk.','.....kmdmmdsssk.','......kddmsssk..',
 '......klkdskk...','.....klmkdk.....','....klmk........','...klmk.........',
 '..kdsk..........','.klsk...........','.ksk............','..k.............'
],{l:'#b2bbc4',m:'#7b838b',d:'#59647d',s:'#322f3c'})
itemArt('feather',[
 '................','............kkk.','..........kkwwk.','.........kwwllk.',
 '........kwlwkk..','.......kwwwlk...','......kwlwlmk...','......kwllmk....',
 '.....kwwlmkk....','.....klmmk......','....kmkkk.......','...kmk..........',
 '..kmk...........','.kmk............','.kk.............','................'
],{l:'#c6ccdf',m:'#7a869d'})
const survivalPicks=[
 {sprite:'edge-book',name:'锋利',rarity:'普通',lv:2,info:['提升近战武器的伤害'],rows:[['攻击伤害','7','7.5']]},
 {sprite:'iron-legs',name:'铁护腿',rarity:'稀有',lv:1,info:['替换皮革护腿'],rows:[['护甲值','2','5']]},
 {sprite:'oak-guard',name:'保护',rarity:'普通',lv:2,info:['降低受到的伤害'],rows:[['伤害减免','4%','8%']]},
 {sprite:'hammer',name:'重锤',rarity:'稀有',lv:3,info:[],rows:[['伤害','23.5','28.5'],['冷却','1.6s','1.4s'],['范围','2.5','3.0']]},
 {sprite:'carrot',name:'好胃口',rarity:'普通',lv:4,info:['更快吃完手中的食物'],rows:[['进食耗时','1.6s','1.2s']]},
 {sprite:'pick',name:'铁镐',rarity:'普通',lv:1,info:['替换石镐'],rows:[['挖掘速度','4','6']]},
 {sprite:'feather',name:'摔落缓冲',rarity:'普通',lv:2,info:['降低摔落伤害'],rows:[['伤害减免','12%','24%']]},
 {sprite:'iron-blade',name:'铁剑',rarity:'稀有',lv:1,info:['替换石剑'],rows:[['攻击伤害','5','6']]}
]
const sets=[[0,1,2],[3,4,5],[6,7,0]]
const cardColors={
 '普通':['#141c1c','#0d6a3e','#15944f','#19bf69','#1dc773','#139655'],
 '稀有':['#111621','#104479','#0478bb','#068ee8','#139cf3','#0876bd']
}
const CW=152, CH=224, gap=14
const cardLeft=i=>480-CW/2+(i-1)*(CW+gap)
function baseCard(name,selected){
 const [,rim,line,face,light,shade]=cardColors[name]
 cut(0,3,CW,CH+1,'#101116',7)
 cut(0,0,CW,CH,selected?'#161922':rim,7)
 cut(3,3,CW-6,CH-8,line,5)
 cut(5,5,CW-10,CH-13,face,4)
 box(9,4,CW-18,2,light);box(8,CH-9,CW-16,2,shade)
 if(selected){
   cut(0,0,CW,CH,'#161922',7);cut(4,4,CW-8,CH-8,face,4)
   box(8,4,CW-16,2,light);box(8,CH-7,CW-16,2,line)
 }
}
for(const [n,r] of ['普通','稀有'].entries())for(let s=0;s<2;s++)art('survival-'+n+'-'+s,CW,CH+4,()=>baseCard(r,s))
function cap(x,y,w,h,txt,small=false,lit=false){
 const deep='#090c16'
 box(x,y,w,h,deep);box(x+2,y+2,w-4,h-4,'#232b41')
 box(x+3,y+3,w-6,h-9,lit?'#586c90':'#37435e');box(x+3,y+3,w-6,2,'#54627e')
 box(x+4,y+5,2,h-12,'#465775')
 block(txt,x+w/2,y+(small?6:10),2,'#fffefe','#202230')
}
function perkCard(card,index,hot,t){
 const {name,rarity,sprite,lv,info,rows}=card
 const x=cardLeft(index),y=151-5*t
 const colors=cardColors[rarity], tagColor=hot?'#20232e':colors[5]
 g.save();g.translate(x,Math.round(y))
 img('survival-'+(rarity==='普通'?0:1)+'-'+Number(hot),0,0)
 fx(.17,()=>{
   const glyphs=rarity==='稀有'?['.wwww.','wwwwww','wwwwww','wwwwww','.wwww.','..ww..']:['..w..','.www.','wwwww','..w..','..w..','..w..']
   for(const [x,y] of [[19,47],[115,32],[22,86],[120,79],[74,131],[37,156],[121,158],[14,117]]){
     g.save();g.translate(x,y);g.scale(2,2);matrix(0,0,glyphs,{w:'#fbfeff'});g.restore()
   }
 })
 cut(5,4,38,17,tagColor,2);cut(CW-43,4,38,17,tagColor,2)
 label(rarity,24,13,white,10,'center','#29313c')
 label('LV. '+lv,CW-24,13,white,10,'center','#29313c')
 const size=(sprite==='edge-book'?105:96)+Math.round(6*t)
 fx(.24,()=>icon(sprite,CW/2+1,66,size))
 icon(sprite,CW/2,62,size)
 center(CW/2,119,4/3,()=>label(name,CW/2,119,'#ffffff',12,'center','#223046'))
 info.forEach((line,i)=>label(line,CW/2,177-i*14,white,12,'center','#284554'))
 rows.forEach(([field,from,to],i)=>{
   const cy=202-(rows.length-1-i)*21
   label(field,13,cy,white,12,'left','#20334b')
   const gapX=CW-24-to.length*6
   label(from,gapX-10,cy,white,12,'right','#20334b')
   arrow(gapX-3,cy,1,'#fffde8')
   label(to,CW-13,cy,'#fff354',12,'right','#524227')
 })
 g.restore()
}
// Both the review page and the pack use the same 12×12 pixel masters.
const controls={
 roll:[
  '.......w....','..wwwwwww...','.wwwwwwwww..','ww.....ww...','ww.....w....','ww..........',
  '..........ww','....w.....ww','...ww.....ww','..wwwwwwwww.','...wwwwwww..','....w.......'
 ],
 skip:[
  '............','.w.......ww.','.www.....ww.','.wwww....ww.','.wwwwww..ww.','.wwwwwww.ww.',
  '.wwwwwww.ww.','.wwwwww..ww.','.wwww....ww.','.www.....ww.','.w.......ww.','............'
 ]
}
function buttonIcon(x,y,action,enabled){
 cut(x,y,34,34,'#101525',3)
 cut(x+2,y+2,30,30,'#222c43',2)
 cut(x+3,y+3,28,26,'#3b4965',1)
 box(x+4,y+3,26,2,'#536585')
 g.save();g.translate(x+5,y+4);g.scale(2,2)
 matrix(0,1,controls[action],{w:'#172039'})
 matrix(0,0,controls[action],{w:enabled?'#fffefa':'#8392ab'})
 g.restore()
}
function metalButton(x,y,w,title,action,enabled){
 const hot=hover===action&&enabled
 cut(x,y+1,w,55,'#0d1018',4)
 cut(x+2,y+2,w-4,51,'#405069',3)
 cut(x+3,y+3,w-6,47,'#74869f',2)
 cut(x+3,y+3,w-6,42,hot?'#ecf3ff':enabled?'#c7d3e6':'#818ca0',2)
 box(x+5,y+3,w-10,2,'#f5f9ff');box(x+4,y+43,w-8,2,'#a8b6cb')
 for(let i of [7,w-10])for(let j of [8,37]){box(x+i,y+j,3,3,'#788498');box(x+i,y+j,2,2,white)}
 buttonIcon(x+(w>110?14:8),y+7,action,enabled)
 const tx=Math.round(x+w/2+(w>110?19:18))
 center(tx,y+24,2,()=>label(title,tx,y+24,enabled?'#141829':'#4c5665',10,'center','#e7ebf0'))
}
function drawSurvival(){
 const picked=state.hold&&state.pick>=0, depart=state.hold?enter(0,285):0
 if(battle.naturalWidth)img(battle,0,0,960,540)
 else box(0,0,960,540,'#19191d')
 if(battle.naturalWidth)fx(.53*(1-depart),()=>box(0,0,960,540,'#070812'))
 if(state.hold&&depart===1){
   if(!battle.naturalWidth)label(picked?'已选择  '+survivalPicks[sets[state.rerolls][state.pick]].name:'已跳过本轮',480,270,white,18)
   return
 }
 fx(1-depart,()=>{
   block('LEVEL UP!',456,44,3,'#ffffff','#333443')
   block('11',557,40,4,'#ffe32b','#855414')
   label('选择一项强化',480,85,'#ffffff',12,'center','#20202b')
 })
 sets[state.rerolls].forEach((id,i)=>{
   const key='offer'+i, hot=hover===key
   const t=enter(state.hold?0:i*70,230), h=lift(key)
   fx(1-depart,()=>cap(cardLeft(i)+57,104,38,38,String(i+1),false,hot))
   const start=state.hold?1:t
   fx(start*(picked&&state.pick===i?1-depart**4:1-depart),()=>{
     g.save();g.translate(0,Math.round((1-start)*20-depart*(picked&&state.pick===i?28:-15)))
     perkCard(survivalPicks[id],i,hot,h)
     g.restore()
   })
   if(!state.hold){
     const x=cardLeft(i)/2
     hit(key,x,(151-5*h)/2,CW/2,CH/2,()=>choose(i))
     hit(key,x+28,52,20,19,()=>choose(i))
   }
 })
 fx(1-depart,()=>{
   for(const [x,w,title,k] of [[354,136,'重抽','roll'],[502,104,'跳过','skip']]){
     const enabled=k!=='roll'||state.rerolls<2
     cut(x+Math.floor(w/2)-17,392,34,25,'#10111c')
     box(x+Math.floor(w/2)-15,394,30,20,'#292d40')
     block(k==='roll'?String(2-state.rerolls):'1',x+w/2,396,2,'#ffe955','#75510e')
     metalButton(x,419,w,title,k,enabled)
     if(enabled&&!state.hold)hit(k,x/2,209,w/2,28,()=>k==='skip'?choose(-1):(state.rerolls++,entry=performance.now(),render()))
   }
 })
}
