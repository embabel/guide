package com.embabel.guide.migration

import com.embabel.agent.rag.graph.GraphRagStore
import com.embabel.agent.rag.model.Chunk
import com.embabel.agent.rag.model.ContentRoot
import com.embabel.chat.MessageRole
import com.embabel.chat.store.model.MessageData
import com.embabel.chat.store.repository.ChatSessionRepository
import com.embabel.common.core.types.TextSimilaritySearchRequest
import com.embabel.guide.domain.FeedbackData
import com.embabel.guide.domain.GuideUser
import com.embabel.guide.domain.GuideUserData
import com.embabel.guide.domain.GuideUserRepository
import com.embabel.guide.domain.PersonaData
import com.embabel.guide.domain.WebUserData
import com.embabel.guide.rag.DataManager
import com.embabel.guide.stats.GuideStatsService
import org.drivine.manager.StatelessGraphObjectManager
import org.springframework.context.ApplicationContext
import java.time.Instant

/**
 * What [StoreLayoutUpgradeTest] stores and reads back: Guide's content, a user, chat sessions and feedback, with the
 * dates, moments and floats that store layout 1 held as plain text and numbers.
 *
 * [write] stores it through Guide's own beans. Run on Guide before its move to Drivine 10 (main at f92ba51, on Drivine
 * 0.6.0 with embabel-agent-rag-graph 0.6.0-20261116.031505-22 and embabel-chat-store 0.7.0-20261209.111827-137, their
 * last builds on Drivine 0.5.0), it wrote the layout-1 graph in `store-layout-1/guide.sql.gz`, and [read] then gave
 * `store-layout-1/expected.json`: what the graph read back as on that Drivine. See [StoreLayoutUpgradeTest] for the steps.
 *
 * Only what doesn't change from one run to the next is read: ids that [write] gives, and those the graph already holds.
 */
object StoreLayoutFixture {

    const val USER_ID = "layout-fixture-user"
    const val WEB_USER_ID = "layout-fixture-web-user"
    const val USER_NAME = "layout-fixture"
    const val PERSONA_ID = "layout-fixture-persona"
    const val FEEDBACK_ID = "layout-fixture-feedback"
    const val EARLY_SESSION = "layout-fixture-session-early"
    const val LATE_SESSION = "layout-fixture-session-late"

    /** Moments with fractions of a second, which layout 1 held as text and layout 2 orders as moments. */
    val EMAIL_VERIFICATION_EXPIRY: Instant = Instant.parse("2026-11-20T08:30:00.250Z")
    val FEEDBACK_AT: Instant = Instant.parse("2026-11-02T00:00:00Z")
    private val EARLY: Instant = Instant.parse("2026-11-01T10:00:00Z")
    private val LATE: Instant = Instant.parse("2026-11-25T12:00:00.5Z")

    /** The day the stats count users' messages from: between the early session's and the late one's. */
    val STATS_SINCE: Instant = Instant.parse("2026-11-20T00:00:00Z")

    /**
     * A message's embedding with whole-number floats among the rest. On Oracle layout 1 held those as integers; Postgres
     * kept them as `1.0`, so there it reads back unchanged, with nothing to rewrite.
     */
    private val MESSAGE_EMBEDDING = FloatArray(1536) { i -> if (i % 7 == 0) (i % 3).toFloat() else i / 1536f }

    /** A word of the sample repository's text, for the text search. */
    const val TEXT_QUERY = "ingestion"

    /** Stores the fixture's data. [DataManager] is to ingest `src/test/resources/sample-repo-for-ingestion` alone. */
    fun write(context: ApplicationContext) {
        val result = context.getBean(DataManager::class.java).loadReferences()
        check(!result.hasFailures()) { "The ingest failed: $result" }

        val graph = context.getBean("neoGraphObjectManager", StatelessGraphObjectManager::class.java)
        val persona = graph.save(PersonaData(id = PERSONA_ID, name = "fixture", prompt = "Be brief.", isSystem = false))
        val user = GuideUserData(id = USER_ID, displayName = "Layout Fixture", username = USER_NAME, email = "fixture@example.com")
        context.getBean(GuideUserRepository::class.java).createWithWebUser(
            user,
            WebUserData(
                id = WEB_USER_ID,
                displayName = "Layout Fixture",
                userName = USER_NAME,
                userEmail = "fixture@example.com",
                passwordHash = null,
                refreshToken = null,
                emailVerificationToken = "layout-fixture-token",
                emailVerificationExpiry = EMAIL_VERIFICATION_EXPIRY,
            ),
            persona,
        )
        graph.save(FeedbackData(id = FEEDBACK_ID, page = "/layout-fixture", helpful = true, userId = USER_ID, createdAt = FEEDBACK_AT))

        val sessions = context.getBean(ChatSessionRepository::class.java)
        sessions.createSession(EARLY_SESSION, user, "Early")
        sessions.addMessage(EARLY_SESSION, message("early-1", MessageRole.USER, "How do I start?", EARLY))
        sessions.addMessage(
            EARLY_SESSION,
            message("early-2", MessageRole.ASSISTANT, "Like this.", EARLY.plusMillis(5_500)).copy(embedding = MESSAGE_EMBEDDING),
        )
        sessions.createSession(LATE_SESSION, user, "Late")
        sessions.addMessage(LATE_SESSION, message("late-1", MessageRole.USER, "And then?", LATE))
        sessions.addMessage(LATE_SESSION, message("late-2", MessageRole.USER, "Anything else?", LATE.plusSeconds(60)))
    }

    private fun message(id: String, role: MessageRole, content: String, at: Instant) =
        MessageData(messageId = "layout-fixture-$id", role = role, content = content, createdAt = at)

    /** What the graph reads back as, through the beans Guide reads it with. */
    fun read(context: ApplicationContext): Map<String, Any?> {
        val store = context.getBean(GraphRagStore::class.java)
        val chunks = store.findAll(Chunk::class.java).sortedBy { it.id }
        val roots = store.findAll(ContentRoot::class.java).sortedBy { it.id }
        // A chunk's own text is the query, so the vector search has a nearest chunk to find, and finds it again.
        val probe = chunks.first()
        val graph = context.getBean("neoGraphObjectManager", StatelessGraphObjectManager::class.java)
        val user = context.getBean(GuideUserRepository::class.java).findByWebUserName(USER_NAME).orElseThrow()
        val sessions = context.getBean(ChatSessionRepository::class.java).listSessionsForUser(USER_ID)
            .sortedBy { it.session.sessionId }
        return linkedMapOf(
            "documents" to roots.map { linkedMapOf("id" to it.id, "uri" to it.uri, "title" to it.title) },
            "chunks" to chunks.map {
                linkedMapOf("id" to it.id, "parentId" to it.parentId, "text" to it.text, "metadata" to it.metadata.toSortedMap())
            },
            "vectorSearch" to store.vectorSearch(TextSimilaritySearchRequest(probe.text, 0.0, 3), Chunk::class.java)
                .map { it.match.id },
            "textSearch" to store.textSearch(TextSimilaritySearchRequest(TEXT_QUERY, 0.0, 5), Chunk::class.java)
                .map { it.match.id }.sorted(),
            "user" to user(user),
            "feedback" to graph.loadAll(FeedbackData::class.java).filter { it.id == FEEDBACK_ID }
                .map { linkedMapOf("id" to it.id, "page" to it.page, "createdAt" to it.createdAt.toString()) },
            "sessions" to sessions.map { stored ->
                linkedMapOf(
                    "sessionId" to stored.session.sessionId,
                    "title" to stored.session.title,
                    "messages" to stored.messages.map {
                        linkedMapOf(
                            "messageId" to it.message.messageId,
                            "role" to it.message.role.name,
                            "content" to it.message.content,
                            "createdAt" to it.message.createdAt.toString(),
                            "embedding" to it.message.embedding?.toList(),
                        )
                    },
                )
            },
            "topMessagingUsers" to context.getBean(GuideStatsService::class.java)
                .topMessagingUsers(since = STATS_SINCE, limit = Int.MAX_VALUE)
                .map { linkedMapOf("displayName" to it.displayName, "messageCount" to it.messageCount) },
        )
    }

    private fun user(user: GuideUser) = linkedMapOf(
        "id" to user.core.id,
        "webUserId" to user.webUser?.id,
        "email" to user.webUser?.userEmail,
        "emailVerificationExpiry" to user.webUser?.emailVerificationExpiry?.toString(),
        "persona" to user.persona.id,
    )
}
