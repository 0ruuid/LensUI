// Authoring only. The plugin consumes independent, checked-in JSON + PNG packages.
// Run with Playwright Core (CHROME may point at a specific headless Chromium).
const {chromium}=require('playwright-core')
const fs=require('node:fs'),path=require('node:path'),{pathToFileURL}=require('node:url')
const out=path.resolve(__dirname,'../../official')
async function build(){
 const browser=await chromium.launch({headless:true,...(process.env.CHROME?{executablePath:process.env.CHROME}:{})})
 try{
  const page=await browser.newPage({reducedMotion:'reduce'})
  await page.goto(pathToFileURL(path.resolve(__dirname,'index.html')).href)
  const result=await page.evaluate(()=>{
   const images={augments:{},skills:{},profile:{}}
   function save(pack,id,c=sprites.get(id)){
    images[pack][id]=c.toDataURL().split(',')[1]
    return pack+':'+id
   }
   function draw(pack,id,w,h,fn){return save(pack,id,art('export-'+pack+'-'+id,w,h,fn))}
   const a=(...args)=>draw('augments',...args)
   const s=(...args)=>draw('skills',...args)
   a('number',38,38,()=>cap(0,0,38,38,''))
   a('counter',34,25,()=>{cut(0,0,34,25,'#10111c');box(2,2,30,20,'#292d40')})
   for(const [id,w] of [['roll',136],['skip',104]]){
    a(id,w,56,()=>metalButton(0,0,w,'',id,true))
   }
   a('spent',136,56,()=>metalButton(0,0,136,'','roll',false))
   for(const [i,r] of ['普通','稀有'].entries())a('card'+i,CW,CH+4,()=>{
    img('survival-'+i+'-0',0,0)
    fx(.17,()=>{
     const glyphs=i?['.wwww.','wwwwww','wwwwww','wwwwww','.wwww.','..ww..']:['..w..','.www.','wwwww','..w..','..w..','..w..']
     for(const [x,y] of [[19,47],[115,32],[22,86],[120,79],[74,131],[37,156],[121,158],[14,117]]){
      g.save();g.translate(x,y);g.scale(2,2);matrix(0,0,glyphs,{w:'#fbfeff'});g.restore()
     }
    })
    for(const x of [5,CW-43])cut(x,4,38,17,cardColors[r][5],2)
   })
   const offers=sets.map(group=>group.map((idx,i)=>{
    const {sprite,name,rarity,lv,info,rows}=survivalPicks[idx]
    const fields={id:sprite,name,rarity,lv,info:info[0]||'',picture:save('augments',sprite),
     card:'augments:card'+Number(rarity==='稀有'),number:i+1}
    rows.slice().reverse().forEach(([name,before,after],j)=>Object.assign(fields,{
     ['stat'+j]:name,['before'+j]:before,['after'+j]:after}))
    return fields
   }))
   for (const name of sprites.keys())if(name.startsWith('profile-'))save('profile',name)
   draw('profile','close',36,38,()=>{
    cut(0,0,36,38,'#0b0e18',3);cut(2,2,32,34,'#66718a',2)
    cut(2,2,32,29,'#c7d3e6',2);box(4,2,28,2,white)
    center(18,16,2,()=>cross(18,16,'#1a2232'))
   })
   for(const [id,w,count] of [['gauge',120,10],['xp',222,20]]){
    draw('profile',id,w,10,()=>{
     edge(0,0,w,10,'#111422',2)
     fx(.34,()=>box(2,2,w-4,2,white))
     for(let i=1;i<count;i++)box(1+(w-3)*i/count,1,1,8,'#111422')
    })
   }
   s('slate',960,540,()=>{
    for(let y=0;y<540;y+=192)for(let x=0;x<960;x+=192)img(stone,x,y)
    for(let y=14;y<540;y+=32)for(let x=0;x<960;x+=32){
     box(x-1,y,3,1,'#30313c');box(x,y-1,1,3,'#30313c');dot(x,y,'#434552')
    }
   })
   for(const k of hudKeys)save('skills',k)
   const links=[],nodes=[]
   // Render paths once per shape, not once per skill. The original authoring
   // geometry and palette are shared with the review page.
   for (const n of skills) {
    const p=skillById.get(n.parent)
    if(p){
     const dx=n.x-p.x,dy=n.y-p.y
     const w=Math.abs(dx)+8,h=Math.abs(dy)+10
     const shape=!dx?'v':!dy?'h':dx+'x'+dy
     const edge={id:'to-'+n.id,passive:true,to:n.id,x:(n.x+p.x)/2,y:(n.y+p.y)/2,w,h}
     for(const lit of [false,true]){
      const key='path-'+shape+'-'+Number(lit)
      const path=!dx?[[4,0],[4,32]]:!dy?[[0,5],[32,5]]:n.path.map(([x,y])=>[x-edge.x+w/2,y-edge.y+h/2])
      edge[lit?'lit':'dim']=s(key,!dy?32:w,!dx?32:h,()=>connect({x:240,y:135,zoom:1},path,lit,false))
     }
     links.push({...edge,src:n.known?edge.lit:edge.dim})
    }
    const node={id:n.id,x:n.x,y:n.y,w:n.size+4,h:n.size+4,parent:n.parent||'',
     cost:n.cost,known:n.known,branch:n.branch.name,name:n.name,effect:n.effect,icon:save('skills',n.icon)}
    for(const k of ['learned','available','locked']){
     if(!p&&k!=='learned')continue
     const key='tile-'+n.icon+'-'+n.size+'-'+k
     node[k]=s(key,node.w*2,node.h*2,()=>{
      g.scale(2,2);g.translate(node.w/2,node.h/2)
      const learned=new Set(k==='learned'?[n.id]:k==='available'?[n.parent]:[])
      // Prevent the design-only caption and click handler from leaking into the bitmap.
      skillNode({x:n.x+240,y:n.y+135,zoom:1,learned,selected:{id:'-'}},n,false)
     })
    }
    node.src=n.known?node.learned:p.known?node.available:node.locked
    node.tint=n.known?'#ffd059':p.known?'#e7e8ed':'#a0a1ad'
    nodes.push(node)
   }
   s('overview',148,100,()=>{
    cut(0,0,148,100,'#10111be0',6);cut(2,2,144,96,'#252633aa',4)
    const xy=n=>[74+n.x*148/948,50+n.y*100/636]
    for(const n of skills)if(n.parent)line(...xy(skillById.get(n.parent)),...xy(n),'#717380')
    for(const n of skills)if(n.major){const [x,y]=xy(n);box(x-2,y-2,5,5,sun)}
   })
   s('drawer',131,179,()=>{stonePanel(0,0,131,177,'#393a44');box(2,2,127,24,'#4c4e59');box(9,70,113,1,'#252631')})
   return {images,offers,graph:[...links,...nodes]}
  })
  for(const [id,assets] of Object.entries(result.images)){
   const dir=path.join(out,id)
   for(const name of ['assets','screens'])fs.mkdirSync(path.join(dir,name),{recursive:true})
   for(const [key,png] of Object.entries(assets))fs.writeFileSync(path.join(dir,'assets',key+'.png'),Buffer.from(png,'base64'))
   const write=(file,obj)=>fs.writeFileSync(path.join(dir,file),JSON.stringify(obj,null,2)+'\n')
   write('manifest.json',{format:'lensui/pack-v1',id,version:id==='skills'?'1.2.0':'1.1.0',minLensUI:'0.15.1'})
   write('screens/main.json',require('./screens.cjs')[id](result))
   console.log(id,Object.keys(assets).length,'assets')
  }
 } finally {await browser.close()}
}
build().catch(e=>{console.error(e);process.exitCode=1})
