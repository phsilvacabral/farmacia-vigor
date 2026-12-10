package com.farmaciavigor.app.ui.telas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.farmaciavigor.app.FarmaciaApp
import com.farmaciavigor.app.Navegador
import com.farmaciavigor.app.dados.Contagem
import com.farmaciavigor.app.ui.comum.Cabecalho
import com.farmaciavigor.app.ui.comum.CartaoBase
import com.farmaciavigor.app.ui.comum.SeletorOpcoes
import com.farmaciavigor.app.ui.comum.ehTablet
import com.farmaciavigor.app.ui.tema.AmbarAviso
import com.farmaciavigor.app.ui.tema.VerdeConfirmacao
import com.farmaciavigor.app.util.Formatos
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/** Cor dos homens nos gráficos (as mulheres usam o vermelho da marca). */
private val AzulMasculino = Color(0xFF41698F)

private enum class Periodo(val titulo: String) {
    MES("Este mês"),
    ANO("Este ano"),
    TUDO("Desde o início");

    /** Início do período em millis (0 = desde sempre). */
    fun desde(): Long {
        if (this == TUDO) return 0L
        val c = Calendar.getInstance()
        if (this == ANO) c.set(Calendar.MONTH, Calendar.JANUARY)
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
}

@Composable
internal fun AbaAnalises(@Suppress("UNUSED_PARAMETER") nav: Navegador, aoAbrirMenu: (() -> Unit)?) {
    val dao = (LocalContext.current.applicationContext as FarmaciaApp).banco.analiseDao()
    var periodo by rememberSaveable { mutableStateOf(Periodo.MES) }
    // O início do período é fixado ao trocar a opção (não a cada recomposição).
    val desde = remember(periodo) { periodo.desde() }

    val porSexo by dao.clientesPorSexo().collectAsState(initial = null)
    val nascimentos by dao.nascimentosDosClientes().collectAsState(initial = null)
    val datas by dao.datasDasAplicacoes().collectAsState(initial = null)
    val funcionarios by remember(desde) { dao.aplicacoesPorFuncionario(desde) }.collectAsState(initial = null)
    val injecoes by remember(desde) { dao.aplicacoesPorInjecao(desde) }.collectAsState(initial = null)
    val emAndamento by dao.tratamentosEmAndamento().collectAsState(initial = null)
    val concluidos by dao.tratamentosConcluidos().collectAsState(initial = null)
    val naoPagas by dao.aplicacoesNaoPagas().collectAsState(initial = null)

    val tablet = ehTablet()

    Column(Modifier.fillMaxSize()) {
        Cabecalho("Análises", aoAbrirMenu = aoAbrirMenu)
        Column(
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SeletorOpcoes(
                "Período das aplicações",
                Periodo.entries.map { it.titulo },
                periodo.titulo,
                { titulo -> periodo = Periodo.entries.first { it.titulo == titulo } },
            )

            // ----- Indicadores principais
            val listaDatas = datas.orEmpty()
            val noPeriodo = listaDatas.count { it >= desde }
            val mesPassado = remember(listaDatas) { contarMesPassado(listaDatas) }
            val indicadores = listOf<@Composable (Modifier) -> Unit>(
                { m ->
                    Indicador(
                        "Aplicações",
                        noPeriodo.toString(),
                        when (periodo) {
                            Periodo.MES -> "Mês passado: $mesPassado"
                            Periodo.ANO -> "Neste ano"
                            Periodo.TUDO -> "No total"
                        },
                        MaterialTheme.colorScheme.primary,
                        m,
                    )
                },
                { m -> Indicador("Em tratamento", (emAndamento ?: 0).toString(), "Tratamentos abertos", AmbarAviso, m) },
                { m -> Indicador("Concluídos", (concluidos ?: 0).toString(), "Tratamentos completos", VerdeConfirmacao, m) },
                { m ->
                    val n = naoPagas ?: 0
                    Indicador(
                        "Não pagas",
                        n.toString(),
                        if (n == 0) "Tudo em dia" else "Aplicações a receber",
                        if (n == 0) VerdeConfirmacao else MaterialTheme.colorScheme.error,
                        m,
                    )
                },
            )
            Grade(indicadores, colunas = if (tablet) 4 else 2)

            // ----- Rankings do período
            Grade(
                listOf(
                    { m -> CartaoRanking("Funcionário que mais aplicou", funcionarios, "aplicação", "aplicações", m) },
                    { m -> CartaoRanking("Injeção mais aplicada", injecoes, "aplicação", "aplicações", m) },
                ),
                colunas = if (tablet) 2 else 1,
            )

            // ----- Perfil dos clientes (todos os clientes ativos, sem período)
            Grade(
                listOf(
                    { m -> CartaoSexo(porSexo, m) },
                    { m -> CartaoIdade(nascimentos, m) },
                ),
                colunas = if (tablet) 2 else 1,
            )

            CartaoMensal(listaDatas)

            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Distribui os cartões em linhas de [colunas], todos da mesma altura dentro da linha. */
@Composable
private fun Grade(itens: List<@Composable (Modifier) -> Unit>, colunas: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        itens.chunked(colunas).forEach { linha ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            ) {
                linha.forEach { item -> item(Modifier.weight(1f).fillMaxHeight()) }
                repeat(colunas - linha.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Indicador(titulo: String, valor: String, legenda: String, cor: Color, modifier: Modifier) {
    CartaoBase(modifier) {
        Text(titulo, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(valor, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = cor)
        Spacer(Modifier.height(2.dp))
        Text(legenda, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TituloCartao(texto: String) {
    Text(texto, style = MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun TextoVazio(texto: String) {
    Text(texto, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Líder em destaque (troféu) e, abaixo, os 5 primeiros em barras. */
@Composable
private fun CartaoRanking(
    titulo: String,
    contagens: List<Contagem>?,
    singular: String,
    plural: String,
    modifier: Modifier,
) {
    CartaoBase(modifier) {
        TituloCartao(titulo)
        val lista = contagens.orEmpty()
        if (lista.isEmpty()) {
            if (contagens != null) TextoVazio("Nenhuma aplicação neste período.")
            return@CartaoBase
        }
        val total = lista.sumOf { it.total }
        val lider = lista.first()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(56.dp).clip(CircleShape).background(AmbarAviso.copy(alpha = 0.15f)),
            ) {
                Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = AmbarAviso, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    lider.rotulo,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${lider.total} ${if (lider.total == 1) singular else plural} • ${porcentagem(lider.total, total)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        val maior = lider.total
        lista.take(5).forEachIndexed { i, c ->
            BarraHorizontal(
                "${i + 1}. ${c.rotulo}",
                c.total.toString(),
                c.total.toFloat() / maior,
                if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
            )
            Spacer(Modifier.height(12.dp))
        }
        if (lista.size > 5) {
            Text(
                "+ ${lista.size - 5} outro(s)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Rótulo e valor numa linha e a barra embaixo: assim o nome nunca é espremido
 * pela barra (ver a nota sobre largura apertada no CLAUDE.md).
 */
@Composable
private fun BarraHorizontal(rotulo: String, valor: String, fracao: Float, cor: Color) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                rotulo,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(valor, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fracao.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(cor),
            )
        }
    }
}

@Composable
private fun CartaoSexo(contagens: List<Contagem>?, modifier: Modifier) {
    CartaoBase(modifier) {
        TituloCartao("Clientes por sexo")
        val lista = contagens.orEmpty().filter { it.total > 0 }
        val total = lista.sumOf { it.total }
        if (total == 0) {
            if (contagens != null) TextoVazio("Nenhum cliente cadastrado.")
            return@CartaoBase
        }
        val fatias = lista.map { c ->
            val (nome, cor) = when (c.rotulo) {
                "Feminino" -> "Mulheres" to MaterialTheme.colorScheme.primary
                "Masculino" -> "Homens" to AzulMasculino
                else -> c.rotulo to MaterialTheme.colorScheme.secondary
            }
            Triple(nome, cor, c.total)
        }
        // Barra empilhada com uma fatia por sexo.
        Row(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(14.dp)),
        ) {
            fatias.forEach { (_, cor, n) ->
                Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(cor))
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            fatias.forEach { (nome, cor, n) ->
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(cor))
                        Spacer(Modifier.width(8.dp))
                        Text(nome, style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        porcentagem(n, total),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = cor,
                    )
                    Text(
                        if (n == 1) "1 cliente" else "$n clientes",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Total: $total cliente(s) ativos",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val FAIXAS_ETARIAS = listOf(
    "Até 17 anos" to 0..17,
    "18 a 29 anos" to 18..29,
    "30 a 44 anos" to 30..44,
    "45 a 59 anos" to 45..59,
    "60 anos ou mais" to 60..200,
)

@Composable
private fun CartaoIdade(nascimentos: List<Long>?, modifier: Modifier) {
    CartaoBase(modifier) {
        TituloCartao("Faixa etária dos clientes")
        val idades = nascimentos.orEmpty().map { Formatos.idade(it) }
        if (idades.isEmpty()) {
            if (nascimentos != null) TextoVazio("Nenhum cliente cadastrado.")
            return@CartaoBase
        }
        val porFaixa = FAIXAS_ETARIAS.map { (nome, faixa) -> nome to idades.count { it in faixa } }
        val maior = porFaixa.maxOf { it.second }.coerceAtLeast(1)
        porFaixa.forEach { (nome, n) ->
            BarraHorizontal(
                nome,
                if (n == 0) "0" else "$n (${porcentagem(n, idades.size)})",
                n.toFloat() / maior,
                MaterialTheme.colorScheme.secondary,
            )
            Spacer(Modifier.height(12.dp))
        }
        Text(
            "Idade média: ${idades.average().roundToInt()} anos",
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

/** Aplicações de cada um dos últimos 6 meses (o mês atual em destaque). */
@Composable
private fun CartaoMensal(datas: List<Long>) {
    val meses = remember(datas) { ultimosMeses(datas, 6) }
    val maior = meses.maxOf { it.second }.coerceAtLeast(1)
    CartaoBase {
        TituloCartao("Aplicações nos últimos 6 meses")
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth(),
        ) {
            meses.forEachIndexed { i, (rotulo, n) ->
                val atual = i == meses.lastIndex
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(n.toString(), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((160f * n / maior).coerceAtLeast(4f).dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(
                                if (atual) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        rotulo,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        color = if (atual) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ cálculos

private fun porcentagem(parte: Int, total: Int): String =
    if (total == 0) "0%" else "${(parte * 100f / total).roundToInt()}%"

private fun inicioDoMes(c: Calendar): Calendar = (c.clone() as Calendar).apply {
    set(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}

private fun contarMesPassado(datas: List<Long>): Int {
    val fim = inicioDoMes(Calendar.getInstance())
    val inicio = (fim.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
    return datas.count { it >= inicio.timeInMillis && it < fim.timeInMillis }
}

/** Lista (rótulo do mês, nº de aplicações) dos últimos [quantos] meses, do mais antigo ao atual. */
private fun ultimosMeses(datas: List<Long>, quantos: Int): List<Pair<String, Int>> {
    val formato = SimpleDateFormat("MMM", Locale.forLanguageTag("pt-BR"))
    val atual = inicioDoMes(Calendar.getInstance())
    return (quantos - 1 downTo 0).map { atras ->
        val inicio = (atual.clone() as Calendar).apply { add(Calendar.MONTH, -atras) }
        val fim = (inicio.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        val rotulo = formato.format(inicio.time).trimEnd('.').replaceFirstChar { it.uppercase() }
        rotulo to datas.count { it >= inicio.timeInMillis && it < fim.timeInMillis }
    }
}
