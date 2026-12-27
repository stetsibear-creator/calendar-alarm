// Everything the app keeps, gathered into one backup file and put back from it.
// The page's part: all of localStorage and both sound databases. The phone adds the sleep sound clips.
(function(){
  var B=window.LucidBackup;
  if(!B)return;
  // a night or a screen that is only open for the moment: not kept
  var SKIP={deild_live:1,deild_scroll:1,lucid_wake:1,lucid_endawake:1,lucid_endnotes:1,lucid_tech_sel:1};
  var DBS=[{key:'audio',db:'deild_audio',store:'files'},{key:'cues',db:'lucid_cues',store:'c'}];
  var TYPES={ArrayBuffer:null,Float32Array:Float32Array,Float64Array:Float64Array,Int16Array:Int16Array,Uint8Array:Uint8Array,Int8Array:Int8Array,Uint16Array:Uint16Array,Int32Array:Int32Array,Uint32Array:Uint32Array};
  var STEP=786432; // bytes per piece across to the phone (a multiple of 3, and of 4 as base64)

  function open(d){return new Promise(function(ok,no){
    var rq=indexedDB.open(d.db,1);
    rq.onupgradeneeded=function(){rq.result.createObjectStore(d.store,{keyPath:'id'})};
    rq.onsuccess=function(){ok(rq.result)};rq.onerror=rq.onblocked=function(){no(new Error('db'))};
  })}
  function all(d){return open(d).then(function(db){return new Promise(function(ok,no){
    var r=db.transaction(d.store,'readonly').objectStore(d.store).getAll();
    r.onsuccess=function(){db.close();ok(r.result||[])};r.onerror=function(){db.close();no(new Error('db'))};
  })})}
  // one step for the whole store: either all of it changes or none of it
  function replace(d,recs){return open(d).then(function(db){return new Promise(function(ok,no){
    var tx=db.transaction(d.store,'readwrite'),st=tx.objectStore(d.store);
    tx.oncomplete=function(){db.close();ok()};tx.onerror=tx.onabort=function(){db.close();no(new Error('db'))};
    st.clear();recs.forEach(function(r){st.put(r)});
  })})}

  function b64(u){var s='',i;for(i=0;i<u.length;i+=32768)s+=String.fromCharCode.apply(null,u.subarray(i,i+32768));return btoa(s)}
  function pack(v,n){
    if(v===null||typeof v!=='object')return v;
    if(Array.isArray(v))return v.map(function(x){return pack(x,n)});
    var type=Object.prototype.toString.call(v).slice(8,-1);
    if(type in TYPES){
      var u=type==='ArrayBuffer'?new Uint8Array(v):new Uint8Array(v.buffer,v.byteOffset,v.byteLength),id=n.i++,at=0;
      do{if(!B.blob(id,b64(u.subarray(at,at+STEP))))throw new Error('space');at+=STEP}while(at<u.length);
      return {$bin:id,$type:type};
    }
    if(type!=='Object')throw new Error('unknown data '+type);
    var o={};Object.keys(v).forEach(function(k){o[k]=pack(v[k],n)});return o;
  }
  function unpack(v){
    if(v===null||typeof v!=='object')return v;
    if(Array.isArray(v))return v.map(unpack);
    if('$bin' in v){
      if(!(v.$type in TYPES))throw new Error('unknown data');
      var size=B.size(v.$bin),u=new Uint8Array(size),at=0;
      while(at<size){var s=atob(B.read(v.$bin,at,STEP)),i;if(!s.length)throw new Error('short');for(i=0;i<s.length;i++)u[at+i]=s.charCodeAt(i);at+=s.length}
      return v.$type==='ArrayBuffer'?u.buffer:new TYPES[v.$type](u.buffer);
    }
    var o={};Object.keys(v).forEach(function(k){o[k]=unpack(v[k])});return o;
  }

  function collect(){
    return Promise.all(DBS.map(all)).then(function(found){
      B.begin();
      var page={ls:{}},n={i:0},i,k;
      for(i=0;i<localStorage.length;i++){k=localStorage.key(i);if(!SKIP[k])page.ls[k]=localStorage.getItem(k)}
      DBS.forEach(function(d,j){page[d.key]=pack(found[j],n)});
      if(!B.page(JSON.stringify(page)))throw new Error('space');
    });
  }
  // put the unpacked backup in place. Running it twice gives the same result, so a cut short restore is simply run again.
  function restore(){
    return new Promise(function(ok){ok(JSON.parse(B.text()))}).then(function(page){
      var recs=DBS.map(function(d){return unpack(page[d.key])});   // read everything before changing anything
      return DBS.reduce(function(p,d,j){return p.then(function(){return replace(d,recs[j])})},Promise.resolve()).then(function(){
        localStorage.clear();
        Object.keys(page.ls).forEach(function(k){if(!SKIP[k])localStorage.setItem(k,page.ls[k])});
        if(!B.clips())throw new Error('clips');
      });
    });
  }
  window.LucidData={collect:collect,restore:restore};
  // Clock's own Backup asks for this page's part
  window.lucidCollect=function(){
    try{localStorage.length}catch(e){B.collected(false);return}
    collect().then(function(){B.collected(true)},function(){B.collected(false)});
  };

  // ---------- bringing over the data of the old Lucid Alarms app, until that is done ----------
  var card=document.getElementById('bkCard');
  if(!card)return;
  function $(i){return document.getElementById(i)}
  var working=false;
  function state(){try{return JSON.parse(B.state())}catch(e){return {}}}
  function say(t){var p=$('bkNote');p.textContent=t;p.classList.toggle('hidden',!t)}
  function lock(on){working=on;['bkOpen','bkGo','bkNo'].forEach(function(i){$(i).disabled=on})}
  function ready(){
    if(working)return false;
    $('bkAsk').classList.add('hidden');
    if(state().busy){say('End the sleep session first.');return false}
    say('');return true;
  }
  function failed(t){lock(false);say(t)}
  card.classList.toggle('hidden',!!state().moved);
  $('bkOpen').onclick=function(){if(!ready())return;lock(true);B.pick()};
  $('bkNo').onclick=function(){$('bkAsk').classList.add('hidden')};
  $('bkGo').onclick=function(){
    if(working)return;
    if(state().busy){say('End the sleep session first.');return}
    lock(true);say('Uploading...');
    // keep what is here now first, in case it fails part way
    setTimeout(function(){collect().then(function(){B.keepUndo()},function(){failed('Could not upload. Nothing was changed.')})},50);
  };
  window.lucidBk=function(what,r){
    if(what==='kept'){if(!r.ok||!B.apply('upload'))failed('Could not upload. Nothing was changed.')}
    if(what==='picked'){
      lock(false);
      if(r.cancel)return say('');
      if(!r.ok)return say('That is not a whole Lucid Alarms backup. Nothing was changed.');
      say('');
      $('bkFrom').textContent='Backup from '+new Date(r.made).toLocaleString([],{month:'short',day:'numeric',year:'numeric',hour:'numeric',minute:'2-digit'});
      $('bkWarn').textContent='This replaces everything in this tab with what is in this file.';
      $('bkAsk').classList.remove('hidden');
    }
  };
  // coming back from the restore page
  var h=location.hash;
  if(h){
    history.replaceState(null,'',location.pathname);
    if(h==='#uploaded'||h==='#failed'){
      card.classList.remove('hidden');
      if(h==='#uploaded')$('bkOpen').classList.add('hidden');
      say(h==='#uploaded'?'Uploaded. Now uninstall the old Lucid Alarms app, or alarms ring twice.':'Could not upload. Nothing was changed.');
    }
  }
})();
