// Clock's own outlines (Shapes.kt), drawn behind the boxes and buttons of the page.
(function(){
const N=v=>Math.round(v*100)/100;
class Pen{constructor(){this.d=''}beginPath(){this.d=''}moveTo(x,y){this.d+='M'+N(x)+' '+N(y)}lineTo(x,y){this.d+='L'+N(x)+' '+N(y)}quadraticCurveTo(a,b,x,y){this.d+='Q'+N(a)+' '+N(b)+' '+N(x)+' '+N(y)}closePath(){this.d+='Z'}}
const R=(v)=>{const n=parseFloat(String(v));return isNaN(n)?0:n};
function close(c,p,soft,most,amp,wl){
  const n=p.length/2;
  const lg=i=>{const j=(i+1)%n;return Math.max(.01,Math.hypot(p[j*2]-p[i*2],p[j*2+1]-p[i*2+1]))};
  const bend=i=>Math.min(soft*most,Math.min(lg(i),lg((i+n-1)%n))/2*soft);
  const on=(i,at)=>{const j=(i+1)%n,l=lg(i),dx=(p[j*2]-p[i*2])/l,dy=(p[j*2+1]-p[i*2+1])/l;
    if(!amp)return[p[i*2]+dx*at,p[i*2+1]+dy*at];
    const o=amp*Math.sin(2*Math.PI*wl(l)/l*at);return[p[i*2]+dx*at+dy*o,p[i*2+1]+dy*at-dx*o]};
  c.beginPath();
  const round=i=>{const b=on(i,bend(i));c.quadraticCurveTo(p[i*2],p[i*2+1],b[0],b[1])};
  for(let i=0;i<n;i++){
    const f=bend(i),t=lg(i)-bend((i+1)%n);
    if(!i){const a=on(0,f);c.moveTo(a[0],a[1])}else if(f>0)round(i);
    if(amp){const st=14*wl(lg(i));for(let k=1;k<st;k++){const a=on(i,f+(t-f)*k/st);c.lineTo(a[0],a[1])}}
    const e=on(i,t);c.lineTo(e[0],e[1]);
  }
  if(bend(0)>0)round(0);
  c.closePath();
}
// how much further in a border lies at a slanted end than on a straight side
const SL={Square:[1,1],Wavy:[1.1,1.1],Long:[1.36,1.36],Diamond:[1.34,1.34],Cairo:[1.04,1.28],Floret:[1.33,1.06],Hex:[1.17,1.17]};

function outline(W,H,B,K,soft,ended,cut,padL,padT,own){
    const c=new Pen(),bw=Math.min(B,Math.min(W,H)*.15),e=bw/2;
    let l=e*(ended?SL[K][0]:1),r=W-e*(ended?SL[K][1]:1),t=e,b=H-e;
    const sw=K==='Wavy'?Math.min((b-t)*.045,3.2):0;l+=sw;r-=sw;t+=sw;b-=sw;
    const w=r-l,h=b-t,y=(t+b)/2,wl=x=>Math.max(1,Math.floor(x/(ended?46:64)));
    const put=(m,...p)=>close(c,p,soft,m,sw,wl),square=K==='Square'||K==='Wavy';
    if(ended){
      // never so pointed that an end cuts into the words
      const pt=padT+bw,th=Math.max(12,H-2*pt),room=Math.min(w*.25,own||Math.max(2,(padL+bw-l-1)*H/th));
      if(square)put(h*.5,l,t,r,t,r,b,l,b);
      else if(K==='Long'){const d=Math.min(h*.46,room);put(h*.4,l,y,l+d,t,r-d,t,r,y,r-d,b,l+d,b)}
      else if(K==='Diamond'){const d=Math.min(h*.3,room);put(h*.42,l+d,t,r,t,r-d,b,l,b)}
      else if(K==='Cairo'){const d=Math.min(h*.4,room),f=Math.min(h*.15,room/2);put(h*.36,l+f,t,r-d,t,r,y,r-d,b,l+f,b,l,y+h*.22,l,y-h*.22)}
      else if(K==='Floret'){const d=Math.min(h*.44,room),f=Math.min(h*.17,room/2);put(h*.36,l,y,l+d,t,r-f,t,r,t+h*.29,r,b-h*.29,r-f,b,l+d,b)}
      else{const d=Math.min(22,h*.3,room);put(h*.36,l,y,l+d,t,r-d,t,r,y,r-d,b,l+d,b)}
    }else{
      const q=Math.min(cut,h*.3,w/4);
      if(square)put(q*1.25,l,t,r,t,r,b,l,b);
      else if(K==='Long')put(q,l+q*1.5,t,r,t,r,b-q*.7,r-q*1.5,b,l,b,l,t+q*.7);
      else if(K==='Diamond'){const d=Math.min(q*.6,8);put(q,l+d,t,r,t,r-d,b,l,b)}
      else if(K==='Cairo')put(q,l,t,r-q*1.2,t,r,t+q*.7,r,b,l+q*1.2,b,l,b-q*.7);
      else if(K==='Floret'){const d=q*.8;put(q,l,t,r-d,t,r,t+d,r,b-d,r-d,b,l+d,b,l,b-d)}
      else put(q,l+q,t,r,t,r,b-q,r-q,b,l,b,l,t+q);
    }
    return[c.d,bw];
}
// ---- which parts of the page get a shape: pointed ends for buttons, cut corners for boxes ----
const BTN='button:not(.star):not(.lnk),.chip';
const CARD='.card';
const BOX='#hnBox>summary,#loBox>summary,#dcLoBox>summary,#running details:not(.src):not(.why):not(.nts)>summary,details:not(.grp) details:not(.src):not(.why):not(.nts):not(#secDrHow)>summary,.snd,.loRow,.techRow,.nitem,.recbox,.qPanel,.cueSlot,.dcQr,#queue,.ckset,.cueRow,.cueMix,.qPin,.dcBox,.qVol,.cueTop>label,.q:not(.qPin),#bkAsk,#extAsk .box';
const FIELD='input[type=number],input[type=time],input[type=text],input:not([type]),textarea,select';
const ALL=[BTN,CARD,BOX,FIELD].join(',');
const D=document.documentElement,made=new Map();
let kind='Hex',soft=.5,on=false;
// What takes a second tap gets a second, thinner border inside the first, as on Clock's other tabs (Hex.twice). Once it is asking,
// one tap is enough and the second border goes. data-two says so for those that only sometimes ask.
const TWO='#loList button[data-lo=upd],#loList button[data-lo=del],#dcLoList button[data-dcl=upd],#dcLoList button[data-dcl=del],[data-rkdel],[data-rkres],#pracEnd,#histClear,#clearNotes,#recDelAll,[data-rdel],[data-rdelday],[data-rm],.signDel,.dcDel,.intDel,[data-ndel],[data-hdel],[data-rmreg],[data-rmdr],#cancel,#enClear,#trimExt,[data-del],[data-od],[data-cmx]';
// Whatever saves takes two taps, as in Clock. It goes by the button's words, so a new one is never left out; "Save anyway" is a second tap itself.
const saves=e=>e.tagName==='BUTTON'&&/^(Save( cue| name| as default)?|Load default)$/.test(e.textContent.trim());
let asking=null;
function rest(){
  const a=asking;asking=null;if(!a)return;
  clearTimeout(a.t);
  a.b.removeAttribute('data-saving');
  if(a.b.textContent==='Confirm')a.b.textContent=a.w;
}
addEventListener('click',v=>{
  const b=v.target.closest&&v.target.closest('button');
  if(asking&&b===asking.b&&b.textContent==='Confirm'){rest();return}
  if(!b||b.disabled||!saves(b))return;
  v.stopImmediatePropagation();v.preventDefault();
  rest();
  asking={b,w:b.textContent,t:setTimeout(rest,2500)};
  b.setAttribute('data-saving','');
  b.textContent='Confirm';
},true);
function two(e){
  const d=e.getAttribute('data-two');
  if(d!==null)return d==='1';
  return(e.matches(TWO)||saves(e))&&!/^(Tap again|Sure|Back to)|\?$/.test(e.textContent);
}
const rgb=c=>{const m=String(c).trim()[0]==='#'?null:String(c).match(/[\d.]+/g);if(m)return m.slice(0,3).map(Number);const h=String(c).trim().replace('#','');return[0,2,4].map(i=>parseInt(h.substr(i,2),16))};
const apart=(a,b)=>Math.abs(a[0]-b[0])+Math.abs(a[1]-b[1])+Math.abs(a[2]-b[2]);
// The colour of the second border (Theme.inner).
const FIXED=['#1f8a4c','#7a2430','#b3261e'];
function inner(fill){
  const f=rgb(fill);
  // Green and red are no colors of his: they get their own, halfway to white.
  if(FIXED.some(c=>apart(rgb(c),f)<12))return'rgb('+f.map(v=>Math.round(v*.5+127.5)).join()+')';
  const s=getComputedStyle(D),a=rgb(s.getPropertyValue('--accent')),r=rgb(s.getPropertyValue('--ck-btn'));
  const c=apart(a,f)>=90?a:apart(r,f)>=60?r:(f[0]*299+f[1]*587+f[2]*114)/1000>140?[16,16,20]:[255,255,255];
  return'rgb('+c.map((v,i)=>Math.round(v*.6+f[i]*.4)).join()+')';
}
function paint(e){
  const W=e.offsetWidth,H=e.offsetHeight;
  if(!W||!H)return;
  if(!e.hasAttribute('ck'))e.setAttribute('ck','');
  const s=getComputedStyle(e),btn=e.matches(BTN),bw=R(s.borderTopWidth),step=e.classList.contains('stepB');
  const key=[W,H,bw,kind,soft,btn?'b':e.matches(CARD)?'c':e.matches(FIELD)?'f':'x',btn&&!step?s.paddingLeft+s.paddingTop:step,s.backgroundColor,s.borderTopColor,two(e),s.getPropertyValue('--fade')&&e.id==='dayCard'?s.getPropertyValue('--fade'):''].join();
  if(e._ck===key)return;
  e._ck=key;
  let u=made.get(key);
  if(!u){
    const fd=e.id==='dayCard'?s.getPropertyValue('--fade').trim():'';
    const[d,w]=outline(W,H,bw,kind,soft,btn,btn?0:e.matches(CARD)?22:e.matches(FIELD)?8:12,R(s.paddingLeft),R(s.paddingTop),step?9:0);
    u='url("data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="'+W+'" height="'+H+'">'+(fd?'<linearGradient id="f" x1="0" y1="0" x2="'+W+'" y2="'+H+'" gradientUnits="userSpaceOnUse"><stop stop-color="'+fd+'"/><stop offset="1" stop-color="'+s.backgroundColor+'"/></linearGradient>':'')+'<path d="'+d+'" fill="'+(fd?'url(#f)':s.backgroundColor)+'" stroke="'+s.borderTopColor+'" stroke-width="'+N(w)+'" stroke-linejoin="round"/></svg>')+'")';
    if(two(e)){
      // Drawn from the outside in and kept inside the outline, so it runs exactly along the border.
      const thin=Math.max(w*.35,1),gap=Math.max(w*.175,1),line=(c,sw)=>'<path d="'+d+'" fill="none" stroke="'+c+'" stroke-width="'+N(sw)+'"/>';
      u='url("data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="'+W+'" height="'+H+'"><clipPath id="c"><path d="'+d+'"/></clipPath><path d="'+d+'" fill="'+s.backgroundColor+'"/><g clip-path="url(#c)">'+line(inner(s.backgroundColor),w+2*(gap+thin))+line(s.backgroundColor,w+2*gap)+'</g><path d="'+d+'" fill="none" stroke="'+s.borderTopColor+'" stroke-width="'+N(w)+'" stroke-linejoin="round"/></svg>')+'")';
    }
    if(made.size>1500)made.clear();
    made.set(key,u);
  }
  e.style.setProperty('--ckb',u);
}
const near=e=>{const r=e.getBoundingClientRect();return r.bottom>-900&&r.top<innerHeight+900};
let io,ro,mo;
function meet(e){if(e._cko)return;e._cko=1;io.observe(e);ro.observe(e);if(near(e))paint(e)}
function again(e){if(e._cko&&near(e))paint(e)}
function each(root,f){if(root.nodeType!==1)return;if(root.matches(ALL))f(root);root.querySelectorAll(ALL).forEach(f)}
function start(){
  on=true;D.classList.add('ckp');
  io=new IntersectionObserver(l=>{l.forEach(x=>{if(x.isIntersecting)paint(x.target)});mo.takeRecords()},{rootMargin:'900px 0px'});
  ro=new ResizeObserver(l=>{l.forEach(x=>again(x.target));mo.takeRecords()});
  mo=new MutationObserver(l=>{
    const seen=new Set();
    l.forEach(r=>{
      if(r.type==='childList'){r.addedNodes.forEach(n=>each(n,meet));if(r.target.nodeType===1&&r.target._cko)again(r.target)}
      else if(!seen.has(r.target)){seen.add(r.target);if(r.target===D||r.target===document.body)return;each(r.target,again)}
    });
    mo.takeRecords();
  });
  mo.observe(D,{subtree:true,childList:true,attributes:true,attributeFilter:['class','style','aria-pressed','aria-expanded','disabled','open','readonly','data-two']});
  each(document.body,meet);mo.takeRecords();
}
// Switches, tick boxes, circles and slider handles: drawn once for each look and put on the page as pictures (look.css).
const url=(W,H,x)=>'url("data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="'+W+'" height="'+H+'" viewBox="0 0 '+W+' '+H+'">'+x+'</svg>')+'")';
function controls(own){
  const s=getComputedStyle(D),v=n=>s.getPropertyValue(n).trim(),S=v('--surface'),line=v('--ck-line3'),fine=R(v('--ck-fine')),A=v('--accent'),I=v('--ink');
  const mix=(a,b,t)=>{a=rgb(a);b=rgb(b);return'rgb('+a.map((x,i)=>Math.round(x*t+b[i]*(1-t))).join()+')'};
  const form=(W,H,fill,bw,edge)=>{const[d,w]=outline(W,H,bw,kind,soft,true,0,99,0,99);return'<path d="'+d+'" fill="'+fill+'"'+(w?' stroke="'+edge+'" stroke-width="'+N(w)+'"':'')+'/>'};
  const set=(n,x)=>D.style.setProperty(n,x);
  D.classList.toggle('ckSw',own);
  set('--ck-on',url(62,34,form(62,34,mix('#28b854',S,.6),fine,line)));
  set('--ck-off',url(62,34,form(62,34,mix('#d63e3a',S,.6),fine,line)));
  const gap=4+fine;
  set('--ck-knob',url(28,24,form(28,24,mix(v('--text'),S,.88),0)));
  set('--ck-kOff',N(gap*SL[kind][0])+'px');set('--ck-kOn',N(62-28-gap*SL[kind][1])+'px');
  set('--ck-tick0',url(28,28,form(28,28,v('--ck-inside'),fine,line)));
  set('--ck-tick1',url(28,28,form(28,28,A,fine,line)+'<path d="M8.8 14.2L12.6 18L19.4 10" fill="none" stroke="'+I+'" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>'));
  set('--ck-pick1',url(28,28,form(28,28,v('--ck-inside'),fine,A)+'<g transform="translate(7 7) scale(.5)">'+form(28,28,A,0)+'</g>'));
  set('--ck-thumb',url(30,30,form(30,30,A,3,I)));
  set('--ck-end',kind==='Square'||kind==='Wavy'?'round':'bevel');
}
window.clockShapes=function(k,s,own){
  kind=SL[k]?k:'Hex';soft=s;
  controls(own!==false);
  if(!on){if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',()=>{if(!on)start()});else start();return}
  document.querySelectorAll(ALL).forEach(again);mo.takeRecords();
};
})();
