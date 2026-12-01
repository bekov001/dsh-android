package app.dsh.mobile.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Where a session's next request goes: a provider route, a model on it, and how hard it reasons when the model can. */
@Serializable
data class ModelSelection(val provider: String, val model: String, val reasoningEffort: String? = null)

/** What `session/modelCatalog` answers: every model the host can route to now, grouped by provider. */
@Serializable
data class ModelCatalog(val groups: List<ModelProvider> = emptyList()) {
    fun find(selection: ModelSelection): CatalogModel? =
        groups.firstOrNull { it.id == selection.provider }?.models?.firstOrNull { it.id == selection.model }
}

@Serializable
data class ModelProvider(val id: String, val name: String, val models: List<CatalogModel> = emptyList())

@Serializable
data class CatalogModel(val id: String, val name: String, val reasoning: Reasoning? = null)

/** The reasoning efforts one model route offers; a model without them has no effort to pick. */
@Serializable
data class Reasoning(val efforts: List<Effort> = emptyList(), val defaultEffort: String? = null)

@Serializable
data class Effort(val id: String, val name: String)

@Serializable
internal class SelectedModel(val selected: ModelSelection)

/**
 * How a selection reads in the chat header and menu: the catalog name and
 * effort, or the raw model id while the catalog is not loaded or no longer
 * lists the model.
 */
fun modelLabel(selection: ModelSelection, catalog: ModelCatalog?): String {
    val known = catalog?.find(selection)
    val effort = selection.reasoningEffort?.let { id -> known?.reasoning?.efforts?.firstOrNull { it.id == id }?.name ?: id }
    return listOfNotNull(known?.name ?: selection.model, effort).joinToString(" · ")
}

/**
 * The host's `modelSelection` projection for one followed session, kept
 * current between snapshots from the two events that move it:
 * `model/selection` records a choice for the next request, and
 * `request/header` records the model a request actually used, which settles
 * a matching choice.
 */
class ModelFold {
    private var lastUsed: ModelSelection? = null
    private var pending: ModelSelection? = null

    /** The model the next request will use; null before the session has used or picked one. */
    val next: ModelSelection? @Synchronized get() = pending ?: lastUsed

    /** The `{lastUsed, next}` view a follow snapshot carries. */
    @Synchronized
    fun snapshot(view: JsonElement?) {
        val values = view.obj() ?: return
        lastUsed = values["lastUsed"].selection()
        pending = values["next"].selection().takeIf { it != lastUsed }
    }

    @Synchronized
    fun event(event: JsonObject) {
        val data = event["data"].obj() ?: return
        when (event["type"].str()) {
            "model/selection" -> pending = data.selection()
            "request/header" -> data["header"].obj()?.get("config").selection()?.let { used ->
                lastUsed = used
                if (pending == used) pending = null
            }
        }
    }

    /** A choice the host just accepted, shown before its event comes back on the stream. */
    @Synchronized
    fun chose(selection: ModelSelection) {
        pending = selection.takeIf { it != lastUsed }
    }

    private fun JsonElement?.selection(): ModelSelection? {
        val values = obj() ?: return null
        return ModelSelection(
            provider = values["provider"].str() ?: return null,
            model = values["model"].str() ?: return null,
            // A request header may carry the effort as a non-string id.
            reasoningEffort = (values["reasoningEffort"] as? JsonPrimitive)?.contentOrNull,
        )
    }
}
