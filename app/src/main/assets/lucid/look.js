// Clock's switch that writes the hour 12 as 00 counts for every time on this page too.
(function(){
  var plain=Date.prototype.toLocaleTimeString,zero=false,at=0;
  Date.prototype.toLocaleTimeString=function(l,o){
    var now=Date.now(),s=plain.call(this,l,o);
    if(!(now-at<3000&&now>=at)){at=now;try{zero=!!(window.LucidNative&&LucidNative.zeroHour&&LucidNative.zeroHour())}catch(e){zero=false}}
    return zero?s.replace(/^12:/,'00:'):s;
  };
})();
// Takes over Clock's Appearance settings: colors, font, shapes and borders. Clock calls clockLook() again when they change.
(function(){
  var N=window.LucidNative,D=document.documentElement,st=null;
  function rgb(h){h=h.replace('#','');return[0,2,4].map(function(i){return parseInt(h.substr(i,2),16)})}
  function hex(r){return'#'+r.map(function(v){v=Math.max(0,Math.min(255,Math.round(v)));return(v<16?'0':'')+v.toString(16)}).join('')}
  function mix(a,b,t){a=rgb(a);b=rgb(b);return hex(a.map(function(v,i){return v+(b[i]-v)*t}))}
  function luma(h){var c=rgb(h);return(c[0]*299+c[1]*587+c[2]*114)/1000}
  function ink(b){return luma(b)>140?'#101014':'#ffffff'}
  window.clockLook=function(){
    var k;try{k=N&&N.look?JSON.parse(N.look()):null}catch(e){k=null}
    if(!k)return false;
    var S=k.surface,P=k.page,T=k.accent,t=ink(S),far=Math.abs(luma(T)-luma(S))>=70,V={
      '--bg':P,'--surface':S,'--surf2':mix(S,T,.08),'--bg2':mix(S,'#000000',ink(S)==='#ffffff'?.25:0),'--line':k.line3,'--text':t,'--muted':mix(t,S,.34),'--textB':ink(P),'--mutedB':mix(ink(P),P,.3),
      '--accent':T,'--accT':far?T:t,'--ink':ink(T),
      '--ck-fade':k.fade||S,'--ck-line':k.line,'--ck-line2':k.line2,'--ck-line3':k.line3,'--ck-btn':k.raised,'--ck-btnT':ink(k.raised),'--ck-field':k.field,'--ck-fieldT':ink(k.field),'--ck-fieldS':ink(k.field)==='#ffffff'?'dark':'light',
      '--ck-inside':k.inside,'--ck-plate':'color-mix(in srgb,'+ink(ink(P))+' '+k.solid+'%,transparent)',
      '--ck-thin':k.thin+'px','--ck-fine':k.fine+'px','--ck-thick':k.thick+'px',
      '--w4':k.w,'--w5':Math.min(900,k.w+100),'--w6':k.wb,'--w7':Math.min(900,k.wb+100),'--w8':Math.min(900,k.wb+200),'--ck-font':k.font?'ClockFont,sans-serif':'system-ui,sans-serif'};
    Object.keys(V).forEach(function(n){D.style.setProperty(n,V[n])});
    D.style.setProperty('color-scheme',ink(S)==='#ffffff'?'dark':'light');
    if(!st){st=document.createElement('style');document.head.appendChild(st)}
    var f=k.font?'@font-face{font-family:ClockFont;src:url(../fonts/'+k.font+'.ttf);font-weight:'+(k.from===k.to?'400':k.from+' '+k.to)+'}':'';
    if(st.textContent!==f)st.textContent=f;
    D.classList.add('ck');
    if(window.clockShapes)clockShapes(k.shape,k.soft,k.custom);
    return true;
  };
  window.clockLook();
})();
// Clock's gear lies over the top right of the page. It steps aside while the page covers that corner.
(function(){
  var N=window.LucidNative,IDS=['nightBar','running','ringing','trimOv','recTestOv','endAwake','endNotes','vtStage','extAsk'],was=null;
  if(!N||!N.gear)return;
  function look(){
    var show=!IDS.some(function(i){var e=document.getElementById(i);return e&&!e.classList.contains('hidden')&&e.style.display!=='none'});
    if(show!==was){was=show;N.gear(show)}
  }
  function start(){new MutationObserver(look).observe(document.body,{subtree:true,attributes:true,attributeFilter:['class','style']});look()}
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',start);else start();
})();
// Clock draws its own header (version, title, gear) over the top of this page, the same as on its other tabs.
// The page's title only holds that room.
(function(){
  var N=window.LucidNative,head=0;
  if(!N||!N.head)return;
  window.ckRoom=function(h){
    head=h||head;
    var row=document.getElementById('hdRow');
    if(!row||!head)return;
    var t=row.querySelector('h1');
    if(t)t.style.display='none';
    var top=row.getBoundingClientRect().top+window.scrollY;
    row.style.minHeight=Math.max(0,head-top)+'px';
  };
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',function(){window.ckRoom(N.head())});else window.ckRoom(N.head());
})();
// "Test screen" of each kind of alarm; only the phone has those screens.
(function(){
  var N=window.LucidNative;
  if(!N||!N.testScreen)return;
  function start(){document.querySelectorAll('.ckScr').forEach(function(b){b.classList.remove('hidden');b.addEventListener('click',function(){N.testScreen(b.getAttribute('data-scr'))})})}
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',start);else start();
})();
// Full-screen pages fade at the top and bottom while there is more that way, like every other list.
(function(){
  function start(){
    ['endNotes','endAwake','recTestOv','trimOv'].forEach(function(id){
      var o=document.getElementById(id);if(!o)return;
      var a=document.createElement('div'),z=document.createElement('div');a.className='ckEdge';z.className='ckEdge low';
      function look(){
        if(a.parentNode!==o){o.appendChild(a);o.appendChild(z)}
        a.style.opacity=o.scrollTop>2?1:0;z.style.opacity=o.scrollTop+o.clientHeight<o.scrollHeight-2?1:0;
      }
      o.addEventListener('scroll',look,{passive:true});
      new ResizeObserver(look).observe(o);
      new MutationObserver(function(l){if(l.some(function(m){return m.target!==a&&m.target!==z}))look()}).observe(o,{subtree:true,childList:true,attributes:true,attributeFilter:['class','open','hidden']});
      look();
    });
    var n=document.getElementById('enNList');
    if(n){var f=function(){n.classList.toggle('upMore',n.scrollTop>2);n.classList.toggle('lowMore',n.scrollTop+n.clientHeight<n.scrollHeight-2)};n.addEventListener('scroll',f,{passive:true});new ResizeObserver(f).observe(n);new MutationObserver(f).observe(n,{childList:true})}
  }
  if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',start);else start();
})();
