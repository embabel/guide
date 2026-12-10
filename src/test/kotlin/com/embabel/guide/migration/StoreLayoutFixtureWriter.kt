package com.embabel.guide.migration

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File

/**
 * Writes the layout-1 fixture [StoreLayoutUpgradeTest] reads: Guide started on an empty Postgres, [StoreLayoutFixture]'s
 * data stored and read back, and the database dumped. Off unless `GUIDE_STORE_LAYOUT_FIXTURE_DIR` names where to write.
 *
 * It wrote the fixture on Guide before its move to Drivine 10, as [StoreLayoutFixture] says; on Drivine 10 it writes a
 * graph in the current layout instead, which is no fixture for the upgrade. To write it again, check that commit out,
 * pin the libraries' builds [StoreLayoutFixture] names, and copy this file, [StoreLayoutFixture], [GuideOnPostgres] and
 * the text-seeded `FakeEmbeddingModel` of `GuideTestConfig` there:
 *
 *     GUIDE_STORE_LAYOUT_FIXTURE_DIR=$PWD/src/test/resources/store-layout-1 ./mvnw test -Dtest=StoreLayoutFixtureWriter
 */
@EnabledIfEnvironmentVariable(named = "GUIDE_STORE_LAYOUT_FIXTURE_DIR", matches = ".+")
class StoreLayoutFixtureWriter {

    @Test
    fun write() {
        val out = File(System.getenv("GUIDE_STORE_LAYOUT_FIXTURE_DIR")).apply { mkdirs() }
        GuideOnPostgres().use { postgres ->
            val expected = postgres.start(GuideOnPostgres.USER).use { context ->
                StoreLayoutFixture.write(context)
                StoreLayoutFixture.read(context)
            }
            File(out, "expected.json").writeText(ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(expected) + "\n")
            // No owner and no grants, so it loads as whichever user restores it.
            postgres.exec(
                "sh", "-c",
                "pg_dump --no-owner --no-privileges -U ${GuideOnPostgres.USER} -d ${GuideOnPostgres.USER} | gzip -9n > /tmp/guide.sql.gz",
            )
            postgres.containerHandle.copyFileFromContainer("/tmp/guide.sql.gz", File(out, "guide.sql.gz").path)
        }
    }
}
