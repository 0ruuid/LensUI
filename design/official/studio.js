// Offline review controller. No player or server writes.
const views=[
 ['skills','技能树','按住右键或空格拖动 · 滚轮缩放 · 点击技能查看详情 · F 退出'],
 ['arcade','天赋三选一','点击选牌。网页预览可用 1–3、R 重抽、X 跳过，按空格重看。'],
 ['profile','角色档案','只读档案，移到装备上查看物品提示。']
]
let hover='',zones=[],lifts={},view='',entry=0,state={},tick=0,raf=0,cursor=[-1,-1]
const reduced=matchMedia('(prefers-reduced-motion: reduce)').matches
const nav=document.querySelector('nav')
function hit(k,x,y,w,h,fn,tip=''){zones.push({k,x,y,w,h,fn,tip})}
const point=()=>zones.slice().reverse().find(a=>cursor[0]>=a.x&&cursor[0]<a.x+a.w&&cursor[1]>=a.y&&cursor[1]<a.y+a.h)
function lift(k){
 const target=hover===k?1:0,start=lifts[k]||0
 const h=reduced||Math.abs(start-target)<.01?target:start+(target-start)*.28
 lifts[k]=h;if(h!==target)render()
 return h
}
function enter(delay,span){
 let t=Math.max(0,Math.min(1,(tick-entry-delay)/span))
 if(!reduced&&t<1)render()
 return reduced?1:1-(1-t)**3
}
function render(){if(!raf)raf=requestAnimationFrame(paint)}
function paint(now){
 tick=now;raf=0;zones=[];g=screenCanvas.getContext('2d')
 const tree=view==='skills'
 g.setTransform(1,0,0,1,0,0);g.imageSmoothingEnabled=false
 box(0,0,screenCanvas.width,screenCanvas.height,'#19191d')
 if(tree||state.closed)g.scale(2,2)
 if(state.closed){
   ore(188,121,104,26,'#d6d4d4',hover==='restart');label('重新打开',240,133,black)
   hit('restart',188,121,104,26,reset)
 }else if(view==='arcade')drawSurvival()
 else if(view==='profile')drawProfile()
 else drawTree()
 if(view==='profile'&&!state.closed)g.scale(2,2)
 const p=point(),key=dragging()?'':p?.k||''
 if(hover!==key){hover=key;render()}
 if(p?.tip&&!dragging()){
   g.font='10px '+font(10)
   const lines=p.tip.split('|'),w=Math.max(...lines.map(t=>Math.ceil(g.measureText(t).width)),56)+12,h=lines.length*13+6
   const x=Math.min(477-w,cursor[0]+7),y=cursor[1]+6+h>268?cursor[1]-h-12:cursor[1]+6
   cut(x,y,w,h,'#100716',1);edge(x+1,y+1,w-2,h-2,'#402483')
   lines.forEach((t,i)=>{
     const col=i===0?'#ffffff':/^[0-9+]/.test(t)?'#5555ff':t.startsWith('耐久度')?'#ffffff':'#aaaaaa'
     label(t,x+6,y+9+13*i,col,10,'left','#0d0816')
   })
 }
 screenCanvas.style.cursor=dragging()?'grabbing':p?.fn?'pointer':tree&&!p?'grab':'default'
}
function reset(){
 cancelGesture()
 state={rerolls:0,tree:newTree()};lifts={};hover='';cursor=[-1,-1];entry=performance.now();render()
}
function change(route){
 const index=views.findIndex(a=>a[0]===route)
 if(index<0)return change('skills')
 view=route
 screenCanvas.width=960;screenCanvas.height=540
 screenCanvas.style.touchAction=view==='skills'?'none':'manipulation'
 Array.from(nav.children).forEach((el,j)=>el.setAttribute('aria-pressed',index===j))
 document.querySelector('#name').textContent=views[index][1]
 document.querySelector('#help').textContent=views[index][2]
 screenCanvas.setAttribute('aria-label',views[index][1]+'。'+views[index][2])
 reset()
}
views.forEach(([route,title])=>{const b=document.createElement('button');b.textContent=title;b.onclick=()=>{location.hash=route};nav.appendChild(b)})
document.querySelector('#reset').onclick=reset
const route=()=>change(location.hash.slice(1)||document.documentElement.dataset.initial||'skills')
window.onhashchange=route
battle.onload=render
if(window.reviewStill)battle.src=window.reviewStill
document.fonts.ready.then(render)
function choose(i){state.pick=i;state.hold=true;entry=performance.now();render()}

// Logical positions are independent of backing-store size and browser zoom.
const pointers=new Map()
let gesture=null
const dragging=()=>gesture?.moved&&gesture.kind!=='button'
function local(e){
 const b=screenCanvas.getBoundingClientRect()
 return [(e.clientX-b.left)*480/b.width,(e.clientY-b.top)*270/b.height]
}
function pinch(){
 const [[x,y],[u,w]]=pointers.values()
 return [(x+u)/2,(y+w)/2,Math.max(1,Math.hypot(x-u,y-w))]
}
function cancelGesture(){pointers.clear();gesture=null}
function mapPan(x,y){
 const t=state.tree
 ;[t.x,t.y]=mapWorld(x,y);t.flight=null
}
function pointerStart(e){
 if(e.button!==0&&!(view==='skills'&&(e.button===1||e.button===2)))return
 cursor=local(e)
 const p=point(),t=state.tree
 if(pointers.size>=2||pointers.size&&view!=='skills')return
 pointers.set(e.pointerId,cursor)
 screenCanvas.setPointerCapture(e.pointerId)
 if(pointers.size===2){
   const [x,y,d]=pinch()
   gesture={kind:'pinch',d,z:t.zoom,anchor:worldAt(t,x,y),moved:true}
   t.flight=null
 }else{
   const [x,y]=cursor
   const kind=view!=='skills'||state.closed?'button':p?.k==='minimap'?'map':!p||p.k.startsWith('node:')?'pan':'button'
   gesture={kind,x,y,cx:t.x,cy:t.y,key:p?.k,moved:false}
   if(kind!=='button')t.flight=null
   if(kind==='map')mapPan(x,y)
 }
 render()
}
function pointerMove(e){
 cursor=local(e);render()
 if(gesture?.keyboard){
   state.tree.x=gesture.cx-(cursor[0]-gesture.x)/state.tree.zoom
   state.tree.y=gesture.cy-(cursor[1]-gesture.y)/state.tree.zoom
   return
 }
 if(!pointers.has(e.pointerId))return
 pointers.set(e.pointerId,cursor)
 const s=gesture,t=state.tree,[x,y]=cursor
 if(s.kind==='pinch'){
   const [cx,cy,d]=pinch()
   t.zoom=clamp(s.z*d/s.d,.28,2.4)
   t.x=s.anchor[0]-(cx-240)/t.zoom;t.y=s.anchor[1]-(cy-135)/t.zoom
   return
 }
 if(s.kind==='map'){s.moved=true;mapPan(x,y);return}
 const dx=x-s.x,dy=y-s.y
 if(Math.hypot(dx,dy)>2)s.moved=true
 if(s.kind==='pan'&&s.moved){
   t.x=s.cx-dx/t.zoom;t.y=s.cy-dy/t.zoom
 }
}
function pointerEnd(e){
 if(!pointers.has(e.pointerId))return
 if(e.type==='pointerup')pointerMove(e)
 pointers.delete(e.pointerId)
 if(screenCanvas.hasPointerCapture(e.pointerId))screenCanvas.releasePointerCapture(e.pointerId)
 const t=state.tree
 if(pointers.size){
   const [[x,y]]=pointers.values()
   gesture={kind:'pan',x,y,cx:t.x,cy:t.y,moved:true}
   return
 }
 const p=point(),s=gesture
 gesture=null
 if(e.type==='pointerup'&&e.button===0&&!s.moved&&s.key===p?.k){
   if(p)p.fn?.()
   else if(view==='skills')t.selected=null
 }
 if(e.pointerType==='touch')cursor=[-1,-1]
 render()
}
screenCanvas.oncontextmenu=e=>{if(view==='skills')e.preventDefault()}
screenCanvas.onpointerdown=pointerStart
screenCanvas.onpointermove=pointerMove
screenCanvas.onpointerup=screenCanvas.onpointercancel=screenCanvas.onlostpointercapture=pointerEnd
screenCanvas.onpointerleave=()=>{if(!pointers.size){cursor=[-1,-1];render()}}
screenCanvas.ondblclick=e=>{if(view==='skills'&&!point()&&!state.closed)homeTree(state.tree)}
screenCanvas.addEventListener('wheel',e=>{
 if(view!=='skills'||state.closed)return
 e.preventDefault()
 if(gesture)return
 cursor=local(e)
 const p=point()
 if(p&&!p.k.startsWith('node:'))return
 const factor=e.deltaMode===1?16:e.deltaMode===2?270:1
 zoomAt(state.tree,state.tree.zoom*Math.exp(-e.deltaY*factor*.0022),...cursor)
},{passive:false})
window.onblur=()=>{cancelGesture();cursor=[-1,-1];render()}
window.addEventListener('keyup',e=>{
 if(e.code==='Space'&&gesture?.keyboard){cancelGesture();render()}
})
window.addEventListener('keydown',e=>{
 if(e.ctrlKey||e.altKey||e.metaKey||gesture)return
 if(view==='skills'&&!state.closed){
   const t=state.tree
   const dir={ArrowLeft:[-1,0],ArrowRight:[1,0],ArrowUp:[0,-1],ArrowDown:[0,1]}[e.code]
   if(e.code==='Space'){
    if(cursor[0]<0)return
    gesture={kind:'pan',keyboard:true,x:cursor[0],y:cursor[1],cx:t.x,cy:t.y,moved:true}
    t.flight=null
   }else if(e.code==='KeyF')state.closed=true
   else if(dir){t.flight=null;t.x+=dir[0]*28/t.zoom;t.y+=dir[1]*28/t.zoom}
   else if(e.code==='Home')homeTree(t)
   else if(e.code==='Digit0')fitTree(t)
   else if(e.code==='Escape')t.selected=null
   else if(e.code==='Equal'||e.code==='Minus')zoomAt(t,t.zoom*(e.code==='Equal'?1.25:.8))
   else return
   e.preventDefault();render();return
 }
 if(view!=='arcade'||e.repeat)return
 if(e.code==='Space'){e.preventDefault();reset();return}
 const key={Digit1:'offer0',Digit2:'offer1',Digit3:'offer2',KeyR:'roll',KeyX:'skip'}[e.code]
 if(!key||state.hold)return
 e.preventDefault()
 zones.find(z=>z.k===key)?.fn?.()
})
route()
