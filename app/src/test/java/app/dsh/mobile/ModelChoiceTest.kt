package app.dsh.mobile

import app.dsh.mobile.data.CatalogModel
import app.dsh.mobile.data.Effort
import app.dsh.mobile.data.ModelCatalog
import app.dsh.mobile.data.ModelFold
import app.dsh.mobile.data.ModelProvider
import app.dsh.mobile.data.ModelSelection
import app.dsh.mobile.data.Reasoning
import app.dsh.mobile.data.modelLabel
import app.dsh.mobile.data.wire.WireJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelChoiceTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    private val flash = ModelSelection("deepseek", "deepseek-flash", "high")
    private val pro = ModelSelection("deepseek", "deepseek-v4-pro", "max")

    @Test
    fun `a snapshot shows the choice waiting for the next request`() {
        val fold = ModelFold()
        assertNull(fold.next)
        fold.snapshot(
            json(
                """{"lastUsed":{"provider":"deepseek","model":"deepseek-flash","reasoningEffort":"high"},
                   "next":{"provider":"deepseek","model":"deepseek-v4-pro","reasoningEffort":"max"}}""",
            ),
        )
        assertEquals(pro, fold.next)
    }

    @Test
    fun `a selection event moves the next model and a request using it settles it`() {
        val fold = ModelFold()
        fold.snapshot(json("""{"lastUsed":{"provider":"deepseek","model":"deepseek-flash","reasoningEffort":"high"},"next":null}"""))
        assertEquals(flash, fold.next)

        fold.event(json("""{"seq":7,"type":"model/selection","data":{"provider":"deepseek","model":"deepseek-v4-pro","reasoningEffort":"max"}}"""))
        assertEquals(pro, fold.next)

        // Request headers carry the route under header.config, among other settings.
        fold.event(json("""{"seq":8,"type":"request/header","data":{"header":{"config":{"provider":"deepseek","model":"deepseek-v4-pro","reasoningEffort":"max","temperature":1}}}}"""))
        assertEquals(pro, fold.next)

        // A later request on another route (a host-side default, say) is what the next one uses too.
        fold.event(json("""{"seq":9,"type":"request/header","data":{"header":{"config":{"provider":"deepseek","model":"deepseek-flash"}}}}"""))
        assertEquals(ModelSelection("deepseek", "deepseek-flash"), fold.next)
    }

    @Test
    fun `an accepted choice shows before its event arrives`() {
        val fold = ModelFold()
        fold.snapshot(json("""{"lastUsed":{"provider":"deepseek","model":"deepseek-flash","reasoningEffort":"high"},"next":{"provider":"deepseek","model":"deepseek-flash","reasoningEffort":"high"}}"""))
        fold.chose(pro)
        assertEquals(pro, fold.next)
        fold.event(json("""{"seq":3,"type":"model/selection","data":{"provider":"deepseek","model":"deepseek-v4-pro","reasoningEffort":"max"}}"""))
        assertEquals(pro, fold.next)
    }

    @Test
    fun `other events leave the model alone`() {
        val fold = ModelFold()
        fold.snapshot(json("""{"lastUsed":{"provider":"deepseek","model":"deepseek-flash"},"next":{"provider":"deepseek","model":"deepseek-flash"}}"""))
        fold.event(json("""{"seq":4,"type":"message/assistant","data":{"content":[]}}"""))
        assertEquals(ModelSelection("deepseek", "deepseek-flash"), fold.next)
    }

    @Test
    fun `labels use catalog names and fall back to the raw id`() {
        val catalog = ModelCatalog(
            listOf(
                ModelProvider("deepseek", "DeepSeek", listOf(
                    CatalogModel("deepseek-flash", "DeepSeek V4 Flash", Reasoning(listOf(Effort("off", "Off"), Effort("high", "High")), "high")),
                )),
            ),
        )
        assertEquals("DeepSeek V4 Flash · High", modelLabel(flash, catalog))
        assertEquals("deepseek-flash · high", modelLabel(flash, null))
        assertEquals("deepseek-v4-pro · max", modelLabel(pro, catalog))
        assertEquals("DeepSeek V4 Flash", modelLabel(ModelSelection("deepseek", "deepseek-flash"), catalog))
    }

    @Test
    fun `the host catalog decodes without its default and failures`() {
        val catalog = WireJson.decodeFromString(
            ModelCatalog.serializer(),
            """{"default":{"provider":"deepseek","model":"deepseek-flash"},"routableProviders":["deepseek"],
               "groups":[{"id":"deepseek","name":"DeepSeek","models":[
                 {"id":"deepseek-flash","name":"DeepSeek V4 Flash","reasoning":{"efforts":[{"id":"off","name":"Off","description":"x"}],"defaultEffort":"off"}},
                 {"id":"plain","name":"Plain","description":"no effort"}]}],
               "failures":[{"id":"x","name":"X","message":"down"}]}""",
        )
        assertEquals(listOf("deepseek-flash", "plain"), catalog.groups.single().models.map { it.id })
        assertEquals("off", catalog.groups.single().models.first().reasoning?.defaultEffort)
        assertNull(catalog.groups.single().models.last().reasoning)
    }
}
