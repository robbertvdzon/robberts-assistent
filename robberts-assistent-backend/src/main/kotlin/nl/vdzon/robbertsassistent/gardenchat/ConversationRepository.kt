package nl.vdzon.robbertsassistent.gardenchat

import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Opslag-poort voor moestuin-chats. Fallback is [InMemoryConversationRepository]; met Firebase
 * geconfigureerd kiest [GardenStoreConfig] de [FirestoreConversationRepository].
 */
interface ConversationRepository {
    fun list(limit: Int, afterId: String? = null): List<Conversation>
    fun create(): Conversation
    fun findById(id: String): Conversation?
    fun save(conversation: Conversation): Conversation
}

class InMemoryConversationRepository : ConversationRepository {
    private val store = ConcurrentHashMap<String, Conversation>()

    override fun list(limit: Int, afterId: String?): List<Conversation> {
        require(limit in 1..101)
        val all = store.values.sortedWith(compareByDescending<Conversation> { it.createdAt }.thenByDescending { it.id })
        val offset = if (afterId == null) 0 else all.indexOfFirst { it.id == afterId }.also { require(it >= 0) } + 1
        return all.drop(offset).take(limit)
    }

    override fun create(): Conversation {
        val conversation = Conversation(id = UUID.randomUUID().toString(), createdAt = Instant.now())
        store[conversation.id] = conversation
        return conversation
    }

    override fun findById(id: String): Conversation? = store[id]

    override fun save(conversation: Conversation): Conversation {
        return store.compute(conversation.id) { _, old ->
            conversation.copy(messages = mergeGardenMessages(old?.messages.orEmpty(), conversation.messages))
        }!!
    }
}
internal fun mergeGardenMessages(old: List<GardenMessage>, additions: List<GardenMessage>): List<GardenMessage> {
    val byId = old.associateBy { it.id }
    additions.forEach { incoming -> require(byId[incoming.id] == null || byId[incoming.id] == incoming) { "Bericht bestaat met andere inhoud" } }
    return (old + additions).distinctBy { it.id }.sortedBy { it.createdAt }
}
