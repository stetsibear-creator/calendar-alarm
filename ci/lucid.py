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
tap('Lucid'); time.sleep(25); shot('2_lucid')
try:
    p=Page()
    say('look',p.js('document.documentElement.className'),p.js("document.querySelectorAll('[ck]').length"),'shapes','browser',p.js('navigator.userAgent.match(/Chrome.[0-9]+/)[0]'),'font',p.js("getComputedStyle(document.body).fontFamily"),'size',p.js('innerWidth+"x"+innerHeight'))
    p.js("window.__e=[];addEventListener('error',e=>__e.push(e.message));addEventListener('unhandledrejection',e=>__e.push('P '+e.reason));0")
    p.js("document.querySelector('#secWhen').open=true;document.querySelector('#secWhen').scrollIntoView()"); time.sleep(2); shot('3_open')
    say('upload button',p.js("document.getElementById('bkOpen').checkVisibility()"))
    p.js("document.querySelectorAll('details').forEach(d=>d.open=true);document.getElementById('vtOpen').click()"); time.sleep(1); say('vt',p.js("[...document.querySelectorAll('button')].filter(b=>/^vt/.test(b.id)&&b.checkVisibility()).map(b=>b.id+':'+b.textContent)")); p.js("document.getElementById('vtPrev').click()"); time.sleep(6); shot('4_stage'); say('stage',p.js("!document.getElementById('vtStage').classList.contains('hidden')+' '+innerWidth+'x'+innerHeight")); p.js("document.getElementById('vtStage').click();document.getElementById('vtStage').click()"); time.sleep(6); shot('4_after'); say('after stage',p.js('innerWidth+"x"+innerHeight'))
except Exception as e: say('PAGE',repr(e))
say('CRASHES:',crashes())
