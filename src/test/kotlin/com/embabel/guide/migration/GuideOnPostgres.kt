package com.embabel.guide.migration

import com.embabel.GuideApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration

/**
 * A Postgres of Guide's own, with pgvector, as compose and production run it, and Guide started on one of its
 * databases as it starts in production: the `postgres` profile, plus the test profiles' fake models.
 */
class GuideOnPostgres : AutoCloseable {

    private val container = GenericContainer(DockerImageName.parse(IMAGE))
        .withEnv("POSTGRES_USER", USER)
        .withEnv("POSTGRES_PASSWORD", PASSWORD)
        .withEnv("POSTGRES_DB", USER)
        .withExposedPorts(PORT)
        .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2))
        .withStartupTimeout(Duration.ofMinutes(2))
        .also { it.start() }

    /** Makes an empty database, as a new deployment starts with. */
    fun createDatabase(name: String) {
        connect(USER).use { it.createStatement().execute("CREATE DATABASE $name") }
    }

    /** Runs [command] in the container, failing on any error. */
    fun exec(vararg command: String): String {
        val result = container.execInContainer(*command)
        check(result.exitCode == 0) { "${command.joinToString(" ")} failed: ${result.stderr}" }
        return result.stdout
    }

    val containerHandle: GenericContainer<*> get() = container

    fun connect(database: String): Connection = DriverManager.getConnection(
        "jdbc:postgresql://${container.host}:${container.getMappedPort(PORT)}/$database", USER, PASSWORD,
    )

    /** Starts Guide on [database], ingesting the sample repository alone if anything asks it to ingest. */
    fun start(database: String, vararg args: String): ConfigurableApplicationContext =
        SpringApplicationBuilder(GuideApplication::class.java)
            .profiles("test")
            .run(
                "--spring.profiles.active=postgres",
                "--server.port=0",
                "--test.postgres.use-local=true",
                "--database.datasources.neo.type=POSTGRES",
                // As production has it: the migration takes two connections at once.
                "--database.datasources.neo.pool-max=5",
                "--database.datasources.neo.host=${container.host}",
                "--database.datasources.neo.port=${container.getMappedPort(PORT)}",
                "--database.datasources.neo.database-name=$database",
                "--database.datasources.neo.user-name=$USER",
                "--database.datasources.neo.password=$PASSWORD",
                "--spring.autoconfigure.exclude=" +
                    "com.embabel.agent.autoconfigure.models.onnx.AgentOnnxAutoConfiguration," +
                    "org.springframework.ai.mcp.client.common.autoconfigure.McpClientAutoConfiguration",
                "--guide.content.versioned.version=",
                "--guide.content.supplementary=",
                "--guide.content.sites=",
                "--guide.directories[0]=./src/test/resources/sample-repo-for-ingestion",
                *args,
            )

    override fun close() = container.stop()

    companion object {
        const val IMAGE = "pgvector/pgvector:pg17"
        const val USER = "guide"
        const val PASSWORD = "guide"
        const val PORT = 5432
    }
}
