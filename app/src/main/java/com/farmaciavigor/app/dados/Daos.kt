package com.farmaciavigor.app.dados

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FuncionarioDao {
    @Query("SELECT * FROM funcionarios WHERE excluidoEm IS NULL ORDER BY nome COLLATE NOCASE")
    fun todos(): Flow<List<Funcionario>>

    @Insert
    suspend fun inserir(funcionario: Funcionario): Long

    @Update
    suspend fun atualizar(funcionario: Funcionario)

    @Query("UPDATE funcionarios SET excluidoEm = :quando WHERE id = :id")
    suspend fun excluir(id: Long, quando: Long)
}

@Dao
interface ClienteDao {
    @Query("SELECT * FROM clientes WHERE excluidoEm IS NULL ORDER BY nomeCompleto COLLATE NOCASE")
    fun todos(): Flow<List<Cliente>>

    @Query("SELECT * FROM clientes WHERE id = :id")
    fun porIdFlow(id: Long): Flow<Cliente?>

    @Query("SELECT * FROM clientes WHERE id = :id")
    suspend fun porId(id: Long): Cliente?

    @Insert
    suspend fun inserir(cliente: Cliente): Long

    @Update
    suspend fun atualizar(cliente: Cliente)

    @Query("UPDATE clientes SET excluidoEm = :quando WHERE id = :id")
    suspend fun excluir(id: Long, quando: Long)
}

@Dao
interface InjecaoDao {
    @Query("SELECT * FROM injecoes WHERE excluidoEm IS NULL ORDER BY nomeComercial COLLATE NOCASE")
    fun todas(): Flow<List<Injecao>>

    @Query("SELECT * FROM injecoes WHERE id = :id")
    suspend fun porId(id: Long): Injecao?

    @Insert
    suspend fun inserir(injecao: Injecao): Long

    @Update
    suspend fun atualizar(injecao: Injecao)

    @Query("UPDATE injecoes SET excluidoEm = :quando WHERE id = :id")
    suspend fun excluir(id: Long, quando: Long)
}

@Dao
interface TratamentoDao {
    @Query(
        """
        SELECT t.*, c.nomeCompleto AS clienteNome, i.nomeComercial AS injecaoNome,
            (SELECT COUNT(*) FROM aplicacoes a WHERE a.tratamentoId = t.id AND a.excluidoEm IS NULL) AS aplicadas,
            (SELECT COUNT(*) FROM aplicacoes a WHERE a.tratamentoId = t.id AND a.excluidoEm IS NULL AND a.pago = 0) AS naoPagas,
            (SELECT MAX(a.dataHora) FROM aplicacoes a WHERE a.tratamentoId = t.id AND a.excluidoEm IS NULL) AS ultimaAplicacao
        FROM tratamentos t
        JOIN clientes c ON c.id = t.clienteId
        JOIN injecoes i ON i.id = t.injecaoId
        WHERE t.encerrado = 0 AND c.excluidoEm IS NULL
        ORDER BY c.nomeCompleto COLLATE NOCASE
        """
    )
    fun ativos(): Flow<List<TratamentoResumo>>

    @Query(
        """
        SELECT t.*, c.nomeCompleto AS clienteNome, i.nomeComercial AS injecaoNome,
            (SELECT COUNT(*) FROM aplicacoes a WHERE a.tratamentoId = t.id AND a.excluidoEm IS NULL) AS aplicadas,
            (SELECT COUNT(*) FROM aplicacoes a WHERE a.tratamentoId = t.id AND a.excluidoEm IS NULL AND a.pago = 0) AS naoPagas,
            (SELECT MAX(a.dataHora) FROM aplicacoes a WHERE a.tratamentoId = t.id AND a.excluidoEm IS NULL) AS ultimaAplicacao
        FROM tratamentos t
        JOIN clientes c ON c.id = t.clienteId
        JOIN injecoes i ON i.id = t.injecaoId
        WHERE t.clienteId = :clienteId
        ORDER BY t.encerrado ASC, t.iniciadoEm DESC
        """
    )
    fun doCliente(clienteId: Long): Flow<List<TratamentoResumo>>

    @Query("SELECT * FROM tratamentos WHERE clienteId = :clienteId AND injecaoId = :injecaoId AND encerrado = 0 LIMIT 1")
    suspend fun ativoDoPar(clienteId: Long, injecaoId: Long): Tratamento?

    @Query("SELECT * FROM tratamentos WHERE id = :id")
    suspend fun porId(id: Long): Tratamento?

    @Insert
    suspend fun inserir(tratamento: Tratamento): Long

    @Update
    suspend fun atualizar(tratamento: Tratamento)
}

@Dao
interface AplicacaoDao {
    @Query(
        """
        SELECT a.*, i.nomeComercial AS injecaoNome, f.nome AS funcionarioNome,
            t.pagamentoAntecipado AS pagamentoAntecipado
        FROM aplicacoes a
        JOIN tratamentos t ON t.id = a.tratamentoId
        JOIN injecoes i ON i.id = t.injecaoId
        JOIN funcionarios f ON f.id = a.funcionarioId
        WHERE t.clienteId = :clienteId AND a.excluidoEm IS NULL
        ORDER BY a.dataHora DESC
        """
    )
    fun historicoDoCliente(clienteId: Long): Flow<List<AplicacaoHistorico>>

    @Query("SELECT COUNT(*) FROM aplicacoes WHERE tratamentoId = :tratamentoId AND excluidoEm IS NULL")
    suspend fun contarDoTratamento(tratamentoId: Long): Int

    @Query("UPDATE aplicacoes SET pago = :pago WHERE id = :id")
    suspend fun marcarPago(id: Long, pago: Boolean)

    @Insert
    suspend fun inserir(aplicacao: Aplicacao): Long

    @Query("SELECT * FROM aplicacoes WHERE id = :id")
    suspend fun porId(id: Long): Aplicacao?

    @Query("UPDATE aplicacoes SET excluidoEm = :quando WHERE id = :id")
    suspend fun excluir(id: Long, quando: Long)
}

/**
 * Números da aba Análises. Tudo que foi desativado (excluidoEm preenchido) fica de fora:
 * aplicações excluídas, clientes excluídos (e as aplicações deles) e, nos rankings,
 * funcionários e injeções excluídos.
 */
@Dao
interface AnaliseDao {
    @Query("SELECT sexo AS rotulo, COUNT(*) AS total FROM clientes WHERE excluidoEm IS NULL GROUP BY sexo ORDER BY total DESC")
    fun clientesPorSexo(): Flow<List<Contagem>>

    @Query("SELECT dataNascimento FROM clientes WHERE excluidoEm IS NULL")
    fun nascimentosDosClientes(): Flow<List<Long>>

    /** Data/hora de cada aplicação válida — o total do período e o gráfico mensal saem daqui. */
    @Query(
        """
        SELECT a.dataHora FROM aplicacoes a
        JOIN tratamentos t ON t.id = a.tratamentoId
        JOIN clientes c ON c.id = t.clienteId
        WHERE a.excluidoEm IS NULL AND c.excluidoEm IS NULL
        """
    )
    fun datasDasAplicacoes(): Flow<List<Long>>

    @Query(
        """
        SELECT f.nome AS rotulo, COUNT(*) AS total FROM aplicacoes a
        JOIN tratamentos t ON t.id = a.tratamentoId
        JOIN clientes c ON c.id = t.clienteId
        JOIN funcionarios f ON f.id = a.funcionarioId
        WHERE a.excluidoEm IS NULL AND c.excluidoEm IS NULL AND f.excluidoEm IS NULL
            AND a.dataHora >= :desde
        GROUP BY f.id
        ORDER BY total DESC, f.nome COLLATE NOCASE
        """
    )
    fun aplicacoesPorFuncionario(desde: Long): Flow<List<Contagem>>

    @Query(
        """
        SELECT i.nomeComercial AS rotulo, COUNT(*) AS total FROM aplicacoes a
        JOIN tratamentos t ON t.id = a.tratamentoId
        JOIN clientes c ON c.id = t.clienteId
        JOIN injecoes i ON i.id = t.injecaoId
        WHERE a.excluidoEm IS NULL AND c.excluidoEm IS NULL AND i.excluidoEm IS NULL
            AND a.dataHora >= :desde
        GROUP BY i.id
        ORDER BY total DESC, i.nomeComercial COLLATE NOCASE
        """
    )
    fun aplicacoesPorInjecao(desde: Long): Flow<List<Contagem>>

    /** Tratamentos que chegaram a todas as doses (encerrados à mão ficam de fora). */
    @Query(
        """
        SELECT COUNT(*) FROM tratamentos t
        JOIN clientes c ON c.id = t.clienteId
        WHERE c.excluidoEm IS NULL AND t.encerrado = 1
            AND (SELECT COUNT(*) FROM aplicacoes a WHERE a.tratamentoId = t.id AND a.excluidoEm IS NULL) >= t.totalDoses
        """
    )
    fun tratamentosConcluidos(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM tratamentos t
        JOIN clientes c ON c.id = t.clienteId
        WHERE c.excluidoEm IS NULL AND t.encerrado = 0
        """
    )
    fun tratamentosEmAndamento(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM aplicacoes a
        JOIN tratamentos t ON t.id = a.tratamentoId
        JOIN clientes c ON c.id = t.clienteId
        WHERE a.excluidoEm IS NULL AND c.excluidoEm IS NULL AND a.pago = 0
        """
    )
    fun aplicacoesNaoPagas(): Flow<Int>
}
