// Optional authoring tool; runtime HTML has no dependencies.
const {chromium}=require('playwright-core')
const fs=require('node:fs'),path=require('node:path'),{pathToFileURL}=require('node:url')
const {execFileSync}=require('node:child_process')
const assert=require('node:assert/strict')
const out=path.resolve(__dirname,'../../build/official-design')
const names=['skills','arcade','profile']
const aseprite=process.env.ASEPRITE||'/Applications/Aseprite.app/Contents/MacOS/aseprite'
async function artFiles(page){
 const all=await page.evaluate(()=>Array.from(sprites,([name,c])=>{
   const {width:w,height:h}=c,p=c.getContext('2d').getImageData(0,0,w,h).data
   const runs=new Map()
   function rgba(i){return [...p.slice(i,i+4)].map(l=>l.toString(16).padStart(2,'0')).join('')}
   for(let y=0;y<h;y++)for(let x=0;x<w;){
     let i=(y*w+x)*4,col=rgba(i),a=x++
     while(x<w&&rgba((y*w+x)*4)===col)x++
     if(p[i+3])runs.set(col,(runs.get(col)||'')+'M'+a+' '+y+'h'+(x-a)+'v1H'+a+'Z')
   }
   const paths=Array.from(runs,([fill,d])=>'<path fill="#'+fill+'" d="'+d+'"/>').join('\n')
   return {name,w,h,png:c.toDataURL().split(',')[1],svg:'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 '+w+' '+h+'" shape-rendering="crispEdges">\n'+paths+'\n</svg>'}
 }))
 const groups={
   augments:/^(survival-|edge-book|iron-legs|oak-guard|iron-blade|pick|carrot|feather|hammer)/,
   profile:/^(profile-|steel|explorer|oak-guard|iron-blade)/,
   skills:/^(skill-|edge-book|iron-blade|pick|oak-guard|steel[013]|feather|hammer|carrot)/
 }
 for(const [group,filter] of Object.entries(groups)){
   const list=all.filter(({name})=>filter.test(name)).sort((a,b)=>b.h-a.h)
   const dir=path.join(out,group),w=group==='augments'?328:238
   fs.mkdirSync(dir,{recursive:true})
   let x=4,y=4,dy=0,parts=[]
   for(const p of list){
     if(x+p.w>w-4){x=4;y+=dy+4;dy=0}
     fs.writeFileSync(path.join(dir,p.name+'.png'),Buffer.from(p.png,'base64'))
     fs.writeFileSync(path.join(dir,p.name+'.svg'),p.svg)
     parts.push({name:p.name,x,y,w:p.w,h:p.h})
     x+=p.w+4;dy=Math.max(p.h,dy)
   }
   fs.writeFileSync(path.join(dir,'sprites.json'),JSON.stringify({w,h:y+dy+4,parts},null,2))
   execFileSync(aseprite,['-b','--script-param','dir='+dir,'--script',path.join(__dirname,'atlas.lua')],{stdio:'inherit'})
   console.log(group,parts.length,'editable sprites')
 }
}
;(async()=>{
 fs.mkdirSync(out,{recursive:true})
 const browser=await chromium.launch({headless:true,...(process.env.CHROME?{executablePath:process.env.CHROME}:{})})
 try{
  const page=await browser.newPage({viewport:{width:1550,height:1020},reducedMotion:'reduce'})
  const problems=[]
  page.on('pageerror',e=>{console.error(e);problems.push(String(e))})
  // The review still is only included when explicitly provided, and is never exported as art.
  const still=process.env.REVIEW_STILL?'data:image/jpeg;base64,'+fs.readFileSync(process.env.REVIEW_STILL).toString('base64'):''
  const html=fs.readFileSync(path.join(__dirname,'index.html'),'utf8')
    .replace('<main>',()=>'<script>window.reviewStill='+JSON.stringify(still)+'</script><main>')
    .replace(/<script src="([^"]+)"><\/script>/g,(_,file)=>'<script>'+fs.readFileSync(path.join(__dirname,file),'utf8')+'</script>')
  fs.writeFileSync(path.join(out,'review.html'),html)
  const profileFile=path.join(out,'profile.html')
  fs.writeFileSync(profileFile,html.replace('<html lang=', '<html data-initial="profile" lang='))
  await page.goto(pathToFileURL(path.join(out,'review.html')).href)
  if(still)await page.evaluate(()=>battle.decode())
  await page.evaluate(()=>document.fonts.ready)
  const snap=async name=>{await page.waitForTimeout(105);await page.locator('canvas').screenshot({path:path.join(out,name+'.png')})}
  async function click(k){
    const pt=await page.evaluate(k=>{const z=zones.find(z=>z.k===k);return z&&[z.x+z.w/2,z.y+z.h/2]},k)
    assert.ok(pt,'missing '+k)
    await page.locator('canvas').click({position:{x:pt[0]*3,y:pt[1]*3}})
    await page.mouse.move(1,1)
    await page.waitForTimeout(52)
  }
  const verify=async fn=>assert.ok(await page.evaluate(fn),fn.toString())
  for(let i=0;i<names.length;i++){
    await page.locator('nav button').nth(i).click()
    await snap(names[i])
    if(names[i]==='skills'){
      await verify(()=>skills.every(n=>!n.parent||skillById.has(n.parent)) && skills.length===skillById.size)
      const canvas=page.locator('canvas'),b=await canvas.boundingBox()
      const move=(x,y,steps=1)=>page.mouse.move(b.x+x*b.width/480,b.y+y*b.height/270,{steps})
      const pause=()=>page.waitForTimeout(85)
      // Drag from a node: no accidental selection. Leave the world by several screens.
      await move(240,135);await page.mouse.down();await move(360,145,8)
      await page.mouse.up();await pause()
      await verify(()=>!state.tree.selected&&Math.abs(state.tree.x+120)<1)
      await page.evaluate(()=>{state.tree.x=-1e6;state.tree.y=1e6;render()})
      await pause();await click('center')
      await verify(()=>state.tree.x===0&&state.tree.y===0)
      await move(306,130);await page.mouse.wheel(0,-130);await pause()
      await verify(()=>state.tree.zoom>1&&Math.abs(worldAt(state.tree,306,130)[0]-66)<.1)
      await click('scale');await click('center')
      await click('node:smelt');await snap('skills-detail')
      await click('learn')
      await verify(()=>state.tree.points===2&&state.tree.learned.has('smelt'))
      await click('learn')
      await verify(()=>state.tree.points===4&&!state.tree.learned.has('smelt'))
      await click('fit');await snap('skills-overview')
      await verify(()=>state.tree.zoom<.5&&!state.tree.selected)
      await click('node:wind');await verify(()=>state.tree.selected.id==='wind')
      await click('learn');await verify(()=>state.tree.selected.id==='archer')
      await click('learn');await click('node:wind');await click('learn')
      await verify(()=>state.tree.points===2&&state.tree.learned.has('wind'))
      await click('node:archer')
      await verify(()=>!zones.find(z=>z.k==='learn').fn)
      await page.keyboard.press('Escape');await pause()
      await verify(()=>!state.tree.selected)
      await move(365,239);await page.mouse.down();await move(382,235,6);await page.mouse.up()
      await pause();await verify(()=>state.tree.x>100)
      await page.keyboard.press('Home');await pause()
      await verify(()=>state.tree.zoom===1&&state.tree.x===0)
      console.log('Tree: pan, recenter, zoom anchor, minimap, dependencies, costs and refunds passed')
    }else if(names[i]==='arcade'){
      await page.locator('canvas').hover({position:{x:720,y:415}})
      await snap('survival-hover')
      await verify(()=>hover==='offer1')
      await page.mouse.move(1,1)
      await page.keyboard.press('r');await snap('survival-redraw')
      await verify(()=>state.rerolls===1)
      await page.keyboard.press('2');await verify(()=>state.hold&&state.pick===1)
      await page.keyboard.press('Space');await page.waitForTimeout(50)
      await click('roll');await click('roll')
      await verify(()=>state.rerolls===2&&!zones.some(z=>z.k==='roll'))
      await click('skip');await verify(()=>state.pick===-1)
      await page.keyboard.press('Space');await page.waitForTimeout(50)
      await click('offer0');await verify(()=>state.hold&&state.pick===0)
    }else{
      if(still){
        await page.evaluate(()=>{battle.removeAttribute('src');render()})
        await snap('profile-plain')
        await page.evaluate(async data=>{battle.src=data;await battle.decode();render()},still)
        await page.waitForTimeout(80)
      }
      await verify(()=>zones.filter(z=>z.fn).map(z=>z.k).join()==='exit')
      await verify(()=>zones.filter(z=>!z.fn&&z.tip).length===6)
      const slot=await page.evaluate(()=>zones.find(z=>z.k==='slot4'))
      await page.locator('canvas').hover({position:{x:(slot.x+slot.w/2)*3,y:(slot.y+slot.h/2)*3}})
      await snap('profile-tooltip')
      await verify(()=>hover==='slot4')
      await click('slot4')
      await verify(()=>!state.closed)
      await click('exit');await verify(()=>state.closed)
    }
  }
  await page.emulateMedia({reducedMotion:'no-preference'})
  await page.reload()
  await page.locator('nav button').nth(1).click()
  await page.waitForTimeout(500)
  await page.keyboard.press('3')
  await page.waitForTimeout(500)
  await verify(()=>state.pick===2&&state.hold&&zones.length===0)
  await page.keyboard.press('Space')
  await page.waitForTimeout(500)
  await verify(()=>!state.hold&&zones.some(z=>z.k==='offer0'))
  await page.goto(pathToFileURL(profileFile).href)
  await page.waitForTimeout(650)
  await verify(()=>view==='profile' && zones.filter(z=>z.tip).length===6)
  await verify(()=>worn.every((it,i)=>zones.find(z=>z.k==='slot'+i)?.tip.includes(it.left+' / '+it.max)))
  await page.evaluate(()=>{traveler.name='BoundedPlayer_16';traveler.gear[0]=null;render()})
  await page.waitForTimeout(100)
  await verify(()=>!zones.some(z=>z.k==='slot0')&&zones.filter(z=>z.tip).length===5)
  assert.deepEqual(problems,[])
  console.log('Interaction checks passed')
  if(!process.env.NO_ART)await artFiles(page)
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
