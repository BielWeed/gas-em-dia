# Ensaio sem publicar nada: app de teste -> app de venda (com copia de seguranca) -> atualizacao por dentro do app.
import subprocess,re,sys,time,os,shutil,hashlib,xml.etree.ElementTree as ET
T,V1,V2='apk/teste.apk','apk/1.0.0.apk','apk/1.0.1.apk'; P='com.gasemdia.app'; RUIM=[]; WEB='web'
def adb(*a,t=120):
    try: r=subprocess.run(['adb','-s','emulator-5580',*a],capture_output=True,timeout=t); return (r.stdout+r.stderr).decode('utf-8','replace').replace('\r','')
    except subprocess.TimeoutExpired: return 'TEMPO'
def sh(c,t=120): return adb('shell',c,t=t).strip()
def foto(n): open(f'saida/{n}.png','wb').write(subprocess.run(['adb','-s','emulator-5580','exec-out','screencap','-p'],capture_output=True).stdout)
def nos():
    for _ in range(4):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
        try: return [n.attrib for n in ET.fromstring(x[x.index('<?xml'):]).iter('node')]
        except Exception: time.sleep(2)
    return []
def txt(): return [n.get('text') or n.get('content-desc') for n in nos() if n.get('text') or n.get('content-desc')]
def ok(nome,cond,extra=''):
    print(('CERTO ' if cond else 'ERRADO ')+nome+(f' [{extra}]' if extra!='' else ''),flush=True)
    if not cond: RUIM.append(nome); foto('erro-%d'%len(RUIM)); print('   tela:',txt()[:45],flush=True)
def acha(t,exato=True,ultimo=False):
    l=[n for n in nos() if (n.get('text')==t or n.get('content-desc')==t if exato else t in (n.get('text') or '')+(n.get('content-desc') or ''))]
    return (l[-1] if ultimo else l[0]) if l else None
def toca(t,exato=True,ultimo=False,rolar=8,espera=2):
    for i in range(rolar+1):
        n=acha(t,exato,ultimo)
        if n:
            x1,y1,x2,y2=map(int,re.findall(r'\d+',n['bounds']))
            if y2-y1>8: sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}'); time.sleep(espera); return True
        if i<rolar: sh('input swipe 540 1500 540 800 400'); time.sleep(1.5)
    ok(f'achar "{t}"',False); return False
def espera(t,s=60,exato=False):
    f=time.time()+s
    while time.time()<f:
        if acha(t,exato): return True
        time.sleep(2)
    return False
def topo():
    for _ in range(4): sh('input swipe 540 700 540 1700 200')
    time.sleep(1)
def abre(): sh(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(12)
def reabre():
    sh(f'am force-stop {P}; am force-stop com.google.android.documentsui; am force-stop com.android.documentsui; input keyevent 3'); time.sleep(1); abre()
def sql(q): return sh(f'sqlite3 /data/data/{P}/databases/gas-em-dia.db "{q}"').split('\n')[-1]
def conta():
    d={t:sql(f'select count(*) from {t}') for t in ('clients','orders','order_items','products','neighborhoods','outbox')}
    d['vendido']=sql('select sum(totalCents) from orders'); d['nomes']=hashlib.sha256(sh(f'sqlite3 /data/data/{P}/databases/gas-em-dia.db "select name,phone from clients order by id"').encode()).hexdigest()[:12]; return d
def ativ(): r=sh(f'sha256sum /data/data/{P}/no_backup/activation.v1').split(' ')[0]; return r if len(r)==64 else ''
def versao(): m=re.search(r'versionName=(\S+)',sh(f'dumpsys package {P}')); return m.group(1) if m else ''
def instala(f,*o): return adb('install',*o,f,t=240).strip().split('\n')[-1][:220]
def instalacao(aba):
    reabre()
    if not acha('Instalação'): print('  tela inicial:',txt()[:30])
    toca('Instalação',rolar=0,espera=4); toca(aba,rolar=5,espera=4)
def restaura(arq):
    instalacao('Cópia de segurança'); toca('Restaurar cópia',espera=5)
    if not espera(arq,20): toca('Show roots',rolar=0); toca('Downloads',ultimo=True,rolar=0); espera(arq,20)
    toca(arq,rolar=0,espera=4); ok('pergunta antes de trocar os dados',espera('Restaurar substitui os dados',30))
    toca('Restaurar',rolar=0,ultimo=True,espera=1); ok('mensagem de restaurado',espera('Dados restaurados',60)); time.sleep(3)
def codigo():
    reabre(); toca('Instalação',rolar=0,espera=4); topo(); i=0
    while i<5:
        n=next((x for x in ('Ativar o aparelho','Aparelho ativado','Ativação') if acha(x)),None)
        if n: toca(n,rolar=0,espera=4); break
        sh('input swipe 540 1500 540 1000 400'); time.sleep(1.5); i+=1
    if i==5: print('  menu da instalacao sem ativacao:',txt()[:30])
    topo()
    for _ in range(6):
        m=[x for x in (re.search(r'[0-9A-Z]{4}(-[0-9A-Z]{4}){6}',t) for t in txt()) if x]
        if m: return m[0].group(0)
        sh('input swipe 540 1500 540 900 400'); time.sleep(2)
    ok('codigo do aparelho na tela',False); return ''
def gera(cod,cofre='apk/cofre'):
    s=subprocess.run(['java','-cp','apk/ferramenta/*','com.barberflow.licensetool.MainKt','gerar',cod,'--pasta',cofre],capture_output=True,text=True)
    m=re.search(r'eyJ[\w-]+\.[\w-]+\.[\w-]+',s.stdout) or re.search(r'[\w-]{20,}\.[\w-]{20,}(\.[\w-]{20,})?',s.stdout); ok('codigo de ativacao gerado',bool(m),s.stderr[:200]); return m.group(0) if m else ''
def ativa(tok):
    toca('Código de ativação',espera=2); campo=''
    for _ in range(4):
        for i in range(0,len(tok),20): sh(f"input text '{tok[i:i+20]}'"); time.sleep(.3)
        time.sleep(2); campo=next((n.get('text') or '' for n in nos() if n.get('class')=='android.widget.EditText'),'')
        if campo==tok: break
        print('  digitacao incompleta:',len(campo),'de',len(tok)); sh('input keycombination 113 29'); sh('input keyevent 67'); time.sleep(1)
    ok('codigo digitado inteiro',campo==tok!=''); sh('input keyevent 111'); time.sleep(2); toca('Ativar',ultimo=True,espera=5)
def manifesto(apk,meta,cofre,saida,*ref):
    os.makedirs('mf',exist_ok=True); apk=shutil.copy(apk,'mf/android-app-release.apk'); meta=shutil.copy(meta,'mf/output-metadata.json')
    s=subprocess.run(['java','-cp','apk/ferramenta/*','com.barberflow.licensetool.MainKt','atualizacao-manifesto','--apk',apk,'--metadata',meta,'--url','https://10.0.2.2/app.apk','--dias','120',*ref,'--saida',saida,'--pasta',cofre],capture_output=True,text=True)
    ok('manifesto de ensaio assinado: '+saida,s.returncode==0,(s.stdout+s.stderr)[-250:] if s.returncode else '')
def procura():
    instalacao('Atualizações'); topo(); print('  painel:',txt()[:14])
    for b in ('Procurar atualização','Tentar de novo'):
        if acha(b): toca(b,rolar=0,espera=10); break
    t=txt(); print('  resposta:',t[:14]); return t

