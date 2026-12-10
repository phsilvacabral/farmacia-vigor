package com.farmaciavigor.app.dados

import androidx.room.withTransaction

class Repositorio(private val banco: BancoDeDados) {

    data class ResultadoRegistro(
        val tratamentoId: Long,
        val adicionadaEmTratamentoExistente: Boolean,
        val tratamentoConcluido: Boolean,
    )

    /**
     * Registra uma aplicação. Se o cliente já tem tratamento ativo com esta
     * injeção, a aplicação entra nele; caso contrário um novo tratamento é
     * criado com [totalDoses] e a forma de pagamento informada.
     */
    suspend fun registrarAplicacao(
        clienteId: Long,
        injecaoId: Long,
        totalDoses: Int,
        pagamentoAntecipado: Boolean,
        aplicacaoPaga: Boolean,
        funcionarioId: Long,
    ): ResultadoRegistro = banco.withTransaction {
        val existente = banco.tratamentoDao().ativoDoPar(clienteId, injecaoId)
        val tratamento = existente ?: run {
            val novo = Tratamento(
                clienteId = clienteId,
                injecaoId = injecaoId,
                totalDoses = totalDoses,
                pagamentoAntecipado = pagamentoAntecipado,
                iniciadoEm = System.currentTimeMillis(),
            )
            novo.copy(id = banco.tratamentoDao().inserir(novo))
        }
        val concluido = inserirAplicacao(tratamento, funcionarioId, aplicacaoPaga)
        ResultadoRegistro(tratamento.id, existente != null, concluido)
    }

    /**
     * Abre um tratamento sem registrar aplicação — fica salvo para o cliente
     * aguardando a 1ª aplicação, que depois entra nele via [registrarAplicacao].
     * Se já existe um tratamento ativo deste par cliente+injeção, devolve o dele.
     */
    suspend fun abrirTratamento(
        clienteId: Long,
        injecaoId: Long,
        totalDoses: Int,
        pagamentoAntecipado: Boolean,
    ): Long = banco.withTransaction {
        banco.tratamentoDao().ativoDoPar(clienteId, injecaoId)?.id
            ?: banco.tratamentoDao().inserir(
                Tratamento(
                    clienteId = clienteId,
                    injecaoId = injecaoId,
                    totalDoses = totalDoses,
                    pagamentoAntecipado = pagamentoAntecipado,
                    iniciadoEm = System.currentTimeMillis(),
                )
            )
    }

    /** Registra a próxima aplicação de um tratamento já aberto. Retorna true se o tratamento foi concluído. */
    suspend fun registrarNoTratamento(
        tratamentoId: Long,
        funcionarioId: Long,
        aplicacaoPaga: Boolean,
    ): Boolean = banco.withTransaction {
        val tratamento = banco.tratamentoDao().porId(tratamentoId)
            ?: return@withTransaction false
        inserirAplicacao(tratamento, funcionarioId, aplicacaoPaga)
    }

    private suspend fun inserirAplicacao(
        tratamento: Tratamento,
        funcionarioId: Long,
        paga: Boolean,
    ): Boolean {
        banco.aplicacaoDao().inserir(
            Aplicacao(
                tratamentoId = tratamento.id,
                funcionarioId = funcionarioId,
                dataHora = System.currentTimeMillis(),
                pago = if (tratamento.pagamentoAntecipado) true else paga,
            )
        )
        val aplicadas = banco.aplicacaoDao().contarDoTratamento(tratamento.id)
        val concluido = aplicadas >= tratamento.totalDoses
        if (concluido && !tratamento.encerrado) {
            banco.tratamentoDao().atualizar(tratamento.copy(encerrado = true))
        }
        return concluido
    }

    suspend fun encerrarTratamento(tratamentoId: Long) {
        banco.tratamentoDao().porId(tratamentoId)?.let {
            banco.tratamentoDao().atualizar(it.copy(encerrado = true))
        }
    }

    /** O que aconteceu com o tratamento depois de excluir uma aplicação. */
    enum class ResultadoExclusao { MANTIDO, REABERTO, AGUARDANDO_PRIMEIRA }

    /**
     * Exclui uma aplicação registrada por engano e recalcula o tratamento:
     * se ele tinha sido concluído (encerrado sozinho ao atingir o total de doses)
     * e agora ficou abaixo do total, volta a ficar em andamento — a menos que o
     * cliente já tenha aberto outro tratamento ativo da mesma injeção, porque só
     * pode existir um ativo por par cliente+injeção. O tratamento nunca é apagado:
     * sem aplicações ele continua aberto, "aguardando a 1ª aplicação".
     */
    suspend fun excluirAplicacao(aplicacaoId: Long): ResultadoExclusao = banco.withTransaction {
        val aplicacao = banco.aplicacaoDao().porId(aplicacaoId)
            ?: return@withTransaction ResultadoExclusao.MANTIDO
        val tratamento = banco.tratamentoDao().porId(aplicacao.tratamentoId)
        val antes = banco.aplicacaoDao().contarDoTratamento(aplicacao.tratamentoId)
        banco.aplicacaoDao().excluir(aplicacaoId)
        if (tratamento == null) return@withTransaction ResultadoExclusao.MANTIDO
        val depois = antes - 1
        var aberto = !tratamento.encerrado
        val estavaConcluido = tratamento.encerrado && antes >= tratamento.totalDoses
        if (estavaConcluido && depois < tratamento.totalDoses &&
            banco.tratamentoDao().ativoDoPar(tratamento.clienteId, tratamento.injecaoId) == null
        ) {
            banco.tratamentoDao().atualizar(tratamento.copy(encerrado = false))
            aberto = true
        }
        when {
            aberto && depois == 0 -> ResultadoExclusao.AGUARDANDO_PRIMEIRA
            aberto && tratamento.encerrado -> ResultadoExclusao.REABERTO
            else -> ResultadoExclusao.MANTIDO
        }
    }

    /** Exclui o cliente junto com todos os tratamentos e aplicações dele. */
    suspend fun excluirCliente(clienteId: Long) = banco.withTransaction {
        banco.aplicacaoDao().excluirDoCliente(clienteId)
        banco.tratamentoDao().excluirDoCliente(clienteId)
        banco.clienteDao().excluir(clienteId)
    }

    /**
     * Exclui a injeção junto com os tratamentos e aplicações feitos com ela.
     * Retorna o nome do arquivo da foto, para quem chamou apagá-lo do disco.
     */
    suspend fun excluirInjecao(injecaoId: Long): String? = banco.withTransaction {
        val foto = banco.injecaoDao().porId(injecaoId)?.fotoArquivo
        banco.aplicacaoDao().excluirDaInjecao(injecaoId)
        banco.tratamentoDao().excluirDaInjecao(injecaoId)
        banco.injecaoDao().excluir(injecaoId)
        foto
    }

    /**
     * Exclui o funcionário. As aplicações que ele registrou continuam no
     * histórico dos clientes, marcadas como "funcionário excluído".
     */
    suspend fun excluirFuncionario(funcionarioId: Long) {
        banco.funcionarioDao().excluir(funcionarioId)
    }
}
