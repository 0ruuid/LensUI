// Full-bleed, pannable deepslate. World coordinates never stop at the last node.
const stone=art('skill-stone',192,192,()=>{
 seed=12875
 box(0,0,192,192,'#1e1f27')
 for(let y=0;y<192;y+=16)for(let x=0;x<192;x+=16){
   const base=color('#23242c',rand(4)-2)
   box(x,y,16,16,base)
   for(let j=0;j<8;j++){
     const a=rand(13),b=rand(14)
     box(x+a,y+b,1+rand(3),1+rand(2),color(base,rand(9)-4))
   }
   if(rand(4)===0){
     const a=x+rand(8),b=y+rand(9)
     box(a,b,5,3,'#202129');box(a+4,b+2,3,2,'#1c1d25')
     box(a,b+3,4,1,'#2a2b33');box(a+4,b+4,2,1,'#292a32')
   }
 }
})
function backdrop(t){
 // The slab pattern stays the same pixel size; survey crosses move with the camera.
 const ox=Math.round(-t.x*t.zoom*.48),oy=Math.round(-t.y*t.zoom*.48)
 for(let y=oy%192-192;y<270;y+=192)for(let x=ox%192-192;x<480;x+=192)img(stone,x,y)
 let d=32*t.zoom
 while(d<20)d*=2
 while(d>40)d/=2
 for(let y=(135-t.y*t.zoom)%d;y<270;y+=d)for(let x=(240-t.x*t.zoom)%d;x<480;x+=d){
   box(x-1,y,3,1,'#30313c');box(x,y-1,1,3,'#30313c');dot(x,y,'#434552')
 }
}
const inkTree='#101116', ash='#b8b9c2', sun='#ffd059', face='#41424b'
function connect(t,path,lit,focus){
 const pts=path.map(([x,y])=>project(t,x,y))
 const z=t.zoom
 const stroke=(color,r,dy)=>{
   g.beginPath()
   for(const [x,y] of pts)g.lineTo(Math.round(x),Math.round(y)+dy)
   g.lineJoin='bevel';g.lineWidth=r;g.strokeStyle=color;g.stroke()
 }
 stroke('#121319',Math.max(2,6*z),z)
 stroke(inkTree,Math.max(2,6*z),0)
 stroke(lit?'#b9702e':focus?'#aea18c':'#50515d',Math.max(1,4*z),0)
 stroke(lit?sun:focus?'#ffde9d':'#747581',Math.max(.6,2*z),-.55*z)
}
function pulse(t,now){
 if(!t.pulse||reduced)return
 const {node:n,at}=t.pulse,dt=now-at
 const q=clamp(dt/300,0,1)
 if(q<1){
   const points=n.path
   const dist=points.slice(1).map(([x,y],i)=>Math.hypot(x-points[i][0],y-points[i][1]))
   let along=dist.reduce((a,b)=>a+b)*q
   for(let i=0;i<dist.length;i++){
     if(along>dist[i]){along-=dist[i];continue}
     const [x,y]=points[i], [a,b]=points[i+1]
     const [X,Y]=project(t,x+(a-x)*along/dist[i],y+(b-y)*along/dist[i])
     diamond(X,Y,3,sun);gleam(X,Y,white,2)
     break
   }
 }else if(dt<650){
   const [x,y]=project(t,n.x,n.y)
   fx((650-dt)/350,()=>{
     for(let j=0;j<8;j++){
       const r=(n.size/2+5)*t.zoom+(dt-300)*.036
       gleam(x+r*Math.cos(j*.785),y+r*Math.sin(j*.785),sun,j%2?1:2)
     }
   })
 }else{t.pulse=null;return}
 render()
}
function marker(x,y,learned){
 cut(x-5,y-5,11,11,inkTree,2)
 cut(x-4,y-4,9,9,learned?'#ffca58':'#dadce1',1)
 if(learned){
   line(x-3,y,x-1,y+2,'#412919',2);line(x-1,y+2,x+2,y-2,'#412919',2)
 }else{
   box(x-3,y-1,6,2,'#292834');box(x-1,y-3,2,6,'#292834')
 }
}
function skillNode(t,n,highlight){
 const [u,v]=project(t,n.x,n.y),z=t.zoom
 const x=Math.round(u*2)/2,y=Math.round(v*2)/2,r=n.size/2
 if(x<-(r+24)*z||x>480+(r+24)*z||y<-(r+24)*z||y>270+(r+24)*z)return
 const key='node:'+n.id,hot=hover===key||n===t.selected
 const learned=t.learned.has(n.id),available=!learned&&t.learned.has(n.parent)
 const root=!n.parent
 const border=learned?sun:available?'#ccced7':'#5c5e69'
 const dark=learned?'#9d5627':available?'#707580':'#343540'
 const inner=learned?'#4a3932':available?'#464854':'#30313a'
 const k=n.major?4:2
 g.save();g.translate(x,y);g.scale(z,z)
 if(hot||highlight){
   const outline=hot?white:'#dcc294'
   cut(-r-2,-r-2,n.size+4,n.size+6,outline,k+1)
 }
 cut(-r,-r,n.size,n.size+2,inkTree,k)
 cut(-r+1,-r+1,n.size-2,n.size-1,dark,k-1)
 cut(-r+1,-r+1,n.size-2,n.size-4,border,k-1)
 box(-r+k,-r+1,n.size-2*k,1,color(border,43))
 const inset=n.major?4:3
 cut(-r+inset,-r+inset,n.size-2*inset,n.size-2*inset-2,inkTree,1)
 cut(-r+inset+1,-r+inset+2,n.size-2*inset-2,n.size-2*inset-4,hot?color(inner,22):inner,1)
 const sz=root?32:n.major?24:20
 if(!learned&&!available&&!hot)fx(.49,()=>icon(n.icon,0,-1,sz))
 else icon(n.icon,0,-1,sz)
 if(root){
   for(const dx of [-1,1])for(const dy of [-1,1])box(dx*16-1,dy*16-2,2,2,'#fff4ba')
 }else if(z>=.53){
   if(available||learned)marker(r-2,r-3,learned)
   else {cut(r-8,r-9,11,12,inkTree,2);icon('skill-lock',r-3,r-3,16)}
 }
 g.restore()
 if((z>=.77||(n.major&&(n.parent||z>=.55))||hot)&&(!t.selected||n===t.selected||n.parent===t.selected.id||highlight||hot||t.selected.parent===n.id)){
   const s=z<.7?8:z<.9&&!n.major&&!hot?8:10
   const w=n.name.length*s+7, ly=Math.round(y+(r+2)*z)+7
   cut(Math.round(x-w/2),ly-6,w,12,'#18191fe8',2)
   label(n.name,x,ly,hot?white:learned?sun:available?'#e7e8ed':'#a0a1ad',s)
 }
 const rr=Math.max(6,r*z)
 hit(key,x-rr,y-rr,rr*2,rr*2,()=>focusSkill(t,n))
}
function stonePanel(x,y,w,h,bg=face){
 cut(x,y+1,w,h+1,'#111118')
 cut(x,y,w,h,inkTree)
 cut(x+1,y+1,w-2,h-2,bg,1)
 box(x+2,y+1,w-4,1,color(bg,32))
 box(x+2,y+h-3,w-4,2,color(bg,-19))
 box(x+1,y+2,1,h-5,color(bg,16))
}
const miniBounds={x:334,y:218,w:58,h:39}
function mapScale(){return Math.min((miniBounds.w-7)/(bounds[2]-bounds[0]),(miniBounds.h-6)/(bounds[3]-bounds[1]))}
function mapWorld(x,y){
 const m=miniBounds
 return [(x-m.x-m.w/2)/mapScale(),(y-m.y-m.h/2)/mapScale()]
}
function mini(t){
 const {x,y,w,h}=miniBounds,z=mapScale()
 const X=x+w/2,Y=y+h/2
 stonePanel(x,y,w,h,'#31333d')
 box(x+3,y+3,w-6,h-7,'#171820')
 g.save();g.beginPath();g.rect(x+3,y+3,w-6,h-7);g.clip()
 for(const n of skills){
   const c=t.learned.has(n.id)?sun:'#717380'
   if(n.path){
     for(let i=1;i<n.path.length;i++){
       const [a,b]=n.path[i-1], [d,e]=n.path[i]
       line(X+a*z,Y+b*z,X+d*z,Y+e*z,c)
     }
   }
   if(n.major)box(X+n.x*z-1,Y+n.y*z-1,3,3,c)
 }
 const width=480/t.zoom*z,height=270/t.zoom*z
 const cx=X+t.x*z,cy=Y+t.y*z
 fx(.14,()=>box(cx-width/2,cy-height/2,width,height,'#bbc8ff'))
 edge(cx-width/2,cy-height/2,width,height,'#fff4d6')
 if(cx<x+3||cx>x+w-4||cy<y+3||cy>y+h-4)
   diamond(clamp(cx,x+5,x+w-6),clamp(cy,y+5,y+h-6),1,white)
 g.restore()
 hit('minimap',x,y,w,h,()=>{})
}
function describe(t,n){
 const x=337,y=47,w=131,h=177
 const learned=t.learned.has(n.id),p=skillById.get(n.parent),locked=p&&!t.learned.has(p.id)
 // This whole region must block hit tests against a moving graph behind it.
 hit('inspector',x,y,w,h,null)
 stonePanel(x,y,w,h,'#393a44')
 box(x+2,y+2,w-4,24,'#4c4e59')
 label(n.branch.name+'  /  '+(learned?'已学习':locked?'未解锁':'可学习'),x+9,y+14,learned?sun:white,10,'left')
 cross(x+w-13,y+13,hover==='dismiss'?gold:ash)
 hit('dismiss',x+w-25,y,25,26,()=>t.selected=null)
 icon(n.icon,x+25,y+49,29)
 label(n.name,x+47,y+49,white,12,'left',black)
 box(x+9,y+70,w-18,1,'#252631')
 // Keep clauses and numbers together when space allows.
 const words=[]
 g.font='10px '+font(10)
 for(let rest=n.effect;rest;){
   let take=rest.length
   while(take>1&&g.measureText(rest.slice(0,take)).width>112)take--
   if(take<rest.length){
     const comma=rest.lastIndexOf('，',take-1)
     if(comma>=3)take=comma+1
     else while(take>2&&/[0-9% 。]/.test(rest[take]))take--
   }
   words.push(rest.slice(0,take).trim());rest=rest.slice(take).trim()
 }
 words.forEach((s,i)=>label(s,x+10,y+83+13*i,white,10,'left'))
 label(p?'前置：'+p.name:'各条路线的起点',x+10,y+132,locked?'#ffae86':ash,10,'left')
 const cmd=skillAction(t,n)
 const tint=!cmd.run?'#91929a':locked||learned?'#d0d1d5':sun
 ore(x+8,y+146,w-16,24,tint,cmd.run&&hover==='learn')
 label(cmd.text,x+w/2,y+157,'#202028',10)
 hit('learn',x+8,y+146,w-16,25,cmd.run)
}
// Corner controls: graphite shells with a hot inset, not another row of tiles.
// Keep the pitch of the control artwork independent from the canvas camera.
const metal={k:'#0d0e15',s:'#414457',a:'#888fa3',l:'#c6cede',w:'#f6f7fd',
 d:'#a24821',o:'#ef842a',g:'#ffbf3e',h:'#fff0a6'}
function toolGlyph(id,rows){
 const w=rows[0].length
 if(rows.some(line=>line.length!==w))throw Error('Invalid icon: '+id)
 art(id,w,rows.length,()=>matrix(0,0,rows,metal))
}
toolGlyph('minus',[
 'kkkkkkkkk','kwwwwwwwk','klllllllk','kkkkkkkkk'
])
toolGlyph('plus',[
 '...kkk...','...kwk...','...kwk...','kkkkwkkkk','kwwwwwwwk',
 'kkkkwkkkk','...klk...','...klk...','...kkk...'
])
toolGlyph('exit',[
 'kkk.....kkk','kwwk...kwwk','kwwwk.kwwwk','.kwwwkwwwk.','..kwwwwwk..',
 '...kwwwk...','..klwwwwk..','.klwwklwwk.','klwwk.klwwk','kllk...kllk','kkk.....kkk'
])
// Home is a tiny campfire matching the root skill.
toolGlyph('center',[
 '.....kk.....','....kgk.....','....khok....','..kkkhgk.k..',
 '..kokhhkkgk.','.koghhhhhkk.','.koghwhhgok.','..kogggoook.',
 '...kkkkkkk..','.klassssalk.','ksakkkkkkask','.kk......kk.'
])
toolGlyph('fit',[
 'kkkkk..kkkkk','kwwwk..kwwwk','kwkkk..kkkwk','kwk......kwk','kkk.kggk.kkk',
 '....khhk....','....kkkk....','kkk......kkk','klk......klk','klkkk..kkklk','klllk..klllk','kkkkk..kkkkk'
])
toolGlyph('zoom-ember',[
 '..kkk..','..khk..','.kkhgk.','.khhwk.','kghhwgk','kghwhok','kogggdk','.kookk.','..kkk..'
])
art('zoom-track',40,7,()=>{
 cut(0,1,40,5,metal.k,1)
 for(let i=0;i<10;i++){
  box(1+4*i,2,2,3,metal.s);box(1+4*i,2,2,1,metal.l)
 }
 // A single amber notch marks 1:1 on the 0.28–2.4 scale.
 box(13,0,2,2,metal.g);box(13,5,2,2,metal.o)
})
for(const side of ['left','right','wheel']){
 const L=side==='left'?'g':'l',R=side==='right'?'g':'l',C=side==='wheel'?'h':'a'
 const rows=[
  '...kkkkk...','..kLLkRRk..','.kLLLkRRRk.','kLLLLkRRRRk',
  'kLLLkCkRRRk','kLLLkCkRRRk','kkkkkCkkkkk','klaakkkalsk',
  'klssssssask','kassssssask','kassssssask','.kassssask.','.kkaaaaakk.',
  '...kkkkk...'
 ].map(r=>r.replaceAll('L',L).replaceAll('R',R).replaceAll('C',C))
 art('mouse-'+side,side==='wheel'?16:11,14,()=>{
  matrix(0,0,rows,metal)
  if(side==='wheel'){
   box(4,3,3,5,metal.o);box(5,3,1,4,metal.h)
   matrix(11,1,['..g..','.ggg.','ggggg','..g..','..g..','.....','.....','..o..','..o..','ooooo','.ooo.','..o..'],metal)
  } else box(side==='left'?2:7,2,2,1,metal.h)
 })
}
function keycap(id,w){
 art(id,w,12,()=>{
  cut(0,0,w,12,metal.k,2);cut(1,1,w-2,10,metal.s,1)
  cut(1,1,w-2,8,'#303342',1);box(2,1,w-4,1,metal.a)
  box(2,9,w-4,1,'#61687b')
 })
}
keycap('key-space',22);keycap('key-f',12);keycap('key-shift',26)
// A faint pixel falloff prevents the graph from competing with floating text.
art('hint-shade',140,40,()=>{
 for(let i=0;i<6;i++)cut(2*i,i,140-5*i,40-2*i,'#0c0d1742',4)
})
const hudKeys=['skill-tree','skill-point','mouse-left','mouse-right','mouse-wheel','key-space','key-f','key-shift',
 'hint-shade','minus','plus','zoom-track','zoom-ember','center','fit','exit']
function hudText(t,x,y,sz=8,c=white){
 g.save();g.font=sz+'px '+font(10);g.textAlign='center';g.textBaseline='middle'
 g.fillStyle=metal.k
 for(let i=-1;i<=1;i++)for(let j=-1;j<=1;j++)if(i||j)g.fillText(t,x+i,y+j)
 g.fillStyle=c;g.fillText(t,x,y);g.restore()
}
function treeHints(){
 img('hint-shade',4,212)
 img('mouse-left',11,216,9,12);hudText('查看技能',39,222)
 img('mouse-right',62,216,9,12);hudText('/',75,222,7,ash)
 img('key-space',80,216);label('空格',91,222,white,8)
 hudText(dragging()?'松开停止':'按住拖动',121,222,8,dragging()?sun:white)
 hit('guide',4,212,140,40,null)
 img('mouse-wheel',11,232,14,12);hudText('缩放',37,238)
 img('key-f',54,232);label('F',60,238,white,8)
 hudText('/',71,238,7,ash)
 img('key-shift',76,232);label('SHIFT',89,238,white,8)
 hudText('退出',113,238)
 hit('quit',52,230,73,16,()=>state.closed=true,'默认 F 或 Shift 退出')
}
function mapTools(t){
 img('hint-shade',393,221,81,40)
 hit('nav-shade',393,221,81,40,null)
 const miniTool=(id,x,y,fn,tip)=>{
  const a=sprites.get(id)
  img(id,x-a.width/2,y-a.height/2-(hover===id?1:0))
  hit(id,x-7,y-7,14,14,fn,tip)
 }
 miniTool('exit',462,15,()=>state.closed=true,'关闭')
 miniTool('minus',406,233,()=>zoomAt(t,t.zoom/1.25),'缩小')
 img('zoom-track',413,230)
 img('zoom-ember',410+40*(t.zoom-.28)/(2.4-.28),228)
 hit('zoom',413,226,40,14,()=>travelTo(t,t.x,t.y,.28+clamp((cursor[0]-413)/40,0,1)*2.12))
 miniTool('plus',460,233,()=>zoomAt(t,t.zoom*1.25),'放大')
 miniTool('center',406,249,()=>homeTree(t),'回到营火')
 miniTool('fit',423,249,()=>fitTree(t),'查看全树')
 hudText(t.zoom.toFixed(2)+'×',454,249,8,hover==='scale'?sun:white)
 hit('scale',438,242,32,14,()=>zoomAt(t,1),'原始大小')
}
function drawTree(){
 const t=state.tree
 if(t.flight){
   const {start,from,to}=t.flight
   const u=clamp((tick-start)/290,0,1),progress=1-(1-u)**3
   ;[t.x,t.y,t.zoom]=from.map((a,i)=>a+(to[i]-a)*progress)
   if(u<1)render();else t.flight=null
 }
 backdrop(t)
 const trace=new Set()
 for(let n=t.selected;n;n=skillById.get(n.parent))trace.add(n)
 // Dim the background as a single surface so no rails show through tiles.
 const nearby=n=>!t.selected||trace.has(n)||n.parent===t.selected.id
 const layer=(front)=>{
   for(const learned of [false,true])for(const n of skills){
     if(n.path&&nearby(n)===front&&t.learned.has(n.id)===learned)
       connect(t,n.path,learned,trace.has(n))
   }
   for(const n of skills)if(nearby(n)===front)
     skillNode(t,n,trace.has(n)&&!t.learned.has(n.id))
 }
 if(t.selected){
   layer(false)
   fx(.56,()=>box(0,0,480,270,'#161720'))
 }
 layer(true)
 pulse(t,tick)
 img('skill-tree',9,8);hudText('技能树',43,16,10)
 img('skill-point',65,9,14,14);hudText('技能点',94,16,8,'#e1e4f0')
 hudText(String(t.points),115,16,10,sun)
 hit('title',9,8,115,16,null)
 if(!t.selected)mini(t)
 treeHints()
 mapTools(t)
 if(t.selected)describe(t,t.selected)
}
