// Coordinates in tiles. North is +y. Regions use inclusive rectangles [x,y,width,height].
const W=384, H=288;
const INK="#0c1a25", IVORY="#f0f3e9", GOLD="#ffd187", BLUE="#86dbef", MINT="#8bdec5", RED="#ff997e";
const sites=[
 ["入口","登陆台",176,52,50,32,IVORY,"全队共用的物资台、初代核心和 2×2 徽标。沿露出水面的屋顶向北，先到旧站找断开的送热线。"],
 ["01 02 04 07","旧热力站",176,134,60,44,GOLD,"同一台 3×3 浓缩机供三面。西边接汽，东边熔融，北侧缺一格。切换到旧站详图看实际落位。"],
 ["03A","辐照台",124,161,36,28,GOLD,"先用蒸汽照巨浪合金墙。北侧矿层承担后续批量供给，给爆破钻头留电源。"],
 ["03B","嬗变室",228,161,36,28,GOLD,"投入浓缩钍和铅，銰送回旧站东侧熔炉，钛从侧面排走。"],
 ["05","地幔井",124,204,38,30,GOLD,"地热裂隙沿井场外缘分布。练习钻机落在普通平地，计量不受地热加成干扰。"],
 ["06","淬相炉",176,204,44,32,GOLD,"西侧接矿渣，东侧接多诺莉安。排空混合产物，带万象合金沿中轴返回旧站。"],
 ["A","热能工程",54,144,56,38,MINT,"西侧地热坡。外沿演示地热制汽，内侧提供稳定水电，把无穷换热与释热独立成回路。"],
 ["B","纠缠物流",238,87,54,36,MINT,"靠近核心但拥有独立的练习货源。先做核心补仓，再做节点直送。东侧是备用核心与收放练习位。"],
 ["C","材料防御",284,163,48,36,MINT,"样墙、共振与雷达演示。从南侧支路去物流台和隔离岛，不穿过试射区。"],
 ["D","试射岬",278,236,44,28,MINT,"只向东设置一组可切换的演示靶，距离 52 格。经纬和巡弋实弹另场处理。"],
 ["E","机库船坞",60,88,64,48,MINT,"北侧布置六种改装入口。西南厂房朝南，作业区连接 24 格净宽海槽。"],
 ["F","隔离岛",324,72,76,56,RED,"观察廊连两座独立舱。主动启动，超时自动复位。水域只负责辨识边界，效果必须限定对象。"],
 ["＋","自由建造",66,223,72,48,"#d4eab3","净空 72×48 格，沿边供水电，中央不铺设施。可划成两块 34×48，中间留 4 格。"]
];
function inside(x,y,r){ return x>=r[0]&&y>=r[1]&&x<r[0]+r[2]&&y<r[1]+r[3]; }
function bounds(s){return [s[2]-s[4]/2,s[3]-s[5]/2,s[4],s[5]]}
const mainWalk=[
 [[176,52],[176,134]],[[176,134],[151,134],[124,161]],[[176,134],[201,134],[228,161]],
 [[124,161],[124,204],[176,204]],[[176,134],[176,204]]
];
const sideWalk=[
 [[54,144],[90,144],[100,134],[151,134]],[[54,144],[54,198]],[[54,144],[54,113],[72,95]],
 [[201,134],[238,97],[238,87]],
 [[228,161],[228,135],[238,125],[238,87]],[[228,161],[282,161],[284,163]],
 [[284,163],[284,203],[278,209],[278,236]],[[176,204],[219,204],[251,236],[278,236]],
 [[238,87],[243,92],[344,92]],[[302,92],[302,72]],[[344,92],[344,72]]
];
const returnLines=[
 ["#e9f8ff",[[173,133],[144,133],[132,145],[118,145],[118,204]]],
 ["#ff9857",[[124,204],[142,204],[147,209],[171,209],[176,204]]],
 ["#80df77",[[178,133],[192,133],[197,138],[197,188],[181,204],[176,204]]]
];
const quay=[44,75,10,10], dock=[39,55,20,20], lane=[37,0,24,75], field=[30,199,72,48];
const cages=[[294,56,24,24],[330,56,24,24]];
const testLane=[278,236,378], target=[330,236], marker=[181,55,2,2];
const oldStation=[
 ["01","浓缩机",175,133,3,"#df91a7"],["02","换热器",173,133,2,"#8fc7d4"],
 ["04","熔炉",178,133,2,"#90c673"],["07","补一格",176,136,1,"#ffc76b"],
 ["07","远端换热器",176,137,2,"#91c5d2"]
];
// Smooth value noise and a hand-shaped coastline keep the same sketch on every reload.
function hash(x,y,n=0){
 let h=Math.imul(x+417,372761393)^Math.imul(y+613,668265263)^Math.imul(n+12,374761389);
 h=Math.imul(h^(h>>>13),1274126177);return ((h^(h>>>16))>>>0)/4294967296;
}
const mix=(a,b,t)=>a+(b-a)*t;
function noise(x,y,s,n=0){
 const u=Math.floor(x/s),v=Math.floor(y/s);
 let a=x/s-u,b=y/s-v; a*=a*(3-2*a);b*=b*(3-2*b);
 return mix(mix(hash(u,v,n),hash(u+1,v,n),a),mix(hash(u,v+1,n),hash(u+1,v+1,n),a),b)*2-1;
}
function oval(x,y,cx,cy,rx,ry){return (1-Math.hypot((x-cx)/rx,(y-cy)/ry))*Math.min(rx,ry)}
function rectDist(x,y,a,b,w,h){
 const u=Math.abs(x-a-w/2)-w/2,v=Math.abs(y-b-h/2)-h/2;
 return Math.hypot(Math.max(0,u),Math.max(0,v))+Math.min(0,Math.max(u,v));
}
function segment(x,y,p,q){
 const dx=q[0]-p[0],dy=q[1]-p[1],t=Math.max(0,Math.min(1,((x-p[0])*dx+(y-p[1])*dy)/(dx*dx+dy*dy)));
 return Math.hypot(x-p[0]-dx*t,y-p[1]-dy*t);
}
function nearLines(x,y,lines){
 let d=999;
 for(const line of lines)for(let i=1;i<line.length;i++)d=Math.min(d,segment(x,y,line[i-1],line[i]));
 return d;
}
const pipes=returnLines.map(l=>l[1]);
const roads=mainWalk.concat(sideWalk), footprints=sites.map(bounds);
const reefs=[[16,58,12,7],[84,37,14,8],[93,29,9,5],[133,57,9,5],[201,29,16,10],[219,20,8,5],
 [367,142,10,19],[346,160,8,12],[338,174,6,7],[359,39,5,6],[277,29,9,10],[264,45,6,5],[20,265,16,7]];
function tile(x,y){
 const a=noise(x,y,18,1),b=noise(x,y,7,2),c=noise(x,y,3,3),r=hash(x,y,16);
 const jitter=a*8+b*4+c*1.7+(r-.5)*2;
 let land=Math.max(oval(x,y,162,180,160,97),oval(x,y,70,175,79,91),oval(x,y,254,209,87,68),
  oval(x,y,294,233,65,28),oval(x,y,304,161,33,36),oval(x,y,63,113,54,48),oval(x,y,82,83,27,24),
  oval(x,y,175,51,29,22),oval(x,y,238,102,38,51),oval(x,y,254,81,22,23),oval(x,y,163,61,13,13),oval(x,y,222,95,48,22),
  oval(x,y,120,130,85,28),oval(x,y,321,70,51,39),oval(x,y,340,80,34,28),oval(x,y,346,51,24,18),oval(x,y,313,57,27,31))+jitter;
 for(const island of reefs)land=Math.max(land,oval(x,y,...island)+jitter*.48);
 land=Math.min(land,-oval(x,y,134,64,31,49)+jitter*.35,-oval(x,y,354,193,42,17)+jitter*.48,
  -oval(x,y,197,285,43,42)+jitter*.5,-oval(x,y,6,191,23,13)+jitter*.4);
 // Cut a tidal strait under the single controlled crossing, and reserve a clear launch channel.
 land=Math.min(land,Math.max(Math.abs(y-116+a*4)-10,274-x));
 land=Math.min(land,Math.max(Math.abs(x-276+a*2)-6,y-113));
 land=Math.min(land,-oval(x,y,167,86,51,23)+jitter*.4);
 let room=999;
 for(const pad of footprints)room=Math.min(room,rectDist(x,y,...pad));
 land=Math.max(land,1.5-room+Math.max(-1,jitter*.55));
 const apron=rectDist(x,y,34,75,30,14);
 land=Math.max(land,2-apron);
 if(x>=34&&x<64&&y<75)land=Math.min(land,-3-(75-y)*.55);
 if(inside(x,y,lane))land=Math.min(-13,land);
 const clearance=Math.min(room,nearLines(x,y,roads)-3,nearLines(x,y,pipes)-2,rectDist(x,y,276,226,104,20));
 const relief=Math.max(oval(x,y,138,247,64,28),oval(x,y,235,235,28,22),oval(x,y,246,202,50,13),
  oval(x,y,86,181,42,14),oval(x,y,21,161,15,70),oval(x,y,93,118,18,28),
  oval(x,y,264,121,24,32),oval(x,y,319,193,20,29),oval(x,y,309,139,32,13),
  oval(x,y,349,56,20,11),oval(x,y,165,106,49,9),oval(x,y,205,176,12,19));
 const z=Math.min(land-4,clearance-2,relief+a*11+b*6+c*2);
 const moss=noise(x,y,11,3)+noise(x,y,4,6)*.48+noise(x,y,36,7)*.5;
 let col,kind;
 if(land<0){
   kind=land< -9?"深水":"浅滩";
   col=land< -24?"#102639":land< -17?"#133146":land< -11?"#153b50":land< -7?"#164b5e":land< -4?"#1d606e":land< -2?"#298082":land< -.75?"#519e95":"#94c2a4";
 }else if(z>0){
   kind="岩脊";col=z<1.2?"#364351":z<3?"#485664":z<5?"#63727b":z<6.5?"#7c8587":z<9?"#53616b":z<12?"#758088":"#929b9c";
 }else if(land<2.8){
   kind="潮线";col=land<1?"#d2ceac":land<2?"#b6b48f":"#9a9e80";
 }else{
   kind=clearance<1?"场地":"缓坡";col=moss>.75?"#437160":moss>.25?"#4f7762":moss>-.12?"#647e69":moss>-.55?"#727f70":"#687573";
   if(x<105&&y>115&&y<175&&clearance>2)col=moss>0?"#776957":"#71665e";
   if(moss>.4&&clearance>2&&land>5)kind="林地";
 }
 return {col,kind,r,land,clearance,z};
}
// A canvas has a North-up drawing space. Labels are in tile units.
const $=id=>document.getElementById(id);
const map=$("map"), detail=$("detail"), scale=4, left=44, topEdge=92, floor=topEdge+H*scale;
let c=map.getContext("2d");
const cell=Array.from({length:H},(_,y)=>Array.from({length:W},(_,x)=>tile(x,y)));
function box(x,y,w,h,col){c.fillStyle=col;c.fillRect(x,y,w,h)}
function path(a,fill,stroke,width=.4,dash=[]){
 c.beginPath();a.forEach(([x,y],i)=>i?c.lineTo(x,y):c.moveTo(x,y));
 if(fill){c.closePath(); c.fillStyle=fill; c.fill()}
 if(stroke){c.lineJoin="bevel";c.setLineDash(dash);c.strokeStyle=stroke;c.lineWidth=width;c.stroke();c.setLineDash([])}
}
function line(a,col,width,dash){path(a,null,col,width,dash)}
function cut(x,y,w,h,d,col,edge,width=.45){
 d=Math.min(w/2,h/2,d);
 path([[x+d,y],[x+w-d,y],[x+w,y+d],[x+w,y+h-d],[x+w-d,y+h],[x+d,y+h],[x,y+h-d],[x,y+d]],col,edge,width)
}
function ring(x,y,r,stroke,width=.4,fill=null,n=8){
 const a=Array.from({length:n},(_,i)=>[x+r*Math.cos(Math.PI*(2*i+1)/n),y+r*Math.sin(Math.PI*(2*i+1)/n)]);
 path(a,fill,stroke,width)
}
function text(t,x,y,size,col=IVORY,align="center",bold=600,halo=0,mono=false){
 c.save();c.translate(x,y);c.scale(1,-1);
 c.font=bold+" "+size+"px "+(mono?"Consolas, monospace":"\"Microsoft YaHei UI\",\"Microsoft YaHei\",sans-serif");
 c.textAlign=align;c.textBaseline="middle";
 if(halo){c.strokeStyle="#091825e8";c.lineWidth=halo;c.lineJoin="round";c.strokeText(t,0,0)}
 c.fillStyle=col;c.fillText(t,0,0);c.restore()
}
function arrow(x,y,angle,col,s=1){
 c.save();c.translate(x,y);c.rotate(angle);
 path([[1.7*s,0],[-1.25*s,s],[-.66*s,0],[-1.25*s,-s]],col,INK,.19*s);c.restore()
}
function terrain(){
 for(let y=H-1;y>=0;y--) for(let x=0;x<W;x++){
   const t=cell[y][x],r=t.r;
   box(x,y,1,1,t.col);
   if(t.land<0){
     if(r>.986) box(x,y,1.5+r,.26,t.land> -6?"#cae8cd77":"#91c3c838");
     if(r<.25)box(x,y,1,1,"#05202b10");
   }else{
     if(r<.24 || r>.69)box(x,y,1,1,r<.24?"#13263822":"#e4f4cb12");
     if(t.z>0&&y<H-1&&cell[y+1][x].z<.25)box(x,y+.4,1,.6,"#d5d7bf88");
     if(t.z>0&&y&&cell[y-1][x].z<=0)box(x,y-1,1,1.5,"#10222b80")
   }
 }
 for(let y=H-3;y>1;y--)for(let x=2;x<W-2;x++){
   const t=cell[y][x],r=hash(x,y,3);
   if(t.kind==="林地"&&t.z<0&&t.clearance>3&&r>.76){
     const w=t.r+.65;
     ring(x+.4,y-.2,w+.28,null,0,"#132f37a1");
     ring(x,y+.45,w,null,0,r>.87?"#265548":"#335a4c");
     ring(x-.2,y+.77,w*.81,null,0,r>.94?"#8baf6e":r>.85?"#578b5d":"#3d7d5c");
     box(x-.5,y+.8,.65,.54,"#bad1906b")
   }
   if(t.z>1&&r>.90)line([[x-1,y-1],[x,y],[x+.8,y]],"#bcc8be86",.29)
 }
}
function marks(){
 // Mineral rim, geothermal cracks, half-submerged roof tiles and a small breakwater.
 for(const [x,y,ink] of [[31,173,"#dc804a"],[26,132,"#e98f4d"],[90,159,"#daa062"],[105,187,"#df8b4e"],[129,180,"#e6c055"],[237,182,"#83d3cc"]]){
   for(let i=0;i<56;i++){
     const a=hash(i,x)*6.28,r=hash(i,y)*7;
     const xx=Math.floor(x+r*Math.cos(a)),yy=Math.floor(y+r*.7*Math.sin(a));
     if(cell[yy][xx].land<=0)continue;
     box(xx,yy,1,1,i%3?ink+"bc":"#4c4938");if(i%3)box(xx,yy+.68,.9,.25,"#fff6b090")
   }
 }
 for(const [x,y] of [[130,70],[144,76],[201,37],[200,91],[105,100]]){
   cut(x,y,11,6,1.5,"#36555d9c","#81b9ad9a",.48);
   for(let i=1;i<11;i+=2)box(x+i,y+.55,.35,5,"#93baad77");
   box(x+.6,y+2,10,.6,"#afdbce6e");box(x+3,y+4,2,1.5,"#c0cfb5aa")
 }
}
function paved(points,w){
 line(points,"#142630a3",w+1.4);line(points,"#adb4a9",w+.45);
 line(points,"#53616a",w);line(points,"#78817d",w-.78);
 line(points,"#39495677",w-.9,[.24,2.1]);line(points,"#c1c4aa88",.23,[1.2,1.8])
}
function slab(x,y,w,h,accent){
 cut(x+.72,y-1.2,w,h,3,"#14263493");
 cut(x,y,w,h,3,"#3e4d56","#202e38",.55);
 cut(x+1,y+1,w-2,h-2,2,"#788285","#adbbb370",.3);
 for(let i=3;i<w-2;i+=3)box(x+i,y+1,.22,h-2,"#18263042");
 for(let j=3;j<h-2;j+=3)box(x+1,y+j,w-2,.22,"#18263042");
 box(x+3,y+h-1,w-6,.6,accent)
}
function unit(x,y,w,h,accent){
 const a=x-w/2,b=y-h/2;
 cut(a+.6,b-1,w,h,1,"#12242ecc");cut(a,b,w,h,1.35,"#414f5e","#263544",.38);
 cut(a+.56,b+1,w-1.12,h-1.5,.86,"#859296","#bdc7bb",.3);
 box(a+1,b+h-1.7,w-2,.65,accent);
 box(a+1.1,b+1.45,w-2.2,h*.3,"#4b5a63");
 for(let i=1.4;i<w-1;i+=1.45)box(a+i,b+1.6,.42,h*.25,"#283945");
}
function pad(x,y,w,h,col){
 const d=Math.min(5,w/5,h/5);
 cut(x-w/2,y-h/2,w,h,d,col+"15",col,.33);
 for(let a of [-1,1])for(let b of [-1,1]){
   c.save();c.translate(x+a*w/2,y+b*h/2);c.scale(-a,-b);
   line([[0,d+2],[0,d],[d,0],[d+2,0]],col,.88);c.restore()
 }
}
function drawSites(){
 // The free plot stays clear. Its subdivisions are only painted lines.
 box(...field,"#647668");
 for(let x=30;x<102;x+=4)for(let y=199;y<247;y+=4)box(x,y,4,4,hash(x,y)>.55?"#9bb29433":"#afbe9525");
 line([[66,199],[66,247]],"#d4eab39a",.36,[1,1.3]);
 for(let i=0;i<4;i++){
   const x=39+i*18;
   for(let j=0;j<3;j++){let y=206+16*j;box(x-1,y,2,.2,"#cce7bbab");box(x,y-1,.2,2,"#cce7bbab")}
 }
 // Old heat station, annular inspection walk and the three heat contacts.
 ring(176,134,19.6,INK,.95,"#434e59");
 ring(176,134,18.2,"#b7bdb5",.65,"#616d73");
 for(let i=0;i<8;i++){
   c.save();c.translate(176,134);c.rotate(i*Math.PI/4);unit(14,0,6,7,i%2?GOLD:"#dce2d7");c.restore()
 }
 ring(176,134,10.5,"#2b3943",1.4,"#9e9380");ring(176,134,8.1,"#f3cc82",.7,"#36424f");
 ring(176,134,6,"#9fa992",.55,"#535959");
 for(let [tag,n,x,y,s,color] of oldStation){box(x,y,s,s,color);box(x+.28,y+.28,s-.56,s-.56,tag==="07"&&s===1?INK:"#3c4850")}
 // Landfall and logo
 slab(160,43,32,19,IVORY);unit(166,52,8,10,BLUE);unit(187,48,6,6,GOLD);
 ring(176,52,5.3,IVORY,.45,"#354856");ring(176,52,3.7,GOLD,.6,"#88958d");
 box(...marker,"#f9adbc");box(181,55,1,1,BLUE);box(182,56,1,1,BLUE);
 for(let i of [167,184])paved([[i,44],[i,34]],2.6);
 // Workshops
 for(let [x,y,w,h,col] of [[124,161,26,16,"#eac34f"],[228,161,26,16,"#8abcd1"],[124,204,26,19,"#d69053"],[176,204,33,20,"#ff9952"],[54,144,35,23,IVORY],[238,87,39,23,"#bfa3ff"],[284,163,35,22,BLUE]]){
   slab(x-w/2,y-h/2,w,h,col);
   unit(x-w*.24,y,w*.35,h*.66,col);unit(x+w*.21,y+h*.16,w*.37,h*.34,col);
   for(let i=0;i<3;i++)ring(x+w*.095+i*w*.121,y-h*.2,w*.06,"#263849",.44,i%2?col:"#b6c3c5")
 }
 ring(118,204,5.8,"#b6804d",.6,INK);ring(118,204,3.2,"#ffba63",.8,"#693b32");
 for(let x of [168,173,178,183])box(x,202,2,5,"#fb9d4d");
 for(let i=0;i<4;i++)unit(32+i*4,140,3,4,IVORY);
 // Shipyard with open south lane
 slab(38,75,51,24,MINT);
 for(let x of [35,63]){paved([[x,77],[x,44]],3.3);unit(x,52,3.5,4,MINT)}
 unit(49,80,10,10,BLUE);unit(76,87,17,12,MINT);unit(59,94,10,6,IVORY);
 box(...dock,"#76dbe620");line([[39,75],[39,55],[59,55],[59,75]],BLUE,.44,[2,1]);
 for(let x of [37,61])line([[x,54],[x,12]],"#7ad7ea88",.35,[2,2]);
 // Range
 slab(262,228,30,16,MINT); unit(269,236,8,9,IVORY);ring(278,236,4,INK,.65,"#bfc6b8");
 box(278,235.15,6,1.7,"#31414e");box(280,235.6,5,.65,GOLD);
 for(let y of [227,245])line([[291,y],[378,y]],"#efdaa68c",.45,[2,1.8]);
 for(let x of [300,314,330,346,362])for(let y of [227,245])box(x-1,y-.7,2,1.4,"#fdc776");
 for(let r of [5,3,1])ring(...target,r,RED,.75,null,16);
 // Independent cells on the quarantine island
 for(let [x,y,w,h] of cages){
   cut(x,y,w,h,6,"#374552","#dbb594",.6);cut(x+1.6,y+1.6,w-3.2,h-3.2,5,"#8c9791","#28333c",.85);
   ring(x+12,y+12,8.9,"#55626a",1,"#d0d0b9");ring(x+12,y+12,6,"#3a5458",.58,"#89999a");
   ring(x+12,y+12,3,"#455560",.45,x<300?"#8bc56b":"#e5b463");
   line([[x+7,y+22],[x+17,y+22]],RED,.7,[1,1])
 }
 unit(323,92,16,5,RED);
}
const labels=[];
function label(x,y,code,name,col){
 const index=sites.findIndex(s=>s[0].replace(/^0/,"")===code.replace(/^0/,""));
 const k=code.length>1?11:8, w=6+name.length*5.4+k;
 labels.push({index,area:[x-w/2,y-4.4,w,8.8]});
 cut(x-w/2,y-4.4,w,8.8,1.1,"#0b1924f7",col,.26);
 cut(x-w/2+.8,y-3.6,k,7.2,.72,col);
 text(code,x-w/2+.8+k/2,y-.1,code=="入口"?4:4.6,INK,"center",800);
 text(name,x+k/2+.32,y-.04,5.05,IVORY)
}
function grid(){
 for(let j=0;j<H;j+=32)line([[0,j],[W,j]],"#e6f5f131",.26,[1,1]);
 for(let i=0;i<W;i+=32)line([[i,0],[i,H]],"#e6f5f131",.26,[1,1]);
}
function frame(){
 box(-11,288,406,23,INK);box(-11,-26,406,26,INK);
 box(-11,0,11,288,INK);box(384,0,11,288,INK);
 text("退潮以后",0,299.5,9,IVORY,"left",750);
 text("教程间章   /   海岸研究区总平面",45,299,5.6,BLUE,"left");
 text("384 × 288 格     ·     北向上     /     方案 01",384,299,5.3,IVORY,"right");
 for(let x=0;x<W;x+=32){text(x,x,-3.6,3.6,"#a0b6bb","center",500,0,true);box(x,0,.27,1.3,IVORY);box(x,286.7,.27,1.3,IVORY)}
 for(let y=0;y<H;y+=32){text(y,-5,y,3.5,"#a0b6bb","center",500,0,true);box(0,y,1.3,.27,IVORY);box(382.7,y,1.3,.27,IVORY)}
 for(let [x,t,col] of [[0,"主线工位",GOLD],[44,"选修区",MINT],[83,"自选危险实验",RED],[142,"公共通路","#adbbb6"],[188,"蒸汽","#e9f8ff"],[219,"矿渣","#ff9857"],[250,"多诺莉安","#80df77"]]){
    line([[x,-14],[x+8,-14]],col,1.25);
    text(t,x+11,-14,4.6,IVORY,"left",500)
 }
 for(let i=0;i<4;i++)box(332+i*8,-15,8,1.4,i%2?IVORY:BLUE);
 text("32 格",384,-14,4.6,IVORY,"right");
}
function zones(){
 for(let s of sites)pad(s[2],s[3],s[4],s[5],s[6]);
 for(let [x,y,id,n,col] of [[176,34,"入口","南堤登陆",IVORY],[124,174,"3A","辐照",GOLD],[228,174,"3B","嬗变",GOLD],
   [124,217,"05","地幔井",GOLD],[176,218,"06","淬相冶金",GOLD],[54,161,"A","热能工程",MINT],
   [238,103,"B","纠缠物流",MINT],[284,179,"C","材料防御",MINT],[278,249,"D","武器试射",MINT],
   [60,106,"E","机库船坞",MINT],[324,105,"F","隔离实验岛",RED],[66,227,"＋","自由建造","#d4eab3"]]){
     label(x,y,id,n,col)
 }
 text("72 × 48 格净空",66,216,4.6,IVORY,"center",600,1.45);
 labels.push({index:1,area:[147,104,58,16]});
 cut(147,104,58,16,1.6,"#0c1b26f5",GOLD,.36);
 text("旧热力站",176,115,6.2,IVORY);
 text("01   02   04   07",176,108.5,4.3,GOLD,"center",700,0,true);
 line([[176,120],[176,126]],GOLD,.45);
 text("核心收放",249,72,3.8,IVORY,"center",600,1.6);
 text("下水区",49,65,4.3,BLUE,"center",650,1.4);
 text("24 格出海槽",49,22,4.6,BLUE,"center",650,1.45);
 text("半淹屋顶",126,63,4.5,"#b2d6d1","center",500,1.45);
 text("同化",306,51,4.6,IVORY,"center",650,1.6);text("辐射",342,51,4.6,IVORY,"center",650,1.6);
 text("观察廊",323,86,4,IVORY,"center",550,1.2);
 text("靶距 52 格",327,252,4.6,IVORY,"center",600,1.5);
 text("朝外海",363,242,4,IVORY,"center",600,1.45);
 text("多诺矿层",101,184,4.15,"#ffde8f","center",650,1.65);
 line([[112,184],[116,180],[125,180]],"#ecd07a",.3);
 text("退   潮   湾",223,32,6,"#8bd8df","center",500,1.6);
 text("玄  武  岩  脊",155,259,5.2,"#dfdcca","center",600,1.5);
 if($("lines").checked){arrow(197,172,Math.PI/2,"#80df77",1.35);arrow(145,207,Math.PI/4,"#ff9857",1.25);arrow(125,145,Math.PI,"#e9f8ff",1.3)}
 text("向北",176,92,4.1,IVORY,"center",600,1.6);
 arrow(176,98,Math.PI/2,GOLD,1.5);arrow(49,12,-Math.PI/2,BLUE,1.7);
 line([[285,236],[324,236]],RED,.64,[2,1.5]);line([[336,236],[374,236]],RED,.62,[2,1.6]);arrow(375,236,0,RED,1.5);
 ring(366,267,8,"#b1c6bf8c",.35,null,32);text("N",366,279,4.5);
 path([[366,275],[362,261],[366,264]],IVORY);
 path([[366,275],[370,261],[366,264]],BLUE);
}
function render(){
 labels.length=0;
 c=map.getContext("2d");c.setTransform(scale,0,0,-scale,left,floor);
 box(-11,-26,406,337,INK);c.drawImage(cache,0,0,W,H);
 if($("pads").checked){
    for(const p of sideWalk)paved(p,3.2);
    for(const p of mainWalk)paved(p,5);
    for(let y=68;y<112;y+=8)for(let x of [172,180])box(x-.6,y,1.2,2,"#9eaa9e");
    for(let [x,y,a] of [[139,146,135],[213,146,45],[124,186,90],[150,204,0],[176,183,-90],[176,161,-90],[176,77,90]]){
      arrow(x,y,a*Math.PI/180,GOLD,1.6)
    }
 }
 if($("lines").checked)for(const [color,pts] of returnLines){line(pts,INK,1.7);line(pts,color,.9)}
 if($("pads").checked)drawSites()
 if($("grid").checked)grid();
 if($("pads").checked)zones();
 frame()
}
const cache=document.createElement("canvas");
cache.width=W*scale;cache.height=H*scale;
c=cache.getContext("2d");c.scale(scale,scale);terrain();marks();

// Detail uses tile-accurate block footprints and existing project sprites.
const images={};
function drawDetail(){
 c=detail.getContext("2d"); c.setTransform(1,0,0,-1,0,1064);c.imageSmoothingEnabled=false;
 box(0,0,1624,1064,INK);
 text("旧热力站",48,1006,38,IVORY,"left",750);
 text("接触面与修复缺口   /   每格一个地块",261,1004,23,BLUE,"left");
 text("中心 (176, 134)     ·     北向上     /     方案 01",1570,1004,21,IVORY,"right");
 const k=58,X=x=>82+k*(x-169),Y=y=>108+k*(y-128);
 for(let i=169;i<=183;i++)for(let j=128;j<=141;j++){
   box(X(i),Y(j),k-1,k-1,(i+j)%2?"#203442":"#233845");
   if(j===128)text(i,X(i+.5),86,17,"#abc0ca","center",500,0,true);
   if(i===169)text(j,52,Y(j+.5),17,"#abc0ca","center",500,0,true)
 }
 const pipe=(p,color)=>{
    const a=p.map(([x,y])=>[X(x),Y(y)]);
    line(a,INK,15);line(a,color,6);
    const [[x1,y1],[x2,y2]]=a.slice(-2);
    arrow(x2,y2,Math.atan2(y2-y1,x2-x1),color,10)
 };
 const cap=(x,y,s,col)=>text(s,X(x),Y(y),21,col,"center",650,4);
 for(let [tag,n,x,y,s,col] of oldStation){
    box(X(x),Y(y),k*s-1,k*s-1,col);
    if(s===1){
      box(X(x)+3,Y(y)+3,k-7,k-7,"#463924");
      arrow(X(x+.5),Y(y+.5),Math.PI/2,GOLD,12);
      continue
    }
    const assets=tag==="01"?["emagnetic-concentrator-full"]:tag==="04"?["doralian-melter"]:["heat-exchanger-bottom","heat-exchanger-fans","heat-exchanger-top"];
    c.save();c.translate(X(x)+4,Y(y+s)-4);c.scale(1,-1);
    for(const a of assets)if(images[a])c.drawImage(images[a],0,0,k*s-9,k*s-9);
    c.restore();
    cut(X(x)+6,Y(y+s)-37,44,30,4,INK);
    text(tag,X(x)+28,Y(y+s)-21,21,col,"center",800,0,true)
 }
 // Contact strips span exactly two tiles on either side and one to the north.
 for(const x of [175,178])for(let j of [133,134])box(X(x)-4,Y(j)+2,8,k-4,GOLD);
 box(X(176)+2,Y(136)-4,k-4,8,GOLD);
 cap(174,135.43,"10 热",GOLD);cap(179,135.43,"10 热",GOLD);
 cap(176.5,134.5,"15 热",IVORY);
 line([[X(177.1),Y(136.5)],[X(178.3),Y(136.5)]],GOLD,2.3,[6,3]);
 text("07  缺口  ·  5 热",X(178.43),Y(136.5),21,GOLD,"left",700,3);
 pipe([[169.4,133.5],[172.7,133.5]],BLUE);
 pipe([[173,134.5],[170.5,134.5],[170.5,137.5]],IVORY);
 cap(170.5,138.1,"往 3A / 05",IVORY);cap(170.5,132.92,"进水",BLUE);
 pipe([[180,134.5],[182.5,134.5],[182.5,139.4]],"#8cdd79");
 cap(182.38,140.06,"往 06", "#8cdd79");
 pipe([[172.6,137.5],[175.7,137.5]],BLUE);cap(173.75,138.08,"独立供水",BLUE);
 pipe([[178,138.5],[180.85,138.5]],IVORY);cap(179.62,139.1,"排汽 0.25/t",IVORY);
 cap(176.96,140.78,"远端负载",IVORY);
 line([[X(177),Y(140.36)],[X(177),Y(139.1)]],IVORY,1.8,[6,5]);
 pipe([[175.5,130.1],[175.5,132.7]],BLUE);cap(175.5,129.55,"水",BLUE);
 pipe([[176.5,130.1],[176.5,132.7]],"#ffaec5");cap(176.5,129.55,"钍","#ffaec5");
 pipe([[177.5,133],[177.5,129.6]],"#ffaec5");cap(177.5,128.9,"浓缩钍","#ffaec5");
 pipe([[180.7,130],[179.5,130],[179.5,132.7]],"#8abcd1");cap(181.46,130,"銰","#8abcd1");
 pipe([[180.9,129],[178.5,129],[178.5,132.7]],"#eac34f");cap(181.97,129,"多诺晶","#eac34f");
 cap(171.5,130,"格线为占地", "#9ab2bf");cap(171.5,129.36,"箭头为接入方向", "#9ab2bf");
 text("15 × 14 格工作台     /     核心占地包围框 7 × 6 格     /     黄边标记接热面",82,35,20,"#a6c2c8","left",500);
 const x=1014;
 for(const [i,tag,n,color,items] of [
 [0,"01","中央 · 电磁离心浓缩机","#ffb6c1",["3 × 3，中心 (176, 134)。","南侧留给持续供钍、供水与出料。"]],
 [1,"02","西侧 · 余热回收",BLUE,["热交换器占 x 173–174，y 133–134。","贴两格取 10 热，产汽 0.5/t。"]],
 [2,"04","东侧 · 多诺莉安熔炉","#9bdb85",["熔炉占 x 178–179，y 133–134。","贴两格取 10 热，约为额定效率的 71%。"]],
 [3,"07","北侧 · 远端供热",GOLD,["空出 (176, 136)，传输机箭头向北。","负载占 x 176–177，y 137–138。","接反停汽，转正恢复到 0.25/t。"]]]){
   const y=891-i*172;box(x,y+32,553,1,"#58707b");
   cut(x,y-21,53,40,4,color);text(tag,x+26,y-1,24,INK,"center",780);
   text(n,x+70,y,27,IVORY,"left");
   items.forEach((t,j)=>text(t,x,y-49-j*36,22,"#bacece","left",500))
 }
 cut(x,106,553,92,9,"#1b3440");
 text("路标另放在工作台入口",x+18,171,21,BLUE,"left");
 text("给副官链接常驻设备，北侧缺口留给玩家。",x+18,132,21,IVORY,"left",500)
}
async function loadArt(){
 await Promise.all(["emagnetic-concentrator-full","doralian-melter","heat-exchanger-bottom","heat-exchanger-fans","heat-exchanger-top"].map(async name=>{
    const image=new Image();
    image.src="../../assets/sprites/"+name+".png";
    await image.decode();images[name]=image;
 }));
 drawDetail();detail.dataset.ready="yes"
}
loadArt();
detail.onpointermove=e=>{
 const rect=detail.getBoundingClientRect();
 const x=Math.floor(((e.clientX-rect.left)*1624/rect.width-82)/58)+169;
 const y=Math.floor((1064-(e.clientY-rect.top)*1064/rect.height-108)/58)+128;
 if(!inside(x,y,[169,128,15,14]))return;
 const hit=oldStation.find(([tag,n,a,b,k])=>inside(x,y,[a,b,k,k]));
 $("xy").textContent="("+x+", "+y+") "+(hit?hit[1]:"")
};
function tab(on){
 map.hidden=on;detail.hidden=!on;
 $("overview").setAttribute("aria-pressed",String(!on));$("station").setAttribute("aria-pressed",String(on));
 for(const id of ["pads","lines","grid"])$(id).parentElement.hidden=on;
 $("place").textContent=on?"旧站工作台":"全岛布局";
 $("info").textContent=on?sites[1][7]:"点击研究区查看坐标、尺寸与用途。关闭设施和管线可查看地貌。";
 $("xy").textContent=on?"15 × 14":"384 × 288"
}
$("overview").onclick=()=>tab(false);$("station").onclick=()=>tab(true);
for(const id of ["pads","lines","grid"])$(id).onchange=render;
function position(e){
 const rect=map.getBoundingClientRect();
 const x=Math.floor(((e.clientX-rect.left)*map.width/rect.width-left)/scale);
 const y=Math.floor((floor-(e.clientY-rect.top)*map.height/rect.height)/scale);
 if(x<0||y<0||x>=W||y>=H)return;
 $("xy").textContent="("+x+", "+y+")  "+cell[y][x].kind;
 if(e.type!=="click")return;
 const label=labels.find(l=>inside(x,y,l.area));
 let s=label?sites[label.index]:sites.find(s=>inside(x,y,bounds(s)));
 if(!s&&x>=270&&x<=378&&y>=225&&y<=250)s=sites[9];
 if(!s&&inside(x,y,lane))s=sites[10];
 $("place").textContent=s?s[1]+"   ("+s[2]+", "+s[3]+")   "+s[4]+" × "+s[5]:"("+x+", "+y+")";
 $("info").textContent=s?s[7]:cell[y][x].kind+" · 示意地貌，最终以编辑器落格为准。"
}
map.onpointermove=position;map.onclick=position;
render();
