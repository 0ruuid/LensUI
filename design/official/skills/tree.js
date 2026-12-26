// Demo data for the browser only. Coordinates are authored once, in world space.
// id, prerequisite, x, y, icon, name, effect, skill points, initially learned.
const skills=[
 ['camp',null,0,0,'fire','营火','从这里出发，选择你的生存路线。',0,true],
 ['mine','camp',-84,0,'pick','采矿','使用镐挖掘石头时，速度提高 10%。',1,true],
 ['combat','camp',84,0,'iron-blade','战斗','近战攻击伤害提高 1 点。',1,true],
 ['travel','camp',0,-69,'compass','探索','在主世界步行时，速度提高 5%。',1,true],
 ['wild','camp',0,69,'bread','生存','疾跑时的饥饿消耗降低 10%。',1,true],

 ['vein','mine',-143,-60,'gem','矿脉感知','开采钻石矿时，短暂标出附近相连的同类矿石。',1,true],
 ['smelt','mine',-164,0,'oven','自动熔炼','用镐开采铁矿或铜矿时，直接获得对应金属锭。',2],
 ['blast','mine',-134,48,'charge','爆破','使用 TNT 开采时，受到的爆炸伤害降低 25%。',1],
 ['extra','vein',-209,-60,'redstone','富矿','开采红石矿时，有 15% 的概率额外获得一份红石粉。',1],
 ['prospect','vein',-143,-164,'torch','地底之眼','在低光照洞穴里采矿时，获得短暂夜视。',2],
 ['cut','extra',-279,-60,'gem','精工切割','每开采 20 个钻石矿，额外获得 1 颗钻石。',2],
 ['lantern','prospect',-220,-164,'flame','矿灯','在副手持有火把时延长夜视时间。',1],
 ['rescue','lantern',-300,-164,'scroll','安全撤离','在地下生命值过低时，指示最近一次放下火把的位置。',2],
 ['temper','smelt',-261,0,'hammer','淬火','挖矿时，新熔出的金属锭有概率修复手中工具。',1],
 ['smith','temper',-340,0,'pick','锻造大师','用铁砧修复工具时，少消耗 1 级经验，最低 1 级。',2],
 ['spark','blast',-208,48,'flame','引信','点燃 TNT 时，在即将爆炸的范围边缘显示提示。',1],
 ['powder','spark',-282,48,'redstone','火药回收','合成 TNT 时有概率返还 1 份火药。',1],
 ['fortify','blast',-134,155,'steel1','抗冲击','爆炸造成的击退减少 25%。',2],
 ['bunker','fortify',-220,155,'oak-guard','避难所','受到爆炸伤害后，获得短暂抗性提升。',2],

 ['archer','combat',142,-60,'bow','弓术','弓拉满时，箭矢伤害提高 10%。',1],
 ['guard','combat',159,0,'oak-guard','格挡','用盾牌成功格挡时，减少 20% 的盾牌耐久消耗。',1,true],
 ['chop','combat',134,48,'axe','破甲','用斧攻击穿戴盔甲的怪物时，额外造成 2 点伤害。',1],
 ['wind','archer',208,-60,'arrow','顺风','箭矢飞行速度提高 15%。',1],
 ['flame','archer',142,-164,'flame','火矢','满蓄力射击时，有概率点燃目标。',2],
 ['marksman','wind',279,-60,'bow','神射手','命中 30 格外的怪物时，额外造成 3 点伤害。',2],
 ['burn','flame',220,-164,'redstone','余烬','燃烧中的怪物受到的箭矢伤害提高 10%。',2],
 ['volley','burn',300,-164,'bow','齐射','潜行满蓄力时向两侧各射出一支弱化的箭。',3],
 ['steel','guard',261,0,'steel1','坚韧','盾牌被斧禁用后，获得 2 秒抗性提升。',2],
 ['wall','steel',340,0,'steel0','壁垒','生命值低于一半时，额外获得 2 点护甲值。',2],
 ['heavy','chop',208,48,'hammer','重击','重锤击中怪物时，对周围目标造成少量伤害。',2],
 ['shock','heavy',282,48,'redstone','震荡','重击的影响半径增加 1 格。',1],
 ['duel','chop',134,155,'iron-blade','决斗','周围只有一个敌人时，近战伤害提高 10%。',1],
 ['victory','duel',220,155,'apple','乘胜','击败怪物时恢复 1 点生命值。',2],

 ['route','travel',-68,-86,'map','测绘','进入新群系时获得 5 点经验。',1],
 ['trail','travel',0,-168,'torch','寻路','在背包中保留最近一次死亡的坐标记录。',1],
 ['fall','travel',68,-86,'feather','轻盈','受到的摔落伤害降低 15%。',1,true],
 ['cartography','route',-68,-164,'compass','制图','探索未填满的地图时，探索半径增加 2 格。',1],
 ['relic','cartography',-68,-233,'chest','探宝','首次开启遗迹宝箱时，额外获得少量经验。',2],
 ['return','trail',0,-219,'orb','归途','使用末影珍珠时，受到的伤害减少 2 点。',2],
 ['pathfinder','return',0,-288,'compass','领航员','手持指南针时，提高附近队友的步行速度。',2],
 ['leap','fall',68,-164,'steel3','高跃','蓄力跳跃时可以跳上两格高的平台。',1],
 ['glide','leap',68,-233,'feather','滑翔','鞘翅滑翔时耐久消耗降低 15%。',2],

 ['farm','wild',-68,86,'wheat','耕作','收获成熟小麦时，有概率获得额外小麦。',1,true],
 ['food','wild',0,168,'apple','饱腹','吃下苹果时，额外恢复 2 点饥饿值。',1],
 ['fish','wild',68,86,'fish','垂钓','钓鱼等待时间缩短 10%。',1],
 ['sow','farm',-68,164,'leaf','补种','收获成熟作物后，自动消耗背包中的种子补种。',2],
 ['harvest','sow',-68,233,'carrot','丰收','收获胡萝卜和马铃薯时，产量偶尔翻倍。',2],
 ['cook','food',0,219,'fire','烹饪','在营火上烹饪食物时，所需时间缩短 25%。',1],
 ['brewer','cook',0,288,'potion','酿造','饮用增益药水时，持续时间延长 10%。',2],
 ['dive','fish',68,164,'potion','潜水','水下氧气消耗降低 20%。',1],
 ['ocean','dive',68,233,'orb','深潜','在水下挖掘时，挖掘速度提高 20%。',2],
 ['alloy','cut',-365,-60,'ingot','锻材回收','在熔炉中回收铁制工具时，多获得一枚铁粒。',1],
 ['cart','alloy',-446,-60,'chest','矿车装载','破坏运输矿车时，将掉落物优先放入背包。',1],
 ['enchant','smith',-420,0,'edge-book','耐用工具','使用镐时，耐久消耗降低 10%。',2],
 ['bridge','powder',-366,48,'charge','定向爆破','蹲下点燃炸药时，爆破半径缩小一格。',1],
 ['fuse','bridge',-446,48,'torch','长引信','手动点燃的炸药延迟 2 秒爆炸。',1],
 ['quiver','marksman',366,-60,'chest','回收箭矢','射杀怪物后，有概率收回一支普通箭。',1],
 ['head','quiver',446,-60,'arrow','穿透','满弦射出的普通箭能够穿过一个目标。',2],
 ['counter','wall',420,0,'oak-guard','盾击','格挡成功后的首次攻击，击退距离增加一格。',2],
 ['weight','shock',366,48,'hammer','落锤','从高处落下时，重锤攻击伤害提高 10%。',2],
 ['impact','weight',446,48,'flame','烈焰冲击','重击可点燃半径两格内的怪物。',2]
].map(([id,parent,x,y,icon,name,effect,cost,known])=>({
 id,parent,x,y,icon:sprites.has('skill-'+icon)?'skill-'+icon:icon,name,effect,cost,known:!!known
}))
const skillById=new Map(skills.map(n=>[n.id,n]))
if(skillById.size!==skills.length)throw Error('Duplicate skill id')
for(const n of skills){
 if(!sprites.has(n.icon))throw Error(n.icon)
 const parent=skillById.get(n.parent)
 if(n.parent&&!parent?.branch)throw Error('Prerequisites must precede '+n.id)
 n.major=!parent||parent.id==='camp'
 n.size=!parent?42:n.major?34:28
 n.branch=!parent?n:n.major?n:parent.branch
 // The line follows the grid, with short diagonal steps at each bend.
 if(!parent)continue
 const {x,y}=n,dx=x-parent.x,dy=y-parent.y
 n.path=[[parent.x,parent.y]]
 if(dx&&dy){
   const u=Math.sign(dx),v=Math.sign(dy)
   if(Math.abs(dy)>=16&&Math.abs(dx)>40&&parent.x!==0){
     n.path.push([parent.x+22*u,parent.y],[parent.x+30*u,parent.y+8*v],
       [parent.x+30*u,y-8*v],[parent.x+38*u,y])
   }else n.path.push([x-u*Math.abs(dy),parent.y])
 }
 n.path.push([x,y])
}
const bounds=skills.reduce((b,n)=>[Math.min(b[0],n.x-28),Math.min(b[1],n.y-30),
 Math.max(b[2],n.x+28),Math.max(b[3],n.y+36)], [0,0,0,0])
function newTree(){
 return {x:0,y:0,zoom:1,selected:null,points:4,
   learned:new Set(skills.filter(n=>n.known).map(n=>n.id)),flight:null,pulse:null}
}
const clamp=(x,lo,hi)=>Math.max(lo,Math.min(hi,x))
function worldAt(tree,x,y){return [tree.x+(x-240)/tree.zoom,tree.y+(y-135)/tree.zoom]}
function project(tree,x,y){return [240+(x-tree.x)*tree.zoom,135+(y-tree.y)*tree.zoom]}
function zoomAt(tree,scale,x=240,y=135){
 const [a,b]=worldAt(tree,x,y)
 tree.zoom=clamp(scale,.28,2.4)
 tree.x=a-(x-240)/tree.zoom;tree.y=b-(y-135)/tree.zoom
 tree.flight=null
 render()
}
function travelTo(tree,x,y,zoom=tree.zoom){
 if(reduced){Object.assign(tree,{x,y,zoom,flight:null})}
 else tree.flight={start:performance.now(),from:[tree.x,tree.y,tree.zoom],to:[x,y,zoom]}
 render()
}
function fitTree(tree){
 tree.selected=null
 const [x,y,X,Y]=bounds
 travelTo(tree,(x+X)/2,(y+Y)/2,Math.min(396/(X-x),230/(Y-y)))
}
function homeTree(tree){tree.selected=null;travelTo(tree,0,0,1)}
function focusSkill(tree,n){
 tree.selected=n
 const z=Math.max(tree.zoom,1.25)
 travelTo(tree,n.x+74/z,n.y,z)
}
function skillAction(tree,n){
 if(tree.learned.has(n.id)){
   if(!n.parent)return {text:'起始技能'}
   if(skills.some(s=>s.parent===n.id&&tree.learned.has(s.id)))return {text:'已有后续技能'}
   return {text:'退还 '+n.cost+' 点',run(){
     tree.learned.delete(n.id);tree.points+=n.cost;tree.pulse=null
   }}
 }
 if(!tree.learned.has(n.parent)){
   return {text:'定位前置技能',run:()=>focusSkill(tree,skillById.get(n.parent))}
 }
 if(tree.points<n.cost)return {text:'技能点不足'}
 return {text:'学习  ·  '+n.cost+' 点',run(){
   tree.learned.add(n.id);tree.points-=n.cost
   tree.pulse={at:performance.now(),node:n}
 }}
}
