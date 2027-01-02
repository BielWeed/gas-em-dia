# O caminho inteiro so por numeros: cliente de mentira conversa com o robo de verdade e o dono toca nos botoes do app.
exec(open('ensaio/base.py',encoding='utf8').read())
import json,base64
F='com.whatsapp.w4b/.Cmd'
def b64(t): return base64.b64encode(t.encode()).decode()
def falas(chat=None):
    l=[]
    for x in adb('logcat','-d','-s','FALSO:I','-v','raw').split('\n'):
        if x.startswith('{'):
            try: d=json.loads(x)
            except ValueError: continue
            if chat is None or d['chat']==chat: l.append(d)
    return l
def robo(chat): return [d['texto'] for d in falas(chat) if d['de']=='ROBO']
U={}; NOME={}
def manda(chat,t): sh(f"am broadcast -f 32 -n {F} --es op msg --es chat {chat} --es nome '{NOME[chat]}' --es b64 {b64(t)}")
def diz(chat,t,s=50,quieto=False):
    n=len(robo(chat)); time.sleep(3.2); manda(chat,t); f=time.time()+s
    while time.time()<f:
        time.sleep(1); r=robo(chat)
        if len(r)>n:
            U[chat]=r[-1]; print(f'  {NOME[chat]}: {t}\n    ROBO: '+r[-1].replace('\n\n','\n').replace('\n',' / '),flush=True); return r[-1]
    print(f'  {NOME[chat]}: {t}\n    (sem resposta em {s}s)',flush=True)
    if not quieto: ok(f'robo responde a {NOME[chat]}: {t}',False)
    return ''
DIG=str.maketrans({'\ufe0f':None,'\u20e3':None})
def opcoes(t):
    d={}
    for l in t.split('\n'):
        m=re.match(r'((?:[0-9]\ufe0f?\u20e3)+|\U0001F51F)\s*(.*)',l.strip())
        if m: d['10' if m.group(1)=='\U0001F51F' else m.group(1).translate(DIG)]=m.group(2)
    return d
def aperta(chat,rotulo):
    """Acha na ultima tela a opcao com este texto e manda SO o numero dela."""
    n=next((k for k,v in opcoes(U[chat]).items() if rotulo.lower() in v.replace('*','').lower()),None)
    if n is None: ok(f'a tela de {NOME[chat]} mostra a opcao "{rotulo}"',False,list(opcoes(U[chat]).items())); return ''
    return diz(chat,n)
def tem(nome,t,*xs): limpo=t.replace('*','').replace('\xa0',' '); ok(nome,bool(t) and all(x.lower() in limpo.lower() for x in xs),'' if all(x.lower() in limpo.lower() for x in xs) else f'faltou {[x for x in xs if x.lower() not in limpo.lower()]}')
def errado(chat,onde,n='99'):
    antes=opcoes(U[chat]); r=diz(chat,n); ok(f'{onde}: numero que nao existe repete as opcoes',bool(antes) and set(antes)<=set(opcoes(r)))
def pedido(nome): return sql(f"select status||'|'||totalCents||'|'||paymentMethod||'|'||coalesce(cashChangeForCents,'')||'|'||neighborhoodName||'|'||deliveryAddress from orders where customerNameSnapshot='{nome}' order by orderNumber desc limit 1")
def quantos(nome): return sql(f"select count(*) from orders where customerNameSnapshot='{nome}'")
def itens(nome): return sh(f"sqlite3 /data/data/{P}/databases/gas-em-dia.db \"select quantity||' '||productNameSnapshot||' leva vazio '||coalesce(customerBringsDeposit,'-') from order_items where orderId=(select id from orders where customerNameSnapshot='{nome}' order by orderNumber desc limit 1)\"").replace('\n',' + ')
def estado(nome,esp,s=20):
    f=time.time()+s
    while time.time()<f:
        if pedido(nome).startswith(esp+'|'): return True
        time.sleep(2)
    return False
def abre_pedidos(): reabre(); toca('Pedidos',rolar=0,ultimo=True,espera=3); topo()
def dono(nome,botao,esp):
    abre_pedidos(); toca(nome,exato=False,espera=4); foto(f'dono-{nome.split()[0]}-{esp}'); print('   tela do dono:',txt()[:40]); toca(botao,ultimo=True,rolar=5,espera=4)
    ok(f'dono toca em "{botao}" e o pedido de {nome} muda',estado(nome,esp),pedido(nome))

adb('wait-for-device',t=300)
for _ in range(120):
    if sh('getprop sys.boot_completed')=='1': break
    time.sleep(3)
time.sleep(20); adb('root'); time.sleep(5); adb('wait-for-device'); sh('service call alarm 3 s16 America/Sao_Paulo')
# Segunda-feira, 10h: a loja de exemplo esta aberta e a hora da rodada nao muda o resultado.
sh('settings put global auto_time 0; settings put global auto_time_zone 0; cmd alarm set-time 1799067600000; date 010410002027.00'); print(sh('date'))
adb('push','revenda-pronta.json','/sdcard/Download/revenda-pronta.json'); sh('content call --uri content://media --method scan_volume --arg external_primary')
sh('logcat -G 8M')
print('===== PREPARO'); print(instala('apk/falso.apk')); print(instala(V1)); ok('e a 1.0.0',versao()=='1.0.0',versao())
for x in (P,'com.whatsapp.w4b'): sh(f'pm grant {x} android.permission.POST_NOTIFICATIONS')
sh(f'dumpsys deviceidle whitelist +{P}'); abre(); restaura('revenda-pronta.json'); ativa(gera(codigo())); ok('ativado',len(ativ())==64)
sh(f'cmd notification allow_listener {P}/com.barberflow.app.messaging.WhatsAppNotificationService'); reabre(); toca('Instalação',rolar=0,espera=4); toca('Ligar o robô',espera=4); foto('robo-1'); print(txt()[:40])
if acha('Aceito'): toca('Aceito',espera=4)
toca('Ligar o robô agora',rolar=6,espera=6); foto('robo-2'); print(txt()[:40]); reabre(); print('inicio:',txt()[:25])
NOME.update({'71':'Lara Teste','72':'Davi Teste','73':'Bia Teste','74':'Caio Teste'})

print('===== 1. PEDIDO COMPLETO: troca do vazio, entrega, dinheiro com troco'); c='71'
tem('oi: pede o nome',diz(c,'oi'),'nome'); tem('nome: mostra os produtos',diz(c,'Lara'),'Gás P13'); errado(c,'produtos')
tem('escolhe o botijao',aperta(c,'Gás P13'),'quantos'); tem('quantidade',diz(c,'1'),'vazio'); errado(c,'vazio')
r=aperta(c,'Sim, tenho'); tem('com vazio: preco da troca',r,'120,00','Só isso'); errado(c,'carrinho')
tem('so isso: pergunta o bairro',aperta(c,'Só isso'),'bairro'); errado(c,'bairro'); tem('bairro: pergunta a rua',aperta(c,'Boa Vista'),'rua')
tem('rua: pergunta o pagamento',diz(c,'Rua das Flores, 120'),'pagar'); errado(c,'pagamento'); tem('dinheiro: pergunta o troco',aperta(c,'Dinheiro'),'troco')
r=diz(c,'200'); tem('resumo com taxa e troco',r,'120,00','5,00','125,00','200,00','75,00','Confirmar'); errado(c,'resumo'); ok('nada gravado antes de confirmar',quantos('Lara')=='0',quantos('Lara'))
tem('confirma com 1',aperta(c,'Confirmar'),'anotado'); p=pedido('Lara'); ok('pedido gravado certo',p=='NEW|12500|CASH|20000|Boa Vista|Rua das Flores, 120',p); ok('item gravado com o vazio',itens('Lara').startswith('1 Gás P13') and itens('Lara').endswith('1'),itens('Lara'))
tem('3 depois do pedido: andamento',diz(c,'3'),'recebido')
sh('cmd statusbar expand-notifications'); time.sleep(3); foto('aviso-pedido'); av=txt(); print('   avisos:',av[:30]); ok('dono e avisado do pedido novo',any('edido' in x for x in av)); sh('cmd statusbar collapse')
abre_pedidos(); foto('dono-lista'); print('   lista do dono:',txt()[:45]); toca('Aceitar',espera=5); ok('dono aceita na lista',estado('Lara','ACCEPTED'),pedido('Lara')); tem('cliente ve aceito',diz(c,'3'),'pedido'); print()
dono('Lara','Saiu para entrega','OUT_FOR_DELIVERY'); tem('cliente ve que saiu',diz(c,'3'),'saiu'); dono('Lara','Entregue','DELIVERED')
print('===== 2. PEDIDO REPETIDO'); tem('oi de novo: menu',diz(c,'oi'),'Repetir último pedido','Falar com a loja'); errado(c,'menu principal')
tem('repetir mostra o ultimo',aperta(c,'Repetir'),'Gás P13','Rua das Flores, 120'); errado(c,'repetir'); r=aperta(c,'Pedir de novo'); print('   etapa:',opcoes(r))
if 'vazio' in r: r=aperta(c,'Sim, tenho')
tem('repetir: pagamento',r,'pagar'); tem('pix: resumo',aperta(c,'Pix'),'Pix','Confirmar'); tem('confirma a repeticao',aperta(c,'Confirmar'),'anotado'); ok('dois pedidos da Lara, o novo no Pix',quantos('Lara')=='2' and pedido('Lara').startswith('NEW|12500|PIX|'),pedido('Lara'))
print('===== 3. SEM TODOS OS VAZIOS, MUDA QUANTIDADE, RETIRA, DEPOIS ENTREGA, CARTAO'); c='72'; diz(c,'oi'); diz(c,'Davi'); aperta(c,'Gás P13')
tem('tres botijoes: quantos vazios',diz(c,'3'),'quantos','vazios'); tem('um vazio so',diz(c,'1'),'Só isso'); print('   carrinho:',U[c].replace('\n',' / '))
tem('mudar quantidade',aperta(c,'Mudar quantidade'),'número'); r=diz(c,'2')
if 'vazio' in r and 'Só isso' not in r: r=diz(c,'1')
tem('dois botijoes',r,'2x Gás P13','Só isso'); tem('acrescenta agua',aperta(c,'Água'),'quantos'); r=diz(c,'1'); r=aperta(c,'Não tenho') if 'vazio' in r else r; tem('agua no pedido',r,'Água 20 L'); r=aperta(c,'Tirar o último'); ok('tirar o ultimo tira a agua','água 20 l, r$ 1' not in r.lower().split('quer mais')[0],r[:200])
r=aperta(c,'Só isso'); R='buscar na loja' in r
if R: tem('retirada: pagamento',aperta(c,'buscar na loja'),'pagar')
else: print('   esta loja nao aceita retirada'); aperta(c,'Centro'); diz(c,'Rua do Sol, 10')
r=aperta(c,'Cartão'); tem('resumo no cartao',r,'Cartão','Confirmar')
if R: tem('troca retirada por entrega',aperta(c,'Quero que entregue'),'bairro'); aperta(c,'Centro'); r=diz(c,'Rua do Sol, 10'); r=aperta(c,'Cartão') if 'pagar' in r else r
tem('muda o pagamento no resumo',aperta(c,'Mudar pagamento'),'pagar'); tem('volta ao resumo',aperta(c,'Cartão'),'Rua do Sol, 10','Confirmar'); tem('confirma',aperta(c,'Confirmar'),'anotado'); print('   gravado:',pedido('Davi'),'|',itens('Davi')); ok('pedido do Davi gravado',quantos('Davi')=='1' and 'CARD' in pedido('Davi'))
print('===== 4. VOLTAR E DESISTIR COM 0, E FALAR COM A LOJA'); c='73'; diz(c,'oi'); diz(c,'Bia'); aperta(c,'Gás P13'); diz(c,'1'); tem('nao tem vazio: cobra o botijao',aperta(c,'Não tenho'),'320,00'); aperta(c,'Só isso'); aperta(c,'Centro'); diz(c,'Rua da Lua, 7'); aperta(c,'Pix')
tem('0 no resumo: menu',diz(c,'0'),'Ver produtos','Falar com a loja'); ok('desistir nao grava pedido',quantos('Bia')=='0'); tem('ver produtos recomeca vazio',aperta(c,'Ver produtos'),'Gás P13'); tem('0 nos produtos: menu',diz(c,'0'),'Falar com a loja')
tem('falar com a loja',aperta(c,'Falar com a loja'),'avisei'); time.sleep(3); sh('cmd statusbar expand-notifications'); time.sleep(3); foto('aviso-atendente'); av=txt(); print('   avisos:',av[:40]); ok('dono e avisado de quem chama',any('Bia' in x for x in av))
r=diz(c,'1',s=20,quieto=True); print('   robo com a loja chamada:',r[:120] or 'calado')
B='Já atendi, devolver ao robô'; sh('cmd statusbar expand-notifications'); time.sleep(3)
for _ in range(4):
    if acha(B,False): break
    n=next((n for n in nos() if n.get('resource-id','').endswith('expand_button')),None)
    if n: x1,y1,x2,y2=map(int,re.findall(r'\d+',n['bounds'])); sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}')
    time.sleep(3)
foto('aviso-aberto'); print('   aviso aberto:',txt()[:40]); toca(B,exato=False,rolar=0,espera=6); foto('aviso-depois'); ok('o aviso sai depois do toque',not any(B in x for x in txt())); sh('cmd statusbar collapse')
tem('o robo volta a atender',diz(c,'oi'),'1' if False else 'Bia')
print('===== 5. VALE, E O DONO RECUSA'); c='74'; diz(c,'oi'); diz(c,'Caio'); aperta(c,'Gás P13'); diz(c,'1'); aperta(c,'Sim, tenho'); aperta(c,'Só isso'); aperta(c,'Centro'); diz(c,'Rua do Rio, 3'); tem('vale no resumo',aperta(c,'Vale'),'Vale','Confirmar'); tem('confirma com vale',aperta(c,'Confirmar'),'anotado'); print('   gravado:',pedido('Caio'))
abre_pedidos(); toca('Caio',exato=False,espera=4); print('   tela:',txt()[:45]); toca('Cancelar pedido',rolar=8,espera=4); foto('dono-cancelar'); print('   pergunta:',txt()[:30]); toca('Confirmar cancelamento',rolar=3,ultimo=True,espera=4); ok('dono cancela',estado('Caio','CANCELLED'),pedido('Caio')); tem('cliente ve cancelado',diz(c,'3'),'cancel')
cr=sh('logcat -d -b crash'); ok('sem travamento',P not in cr,cr[:400] if P in cr else ''); ok('sem congelamento',sh(f'logcat -d -b events | grep -c "am_anr.*{P}"')=='0')
print('ROTEIRO PASSOU' if not RUIM else f'ROTEIRO COM ERRO: {RUIM}'); sys.exit(1 if RUIM else 0)
