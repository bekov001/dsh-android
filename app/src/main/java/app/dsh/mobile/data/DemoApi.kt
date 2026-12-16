package app.dsh.mobile.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

/**
 * A made-up host held in memory, behind "Try the demo" on the connect screen:
 * the whole app can be explored, and screenshots taken, without a DSH install.
 * Nothing here leaves the device.
 */
class DemoApi : DshApi {
    override val link: StateFlow<Link> = MutableStateFlow(Link.Online)
    override val paired = false
    override val hostLabel = "Demo data on this phone"

    private val chats = HashMap<String, MutableStateFlow<ChatSnapshot>>()

    override suspend fun connect(url: String) = Unit
    override fun disconnect() = chats.clear()

    override suspend fun folders(): List<Folder> {
        delay(250)
        val now = System.currentTimeMillis()
        fun session(id: String, title: String, folder: String, hoursAgo: Int, running: Boolean = false) =
            SessionInfo(id, title, folder, now - hoursAgo * 3_600_000L, running)
        return listOf(
            Folder("~/work/assistant", "assistant", listOf(
                session("demo-ea", "Inbox triage and weekly plan", "~/work/assistant", 0, running = true),
                session("demo-finance", "Monthly budget review", "~/work/assistant", 5),
                session("demo-trip", "Lisbon trip, four days in May", "~/work/assistant", 30),
            )),
            Folder("~/work/research", "research", listOf(
                session("demo-research", "Vector database comparison", "~/work/research", 2),
                session("demo-papers", "Reading list: retrieval evaluation", "~/work/research", 50),
            )),
            Folder("~/code/website", "website", listOf(
                session("demo-content", "Launch post outline", "~/code/website", 26),
                session("demo-fix", "Fix flaky checkout test", "~/code/website", 72),
            )),
        )
    }

    private fun chat(sessionId: String) = chats.getOrPut(sessionId) {
        MutableStateFlow(ChatSnapshot(SCRIPTS[sessionId] ?: SCRIPTS.getValue("demo-ea"), running = false, model = MODELS[sessionId] ?: DEFAULT_MODEL))
    }

    override fun follow(sessionId: String): Flow<ChatSnapshot> = chat(sessionId)

    override suspend fun loadEarlier(sessionId: String) = Unit

    override suspend fun send(sessionId: String, text: String, attachments: List<Attachment>) {
        val flow = chat(sessionId)
        val stamp = System.nanoTime()
        flow.update { it.copy(items = it.items + ChatItem.User("u$stamp", text, attachments.map { file -> file.label }), running = true, turnSince = System.currentTimeMillis()) }
        delay(500)
        flow.update { it.copy(items = it.items + ChatItem.Thinking("t$stamp", "The demo has no model behind it, so answer with a canned note.")) }
        delay(400)
        for (end in 4..REPLY.length + 3 step 4) {
            delay(30)
            // A cancelled turn leaves what was already written.
            if (!flow.value.running) return
            val part = ChatItem.Assistant("a$stamp", REPLY.take(end), streaming = end < REPLY.length)
            flow.update { shot -> shot.copy(items = shot.items.filterNot { it.id == part.id } + part) }
        }
        flow.update { it.copy(running = false) }
    }

    /** Photos sent in the demo are shown from the phone; the made-up host stores none. */
    override suspend fun image(sessionId: String, ref: JsonObject): ByteArray = throw IOException("No such photo in the demo.")

    override suspend fun file(path: String): ByteArray = throw IOException("No files in the demo.")

    override suspend fun download(path: String, into: File) = throw IOException("No files in the demo.")

    override suspend fun textPage(sessionId: String, path: String, offset: Int, limit: Int): TextPage = throw IOException("No files in the demo.")

    override suspend fun folder(sessionId: String, path: String): FolderPage = throw IOException("No files in the demo.")

    override suspend fun cancel(sessionId: String) = chat(sessionId).update {
        if (!it.running) it else it.copy(items = it.items + ChatItem.Notice("stop${System.nanoTime()}", "Stopped"), running = false)
    }

    override val events: Flow<HostEvent> = emptyFlow()

    private val asked = MutableStateFlow(mapOf("demo-trip" to listOf(TRIP_QUESTION)))

    override fun questions(sessionId: String): Flow<List<PendingQuestion>> = asked.map { it[sessionId].orEmpty() }

    override suspend fun answer(sessionId: String, callId: String, answers: List<QuestionAnswer>) {
        asked.update { all -> all + (sessionId to all[sessionId].orEmpty().filterNot { it.callId == callId }) }
        val picked = answers.joinToString { (it.selected + listOfNotNull(it.custom)).joinToString() }
        chat(sessionId).update { shot ->
            shot.copy(items = shot.items + ChatItem.User("answer-$callId", picked) + ChatItem.Assistant("reply-$callId", "Great, **$picked** it is. I'll hold the tickets until you confirm."))
        }
    }

    override suspend fun models(): ModelCatalog {
        delay(150)
        return CATALOG
    }

    override suspend fun selectModel(sessionId: String, selection: ModelSelection): ModelSelection {
        delay(200)
        chat(sessionId).update { it.copy(model = selection) }
        return selection
    }

    /** The demo has a voice: a take is recorded, then dropped, and a canned line comes back. */
    /** The demo has no computer to build a card's document. */
    override suspend fun cardDocument(meta: JsonObject, dark: Boolean, palette: Map<String, String>): String? = null

    override suspend fun ticks(sessionId: String, cards: Map<String, CardTicks>): Map<String, CardTicks>? = null

    override suspend fun voiceAvailable() = true

    override suspend fun transcribe(audio: ByteArray, mimeType: String): Transcription {
        delay(700)
        return Transcription("Remind me to call the bank at five tomorrow")
    }

    companion object {
        /** What the home list starts with in the demo. */
        fun pinned(now: Long = System.currentTimeMillis()) = listOf(
            Agent("demo-ea", "Executive Assistant", 0, "assistant", "Done. Three things need you today.", now, unread = false, face = 4),
            Agent("demo-research", "Researcher", 2, "research", "Short answer: pgvector, unless you outgrow one node.", now - 7_200_000, unread = true, face = 32),
            Agent("demo-content", "Content Strategy", 3, "website", "Outline is ready, intro has two options.", now - 93_600_000, face = 73),
            Agent("demo-finance", "Finance", 1, "assistant", "Pinged you: subscriptions are up 18% on last month.", now - 18_000_000, unread = true, face = 2, agentMode = true),
            Agent("demo-trip", "Trip Planner", 4, "assistant", "Day 2 is the long one: Sintra by train.", now - 108_000_000, face = 48),
        )

        private val EFFORTS = Reasoning(
            listOf(Effort("off", "Off"), Effort("low", "Low"), Effort("high", "High"), Effort("max", "Max")),
            defaultEffort = "high",
        )

        private val CATALOG = ModelCatalog(
            listOf(
                ModelProvider("deepseek-account", "DeepSeek Account", listOf(
                    CatalogModel("deepseek-v4-pro", "DeepSeek V4 Pro", EFFORTS),
                    CatalogModel("deepseek-v4-flash", "DeepSeek V4 Flash", EFFORTS),
                )),
                ModelProvider("deepseek", "DeepSeek", listOf(
                    CatalogModel("deepseek-v4-pro", "DeepSeek V4 Pro", EFFORTS),
                    CatalogModel("deepseek-v4-flash", "DeepSeek V4 Flash", EFFORTS),
                )),
                ModelProvider("openrouter", "OpenRouter", listOf(
                    CatalogModel("moonshotai/kimi-k2-thinking", "Kimi K2 Thinking"),
                    CatalogModel("qwen/qwen3-coder", "Qwen3 Coder"),
                    CatalogModel("z-ai/glm-4.6", "GLM 4.6"),
                )),
            ),
        )

        private val DEFAULT_MODEL = ModelSelection("deepseek-account", "deepseek-v4-pro", "high")

        private val MODELS = mapOf(
            "demo-research" to ModelSelection("deepseek-account", "deepseek-v4-pro", "max"),
            "demo-content" to ModelSelection("openrouter", "moonshotai/kimi-k2-thinking"),
            "demo-trip" to ModelSelection("deepseek", "deepseek-v4-flash", "low"),
        )

        private val TRIP_QUESTION = PendingQuestion(
            callId = "demo-trip-q",
            questions = listOf(
                Question(
                    id = "stay",
                    question = "Which area do you want to stay in?",
                    options = listOf(
                        QuestionOption("Alfama", "Old town, steep streets, closest to the views"),
                        QuestionOption("Chiado", "Central, flat, easy for day trips"),
                        QuestionOption("Príncipe Real", "Quiet and green, a short walk to the bars"),
                    ),
                ),
            ),
        )

        private const val REPLY =
            "This is the built-in demo, so there is no model on the other end. " +
                "Pair the app with your own DSH from **Remote access** and the same screen talks to your real sessions."

        private val SCRIPTS: Map<String, List<ChatItem>> = mapOf(
            "demo-ea" to listOf(
                ChatItem.User("1", "Go through my inbox and tell me what actually needs me today"),
                ChatItem.Thinking("2", "Read unread mail from the last 24 hours, group by sender, keep only what needs a decision or a reply."),
                ChatItem.Tool("3", "gmail_search", "is:unread newer_than:1d", ToolState.Done),
                ChatItem.Tool("4", "calendar_list", "today", ToolState.Done),
                ChatItem.Assistant(
                    "5",
                    "Done. Three things need you today, the rest can wait.\n\n" +
                        "1. **Contract from Northwind**: they want a signature by 5 pm. Two clauses changed since the last draft.\n" +
                        "2. **Design review moved** to 14:30. It now overlaps your 1:1, so one of them has to move.\n" +
                        "3. **Invoice #2041** is 9 days overdue. A short reminder is drafted and waiting.\n\n" +
                        "Everything else is newsletters and receipts. I archived 23 of them.",
                ),
                ChatItem.User("6", "Move the 1:1 to tomorrow morning and show me the changed clauses"),
                ChatItem.Tool("7", "calendar_update", "1:1 → Thu 09:30", ToolState.Done),
                ChatItem.Assistant(
                    "8",
                    "The 1:1 is now **Thursday 09:30**, invite updated.\n\n" +
                        "### What changed in the contract\n" +
                        "- *Clause 4.2*: payment terms went from 30 to 45 days\n" +
                        "- *Clause 9.1*: liability cap is now tied to fees paid in the last 12 months\n\n" +
                        "> 9.1 is the one worth a second look before you sign.",
                ),
            ),
            "demo-research" to listOf(
                ChatItem.User("1", "Compare pgvector, Qdrant and Milvus for about 5 million vectors"),
                ChatItem.Thinking("2", "At 5M vectors all three work. The differences are operations, filtering and how much infrastructure comes with each."),
                ChatItem.Tool("3", "web_search", "pgvector hnsw benchmark 5M", ToolState.Done),
                ChatItem.Tool("4", "web_fetch", "https://example.com/vector-db-benchmarks", ToolState.Done),
                ChatItem.Assistant(
                    "5",
                    "Short answer: **pgvector**, unless you outgrow one node.\n\n" +
                        "## How they differ\n" +
                        "- **pgvector**: lives in the Postgres you already run. Filtering is plain SQL. HNSW build is the slow part.\n" +
                        "- **Qdrant**: fastest filtered search of the three, one binary to operate.\n" +
                        "- **Milvus**: built for billions. At 5M it is more moving parts than you need.\n\n" +
                        "All three rank by cosine distance \$d\$, where \$d = 1 - \\cos\\theta\$:\n\n" +
                        "$$\\cos\\theta = \\frac{a \\cdot b}{\\lVert a \\rVert_2 \\, \\lVert b \\rVert_2}, \\quad \\text{recall}@k \\ge 0.95$$\n\n" +
                        "A starting point for the index:\n\n" +
                        "```sql\nCREATE INDEX ON chunks\nUSING hnsw (embedding vector_cosine_ops)\nWITH (m = 16, ef_construction = 64);\n```\n" +
                        "Measure recall on your own queries before tuning `ef_search`.",
                ),
            ),
            "demo-content" to listOf(
                ChatItem.User("1", "Outline the launch post. Keep it under 900 words."),
                ChatItem.Assistant(
                    "2",
                    "Outline is ready, intro has two options.\n\n" +
                        "1. **The problem** in one paragraph, no backstory\n" +
                        "2. **What we built**, with one screenshot\n" +
                        "3. **How it works**: three short sections\n" +
                        "4. **What is next** and where to follow along\n\n" +
                        "Intro A opens with the customer quote. Intro B opens with the number. I would ship **B**.",
                ),
            ),
            "demo-finance" to listOf(
                ChatItem.User("1", "How did this month compare to last?"),
                ChatItem.Tool("2", "sheet_read", "Budget 2026 / November", ToolState.Done),
                ChatItem.Assistant(
                    "3",
                    "Subscriptions are up **18%** on last month, everything else is flat.\n\n" +
                        "| Category | October | November | Change |\n" +
                        "|---|--:|--:|--:|\n" +
                        "| Subscriptions | \$212 | \$250 | **+18%** |\n" +
                        "| Groceries | \$540 | \$536 | −1% |\n" +
                        "| Transport | \$96 | \$98 | +2% |\n\n" +
                        "- Two annual renewals landed in the same week\n" +
                        "- One trial converted that nobody is using\n\n" +
                        "Cancelling the unused one brings the month back under budget.",
                ),
            ),
            "demo-trip" to listOf(
                ChatItem.User("1", "Plan four days in Lisbon in May, not too packed"),
                ChatItem.Assistant(
                    "2",
                    "Four days, one main thing per day.\n\n" +
                        "- **Day 1**: Alfama on foot, sunset at a miradouro\n" +
                        "- **Day 2**: Sintra by train. Day 2 is the long one\n" +
                        "- **Day 3**: Belém in the morning, LX Factory after lunch\n" +
                        "- **Day 4**: slow morning, Gulbenkian, late flight\n\n" +
                        "Book the Sintra palace tickets ahead; the rest can be decided on the day.",
                ),
            ),
        )
    }
}
