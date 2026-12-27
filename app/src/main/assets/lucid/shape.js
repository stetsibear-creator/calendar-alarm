// Clock's own outlines (Shapes.kt), drawn behind the boxes and buttons of the page.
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
class Shape{
  static get inputProperties(){return['background-color','border-top-color','border-top-width','padding-left','padding-top','--ck-shape','--ck-soft','--ck-style','--ck-cut','--ck-room']}
  paint(c,g,s){
    const v=k=>String(s.get(k)||'').trim(),K=SL[v('--ck-shape')]?v('--ck-shape'):'Hex',soft=R(v('--ck-soft')),ended=v('--ck-style')==='pointed',cut=R(v('--ck-cut'))||14;
    const W=g.width,H=g.height,bw=Math.min(R(s.get('border-top-width')),Math.min(W,H)*.15),e=bw/2;
    let l=e*(ended?SL[K][0]:1),r=W-e*(ended?SL[K][1]:1),t=e,b=H-e;
    const sw=K==='Wavy'?Math.min((b-t)*.045,3.2):0;l+=sw;r-=sw;t+=sw;b-=sw;
    const w=r-l,h=b-t,y=(t+b)/2,wl=x=>Math.max(1,Math.floor(x/(ended?46:64)));
    const put=(m,...p)=>close(c,p,soft,m,sw,wl),square=K==='Square'||K==='Wavy';
    if(ended){
      // never so pointed that an end cuts into the words
      const pt=R(s.get('padding-top'))+bw,th=Math.max(12,H-2*pt),own=R(v('--ck-room')),room=Math.min(w*.25,own||Math.max(2,(R(s.get('padding-left'))+bw-l-1)*H/th));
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
    c.fillStyle=String(s.get('background-color'));c.fill();
    if(bw>0){c.lineWidth=bw;c.lineJoin='round';c.strokeStyle=String(s.get('border-top-color'));c.stroke()}
  }
}
registerPaint('clock',Shape);
