package com.embabel.guide.migration

import com.fasterxml.jackson.databind.ObjectMapper
import org.drivine.connection.StoreLayoutException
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
import org.junit.jupiter.api.assertThrows
import org.springframework.context.ApplicationContext
import org.testcontainers.utility.MountableFile

/**
 * Guide started on Postgres as a deployment starts it: on a new database, and on a copy of one Guide wrote on Drivine
 * 0.6.0, in store layout 1, which Drivine 10 refuses until it is migrated. [StoreLayoutUpgrade] migrates it as Guide
 * starts, with nothing done by hand, and Guide then reads what it held as it read it on 0.6.0: the documents and chunks,
 * vector and text search over them, the user, the chat sessions, their messages and the stats over their dates. A second
 * start finds it migrated and does nothing.
 *
 * The copy, `store-layout-1/guide.sql.gz`, is a `pg_dump --no-owner --no-privileges` of the database [StoreLayoutFixtureWriter] wrote on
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
        postgres.containerHandle.copyFileToContainer(
            MountableFile.forClasspathResource("store-layout-1/guide.sql.gz"), "/tmp/guide.sql.gz",
        )
        listOf(UPGRADED, INVALID, OFF).forEach(::restoreFixture)
    }

    /** A new database holding the layout-1 fixture. */
    private fun restoreFixture(database: String) {
        postgres.createDatabase(database)
        postgres.exec(
            "sh", "-c",
            "gunzip -c /tmp/guide.sql.gz | psql -v ON_ERROR_STOP=1 -q -U ${GuideOnPostgres.USER} -d $database",
        )
    }

    @AfterAll
    fun stopPostgres() = postgres.close()

    @Test
    @Order(1)
    fun `a new database starts, in the current layout, with Guide's schema ensured`() {
        postgres.start(FRESH).use { context ->
            assertAccepted(context, "Nothing to migrate on a new database")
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
            assertAccepted(context, "Nothing to migrate the second time")
            assertEquals(CURRENT_LAYOUT, layout(UPGRADED))
            assertEquals(expected, read(context))
        }
    }

    @Test
    @Order(4)
    fun `a dry run that finds a value it can't migrate stops startup, and the database is left as it was`() {
        postgres.exec(
            "psql", "-v", "ON_ERROR_STOP=1", "-U", GuideOnPostgres.USER, "-d", INVALID, "-c",
            "UPDATE drivine_node SET props = jsonb_set(props, '{emailVerificationExpiry}', '\"not a date\"') " +
                "WHERE labels @> '[\"WebUser\"]' AND props->>'id' = '${StoreLayoutFixture.WEB_USER_ID}'",
        )
        val failure = assertThrows<Exception> { postgres.start(INVALID).close() }
        assertTrue(
            generateSequence<Throwable>(failure) { it.cause }.any { "not migrated" in (it.message ?: "") },
            "Startup failed for another reason: $failure",
        )
        assertEquals(LAYOUT_1, layout(INVALID), "Nothing was written")
    }

    @Test
    @Order(5)
    fun `with the migration turned off, Drivine refuses a layout-1 database`() {
        val failure = assertThrows<Exception> {
            postgres.start(OFF, "--guide.store-layout.migrate-on-startup=false").close()
        }
        assertTrue(
            generateSequence<Throwable>(failure) { it.cause }.any { it is StoreLayoutException },
            "Startup failed for another reason: $failure",
        )
        assertEquals(LAYOUT_1, layout(OFF))
    }

    private fun upgrade(context: ApplicationContext) = context.getBean(StoreLayoutUpgrade::class.java)

    /** That the upgrade looked at the datasource, and Drivine took the graph as it was. */
    private fun assertAccepted(context: ApplicationContext, message: String) {
        val reports = upgrade(context).reports
        assertTrue(reports.containsKey(DATASOURCE), "The upgrade never looked at '$DATASOURCE': $reports")
        assertNull(reports[DATASOURCE], message)
    }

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
        listOf(
            "WebUser" to listOf("userName"),
            "WebUser" to listOf("userEmail"),
            "WebUser" to listOf("emailVerificationToken"),
            "Persona" to listOf("name"),
            "OAuthProvider" to listOf("provider", "providerUserId"),
        ).forEach { (label, properties) ->
            assertTrue(
                indexes.any { index -> "\"$label\"" in index && properties.all { "'$it'" in index } },
                "No index over $label$properties in $database: $indexes",
            )
        }
    }

    private companion object {
        const val DATASOURCE = "neo"
        const val FRESH = "fresh"
        const val UPGRADED = "upgraded"
        const val INVALID = "invalid"
        const val OFF = "off"
        const val LAYOUT_1 = "drivine:7"
        const val CURRENT_LAYOUT = "drivine:17"
    }
}
