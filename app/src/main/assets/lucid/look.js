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
      '--ck-line':k.line,'--ck-line2':k.line2,'--ck-line3':k.line3,'--ck-btn':k.raised,'--ck-btnT':ink(k.raised),'--ck-field':k.field,'--ck-fieldT':ink(k.field),'--ck-fieldS':ink(k.field)==='#ffffff'?'dark':'light',
      '--ck-inside':k.inside,'--ck-plate':'color-mix(in srgb,'+ink(ink(P))+' '+k.solid+'%,transparent)',
      '--ck-thin':k.thin+'px','--ck-fine':k.fine+'px','--ck-thick':k.thick+'px','--ck-shape':k.shape,'--ck-soft':k.soft,
      '--w4':k.w,'--w5':Math.min(900,k.w+100),'--w6':k.wb,'--w7':Math.min(900,k.wb+100),'--w8':Math.min(900,k.wb+200),'--ck-font':k.font?'ClockFont,sans-serif':'system-ui,sans-serif'};
    Object.keys(V).forEach(function(n){D.style.setProperty(n,V[n])});
    D.style.setProperty('color-scheme',ink(S)==='#ffffff'?'dark':'light');
    if(!st){st=document.createElement('style');document.head.appendChild(st)}
    var f=k.font?'@font-face{font-family:ClockFont;src:url(../fonts/'+k.font+'.ttf);font-weight:'+(k.from===k.to?'400':k.from+' '+k.to)+'}':'';
    if(st.textContent!==f)st.textContent=f;
    D.classList.add('ck');
    return true;
  };
  // the drawing code goes over as text: inside an app the browser does not find the file by itself
  if(window.clockLook()&&window.CSS&&CSS.paintWorklet&&window.isSecureContext)fetch('shape.js').then(function(r){return r.text()}).then(function(t){
    return CSS.paintWorklet.addModule(URL.createObjectURL(new Blob([t],{type:'text/javascript'})));
  }).then(function(){D.classList.add('ckp')}).catch(function(e){window.ckErr=String(e)});
})();
