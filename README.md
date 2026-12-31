# Gás em Dia (nome provisório)

Aplicativo Android para revenda de gás e água: o robô atende no WhatsApp Business, confirma o pedido, e o dono entrega.
Sem servidor e sem IA. Nasceu da Adega Flow 0.4.62, copiada sem histórico.

- `android-app/`: o aplicativo. O código continua no pacote `com.barberflow.app`; o que identifica é o `applicationId` `com.gasemdia.app`.
- `licensing-core/`, `license-tool/`: código de ativação.
- `modelos/`: revenda inventada, já em uso, para testar o aplicativo ("Restaurar cópia").
- `docs/passo-a-passo-do-comprador.md`: o que o comprador recebe.
- `docs/desenho/`: telas (FigCraft). Desenho aprovado pelo dono em 30/12/2026.

`android-app/licensing-keys.json` traz só a chave pública de ativação do Gás em Dia (`gd-venda-2026-12`). A chave privada nunca entra no repositório.

Chave, senha e dado de cliente nunca entram aqui.
