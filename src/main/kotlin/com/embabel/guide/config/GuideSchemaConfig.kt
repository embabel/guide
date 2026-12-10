package com.embabel.guide.config

import org.drivine.schema.RangeIndexSpec
import org.drivine.schema.SchemaCatalog
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Guide's own schema, which Drivine's schema manager ensures as Guide starts, on every database that manages schema:
 * an item missing is made, one that matches is left as it is, and one of another shape is reported as drift, failing
 * startup (`drivine.schema.mode`), never changed. Each runs on a connection of its own that commits as it goes, so the
 * database user needs the rights to create indexes on the graph's tables: on Postgres, to own them.
 *
 * The indexes are those Guide's lookups of users and personas read by. Each fragment's `@NodeId` is indexed by Drivine
 * already, from the fragments it scans; the RAG store and the chat store declare their own.
 */
@Configuration
class GuideSchemaConfig {

    @Bean
    fun guideSchema(): SchemaCatalog = SchemaCatalog.of(
        // Login and registration: GuideUserRepository.findByWebUserName, findByWebUserEmail, findByEmailVerificationToken.
        RangeIndexSpec("WebUser", "userName"),
        RangeIndexSpec("WebUser", "userEmail"),
        RangeIndexSpec("WebUser", "emailVerificationToken"),
        // OAuth login: findByOAuthProvider.
        RangeIndexSpec("OAuthProvider", listOf("provider", "providerUserId")),
        // PersonaRepository.findByNameAndOwner.
        RangeIndexSpec("Persona", "name"),
    ).named(OWNER)

    companion object {
        /** The owner Drivine records Guide's items under, in the graph's schema marker. */
        const val OWNER = "guide"
    }
}
