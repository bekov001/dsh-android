package app.dsh.mobile.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dsh.mobile.data.CatalogModel
import app.dsh.mobile.data.ModelCatalog
import app.dsh.mobile.data.ModelProvider
import app.dsh.mobile.data.ModelSelection

/** Searching pays off only past a screenful of models. */
private const val SEARCH_FROM = 8

/**
 * Pick the model, and its reasoning effort, for the chat's next requests.
 * The same model often appears under several providers (an account route
 * and an API-key route), so models are listed under their provider.
 * `catalog` is null while the host is still answering.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ModelSheet(
    catalog: ModelCatalog?,
    current: ModelSelection?,
    onPick: (ModelSelection) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ink.Surface,
        contentColor = Ink.Text,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).navigationBarsPadding().imePadding()) {
            Text("Model", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
            val chosen = current?.let { catalog?.find(it) }
            val efforts = chosen?.reasoning?.efforts.orEmpty()
            if (current != null && efforts.isNotEmpty()) {
                Text(
                    "Reasoning for ${chosen?.name}",
                    color = Ink.Muted,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    efforts.forEach { effort ->
                        val on = effort.id == (current.reasoningEffort ?: chosen?.reasoning?.defaultEffort)
                        Text(
                            effort.name,
                            color = if (on) Ink.OnAction else Ink.Text,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .then(if (on) Modifier.background(Ink.Action) else Modifier.border(1.dp, Ink.Line, RoundedCornerShape(18.dp)))
                                .clickable(onClickLabel = "Reasoning ${effort.name}") {
                                    if (!on) onPick(current.copy(reasoningEffort = effort.id))
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            val total = catalog?.groups?.sumOf { it.models.size } ?: 0
            if (total > SEARCH_FROM) {
                SearchField(query, onChange = { query = it })
                Spacer(Modifier.height(8.dp))
            }
            val needle = query.trim()
            val groups = catalog?.groups.orEmpty()
                .map { group -> group.copy(models = group.models.filter { needle.isEmpty() || it.name.contains(needle, true) || it.id.contains(needle, true) }) }
                .filter { it.models.isNotEmpty() }
            when {
                catalog == null -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
                groups.isEmpty() -> Text(
                    if (needle.isEmpty()) "No models are available on the computer." else "No model matches \"$needle\".",
                    color = Ink.Muted,
                    modifier = Modifier.padding(20.dp),
                )
                // Opens on the current model's provider, not at the top of a long list.
                else -> LazyColumn(state = rememberLazyListState(remember { startIndex(groups, current) })) {
                    groups.forEach { group ->
                        stickyHeader(key = "h:${group.id}") { GroupHeader(group) }
                        items(group.models, key = { "m:${group.id}/${it.id}" }) { model ->
                            val on = current?.provider == group.id && current.model == model.id
                            ModelRow(model, on) {
                                if (!on) onPick(ModelSelection(group.id, model.id, model.reasoning?.defaultEffort))
                                onDismiss()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The list position of the provider heading above [current], counting headings as rows. */
private fun startIndex(groups: List<ModelProvider>, current: ModelSelection?): Int {
    var index = 0
    for (group in groups) {
        if (group.id == current?.provider && group.models.any { it.id == current.model }) return index
        index += 1 + group.models.size
    }
    return 0
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).background(Ink.Raised).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Ink.Muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search models", color = Ink.Muted, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                cursorBrush = SolidColor(Ink.Text),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun GroupHeader(group: ModelProvider) {
    Text(
        group.name,
        color = Ink.Muted,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().background(Ink.Surface).padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun ModelRow(model: CatalogModel, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(model.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        // The check's place is kept on every row, so names wrap the same way.
        Box(Modifier.size(22.dp)) {
            if (on) Icon(Icons.Rounded.Check, "Current model", tint = Ink.Action, modifier = Modifier.size(22.dp))
        }
    }
}
