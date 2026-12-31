package com.barberflow.app.adega.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vazamento é segurança de gente: na dúvida o robô avisa, e nenhum pedaço da frase (preço, pedido) desfaz um sinal. */
class GasLeakSignsTest {
    private val signs = listOf(
        "tá vazando gás", "cheiro de gás", "tô sentindo um cheiro", "que cheiro é esse na cozinha", "o botijão tá chiando", "tá chiando muito aqui na cozinha",
        "tá saindo gás da mangueira", "tá saindo gás do registro", "tá saindo o gás do botijão", "o gás tá saindo sozinho", "tá saindo o gás todo", "gás escapando",
        "a mangueira tá saindo gás", "a cozinha tá pegando fogo e eu não sei o que fazer", "saiu fogo do botijão", "teve uma explosão aqui em casa agora",
        "minha mulher ficou tonta com o gás", "meu marido passou mal na cozinha", "tô com tontura", "minha filha desmaiou", "o botijão tá fazendo um barulho estranho",
        "tô sentindo gás na cozinha", "to sentindo gas aqui em casa", "a casa tá cheia de gás", "a cozinha ta cheia de gas", "o botijão tá perdendo gás", "sai gás do registro",
        "saiu gás do botijão quando troquei", "o gás tá saindo pela borracha", "o gás tá saindo pelo lado", "tá fugindo gás", "gás escapulindo", "escape de gás", "catinga de gás",
        "chiadinho no botijão", "estourou a mangueira do gás", "a mangueira soltou do botijão", "a mangueira furou", "não consigo fechar o registro do gás", "não consigo fechar o gás", "não dá pra fechar o gás", "mangueira solta do botijão", "o botijão tá em chamas",
        "fogo na cozinha", "tá vazando, passei água e sabão e borbulhou", "tá chiando, fiz o teste da água", "passei água com sabão e fez bolha, tá vazando",
        "tem um vazamento aqui e pedi água também", "tá vazando muito aqui, tem um galão de água do lado", "explodiu, joguei água", "incêndio, joguei água",
        "um cheiro forte na cozinha perto da torneira", "ta saindo gas na cozinha vcs entregam outro hoje?", "tá saindo gás desde hoje cedo o que eu faço?",
        "a água acabou tô com um cheiro forte em casa", "quero água também tem um cheiro estranho aqui", "o galão tá chiando", "o botijão tá furado", "a mangueira tá rachada",
        "cheiro ruim perto do fogão", "tem cheiro forte aqui, traz uma água também",
    )
    private val prices = listOf(
        "quanto custa uma nova?", "qual o preço?", "quanto tá o gás?", "quanto tá saindo o gás?", "a quanto?", "por quanto vocês trocam?", "qual o valor da entrega?",
        "vocês entregam hoje?", "me vê um gás", "quero 2 p13 na troca", "me vê uma água", "quero um galão", "manda 2 águas", "quero um galão de água", "me vê uma água mineral",
    )
    private val typos = listOf(
        "ta vazndo gas", "vazano gas", "vasando gaz", "vazamemto de gas", "ta vazado gas", "xero de gas", "chero de gas", "cherio de gas", "cheirano gas", "ta saino gas da mangera",
        "ta saindu gas do rejistro", "sain gas da mangueira vazando", "botijao xiando vazando", "butijao chiano", "gas escapano", "a mangeira ta vazando", "pegano fogo",
        "TA VAZANDO GAS", "TÁ SAINDO GÁS DA MANGUEIRA QUANTO CUSTA OUTRA", "to com xeiro de gaz qto e o botijao", "ta saindo gas da mangueira qnto custa",
    )
    private val sales = listOf(
        "quanto tá saindo o gás?", "quanto tá saindo o gás do botijão?", "quanto ta saindo o gas do botijao", "qto ta saindo o gas", "qnto tá saindo o gás hoje", "quanto é que tá saindo gás aí?",
        "quanto q ta saindo o gas do botijao", "tá saindo gás a quanto?", "por quanto tá saindo o gás do botijão?", "qual o valor que tá saindo o gás", "qual o preço que tá saindo o p13?",
        "tá saindo o gás pra entrega?", "o gás tá saindo a 120?", "tá saindo gás hoje?", "meu gás já tá saindo?", "meu gás já tá saindo", "já tá saindo o gás", "o gás já saiu?",
        "quanto custa a mangueira?", "quanto custa o registro?", "vende mangueira e registro?", "quanto tá saindo a troca da mangueira", "quanto tá o gás", "me vê um gás",
        "quero trocar o botijão", "botijão cheio de gás", "tenho 2 vazios", "o botijão tá vazio", "galão vazando", "água vazando do galão", "a água tá com cheiro ruim", "o galão que vocês trouxeram tá vazando", "tá vazando água", "tá vazando do galão", "tá vazando meu galão", "vazou meu galão", "coloquei a água no bebedouro, o galão tá vazando",
        "o gás tá saindo pelo mesmo preço?", "não dá pra fechar o gás por 110?", "não consigo fechar o gás nesse preço", "a água tem cheiro de cloro", "vocês vendem mangueira solta?", "a torneira do bebedouro tá vazando",
        "água com cheiro estranho", "tenho aqui um botijão cheio de gás", "quero um botijão cheio de gás aqui em casa", "sem fogo na cozinha", "sem cheiro",
        "gás do povo", "Rua do Fogo, 12", "Rua Chile, 30", "é pro casamento da minha filha", "tô saindo de casa, deixa na portaria", "tô saindo agora", "acabou o fogo do fogão",
    )

    @Test
    fun `cada sinal avisa`() = assertEquals(emptyList<String>(), signs.filterNot(::isGasLeak))

    @Test
    fun `pergunta de preco ou pedido na mesma frase nunca cala um sinal`() {
        val silent = signs.flatMap { sign ->
            prices.flatMap { p -> listOf("$sign, $p", "$p $sign", "$sign $p", "$p $sign!") }
        }.filterNot(::isGasLeak)
        assertTrue("${silent.size} caladas: ${silent.take(30)}", silent.isEmpty())
    }

    @Test
    fun `erro de digitacao, sem acento e em maiusculas avisa`() = assertEquals(emptyList<String>(), typos.filterNot(::isGasLeak))

    @Test
    fun `venda comum nao vira vazamento`() = assertEquals(emptyList<String>(), sales.filter(::isGasLeak))
}
