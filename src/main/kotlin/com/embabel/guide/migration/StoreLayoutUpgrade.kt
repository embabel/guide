package com.embabel.guide.migration

import com.embabel.agent.rag.graph.StoreLayoutDeclarations as RagStoreLayoutDeclarations
import com.embabel.chat.store.model.StoreLayoutDeclarations as ChatStoreLayoutDeclarations
import com.embabel.guide.domain.AnonymousWebUserData
import com.embabel.guide.domain.FeedbackData
import com.embabel.guide.domain.GuideUserData
import com.embabel.guide.domain.OAuthProviderData
import com.embabel.guide.domain.PersonaData
import com.embabel.guide.domain.WebUserData
import org.drivine.connection.ConnectionProvider
import org.drivine.connection.DatabaseRegistry
import org.drivine.connection.DatabaseType
import org.drivine.connection.JdbcConnectionProvider
import org.drivine.connection.StoreLayoutException
import org.drivine.migration.Declaration
import org.drivine.migration.MigrationReport
import org.drivine.migration.MigrationReport.Status
import org.drivine.migration.StoreLayoutMigration
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Moves a Postgres or Oracle graph that Guide wrote on Drivine 0.7.0 or earlier (store layout 1) to the layout Drivine
 * reads now, at startup, before anything else opens it. Drivine refuses a layout-1 graph on its first connection with a
 * [StoreLayoutException]; without this, a deployment would have to migrate its database by hand before upgrading.
 *
 * It runs as soon as Drivine's [DatabaseRegistry] is made, so before any bean can open a connection, for each Postgres or
 * Oracle database registered:
 * 1. A first connection, as Drivine makes one. On a new database it makes the graph's tables, and on a migrated one it
 *    finds them: either way there is nothing to do, and nothing else runs.
 * 2. Where Drivine refuses the graph, a dry run of [StoreLayoutMigration], told what layout 1 can't tell by
 *    [declarations]. It writes nothing. A dry run that finds values not of their declared kind, or keys a uniqueness
 *    constraint may find colliding, or a graph it can't migrate, fails startup with its report, the graph unchanged.
 *    Undeclared values are not refused: they are kept as layout 1 held them, and logged as candidates.
 * 3. The migration, which rewrites each row once, in batches, and stamps the graph. A migration stopped part way (the
 *    process killed, a statement failed) is resumed by the next start. One that doesn't end migrated fails startup,
 *    unless it finds the graph current, migrated meanwhile by another start.
 *
 * Each step is logged, with the report's counts, the properties it would leave as they are (its candidates) and its notes.
 * The migration drops layout 1's indexes and makes none: Drivine's schema manager and the RAG store's provisioning make
 * them again later in the same startup.
 *
 * Nothing else may write to the graph while it is migrated (Drivine's
 * [guide](https://github.com/liberation-data/drivine4j/blob/main/docs/19-migrating-a-store-layout.md)). Guide runs as
 * one instance, but a rolling deploy keeps the revision on the earlier Drivine serving until this one is up. A date that
 * revision writes once its row is migrated stays as text: it reads back as before, but a comparison of dates passes it
 * over, and an ordering by date may misplace it. A migration cut short and resumed after that revision wrote is
 * refused, and the database is restored from a backup.
 *
 * Off with `guide.store-layout.migrate-on-startup=false`: Drivine then refuses a layout-1 graph, and it is migrated by
 * other means.
 */
class StoreLayoutUpgrade : BeanPostProcessor {

    private val logger = LoggerFactory.getLogger(StoreLayoutUpgrade::class.java)

    private val upgraded = linkedMapOf<String, MigrationReport?>()

    /** What this start did, by database looked at: the migration's report, or null where the first connection succeeded. */
    val reports: Map<String, MigrationReport?> get() = upgraded

    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
        if (bean is DatabaseRegistry) {
            bean.databaseNames.forEach { name -> upgraded[name] = upgrade(name, bean.connectionProvider(name)) }
        }
        return bean
    }

    /** Migrates the graph of [provider] if Drivine refuses it as layout 1, and gives the migration's report; null where there was nothing to do. */
    fun upgrade(name: String, provider: ConnectionProvider?): MigrationReport? {
        if (provider !is JdbcConnectionProvider || provider.type !in LAYOUT_STORES || provider.schemaRefusal != null) return null
        try {
            provider.connect().release()
            logger.info("Store layout of database '{}': the first connection succeeded, nothing to migrate", name)
            return null
        } catch (e: StoreLayoutException) {
            logger.warn("Store layout of database '{}': Drivine refuses graph '{}' as it stands ({}). Migrating it.", name, e.graph, e.message)
        }

        val migration = StoreLayoutMigration(provider)
        val dryRun = migration.migrate(declarations, dryRun = true)
        log(name, "Dry run", dryRun)
        when (dryRun.status) {
            Status.DRY_RUN -> if (dryRun.collisions.isNotEmpty()) refuse(name, dryRun, "keys a uniqueness constraint holds may collide")
            Status.IN_PROGRESS -> logger.info("Store layout of database '{}': resuming the migration begun before", name)
            // Drivine refused the graph, yet the dry run finds it current or empty: it was migrated by another meanwhile.
            Status.CURRENT, Status.EMPTY -> return null
            else -> refuse(name, dryRun, "the dry run ended ${dryRun.status}")
        }

        val report = migration.migrate(declarations)
        log(name, "Migration", report)
        if (report.status != Status.MIGRATED && report.status != Status.CURRENT) refuse(name, report, "the migration ended ${report.status}")
        return report
    }

    private fun refuse(name: String, report: MigrationReport, why: String): Nothing =
        throw IllegalStateException(
            "Store layout of database '$name' not migrated: $why. ${report.message ?: ""} " +
                "See https://github.com/liberation-data/drivine4j/blob/main/docs/19-migrating-a-store-layout.md. Report: ${report.toMap()}"
        )

    private fun log(name: String, step: String, report: MigrationReport) {
        logger.info("Store layout of database '{}': {} {}: {}", name, step, report.status, report.message)
        report.tables.forEach { (table, counted) ->
            logger.info("Store layout of database '{}': {}: {} rows, {} to change", name, table, counted.rows, counted.changed)
        }
        report.properties.forEach {
            logger.info("Store layout of database '{}': {}.{}: {}, {} invalid", name, it.label, it.property, it.changes, it.invalid.size)
            it.invalid.forEach { v -> logger.warn("Store layout of database '{}': {}.{} of row {} is no {}: {}", name, it.label, it.property, v.id, v.kind, v.message) }
        }
        report.candidates.forEach {
            logger.warn(
                "Store layout of database '{}': {}.{} is undeclared, and its {} values all read as {}: kept as they are",
                name, it.label, it.property, it.values, it.kind,
            )
        }
        report.kept.forEach { logger.warn("Store layout of database '{}': kept {}.{} of row {} as it is: {}", name, it.labels, it.property, it.id, it.message) }
        report.collisions.forEach { logger.warn("Store layout of database '{}': {}{} may collide: {}", name, it.label, it.properties, it.sample) }
        report.notes.forEach { logger.info("Store layout of database '{}': {}", name, it) }
    }

    companion object {

        private val LAYOUT_STORES = setOf(DatabaseType.POSTGRES, DatabaseType.ORACLE)

        /** Guide's own fragments, each saved to the graph. A new one goes here: [declarations] reads its fields. */
        val GUIDE_FRAGMENTS: List<Class<*>> = listOf(
            GuideUserData::class.java,
            WebUserData::class.java,
            AnonymousWebUserData::class.java,
            OAuthProviderData::class.java,
            PersonaData::class.java,
            FeedbackData::class.java,
        )

        /**
         * What layout 1 can't tell of the graph Guide writes: the RAG store's nodes, the chat store's with Guide's user
         * as its stored user, and Guide's own. A chunk's metadata is declared by no fragment: Guide's own transformers put
         * text there, and a float or date an ingest's reader put there is kept as layout 1 held it, logged as a candidate.
         */
        val declarations: List<Declaration> by lazy {
            (RagStoreLayoutDeclarations.all() +
                ChatStoreLayoutDeclarations.all(GuideUserData::class.java) +
                GUIDE_FRAGMENTS.flatMap { StoreLayoutMigration.declarationsOf(it) }).distinct()
        }
    }
}

/** Registers [StoreLayoutUpgrade], unless `guide.store-layout.migrate-on-startup` is false. */
@Configuration
class StoreLayoutUpgradeConfiguration {

    companion object {
        /** Static, as a post-processor is made before the configuration it is declared in. */
        @JvmStatic
        @Bean
        @ConditionalOnProperty(name = ["guide.store-layout.migrate-on-startup"], havingValue = "true", matchIfMissing = true)
        fun storeLayoutUpgrade(): StoreLayoutUpgrade = StoreLayoutUpgrade()
    }
}
