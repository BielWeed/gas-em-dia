"""Gera revenda-pronta.json: uma revenda de gás INVENTADA que parece já estar em uso, para testar o aplicativo.

Uso: python modelos/gerar_revenda_pronta.py [AAAA-MM-DD [HH:MM ARQUIVO]]
A data é o "hoje" do exemplo; sem ela, a do computador. Com a hora, os pedidos de hoje ficam todos antes dela, a loja
atende 24 horas (dá para testar em qualquer horário) e o resultado vai para ARQUIVO.
O histórico tem 6 semanas de entregas e três pedidos em andamento hoje. Mesma data, mesmo arquivo.
"""
import json, random, sys, uuid
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

HOJE = date.fromisoformat(sys.argv[1]) if len(sys.argv) > 1 else date.today()
AGORA = int(sys.argv[2][:2]) * 60 + int(sys.argv[2][3:]) if len(sys.argv) > 2 else None
FUSO = timezone(timedelta(hours=-3))  # Brasília, sem horário de verão
SORTE = random.Random(20261230)
BASE = uuid.UUID("0c8e7a52-91b4-4d0f-9d6e-5a1f3b7c2e90")
novo_id = lambda texto: str(uuid.uuid5(BASE, texto))
ms = lambda dia, minuto: int((datetime(dia.year, dia.month, dia.day, tzinfo=FUSO) + timedelta(minutes=minuto)).timestamp() * 1000)

# nome, observação, preço na troca, preço do vasilhame (None = não tem; 0 = só na troca), estoque contado
PRODUTOS = [
    ("Gás P13", "cozinha", 12000, 20000, 46), ("Gás P45", "", 45000, 0, 6), ("Gás P20", "empilhadeira", 24000, 0, None),
    ("Gás P5", "", 7500, 15000, 4), ("Água 20 L", "", 1500, 3000, 38), ("Carvão 5 kg", "", 2500, None, 12),
    ("Mangueira com registro", "", 4500, None, None),
]
categoria = novo_id("categoria")
produtos, variantes, venda = [], [], {}
for n, (nome, obs, preco, vasilhame, estoque) in enumerate(PRODUTOS):
    p, v = novo_id(f"produto/{nome}"), novo_id(f"unidade/{nome}")
    produtos.append(dict(id=p, categoryId=categoria, name=nome, description=obs, isCombo=0, isAlcoholic=0, temperatureApplies=0,
                         inStock=1, active=1, sortOrder=n))
    variantes.append(dict(id=v, productId=p, label="Unidade", naturalPriceCents=preco, coldPriceCents=None, naturalInStock=1, coldInStock=1,
                          hasReturnableDeposit=int(vasilhame is not None), depositPriceCents=vasilhame or 0, active=1, sortOrder=0,
                          stockCount=estoque, stockSetAt=None if estoque is None else ms(HOJE, 7 * 60 if AGORA is None else 0)))
    venda[nome] = (p, v, preco, vasilhame)

BAIRROS = [("Centro", 0), ("Boa Vista", 500), ("Jardim América", 500), ("Vila Nova", 800), ("Santa Mônica", 1000)]
bairros = [dict(id=novo_id(f"bairro/{nome}"), name=nome, deliveryFeeCents=taxa, sortOrder=n, active=1, isPickup=0) for n, (nome, taxa) in enumerate(BAIRROS)]
bairros.append(dict(id=novo_id("bairro/retirada"), name="Retirar na loja", deliveryFeeCents=0, sortOrder=99, active=1, isPickup=1))

# Sobrenome "Exemplo" em todos e DDD 00, que não existe: nenhum telefone pode ser de alguém.
NOMES = ("Ana Bruno Carla Daniel Elisa Fábio Gisele Hugo Irene Jonas Kátia Lucas Marta Nelson Olívia Paulo Queila Rafael Sônia Tiago "
         "Úrsula Vítor Wilma Yago Zilda Aldo Bete Caio Dora Edu").split()
RUAS = ["Rua das Flores", "Rua do Sol", "Avenida Brasil", "Rua Sete", "Rua das Palmeiras", "Travessa da Paz"]
clientes = []
for n, nome in enumerate(NOMES, 1):
    b = SORTE.choice(bairros[:-1])
    clientes.append(dict(
        id=novo_id(f"cliente/{n}"), name=f"{nome} Exemplo", phone=f"(00) 90000-00{n:02d}", source=None, nameConfirmed=1,
        savedAddress=f"{SORTE.choice(RUAS)}, {SORTE.randint(10, 990)}", savedReference=SORTE.choice(["", "", "portão azul", "casa dos fundos", "perto da padaria"]),
        savedNeighborhoodId=b["id"], age18ConfirmedAt=None, lgpdNoticeShownAt=ms(HOJE - timedelta(days=45), 600),
        createdAt=ms(HOJE - timedelta(days=45), 600 + n), lastOrderAt=None, anonymizedAt=None))
bairro = {b["id"]: b for b in bairros}

pedidos, itens, eventos = [], [], []


def pedido(dia, minuto, cliente, situacao, cesta, pagamento, ritmo=1.0):
    numero = len(pedidos) + 1
    pid, criado = novo_id(f"pedido/{numero}"), ms(dia, minuto)
    linhas, vale = [], 0
    for nome, quantos, na_troca in cesta:
        p, v, preco, vasilhame = venda[nome]
        if vasilhame == 0:
            na_troca = True
        cobra = vasilhame is not None and not na_troca
        linhas.append(dict(
            id=f"{pid}:{len(linhas)}", orderId=pid, productId=p, variantId=v, productNameSnapshot=nome, variantLabelSnapshot="Unidade", temperature="NONE",
            quantity=quantos, unitPriceCents=preco, lineTotalCents=preco * quantos, isAlcoholicSnapshot=0,
            hasReturnableDepositSnapshot=int(vasilhame is not None), customerBringsDeposit=None if vasilhame is None else int(na_troca),
            depositUnitCentsSnapshot=vasilhame or 0, depositLineTotalCents=(vasilhame or 0) * quantos if cobra else 0))
        if nome == "Gás P13" and na_troca:
            vale = preco
    if pagamento == "GAS_VOUCHER" and not vale:
        pagamento = "PIX"
    b = bairro[cliente["savedNeighborhoodId"]]
    subtotal, vasilhames = sum(i["lineTotalCents"] for i in linhas), sum(i["depositLineTotalCents"] for i in linhas)
    total = subtotal + vasilhames + b["deliveryFeeCents"]
    nota = (total // 5000 + 1) * 5000
    aceito, saiu, entregue = ms(dia, minuto + 3 * ritmo), ms(dia, minuto + 12 * ritmo), ms(dia, minuto + SORTE.randint(28, 44) * ritmo)
    passos = ["NEW", "ACCEPTED", "OUT_FOR_DELIVERY", "DELIVERED"]
    ate = -1 if situacao == "CANCELLED" else passos.index(situacao)
    primeiro = all(o["clientId"] != cliente["id"] for o in pedidos)
    pedidos.append(dict(
        id=pid, orderNumber=numero, clientId=cliente["id"], conversationId=None, status=situacao, subtotalCents=subtotal, depositTotalCents=vasilhames,
        deliveryFeeCents=b["deliveryFeeCents"], totalCents=total, paymentMethod=pagamento,
        cashChangeForCents=nota if pagamento == "CASH" and SORTE.random() < 0.6 else None, pixPrepayRequired=0, neighborhoodId=b["id"],
        neighborhoodName=b["name"], deliveryAddress=cliente["savedAddress"], deliveryReference=cliente["savedReference"], hasLocationPin=0,
        customerNameSnapshot=cliente["name"], customerPhoneSnapshot=cliente["phone"], isNewCustomer=int(primeiro), containsAlcohol=0,
        age18ConfirmedAt=None, needsBottleExchange=int(any(i["customerBringsDeposit"] == 1 for i in linhas)), estimatedDeliveryLabel="30 a 45 min",
        createdAt=criado, acceptedAt=aceito if ate >= 1 else None, dispatchedAt=saiu if ate >= 2 else None, deliveredAt=entregue if ate >= 3 else None,
        cancelledAt=aceito if situacao == "CANCELLED" else None, cancelReason="Cliente desistiu" if situacao == "CANCELLED" else None,
        voucherCents=vale if pagamento == "GAS_VOUCHER" else 0))
    itens.extend(linhas)
    eventos.append(dict(id=f"created:{pid}", kind="ORDER_CREATED", orderId=pid, occurredAt=criado))
    cliente["lastOrderAt"] = criado


CESTAS = [([("Gás P13", 1, True)], 50), ([("Gás P13", 1, True), ("Água 20 L", 1, True)], 12), ([("Água 20 L", 2, True)], 16), ([("Gás P13", 2, True)], 5),
          ([("Gás P13", 1, False)], 4), ([("Água 20 L", 1, False)], 4), ([("Gás P45", 1, True)], 4), ([("Carvão 5 kg", 2, True)], 3),
          ([("Mangueira com registro", 1, True)], 2)]
PAGAMENTOS = (["PIX", "CASH", "CARD", "GAS_VOUCHER"], [45, 25, 20, 10])
sorteia = lambda: SORTE.choices([c for c, _ in CESTAS], [p for _, p in CESTAS])[0]
for atras in range(42, 0, -1):
    dia = HOJE - timedelta(days=atras)
    quantos = SORTE.randint(3, 5) if dia.isoweekday() == 7 else SORTE.randint(7, 12)
    fim = 12 * 60 if dia.isoweekday() == 7 else 18 * 60
    for minuto in sorted(SORTE.sample(range(8 * 60, fim, 7), quantos)):
        pedido(dia, minuto, SORTE.choice(clientes), "CANCELLED" if SORTE.random() < 0.05 else "DELIVERED", sorteia(), SORTE.choices(*PAGAMENTOS)[0])
# Hoje: três já entregues cedo e um pedido em cada situação, para a tela de Pedidos abrir cheia.
RITMO = 1.0 if AGORA is None else max(0.0, min(1.0, (AGORA - 1) / 90))
for minuto, c, situacao, cesta, pagamento in [
    (485, 3, "DELIVERED", CESTAS[0][0], "PIX"), (502, 8, "DELIVERED", CESTAS[2][0], "CARD"), (520, 12, "DELIVERED", CESTAS[1][0], "CASH"),
    (548, 5, "OUT_FOR_DELIVERY", CESTAS[0][0], "GAS_VOUCHER"), (561, 17, "ACCEPTED", CESTAS[3][0], "CARD"),
    (569, 21, "NEW", [("Gás P13", 1, True), ("Água 20 L", 2, False)], "CASH"),
]:
    pedido(HOJE, minuto if AGORA is None else int(AGORA - (575 - minuto) * RITMO), clientes[c], situacao, cesta, pagamento, RITMO)

tabelas = dict(
    clients=clientes, erased_clients=[], categories=[dict(id=categoria, name="Produtos", sortOrder=0, active=1)], products=produtos,
    product_variants=variantes, neighborhoods=bairros,
    store_settings=[dict(
        singleton=1, storeName="Gás Exemplo", isOpen=1, useSchedule=1, alcoholCutoffEnabled=0, alcoholStartMinute=480, alcoholEndMinute=1320,
        minOrderCents=0, estimatedDeliveryMinMinutes=30, estimatedDeliveryMaxMinutes=45, acceptPix=1, acceptCardOnDelivery=1, acceptCash=1,
        pixKey="gasexemplo@exemplo.com", pixHolderName="Gás Exemplo", newNumberPixFirst=0, maxOpenOrdersPerClient=2, maxUnitsPerItem=20,
        inactiveClientRetentionDays=365, nextOrderNumber=len(pedidos) + 1, cityDeliveryFeeCents=None, acceptGasVoucher=1, deliveryTimeConfigured=1)],
    store_hours=[dict(id=f"h{d}", dayOfWeek=d, openMinute=480 if AGORA is None else 0, closeMinute=1439 if AGORA is not None else 720 if d == 7 else 1140)
                 for d in range(1, 8)],
    orders=pedidos, order_items=itens, order_events=eventos, messaging_bindings=[],
    # Robô pausado: a cópia de teste não responde ninguém até quem testa ligar.
    bot_settings=[dict(singleton=1, paused=1, timezone="America/Sao_Paulo")],
    conversation_preferences=[dict(singleton=1, timeoutMinutes=30, stylePresetId="PADRAO")])
copia = dict(application="Gás em Dia", databaseVersion=1, exportedAt=f"{HOJE}T03:00:00Z", tables=tabelas, ownerMarks=[])
destino = Path(sys.argv[3]) if AGORA is not None else Path(__file__).with_name("revenda-pronta.json")
destino.write_text(json.dumps(copia, ensure_ascii=False, separators=(",", ":")), encoding="utf-8", newline="")

entregues = [o for o in pedidos if o["status"] == "DELIVERED"]
print(f"{destino.name}: {len(clientes)} clientes, {len(entregues)} entregas (R$ {sum(o['totalCents'] for o in entregues) / 100:.2f}), "
      f"{sum(o['status'] == 'CANCELLED' for o in pedidos)} cancelados, 3 em andamento")
