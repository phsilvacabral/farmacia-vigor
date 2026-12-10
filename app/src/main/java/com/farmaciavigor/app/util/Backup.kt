package com.farmaciavigor.app.util

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.farmaciavigor.app.dados.BancoDeDados
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup manual completo (banco + fotos) num único arquivo .zip, que o usuário
 * salva onde quiser pelo seletor do sistema (Google Drive, pen drive, etc.) e
 * restaura ao trocar de tablet ou reinstalar o app.
 *
 * Estrutura do zip:
 *   db/farmacia_vigor.db   → cópia consistente do banco (via VACUUM INTO)
 *   fotos/<arquivo>.jpg    → cada foto de caixa cadastrada
 *   backup.txt             → resumo legível (quantidade e nomes das fotos)
 *
 * O banco guarda só o **nome** do arquivo da foto (`injecoes.fotoArquivo`), relativo
 * a `filesDir/fotos`. Por isso a restauração coloca cada foto de volta em
 * `filesDir/fotos/<nome>` — e procura a foto pelo nome em qualquer pasta do zip,
 * para aceitar também um backup que foi descompactado e compactado de novo
 * (no Mac/Windows/Drive isso costuma criar uma pasta extra por fora).
 */
object Backup {
    private const val NOME_DB = "farmacia_vigor.db"
    private const val PASTA_DB = "db"
    private const val PASTA_FOTOS = "fotos"
    private const val NOME_RESUMO = "backup.txt"

    /** Resultado do backup: quantas fotos entraram e quais o banco cita mas não existem no aparelho. */
    data class ResumoExportacao(val fotos: Int, val fotosAusentes: List<String>)

    /** Resultado da restauração: quantas fotos voltaram e quais o banco cita mas não vieram no zip. */
    data class ResumoRestauracao(val fotos: Int, val fotosAusentes: List<String>)

    /** Nome sugerido do arquivo, com a data de hoje. */
    fun nomeSugerido(): String {
        val agora = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        return "farmacia-vigor-backup-$agora.zip"
    }

    suspend fun exportar(contexto: Context, banco: BancoDeDados, destino: Uri): Result<ResumoExportacao> =
        withContext(Dispatchers.IO) {
            runCatching {
                // VACUUM INTO gera um arquivo único e consistente do banco, mesmo com WAL aberto.
                val dbTemp = File(contexto.cacheDir, "export_${System.currentTimeMillis()}.db")
                dbTemp.delete()
                banco.openHelper.writableDatabase
                    .execSQL("VACUUM INTO '${dbTemp.absolutePath.replace("'", "''")}'")

                try {
                    val citadas = fotosCitadasNoBanco(dbTemp)
                    val pastaFotos = File(contexto.filesDir, PASTA_FOTOS)
                    // Todas as fotos da pasta (inclusive as que não estão mais em uso),
                    // achatadas pelo nome, que é como o banco as referencia.
                    val fotos = pastaFotos.walkTopDown()
                        .filter { it.isFile && it.length() > 0 }
                        .associateBy { it.name }
                    val ausentes = citadas.filterNot { it in fotos }

                    // "wt" trunca o arquivo se o usuário escolheu sobrescrever um backup antigo.
                    val saida = runCatching { contexto.contentResolver.openOutputStream(destino, "wt") }
                        .getOrNull()
                        ?: contexto.contentResolver.openOutputStream(destino)
                        ?: throw IOException("Não foi possível escrever no destino escolhido.")
                    saida.use {
                        ZipOutputStream(BufferedOutputStream(it)).use { zip ->
                            zipArquivo(zip, "$PASTA_DB/$NOME_DB", dbTemp)
                            fotos.values.forEach { arquivo ->
                                zipArquivo(zip, "$PASTA_FOTOS/${arquivo.name}", arquivo)
                            }
                            zip.putNextEntry(ZipEntry(NOME_RESUMO))
                            zip.write(textoResumo(fotos.keys, ausentes).toByteArray())
                            zip.closeEntry()
                        }
                    }
                    ResumoExportacao(fotos.size, ausentes)
                } finally {
                    dbTemp.delete()
                }
            }
        }

    /**
     * Substitui o banco e as fotos atuais pelo conteúdo do zip. Valida o arquivo
     * antes de apagar qualquer coisa; se o zip for inválido, nada é alterado.
     * Após restaurar, o app precisa ser reiniciado ([reiniciarApp]) para o Room
     * reabrir a partir do banco novo.
     */
    suspend fun importar(contexto: Context, origem: Uri): Result<ResumoRestauracao> =
        withContext(Dispatchers.IO) {
            runCatching {
                val temp = File(contexto.cacheDir, "restore_${System.currentTimeMillis()}")
                temp.mkdirs()
                try {
                    extrair(contexto, origem, temp)

                    val arquivos = temp.walkTopDown()
                        .filter { it.isFile && !ehLixoDoSistema(it, temp) }
                        .toList()

                    // O banco pode estar em db/ (formato do app) ou dentro de uma pasta extra.
                    val dbNovo = arquivos
                        .filter { it.name == NOME_DB && it.length() > 0 }
                        .minByOrNull { if (it.parentFile?.name == PASTA_DB) 0 else 1 }
                        ?.takeIf { ehSqlite(it) }
                        ?: throw IOException("Este arquivo não é um backup válido da Farmácia Vigor.")
                    val citadas = runCatching { fotosCitadasNoBanco(dbNovo) }.getOrElse {
                        throw IOException("Este arquivo não é um backup válido da Farmácia Vigor.")
                    }

                    // Fotos: tudo que estiver numa pasta "fotos" do zip, mais qualquer arquivo
                    // (em qualquer pasta) cujo nome o banco cite. Preferência para os de "fotos/".
                    val candidatas = arquivos
                        .filter { it != dbNovo && it.name != NOME_RESUMO && it.length() > 0 }
                        .filter { estaEmPastaFotos(it, temp) || it.name in citadas }
                        .sortedBy { if (estaEmPastaFotos(it, temp)) 0 else 1 }
                        .distinctBy { it.name }
                    val ausentes = citadas.filterNot { nome -> candidatas.any { it.name == nome } }

                    // Prepara as fotos novas numa pasta à parte antes de mexer nos dados atuais.
                    val fotos = File(contexto.filesDir, PASTA_FOTOS)
                    val fotosNovas = File(contexto.filesDir, "${PASTA_FOTOS}_restaurando")
                    fotosNovas.deleteRecursively()
                    fotosNovas.mkdirs()
                    candidatas.forEach { it.copyTo(File(fotosNovas, it.name), overwrite = true) }

                    // Só chega aqui se o backup é válido: substitui banco e fotos.
                    val dbAtual = contexto.getDatabasePath(NOME_DB)
                    dbAtual.parentFile?.mkdirs()
                    listOf(dbAtual, File("${dbAtual.path}-wal"), File("${dbAtual.path}-shm"))
                        .forEach { it.delete() }
                    dbNovo.copyTo(dbAtual, overwrite = true)

                    fotos.deleteRecursively()
                    if (!fotosNovas.renameTo(fotos)) {
                        fotos.mkdirs()
                        fotosNovas.listFiles()?.forEach { it.copyTo(File(fotos, it.name), overwrite = true) }
                        fotosNovas.deleteRecursively()
                    }

                    ResumoRestauracao(candidatas.size, ausentes)
                } finally {
                    temp.deleteRecursively()
                }
            }
        }

    /** Reinicia o app do zero — necessário depois de restaurar para o banco novo entrar em uso. */
    fun reiniciarApp(contexto: Context) {
        val intent = contexto.packageManager.getLaunchIntentForPackage(contexto.packageName)
        intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        contexto.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }

    private fun extrair(contexto: Context, origem: Uri, temp: File) {
        val base = temp.canonicalPath + File.separator
        contexto.contentResolver.openInputStream(origem)?.use { entrada ->
            ZipInputStream(BufferedInputStream(entrada)).use { zip ->
                var item: ZipEntry? = zip.nextEntry
                while (item != null) {
                    // Zips feitos no Windows às vezes usam "\" como separador.
                    val nome = item.name.replace('\\', '/')
                    val alvo = File(temp, nome)
                    // Proteção contra zip malicioso (path traversal).
                    if (!alvo.canonicalPath.startsWith(base)) {
                        throw IOException("Arquivo de backup inválido.")
                    }
                    if (item.isDirectory || nome.endsWith("/")) {
                        alvo.mkdirs()
                    } else {
                        alvo.parentFile?.mkdirs()
                        alvo.outputStream().use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                    item = zip.nextEntry
                }
            }
        } ?: throw IOException("Não foi possível ler o arquivo escolhido.")
    }

    /** Nomes de foto que o banco referencia em `injecoes.fotoArquivo`. */
    private fun fotosCitadasNoBanco(arquivoDb: File): Set<String> {
        val db = SQLiteDatabase.openDatabase(arquivoDb.path, null, SQLiteDatabase.OPEN_READONLY)
        return db.use {
            it.rawQuery(
                "SELECT fotoArquivo FROM injecoes WHERE fotoArquivo IS NOT NULL AND fotoArquivo != ''",
                null,
            ).use { c ->
                buildSet { while (c.moveToNext()) add(File(c.getString(0)).name) }
            }
        }
    }

    private fun ehSqlite(arquivo: File): Boolean {
        val cabecalho = ByteArray(16)
        val lidos = arquivo.inputStream().use { it.read(cabecalho) }
        return lidos == 16 && String(cabecalho, Charsets.US_ASCII) == "SQLite format 3\u0000"
    }

    private fun caminhoRelativo(arquivo: File, raiz: File): List<String> =
        arquivo.relativeTo(raiz).invariantSeparatorsPath.split('/')

    private fun estaEmPastaFotos(arquivo: File, raiz: File): Boolean =
        caminhoRelativo(arquivo, raiz).dropLast(1).any { it.equals(PASTA_FOTOS, ignoreCase = true) }

    /** Arquivos que o Mac/Windows enfiam no zip e não são dados do app. */
    private fun ehLixoDoSistema(arquivo: File, raiz: File): Boolean =
        caminhoRelativo(arquivo, raiz).any { it == "__MACOSX" } ||
            arquivo.name.startsWith("._") ||
            arquivo.name == ".DS_Store" ||
            arquivo.name.equals("Thumbs.db", ignoreCase = true)

    private fun textoResumo(fotos: Collection<String>, ausentes: List<String>): String = buildString {
        appendLine("Backup Farmácia Vigor")
        appendLine("Gerado em: ${java.util.Date()}")
        appendLine("Fotos incluídas: ${fotos.size}")
        fotos.sorted().forEach { appendLine("  $it") }
        if (ausentes.isNotEmpty()) {
            appendLine("Fotos citadas no banco mas que não existiam no aparelho: ${ausentes.size}")
            ausentes.sorted().forEach { appendLine("  $it") }
        }
    }

    private fun zipArquivo(zip: ZipOutputStream, caminho: String, arquivo: File) {
        zip.putNextEntry(ZipEntry(caminho))
        arquivo.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }
}
