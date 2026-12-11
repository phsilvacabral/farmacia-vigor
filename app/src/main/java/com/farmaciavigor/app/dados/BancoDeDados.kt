package com.farmaciavigor.app.dados

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Funcionario::class,
        Cliente::class,
        Injecao::class,
        Tratamento::class,
        Aplicacao::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class BancoDeDados : RoomDatabase() {
    abstract fun funcionarioDao(): FuncionarioDao
    abstract fun clienteDao(): ClienteDao
    abstract fun injecaoDao(): InjecaoDao
    abstract fun tratamentoDao(): TratamentoDao
    abstract fun aplicacaoDao(): AplicacaoDao
    abstract fun analiseDao(): AnaliseDao

    companion object {
        fun criar(contexto: Context): BancoDeDados =
            Room.databaseBuilder(contexto, BancoDeDados::class.java, "farmacia_vigor.db")
                .addMigrations(MIGRACAO_1_2)
                .build()

        /**
         * v2: exclusão "suave". Cada tabela que pode ser excluída pelo app ganha
         * `excluidoEm` (null = ativo); os dados existentes ficam todos ativos.
         * Backups .zip antigos (v1) também passam por aqui ao serem importados.
         */
        val MIGRACAO_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (tabela in listOf("funcionarios", "clientes", "injecoes", "aplicacoes")) {
                    db.execSQL("ALTER TABLE $tabela ADD COLUMN excluidoEm INTEGER")
                }
            }
        }
    }
}
