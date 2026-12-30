import subprocess,time,json,re,urllib.request,websocket
P='com.fatherman.calendaralarm'
def sh(c,t=60):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout.strip()
    except Exception as e: return 'ERR '+str(e)
def adb(*a): return subprocess.run(['adb',*a],capture_output=True,text=True).stdout
L=open('out/log.txt','w')
def say(*a): print(*a,flush=True); print(*a,file=L,flush=True)
def shot(n):
    open(f'out/{n}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
def dump():
    sh('uiautomator dump /sdcard/u.xml'); return sh('cat /sdcard/u.xml')
def tap(words):
    for _ in range(3):
        for n in dump().split('<node'):
            if f'text="{words}"' in n or f'content-desc="{words}"' in n:
                a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]+)"',n).group(1))))
                sh(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); return True
        time.sleep(1)
    say('NOT FOUND',words); return False
class Page:
    def __init__(s):
        pid=sh('pidof '+P); adb('forward','tcp:9222',f'localabstract:webview_devtools_remote_{pid}')
        l=json.load(urllib.request.urlopen('http://localhost:9222/json')); l=[x for x in l if 'lucid' in x['url']]
        s.w=websocket.create_connection(l[0]['webSocketDebuggerUrl'],suppress_origin=True,timeout=400); s.n=0
    def js(s,code):
        s.n+=1; s.w.send(json.dumps({'id':s.n,'method':'Runtime.evaluate','params':{'expression':code,'awaitPromise':True,'returnByValue':True,'userGesture':True}}))
        while True:
            m=json.loads(s.w.recv())
            if m.get('id')==s.n:
                r=m.get('result',{}); return r.get('exceptionDetails',{}).get('exception',{}).get('description') or r.get('result',{}).get('value')
def crashes(): return sh('logcat -d -b crash | tail -40')
say(adb('install','-r','-g','released.apk')); sh(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(6); shot('0_old')
sh(f'am force-stop {P}'); say(adb('install','-r','-g','app/build/outputs/apk/debug/app-debug.apk'))
for o in ('SYSTEM_ALERT_WINDOW','USE_FULL_SCREEN_INTENT'): sh(f'appops set {P} {o} allow')
sh(f'dumpsys deviceidle whitelist +{P}'); sh('logcat -c')
sh(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(7); shot('1_alarms')
say('opens on Alarms', 'Add alarm' in dump())
tap('Sleep'); time.sleep(25); shot('2_lucid')
try:
    p=Page()
    say('look',p.js('document.documentElement.className'),p.js("document.querySelectorAll('[ck]').length"),'shapes','browser',p.js('navigator.userAgent.match(/Chrome.[0-9]+/)[0]'),'font',p.js("getComputedStyle(document.body).fontFamily"),'size',p.js('innerWidth+"x"+innerHeight'))
    p.js("window.__e=[];addEventListener('error',e=>__e.push(e.message));addEventListener('unhandledrejection',e=>__e.push('P '+e.reason));0")
    p.js("document.querySelector('#secWhen').open=true;document.querySelector('#secWhen').scrollIntoView()"); time.sleep(2); shot('3_open')
    # a night, started before the buttons below change everything
    p.js("document.getElementById('addSug').click()"); time.sleep(1)
    p.js("document.getElementById('start').click()"); time.sleep(60)
    say('night on',p.js("document.getElementById('running').checkVisibility()"),'phone alarms',p.js("JSON.parse(LucidNative.status()).count")); shot('5_night')
    # a wake-up alarm of this tab, on a dark phone, its song missing: something must play all the same
    say('ring set',p.js("LucidNative.setSchedule(JSON.stringify([{id:'ciw',kind:'wbtb',at:Date.now()+45000,fade:0,loop:0}]))"))
    sh('input keyevent SLEEP'); time.sleep(60); shot('5_wbtb'); w=sh('dumpsys power | grep -m1 mWakefulness=')
    say('wbtb rings',w,sh("dumpsys audio | grep 'usage=USAGE_ALARM' | grep -c 'state:started'"),sh("dumpsys activity activities | grep -m1 ResumedActivity"))
    say(sh(f"run-as {P} cat /data/user_de/0/{P}/files/alarm_log.txt | tail -8")); say(sh('logcat -d | grep -iE "fullscreen|FSI|RingActivity|ActivityTaskManager: START|Background activity" | tail -25'))
    if __import__('os').path.exists('ci/short'): raise SystemExit
    sh('input keyevent WAKEUP; wm dismiss-keyguard'); sh(f"am force-stop {P}"); sh(f'pm clear {P}')
    for o in ('SYSTEM_ALERT_WINDOW','USE_FULL_SCREEN_INTENT'): sh(f'appops set {P} {o} allow')
    for g in ('POST_NOTIFICATIONS','READ_CALENDAR','RECORD_AUDIO'): sh(f'pm grant {P} android.permission.{g}')
    sh(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(7); tap('Sleep'); time.sleep(25); p=Page()
    p.js("window.__e=[];addEventListener('error',e=>__e.push(e.message));addEventListener('unhandledrejection',e=>__e.push('P '+e.reason));0")
    # every button, through the real phone functions
    n=p.js("""(async()=>{const skip=/^(bk|start$|verUpdate|verSecurity|enNotes)/,seen=new Set();let n=0;window.confirm=()=>true;window.alert=()=>{};
      HTMLInputElement.prototype.click=(o=>function(){if(this.type!='file')o.call(this)})(HTMLInputElement.prototype.click);
      const key=e=>[e.id,e.className,JSON.stringify(e.dataset),e.id?'':e.textContent.slice(0,18)].join('|');
      for(let r=0;r<2;r++){document.querySelectorAll('details').forEach(d=>d.open=true);
       for(;;){const b=[...document.querySelectorAll('button')].find(b=>b.checkVisibility()&&!skip.test(b.id)&&!/^vt/.test(b.id)&&!b.closest('#permBanner,#extAsk')&&!seen.has(key(b)));if(!b)break;seen.add(key(b));const o=b.closest('details');b.click();n++;await new Promise(o=>setTimeout(o,20))}}
      return n+' pressed, errors: '+JSON.stringify(__e)})()""")
    say(n); p.js("document.querySelectorAll('details').forEach(d=>d.open=true);document.getElementById('vtOpen').click()"); time.sleep(1); say('vt',p.js("[...document.querySelectorAll('button')].filter(b=>/^vt/.test(b.id)&&b.checkVisibility()).map(b=>b.id+':'+b.textContent)")); p.js("document.getElementById('vtPrev').click()"); time.sleep(6); shot('4_stage'); say('stage',p.js("!document.getElementById('vtStage').classList.contains('hidden')+' '+innerWidth+'x'+innerHeight")); p.js("document.getElementById('vtStage').click();document.getElementById('vtStage').click()"); time.sleep(6); shot('4_after'); say('after stage',p.js('innerWidth+"x"+innerHeight')); say('ringing test off',p.js("window.lucidQuiet&&lucidQuiet()"))
    say('gather for backup',p.js("LucidData.collect().then(()=>'ok',e=>'bad '+e)"))
    # the wheels the buttons opened
    for _ in range(12):
        if 'text="Confirm"' not in dump(): break
        sh('input keyevent BACK'); time.sleep(1)
    shot('6_after')
except Exception as e: say('PAGE',repr(e))
say('alarm at Android:',sh(f"dumpsys alarm | grep -A3 'lucidalarms.AlarmReceiver' | head -8"))
say(sh(f"dumpsys activity services {P} | grep -E 'ServiceRecord|isForeground' | head"))
tap('Alarms'); time.sleep(2); shot('7_back_to_alarms'); say('alarms shows','Add alarm' in dump())
sh('input keyevent HOME'); time.sleep(2); sh(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(3)
# a notification of the Lucid part leads to its tab
sh(f"am start -n {P}/.MainActivity -a com.fatherman.lucidalarms.OPEN -f 0x20000000 --es tab Sleep"); time.sleep(3); shot('8_from_notification')
tap('Alarms'); time.sleep(1)
say('zone',sh('cmd alarm set-timezone Asia/Tokyo'),sh('getprop persist.sys.timezone'),'country',sh('getprop gsm.operator.iso-country')); time.sleep(4); shot('9_zone')
say('asks','time right' in dump()); tap('Open settings'); time.sleep(2)
tap('Permissions')
for _ in range(6): sh('input swipe 540 1700 540 700 350'); time.sleep(.6)
time.sleep(1); shot('10_settings_end')
say('CRASHES:',crashes()); say(sh(f"run-as {P} cat /data/user_de/0/{P}/files/alarm_log.txt | tail -15"))
