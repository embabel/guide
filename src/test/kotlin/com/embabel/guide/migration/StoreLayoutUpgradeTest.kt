package com.embabel.guide.migration

import com.fasterxml.jackson.databind.ObjectMapper
import org.drivine.migration.MigrationReport.Status
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import org.springframework.context.ApplicationContext
import org.testcontainers.utility.MountableFile

/**
 * Guide started on Postgres as a deployment starts it: on a new database, and on a copy of one Guide wrote on Drivine
 * 0.6.0, in store layout 1, which Drivine 10 refuses until it is migrated. [StoreLayoutUpgrade] migrates it as Guide
 * starts, with nothing done by hand, and Guide then reads what it held as it read it on 0.6.0: the documents and chunks,
 * vector and text search over them, the user, the chat sessions, their messages and the stats over their dates. A second
 * start finds it migrated and does nothing.
 *
 * The copy, `store-layout-1/guide.sql.gz`, is a `pg_dump --no-owner` of the database [StoreLayoutFixtureWriter] wrote on
 * Guide before its move to Drivine 10, and `store-layout-1/expected.json` what that Guide read back from it. The
 * checkout's path in the ingested documents' URIs was replaced with `/workspace/guide`.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class StoreLayoutUpgradeTest {

    private lateinit var postgres: GuideOnPostgres

    private val mapper = ObjectMapper()

    private val expected: Map<*, *> by lazy {
        mapper.readValue(javaClass.getResource("/store-layout-1/expected.json"), Map::class.java)
    }

    @BeforeAll
    fun startPostgres() {
        postgres = GuideOnPostgres()
        postgres.createDatabase(FRESH)
        postgres.createDatabase(UPGRADED)
        postgres.containerHandle.copyFileToContainer(
            MountableFile.forClasspathResource("store-layout-1/guide.sql.gz"), "/tmp/guide.sql.gz",
        )
        postgres.exec(
            "sh", "-c",
            "gunzip -c /tmp/guide.sql.gz | psql -v ON_ERROR_STOP=1 -q -U ${GuideOnPostgres.USER} -d $UPGRADED",
        )
    }

    @AfterAll
    fun stopPostgres() = postgres.close()

    @Test
    @Order(1)
    fun `a new database starts, in the current layout, with Guide's schema ensured`() {
        postgres.start(FRESH).use { context ->
            assertNull(upgrade(context).reports[DATASOURCE], "Nothing to migrate on a new database")
            assertEquals(CURRENT_LAYOUT, layout(FRESH))
            assertGuideSchema(FRESH)
        }
    }

    @Test
    @Order(2)
    fun `a layout-1 database is migrated as Guide starts, and reads as it did`() {
        assertEquals(LAYOUT_1, layout(UPGRADED), "The fixture is a layout-1 graph")
        postgres.start(UPGRADED).use { context ->
            val report = upgrade(context).reports[DATASOURCE]
            assertEquals(Status.MIGRATED, report?.status, "${report?.toMap()}")
            assertEquals(emptyList<Any>(), report!!.candidates, "Every float or date of Guide's graph is declared")
            assertEquals(emptyList<Any>(), report.kept)
            assertEquals(CURRENT_LAYOUT, layout(UPGRADED))
            assertGuideSchema(UPGRADED)
            assertEquals(expected, read(context))
        }
    }

    @Test
    @Order(3)
    fun `a second start finds the database migrated, and changes nothing`() {
        postgres.start(UPGRADED).use { context ->
            assertNull(upgrade(context).reports[DATASOURCE], "Nothing to migrate the second time")
            assertEquals(CURRENT_LAYOUT, layout(UPGRADED))
            assertEquals(expected, read(context))
        }
    }

    private fun upgrade(context: ApplicationContext) = context.getBean(StoreLayoutUpgrade::class.java)

    /** What [StoreLayoutFixture.read] gives, as its JSON reads back, to compare with what the earlier Drivine read. */
    private fun read(context: ApplicationContext): Map<*, *> =
        mapper.readValue(mapper.writeValueAsString(StoreLayoutFixture.read(context)), Map::class.java)

    /** The store layout Drivine marks the graph with, in its node table's comment. */
    private fun layout(database: String): String? = postgres.connect(database).use { connection ->
        connection.createStatement().executeQuery("SELECT obj_description(to_regclass('drivine_node'), 'pg_class')").use {
            it.next()
            it.getString(1)
        }
    }

    /** The indexes of Guide's own catalog, made by Drivine's schema manager as Guide started. */
    private fun assertGuideSchema(database: String) {
        val indexes = postgres.connect(database).use { connection ->
            connection.createStatement().executeQuery("SELECT indexdef FROM pg_indexes WHERE tablename = 'drivine_node'").use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }
        listOf("WebUser" to "userName", "WebUser" to "userEmail", "WebUser" to "emailVerificationToken", "Persona" to "name", "OAuthProvider" to "providerUserId")
            .forEach { (label, property) ->
                assertTrue(
                    indexes.any { "\"$label\"" in it && "'$property'" in it },
                    "No index over $label.$property in $database: $indexes",
                )
            }
    }

    private companion object {
        const val DATASOURCE = "neo"
        const val FRESH = "fresh"
        const val UPGRADED = "upgraded"
        const val LAYOUT_1 = "drivine:7"
        const val CURRENT_LAYOUT = "drivine:17"
    }
}
