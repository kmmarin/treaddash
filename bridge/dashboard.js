const defaultUser = document.body.dataset.defaultUser;
const $=s=>document.querySelector(s);
function el(tag,cls,txt){const e=document.createElement(tag);if(cls)e.className=cls;if(txt!=null)e.textContent=txt;return e}
function render(d){
  $('#status').textContent=d.status||'';
  const b=$('#banner');
  if(d.banner){b.style.display='block';b.textContent=d.banner;b.style.background=d.bannerColor;
    b.style.color=d.bannerColor==='#FF9F43'?'#000':'#f2f2f2'}else b.style.display='none';
  const c=$('#card'),k=d.card;
  if(k){c.style.display='block';
    c.querySelector('.no').textContent=(k.stepNo?k.stepNo+' · ':'')+k.title;
    const m=c.querySelector('.main');m.textContent=k.main;m.style.borderLeftColor=k.kindColor;
    const w=c.querySelector('.wait');w.textContent=k.waiting||'';w.style.display=k.waiting?'block':'none';
    c.querySelector('.row').style.display=k.done?'none':'flex';
    c.querySelector('.bar i').style.width=Math.round((k.progress||0)*100)+'%';
    c.querySelector('.left').textContent=k.left;
    const dl=c.querySelector('.delta');dl.textContent=k.done?'':k.delta;dl.style.color=k.deltaColor;
    c.querySelector('.next').textContent=k.done?'':k.next;
    const s=c.querySelector('.sum');s.replaceChildren();
    (k.summary||[]).forEach(x=>{const e=el('div',null,x.text);e.style.color=x.color;s.appendChild(e)});
  }else c.style.display='none';
  const g=$('#tiles');g.replaceChildren();
  (d.tiles||[]).forEach(t=>{
    const e=el('div','t');e.appendChild(el('div','l',t.label));
    if(t.lines&&t.lines.length){const L=el('div','lines');
      t.lines.forEach((x,i)=>{const r=el('div',null,x);if(i===t.best)r.style.color='#4cd964';L.appendChild(r)});e.appendChild(L)}
    else{const v=el('div','v',t.value);v.style.color=t.color;if(t.unit)v.appendChild(el('small',null,t.unit));e.appendChild(v)}
    if(t.sub)e.appendChild(el('div','s',t.sub));g.appendChild(e)});
}
async function poll(){
  try{const r=await fetch('state.json',{cache:'no-store'});const j=await r.json();
    const st=$('#stale');
    if(j.state){render(j.state);}
    if(j.age==null||j.age>8){st.style.display='block';
      st.textContent=j.age==null?'No data yet — open TreadDash on the treadmill.':
        'TreadDash on the treadmill is not updating (last update '+Math.round(j.age)+' s ago) — showing the last values.'}
    else st.style.display='none';
  }catch(e){$('#status').textContent='bridge not reachable'}
  setTimeout(poll,1000)}
poll();
const VIEWS=['live','hist','detail'];
function show(v){VIEWS.forEach(x=>{const e=$('#'+x);if(e)e.style.display=x===v?'block':'none'});
  document.querySelectorAll('#tabs button').forEach(b=>b.classList.toggle('on',b.dataset.v===(v==='detail'?'hist':v)))}
document.querySelectorAll('#tabs button').forEach(b=>b.onclick=()=>{show(b.dataset.v);
  if(b.dataset.v==='hist')hist();if(b.dataset.v==='wo'&&window.wo)wo()});
const DAYS=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],MON=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];
function dur(s){s=Math.round(s);const h=Math.floor(s/3600),m=Math.floor(s%3600/60),x=s%60;
  return h?h+':'+String(m).padStart(2,'0')+':'+String(x).padStart(2,'0'):m+':'+String(x).padStart(2,'0')}
function hm(s){const h=Math.floor(s/3600),m=Math.round(s%3600/60);return h?h+'h '+m+'m':m+'m'}
function pace(sec,m){if(!m)return'--';const p=Math.round(sec/(m/1000));return Math.floor(p/60)+':'+String(p%60).padStart(2,'0')}
function monday(d){const x=new Date(d.getFullYear(),d.getMonth(),d.getDate());x.setDate(x.getDate()-((x.getDay()+6)%7));return x}
function start(w){const m=w.start.match(/^(\d+)-(\d+)-(\d+)T(\d+):(\d+)/);return new Date(+m[1],m[2]-1,+m[3],+m[4],+m[5])}
function tot(ws){return ws.reduce((a,w)=>({n:a.n+1,m:a.m+w.meters,s:a.s+w.secs,c:a.c+w.climb,k:a.k+w.kcal}),{n:0,m:0,s:0,c:0,k:0})}
function box(v,l){const d=el('div');d.appendChild(el('b',null,v));d.appendChild(el('span',null,l));return d}
let who=(()=>{try{return localStorage.getItem('who')||defaultUser}catch(e){return defaultUser}})();
const cap=s=>s.charAt(0).toUpperCase()+s.slice(1);
async function api(p,b){const r=await fetch(p,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(b)});
  if(!r.ok)alert('Could not save ('+r.status+')');return r.ok}
async function hist(){
  let H;try{H=await (await fetch('history.json',{cache:'no-store'})).json()}catch(e){return}
  const users=H.users,all=H.items,dels=all.filter(w=>w.deleted);
  if(who!=='all'&&!users.includes(who))who=defaultUser;
  const P=$('#people');P.replaceChildren();
  [...users,'all'].forEach(u=>{const b=el('button',u===who?'on':null,u==='all'?'Everyone':cap(u));
    b.onclick=()=>{who=u;try{localStorage.setItem('who',u)}catch(e){};hist()};P.appendChild(b)});
  const add=el('button',null,'+');add.title='Add a person';
  add.onclick=async()=>{const n=(prompt('Name (lowercase letters)')||'').trim().toLowerCase();
    if(n&&await api('api/user',{user:n}))hist()};P.appendChild(add);
  const l=all.filter(w=>!w.deleted&&(who==='all'||w.user===who));
  const now=monday(new Date());
  const t=tot(l.filter(w=>monday(start(w)).getTime()===now.getTime()));
  const wk=$('#week');wk.replaceChildren(box((t.m/1000).toFixed(1),'km'),box(hm(t.s),'time'),box(String(t.n),t.n===1?'workout':'workouts'),
    box(pace(t.s,t.m),'avg /km'),box(String(t.c),'m climb'),box(String(t.k),'kcal'));
  const rows=[];for(let i=7;i>=0;i--){const a=new Date(now);a.setDate(a.getDate()-7*i);
    rows.push({a,t:tot(l.filter(w=>monday(start(w)).getTime()===a.getTime()))})}
  const mx=Math.max(1,...rows.map(r=>r.t.m)),W=$('#weeks');W.replaceChildren();
  rows.reverse().forEach(r=>{const d=el('div','wk');d.appendChild(el('span',null,r.a.getDate()+' '+MON[r.a.getMonth()]));
    const b=el('div','bar'),i=el('i');i.style.width=(r.t.m/mx*100)+'%';b.appendChild(i);d.appendChild(b);
    d.appendChild(el('span','r',(r.t.m/1000).toFixed(1)+' km · '+r.t.n));W.appendChild(d)});
  recs(who);
  const L=$('#list');L.replaceChildren();if(!l.length)L.appendChild(el('div','s','No workouts yet.'));
  l.forEach(w=>{const s=start(w),c=el('div','w'),h=el('div','h');
    h.appendChild(el('b',null,(w.meters>=1000||w.secs/(w.meters/1000||1)<600?'Treadmill run':'Treadmill walk')));
    h.appendChild(el('span',null,DAYS[s.getDay()]+' '+s.getDate()+' '+MON[s.getMonth()]+' · '+String(s.getHours()).padStart(2,'0')+':'+String(s.getMinutes()).padStart(2,'0')));
    c.appendChild(h);const g=el('div','g');
    g.appendChild(box((w.meters/1000).toFixed(2)+' km','distance'));g.appendChild(box(dur(w.secs),'time'));
    g.appendChild(box(pace(w.secs,w.meters)+' /km','pace'));
    g.appendChild(box(w.hr_avg?w.hr_avg+' / '+w.hr_max:'--','HR avg / max'));g.appendChild(box(w.climb+' m','climb'));
    g.appendChild(box(String(w.kcal),'kcal'));c.appendChild(g);
    const acts=el('div','acts2');
    const vb=el('button','view','View');vb.onclick=()=>openDetail(w.file);acts.appendChild(vb);
    const sel=el('select');users.forEach(u=>{const o=el('option',null,cap(u));o.value=u;if(u===w.user)o.selected=true;sel.appendChild(o)});
    sel.onchange=async()=>{if(await api('api/tag',{file:w.file,user:sel.value}))hist()};acts.appendChild(sel);
    const a=el('a',null,'Download TCX');a.href='w/'+encodeURIComponent(w.file);a.setAttribute('download',w.file);acts.appendChild(a);
    const d=el('button','del','Delete');d.onclick=async()=>{if(confirm('Delete this workout? You can restore it from Recently deleted.')&&
      await api('api/delete',{file:w.file}))hist()};acts.appendChild(d);
    c.appendChild(acts);L.appendChild(c)});
  $('#delsec').style.display=dels.length?'block':'none';const D=$('#dellist');D.replaceChildren();
  dels.forEach(w=>{const s=start(w),c=el('div','w'),h=el('div','h');
    h.appendChild(el('b',null,(w.meters/1000).toFixed(2)+' km · '+dur(w.secs)));
    h.appendChild(el('span',null,DAYS[s.getDay()]+' '+s.getDate()+' '+MON[s.getMonth()]+' · '+cap(w.user)));c.appendChild(h);
    const r=el('button','res','Restore');r.style.marginTop='8px';r.onclick=async()=>{if(await api('api/restore',{file:w.file}))hist()};
    c.appendChild(r);D.appendChild(c)})}
// ---- records + workout detail ----
const LBL={'1k':'1 km','3k':'3 km','5k':'5 km','10k':'10 km','15k':'15 km','16.1k':'16.1 km','21.1k':'21.1 km'};
const EM={'1k':1000,'3k':3000,'5k':5000,'10k':10000,'15k':15000,'16.1k':16093.4,'21.1k':21097.5};
function mss(s){s=Math.round(s);return Math.floor(s/60)+':'+String(s%60).padStart(2,'0')}
function dday(iso){const m=iso.match(/^(\d+)-(\d+)-(\d+)/);const d=new Date(+m[1],m[2]-1,+m[3]);return d.getDate()+' '+MON[d.getMonth()]+(d.getFullYear()!==new Date().getFullYear()?' '+d.getFullYear():'')}
async function recs(u){
  let R;try{R=await (await fetch('records.json?user='+encodeURIComponent(u),{cache:'no-store'})).json()}catch(e){return}
  if(u!==who)return;
  const B=$('#recs');B.replaceChildren();
  if(!R.best.length&&!R.longest){B.appendChild(el('div','s','No records yet.'));return}
  const row=(k,v,sub,r,cls)=>{const b=el('button','rr'+(cls?' '+cls:''));b.appendChild(el('span','k',k));
    const x=el('span','v',v);x.appendChild(el('small',null,sub));b.appendChild(x);
    b.appendChild(el('span','d',dday(r.date)+(u==='all'?' · '+cap(r.user):'')));b.onclick=()=>openDetail(r.file);B.appendChild(b)};
  if(R.longest)row('Longest',(R.longest.meters/1000).toFixed(2)+' km',dur(R.longest.secs),R.longest,'lg');
  R.best.forEach(r=>row(LBL[r.key]||r.key,dur(r.secs),r.key==='1k'?(3600/r.secs).toFixed(1)+' km/h':mss(r.pace)+' /km',r))}
let histY=0;
async function openDetail(f){
  let D;try{const r=await fetch('detail.json?file='+encodeURIComponent(f),{cache:'no-store'});if(!r.ok)throw 0;D=await r.json()}
  catch(e){alert('No detail for this workout yet.');return}
  if($('#hist').style.display!=='none')histY=window.scrollY;
  show('detail');drawDetail(D);window.scrollTo(0,0)}
const NS='http://www.w3.org/2000/svg';
function sv(tag,a,p){const e=document.createElementNS(NS,tag);for(const k in a)e.setAttribute(k,a[k]);if(p)p.appendChild(e);return e}
function svt(p,x,y,txt,anchor){const t=sv('text',{x:x,y:y,'text-anchor':anchor||'middle',fill:'#9aa0a6','font-size':11},p);t.textContent=txt;return t}
function nice(r,steps){for(const s of steps)if(r/s<=5)return s;return steps[steps.length-1]}
function chart(title,sub,pts,o){
  const wrap=el('div','ch'),ct=el('div','ct');ct.appendChild(el('b',null,title));ct.appendChild(el('span',null,sub));wrap.appendChild(ct);
  const W=Math.max(300,Math.min(880,($('#detail').clientWidth||340)-20)),H=W<500?150:190,L=40,R=10,T=8,B=20;
  const ys=pts.filter(p=>p[1]!=null).map(p=>p[1]);
  let lo=Math.min(...ys),hi=Math.max(...ys);
  if(o.cap!=null&&hi>o.cap)hi=o.cap;
  if(o.lo!=null)lo=Math.min(lo,o.lo);
  if(hi-lo<o.minR){const c=(hi+lo)/2;lo=c-o.minR/2;hi=c+o.minR/2;if(o.lo!=null&&lo<o.lo){hi+=o.lo-lo;lo=o.lo}}
  const st=nice(hi-lo,o.steps);lo=Math.floor(lo/st+1e-9)*st;hi=Math.ceil(hi/st-1e-9)*st;if(hi<=lo)hi=lo+st;
  const xmax=Math.max(0.01,pts[pts.length-1][0]);
  const X=x=>L+(W-L-R)*x/xmax,Y=y=>{y=Math.max(lo,Math.min(hi,y));const f=(y-lo)/(hi-lo);return T+(H-T-B)*(o.inv?f:1-f)};
  const svg=sv('svg',{viewBox:'0 0 '+W+' '+H,width:W,height:H,class:'cv',role:'img'});
  for(let i=0;lo+i*st<=hi+1e-9;i++){const v=lo+i*st,y=Y(v);sv('line',{x1:L,x2:W-R,y1:y,y2:y,stroke:'#2a2e33','stroke-width':1},svg);
    svt(svg,L-6,y+4,o.fmt(v),'end')}
  const xs=nice(xmax,[0.1,0.2,0.5,1,2,5,10]);
  for(let i=0;i*xs<=xmax+1e-9;i++){const k=i*xs,x=X(k);if(x>W-R-14&&k<xmax-1e-9)continue;
    svt(svg,x,H-5,(xs<1?k.toFixed(1):String(Math.round(k)))+(i===0?'':''),i===0?'start':'middle')}
  svt(svg,W-R,H-5,'km','end');
  let d='',pen=false,segs=[],seg=[];
  pts.forEach(p=>{if(p[1]==null){pen=false;if(seg.length)segs.push(seg);seg=[];return}
    const x=X(p[0]).toFixed(1),y=Y(p[1]).toFixed(1);d+=(pen?'L':'M')+x+' '+y;pen=true;seg.push([x,y])});
  if(seg.length)segs.push(seg);
  if(o.fill)segs.forEach(s=>{if(s.length<2)return;const b=Y(o.inv?hi:lo).toFixed(1);
    sv('path',{d:'M'+s[0][0]+' '+b+s.map(q=>'L'+q[0]+' '+q[1]).join('')+'L'+s[s.length-1][0]+' '+b+'Z',fill:o.color,'fill-opacity':.18,stroke:'none'},svg)});
  sv('path',{d:d,fill:'none',stroke:o.color,'stroke-width':2,'stroke-linejoin':'round','stroke-linecap':'round'},svg);
  wrap.appendChild(svg);return wrap}
function drawDetail(D){
  const S=D.summary,X=$('#detail');X.replaceChildren();
  const back=el('button','back','‹ History');back.onclick=()=>{show('hist');window.scrollTo(0,histY)};X.appendChild(back);
  const s=start(S),h=el('div','dh');
  h.appendChild(el('b',null,(S.meters>=1000||S.secs/(S.meters/1000||1)<600?'Treadmill run':'Treadmill walk')));
  h.appendChild(el('span',null,DAYS[s.getDay()]+' '+s.getDate()+' '+MON[s.getMonth()]+' '+s.getFullYear()+' · '+
    String(s.getHours()).padStart(2,'0')+':'+String(s.getMinutes()).padStart(2,'0')+' · '+cap(S.user)+(S.deleted?' · deleted':'')));
  X.appendChild(h);
  const g=el('div','dg');
  [[(S.meters/1000).toFixed(2)+' km','distance'],[dur(S.secs),'moving time'],[pace(S.secs,S.meters)+' /km','avg pace'],
   [S.hr_avg?S.hr_avg+' / '+S.hr_max:'--','HR avg / max'],[S.climb+' m','climb'],[String(S.kcal),'kcal']].forEach(x=>g.appendChild(box(x[0],x[1])));
  X.appendChild(g);
  if(S.pauses||S.unfinished)X.appendChild(el('div','s',(S.pauses?S.pauses+(S.pauses===1?' pause':' pauses')+' (not counted in time)':'')+(S.unfinished?' · unfinished':'')));
  const ser=D.series||[];
  if(ser.length>1){
    X.appendChild(el('div','sec','Charts'));
    const sp=ser.filter(p=>p[2]>=3).map(p=>3600/p[2]);const fast=sp.length?Math.min(...sp):0;
    const ps=sp.slice().sort((a,b)=>a-b),p90=ps.length?ps[Math.floor(ps.length*.9)]:0;
    const pcap=Math.max(p90*1.25,fast+60);
    X.appendChild(chart('Pace',(fast?'fastest '+mss(fast)+' /km · ':'')+'min/km',ser.map(p=>[p[1],p[2]>=3&&3600/p[2]<=pcap?3600/p[2]:null]),
      {color:'#4fc3f7',inv:true,minR:60,steps:[15,30,60,120,300],fmt:mss}));
    if(ser.some(p=>p[3]>0))X.appendChild(chart('Heart rate','avg '+S.hr_avg+' · max '+S.hr_max+' bpm',ser.map(p=>[p[1],p[3]>0?p[3]:null]),
      {color:'#ff5252',minR:20,steps:[5,10,20,25,50],fmt:v=>String(Math.round(v))}));
    const gmax=Math.max(...ser.map(p=>p[4]));
    X.appendChild(chart('Incline','max '+gmax+'% · climb '+S.climb+' m',ser.map(p=>[p[1],p[4]]),
      {color:'#4cd964',fill:true,lo:0,minR:2,steps:[0.5,1,2,5,10],fmt:v=>(Math.round(v*10)/10)+'%'}))}
  const sps=D.splits||[];
  if(sps.length){X.appendChild(el('div','sec','Splits'));
    const full=sps.filter(x=>!x.partial),fb=full.length?full.reduce((a,b)=>b.secs<a.secs?b:a):null;
    const pp=x=>x.secs/(x.partial||1),minp=Math.min(...sps.map(pp));
    const T=el('div','sp'),hd=el('div','hd');['km','pace','km/h','HR',''].forEach(t=>hd.appendChild(el('span',null,t)));T.appendChild(hd);
    sps.forEach(x=>{const r=el('div',x===fb?'best':(x.partial?'part':null));
      r.appendChild(el('span',null,x.partial?x.partial.toFixed(2):String(x.km)));r.appendChild(el('span',null,mss(pp(x))));
      r.appendChild(el('span',null,(3600/pp(x)).toFixed(1)));r.appendChild(el('span',null,x.hr?String(x.hr):'--'));
      const bar=el('i');bar.style.width=Math.round(minp/pp(x)*100)+'%';const bw=el('span');bw.appendChild(bar);r.appendChild(bw);T.appendChild(r)});
    X.appendChild(T);
    X.appendChild(el('div','s',(fb?'Fastest km in green. ':'')+(sps.some(x=>x.partial)?'Last row is a partial km (distance shown).':'')))}
  X.appendChild(el('div','sec','Best efforts'));
  const be=D.best||{},keys=Object.keys(LBL).filter(k=>be[k]);
  if(!keys.length)X.appendChild(el('div','s','Shorter than 1 km — no best efforts.'));
  else{const E=el('div','ef');keys.forEach(k=>{const d=el('div');d.appendChild(el('span',null,LBL[k]));d.appendChild(el('b',null,dur(be[k])));
    d.appendChild(el('span',null,mss(be[k]/(EM[k]/1000))+' /km'));E.appendChild(d)});X.appendChild(E)}
}
