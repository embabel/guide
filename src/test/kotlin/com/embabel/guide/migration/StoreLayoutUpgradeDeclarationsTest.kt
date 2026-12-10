package com.embabel.guide.migration

import org.drivine.annotation.NodeFragment
import org.drivine.migration.Declaration
import org.drivine.migration.Kind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter

/** What [StoreLayoutUpgrade] tells the migration of Guide's own graph. */
class StoreLayoutUpgradeDeclarationsTest {

    @Test
    fun `every fragment Guide saves is declared`() {
        val scanner = object : ClassPathScanningCandidateComponentProvider(false) {
            override fun isCandidateComponent(beanDefinition: AnnotatedBeanDefinition) = beanDefinition.metadata.isIndependent
        }.apply { addIncludeFilter(AnnotationTypeFilter(NodeFragment::class.java)) }
        val fragments = listOf("com.embabel.guide", "com.embabel.hub")
            .flatMap { scanner.findCandidateComponents(it) }
            .mapNotNull { it.beanClassName }
            .toSortedSet()
        assertEquals(fragments, StoreLayoutUpgrade.GUIDE_FRAGMENTS.map { it.name }.toSortedSet())
    }

    @Test
    fun `Guide's dates and moments, and the stores' own, are declared`() {
        val declarations = StoreLayoutUpgrade.declarations
        listOf(
            Declaration("WebUser", "emailVerificationExpiry", Kind.DATE_TIME),
            Declaration("Feedback", "createdAt", Kind.DATE_TIME),
            Declaration("StoredMessage", "createdAt", Kind.DATE_TIME),
            Declaration("StoredMessage", "embedding", Kind.FLOAT),
            Declaration("ChatSession", "lastActivityAt", Kind.DATE_TIME),
            Declaration("Chunk", "embedding", Kind.FLOAT),
        ).forEach { assertTrue(it in declarations, "$it is not declared: $declarations") }
        assertEquals(declarations.distinct(), declarations)
    }
}
