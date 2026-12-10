package com.embabel.guide.config

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.annotation.Configuration

/**
 * Drivine's statement logging records each statement's parameters, which are the values Guide stores,
 * users' messages among them. So a deployment must not log them: they are on only in the opt-in
 * `local` profile. Each case boots Guide's own `application.yml` and `logback-spring.xml` with no beans.
 */
class DrivineStatementLoggingTest {

    @Configuration
    class NoBeans

    private fun statementsLogged(vararg profiles: String): Boolean {
        val context = SpringApplicationBuilder(NoBeans::class.java)
            .profiles(*profiles)
            // application.yml asks for a servlet server; arguments outrank it, as the builder's web() doesn't
            // src/test/resources/logback-test.xml would otherwise win over logback-spring.xml, the file this guards
            .run("--spring.main.web-application-type=none", "--logging.config=classpath:logback-spring.xml")
        try {
            return LoggerFactory.getLogger("org.drivine.logger.StatementLogger").isDebugEnabled ||
                LoggerFactory.getLogger("org.drivine.query.Anything").isDebugEnabled
        } finally {
            context.close()
        }
    }

    @Test
    fun `a deployment's profiles do not log Drivine statements`() {
        assertFalse(statementsLogged(), "default profile")
        assertFalse(statementsLogged("postgres"), "postgres, as deployed")
    }

    @Test
    fun `the local profile logs Drivine statements`() {
        assertTrue(statementsLogged("local"))
    }
}
