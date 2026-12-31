# Telas do Gas em Dia para o FigCraft: python -X utf8 desenho.py saida.json
import json,sys
from base_tela import *
T=[];H=780;OK="#1E6B47";OKF="#DFF0E6";AM="#7A3416";AMF="#FFF4E5";AMB="#E8A23A"
def tela(nome):
    q=Tela(nome,len(T)*400,1.0,H); T.append(q); return q
def abas(q,i):
    q.ret(0,H-64,360,64,"#FFFFFF",BD)
    for k,a in enumerate(ABAS):
        if k==i: q.ret(k*90+13,H-54,64,28,VC,None,14)
        q.txt(k*90,H-49,a,12,700 if k==i else 400,VD if k==i else CZ,90,"CENTER")
def inst(q):
    q.ret(232,40,104,38,"#FFFFFF",CT,19); q.txt(232,50,"Instalação",13,600,TX,104,"CENTER")
def pil(q,x,y,t,c,f,w=None):
    w=w or larg(t,12,600)+22; q.ret(x,y,w,26,f,None,13); q.txt(x,y+5,t,12,600,c,w,"CENTER"); return w
def bot(q,x,y,w,t,cheio=True):
    q.ret(x,y,w,44,VD if cheio else "#FFFFFF",None if cheio else VD,12); q.txt(x,y+12,t,14,700,"#FFFFFF" if cheio else VD,w,"CENTER")
# 1 Pedidos
a=tela("1 Pedidos"); a.topo("Pedidos",False); inst(a)
w=pil(a,24,a.y-4,"Robô ligado",OK,OKF); pil(a,32+w,a.y-4,"Aberta até 19:00",OK,OKF); a.y+=34
a.ret(24,a.y,312,96,"#16213F",None,16)
for x,n,r in((40,"14","pedidos hoje"),(150,"R$ 1.835","vendido")): a.txt(x,a.y+12,n,22,700,"#FFFFFF",170); a.txt(x,a.y+42,r,12,400,"#B7C1DC",120)
a.txt(40,a.y+68,"13 gás P13 e 6 água 20 L. Voltam 16 vazios",12,500,"#FFFFFF",290); a.y+=106
a.rot("NOVO, ESPERANDO VOCÊ")
y=a.y; a.ret(24,y,312,218,"#FFFFFF",VD,16); a.txt(40,y+12,"#42, 10:14, agora mesmo",12,400,CZ,200)
a.txt(40,y+32,"Maria",18,700,TX,200); a.txt(200,y+32,"R$ 120,00",18,700,TX,120,"RIGHT")
a.txt(40,y+60,"1 gás P13",16,500,TX,270); pil(a,40,y+86,"Trazer 1 vazio",AM,AMF)
a.txt(40,y+118,"Rua das Flores, 120, Centro",13,400,CZ,270)
a.txt(40,y+136,"Dinheiro. Levar R$ 30,00 de troco",13,400,CZ,270)
bot(a,40,y+160,180,"Aceitar"); bot(a,228,y+160,92,"Recusar",False); a.y=y+228
a.rot("NA RUA")
y=a.y; a.ret(24,y,312,70,"#FFFFFF",BD,16); a.txt(40,y+12,"João, 2 água 20 L",16,500,TX,190); a.txt(40,y+36,"Pix conferido",13,400,CZ,180); a.ret(226,y+15,94,40,VC,None,12); a.txt(226,y+26,"Entregue",13,700,VD,94,"CENTER")
abas(a,0)
# 2 Pedido
b=tela("2 Pedido aberto"); b.topo("Pedido #42"); b.txt(24,b.y-4,"Maria, aceito às 10:15",13,400,CZ); b.y+=18
b.rot("LEVAR"); b.grupo([("1 gás P13","R$ 120,00 com troca","-")]); 
y=b.y; b.ret(24,y,312,52,AMF,AMB,14); b.txt(40,y+15,"Trazer de volta 1 botijão vazio",15,600,AM,280); b.y+=62
b.rot("ENTREGAR EM"); b.grupo([("Rua das Flores, 120","Centro. Portão azul","-")]); b.mais("Abrir no mapa")
b.rot("RECEBER"); b.grupo([("R$ 120,00 em dinheiro","Cliente paga com R$ 150. Levar R$ 30,00 de troco","-")])
y=H-190; bot(b,24,y,312,"Mandar para o entregador",False); bot(b,24,y+54,312,"Avisar a Maria que saiu"); b.txt(24,y+110,"Cancelar pedido",14,600,ER,312,"CENTER")
b.txt(24,y+142,"O aviso abre pronto no WhatsApp. Você só toca em enviar.",12,400,CZ,312,"CENTER")
# 3 Produtos
c=tela("3 Produtos"); c.topo("Produtos",False); inst(c)
def prod(q,n,p,v,lig=True):
    y=q.y; q.ret(24,y,312,84,"#FFFFFF",BD,16); q.txt(40,y+12,n,16,600,TX if lig else CZ,220); q.txt(40,y+34,p,15,600,VD if lig else CZ,220); q.txt(40,y+56,v,13,400,CZ if lig else ER,226)
    q.ret(276,y+28,48,28,"#2E8B57" if lig else "#D9D3C9",None,14); q.ret(300 if lig else 280,y+32,20,20,"#FFFFFF",None,10); q.y+=94
c.rot("GÁS"); prod(c,"Gás P13 (cozinha)","R$ 120,00 na troca","Com o botijão: R$ 320,00"); prod(c,"Gás P45","R$ 480,00 na troca","Só com troca"); prod(c,"Gás P5","R$ 75,00 na troca","Acabou. O robô não vende",False)
c.rot("ÁGUA"); prod(c,"Água 20 L","R$ 15,00 na troca","Com o galão: R$ 40,00")
c.ret(170,H-126,166,50,VD,None,16); c.txt(170,H-111,"+ Produto",15,700,"#FFFFFF",166,"CENTER"); abas(c,1)
# 4 Um produto
d=tela("4 Um produto"); d.topo("Gás P13 (cozinha)"); d.campo("Nome","Gás P13 (cozinha)"); d.campo("Preço na troca","R$ 120,00","Para quem entrega o botijão vazio.")
d.rot("QUEM NÃO TEM O BOTIJÃO VAZIO"); d.grupo([("Vender com o botijão","Desligue para vender só na troca","lig")]); d.campo("Preço do botijão","R$ 200,00","O robô soma: R$ 320,00 com o botijão.")
d.rot("ESTOQUE"); d.grupo([("Contar os cheios","Restam 22. No zero, o robô para de vender","lig")]); d.botao("Salvar")
# 5 Revenda
e=tela("5 Revenda"); e.topo("Revenda",False); inst(e); e.rot("ENTREGA"); e.grupo([("Bairros e taxas","4 bairros, de grátis a R$ 8"),("Tempo de entrega","30 a 45 min"),("Retirar na loja","Sem taxa","lig")])
e.rot("PAGAMENTO"); e.grupo([("Pix","Chave: gasdoze@exemplo.com","lig"),("Cartão na maquininha",None,"lig"),("Dinheiro com troco",None,"lig"),("Vale Gás do Povo","O vale paga o gás. A taxa é à parte","des")])
e.rot("ATENDIMENTO"); e.grupo([("Dias e horários","Seg a sáb, 7h às 19h")]); abas(e,3)
# 6 Primeiro uso
f=tela("6 Primeiro uso"); f.txt(24,40,"1 de 3",13,500,CZ); f.txt(24,62,"O que você vende?",26,700); f.txt(24,102,"Marque e ponha o preço da troca.",14,400,CZ); f.y=136
for n,p,m in (("Gás P13","R$ 120,00",1),("Gás P45","R$ 480,00",1),("Gás P20","",0),("Gás P8","",0),("Gás P5","",0),("Água 20 L","R$ 15,00",1)):
    y=f.y; f.ret(24,y,312,62,"#FFFFFF",VD if m else BD,14); f.ret(40,y+20,22,22,VD if m else "#FFFFFF",None if m else CT,6)
    if m: f.txt(40,y+21,"✓",14,700,"#FFFFFF",22,"CENTER"); f.ret(214,y+10,108,42,"#FFFFFF",CT,10); f.txt(226,y+22,p,14,500,TX,92)
    f.txt(76,y+20,n,16,500,TX,130); f.y+=70
f.txt(24,f.y+6,"Carvão, mangueira ou outro produto você coloca depois.",13,400,CZ); f.botao("Continuar")
for q in T:
    if q.y>H-64: print(q.nome,"passa:",q.y)
json.dump(dict(name="Gas em Dia",schemaVersion=0,document=dict(id="0:0",name="Document",type="DOCUMENT",children=[dict(id="0:1",name="Telas",type="CANVAS",backgroundColor=cor("#CDD2DC"),children=[q.no() for q in T])]),components={},styles={}),open(sys.argv[1],"w",encoding="utf-8"),ensure_ascii=False)
