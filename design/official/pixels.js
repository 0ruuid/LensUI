// Original pixel artwork. Logical pixels only, including offscreen sprite sheets.
'use strict'
const screenCanvas=document.querySelector('canvas')
let g=screenCanvas.getContext('2d'), seed=1841
const black='#100f19', white='#fffcf1', gold='#ffce5b'
const sprites=new Map()
const rand=n=>{seed=(Math.imul(seed,1664525)+1013904223)>>>0;return Math.floor(seed/4294967296*n)}
const color=(hex,delta)=>'#'+[1,3,5].map(i=>Math.max(0,Math.min(255,parseInt(hex.slice(i,i+2),16)+delta)).toString(16).padStart(2,'0')).join('')
function box(x,y,w,h,c){g.fillStyle=c;g.fillRect(Math.round(x),Math.round(y),Math.round(w),Math.round(h))}
const dot=(x,y,c)=>box(x,y,1,1,c)
function edge(x,y,w,h,c,t=1){box(x,y,w,t,c);box(x,y+h-t,w,t,c);box(x,y,t,h,c);box(x+w-t,y,t,h,c)}
function cut(x,y,w,h,c,k=2){
 box(x,y+k,w,h-k*2,c)
 for(let i=0;i<k;i++){let q=k-i;box(x+q,y+i,w-q*2,1,c);box(x+q,y+h-i-1,w-q*2,1,c)}
}
function line(x,y,X,Y,c,w=1){
 const n=Math.max(Math.abs(X-x),Math.abs(Y-y),1)
 for(let j=0;j<=n;j++)box(x+(X-x)*j/n,y+(Y-y)*j/n,w,w,c)
}
function poly(a,c){
 const ys=a.map(p=>p[1])
 for(let y=Math.min(...ys);y<=Math.max(...ys);y++){
   const xx=[]; for(let i=0;i<a.length;i++){
     let [x1,y1]=a[i],[x2,y2]=a[(i+1)%a.length]
     if((y1<=y&&y2>y)||(y1>y&&y2<=y))xx.push(Math.round(x1+(x2-x1)*(y-y1)/(y2-y1)))
   }
   xx.sort((x,y)=>x-y);for(let i=0;i<xx.length;i+=2)box(xx[i],y,xx[i+1]-xx[i]+1,1,c)
 }
 for(let i=0;i<a.length;i++)line(...a[i],...a[(i+1)%a.length],c)
}
function disc(x,y,r,c){for(let i=-r;i<=r;i++){let s=Math.round(Math.sqrt(r*r-i*i));box(x-s,y+i,1+s*2,1,c)}}
function diamond(x,y,r,c){for(let i=-r;i<=r;i++){let s=r-Math.abs(i);box(x-s,y+i,1+s*2,1,c)}}
function gleam(x,y,c=white,r=2){line(x-r,y,x+r,y,c);line(x,y-r,x,y+r,c);if(r>=3)diamond(x,y,2,c)}
function ring(x,y,r,c){for(let a=0;a<6.29;a+=.35/r)dot(x+r*Math.sin(a),y+r*Math.cos(a),c)}
function art(key,w,h,draw){
 const old=g,prevSeed=seed;const a=document.createElement('canvas');a.width=w;a.height=h;g=a.getContext('2d');g.imageSmoothingEnabled=false
 draw();g=old;seed=prevSeed;sprites.set(key,a);return a
}
function img(key,x,y,w,h){const a=typeof key==='string'?sprites.get(key):key;g.imageSmoothingEnabled=false;g.drawImage(a,Math.round(x),Math.round(y),w||a.width,h||w||a.height)}
function fx(alpha,fn){g.save();g.globalAlpha*=Math.max(0,Math.min(alpha,1));fn();g.restore()}
function mirror(x,fn){g.save();g.translate(x*2,0);g.scale(-1,1);fn();g.restore()}
function center(x,y,s,fn){g.save();g.translate(x,y);g.scale(s,s);g.translate(-x,-y);fn();g.restore()}
function sprite(key,n,fn,border=black){
 const a=art(key,n,n,fn)
 art(key,n,n,()=>{
   const mask=a.getContext('2d').getImageData(0,0,n,n).data
   for(let y=0;y<n;y++)for(let x=0;x<n;x++)if(mask[(x+y*n)*4+3])box(x-1,y-1,3,3,border)
   img(a,0,0)
 })
}
function matrix(x,y,rows,pal){
 rows.forEach((s,j)=>[...s].forEach((k,i)=>{if(pal[k])dot(x+i,y+j,pal[k])}))
}
function font(s){return '"Fusion Pixel '+s+'px M zh_hans","BoutiqueBitmap9x9 1.93","PingFang SC",monospace'}
function label(t,x,y,c=white,s=10,align='center',shadow=null,bold=false){
 g.font=s+'px '+font(s);g.textAlign=align;g.textBaseline='middle'
 const paint=(cl,dy)=>{g.fillStyle=cl;g.fillText(t,Math.round(x),Math.round(y)+dy);if(bold)g.fillText(t,Math.round(x)+1,Math.round(y)+dy)}
 if(shadow)paint(shadow,1);paint(c,0)
}
const glyph={
'0':'01110/11011/11011/11011/11011/11011/01110','1':'00110/01110/00110/00110/00110/00110/11111','2':'11110/00011/00011/01110/11000/11000/11111','3':'11110/00011/00011/01110/00011/00011/11110','4':'11011/11011/11011/11111/00011/00011/00011','5':'11111/11000/11000/11110/00011/00011/11110','6':'01111/11000/11000/11110/11011/11011/01110','7':'11111/00011/00110/00110/01100/01100/01100','8':'01110/11011/11011/01110/11011/11011/01110','9':'01110/11011/11011/01111/00011/00011/11110',
'A':'01110/11011/11011/11111/11011/11011/11011','L':'1100/1100/1100/1100/1100/1100/1111','E':'11111/11000/11000/11110/11000/11000/11111','V':'110011/110011/110011/110011/110011/011110/001100','U':'11011/11011/11011/11011/11011/11011/01110','P':'11110/11011/11011/11110/11000/11000/11000','!':'11/11/11/11/11/00/11',' ':'00/00/00/00/00/00/00','+':'00000/00100/00100/11111/00100/00100/00000','%':'10001/10010/00010/00100/01000/01001/10001'
}
function block(t,x,y,s,c,shade,space=1){
 const letters=[...t].map(k=>glyph[k].split('/'))
 let left=Math.round(x-(letters.reduce((sum,a)=>sum+a[0].length+space,0)-space)*s/2)
 const draw=(dx,dy,col)=>{let l=left;letters.forEach(a=>{a.forEach((r,j)=>[...r].forEach((v,i)=>{if(+v)box(l+i*s+dx,y+j*s+dy,s,s,typeof col==='string'?col:col[j])}));l+=s*(a[0].length+space)})}
 if(shade){for(let i=-1;i<=1;i++)for(let j=-1;j<=s+1;j++)draw(i,j,black);draw(0,s,shade)}
 draw(0,0,c)
}
const icon=(k,x,y,size)=>img(k,x-Math.floor(size/2),y-Math.floor(size/2),size)
function ore(x,y,w,h,face='#c9cad0',active=false){
 box(x,y+2,w,h,black);box(x,y,w,h,black);box(x+1,y+1,w-2,h-2,color(face,-68))
 box(x+1,y+1,w-2,h-5,face);box(x+1,y+1,w-2,1,color(face,52));box(x+1,y+2,1,h-6,color(face,25));box(x+w-2,y+1,1,h-5,color(face,-22))
 if(active)edge(x,y,w,h,white)
}
function arrow(x,y,d,c){
 for(let i=-3;i<=3;i++)box(x+((3-Math.abs(i))*d)-1,y+i,2,1,c)
}
function cross(x,y,c){for(let i=-4;i<=3;i++){box(x+i,y+i,2,2,c);box(x+i,y-1-i,2,2,c)}}
