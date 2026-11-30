package app.dsh.mobile.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dsh.mobile.data.PendingQuestion
import app.dsh.mobile.data.Question
import app.dsh.mobile.data.QuestionAnswer

/** Letters for options, like a printed quiz: A, B, C … */
private fun letter(index: Int) = if (index < 26) ('A' + index).toString() else "${index + 1}"

/**
 * An agent's question above the composer. A single-choice question answers
 * on tap; a multiple-choice one collects picks until Send. Each call may hold
 * several questions, asked one after another and sent together. Closing the
 * card only hides it here: the question stays answerable on the computer.
 */
@Composable
fun QuestionCard(pending: PendingQuestion, onAnswer: (List<QuestionAnswer>) -> Unit, onClose: () -> Unit) {
    val questions = pending.questions
    if (questions.isEmpty()) return
    var step by remember(pending.callId) { mutableIntStateOf(0) }
    val answers = remember(pending.callId) { mutableStateMapOf<String, QuestionAnswer>() }
    val question = questions[step.coerceIn(questions.indices)]

    fun record(answer: QuestionAnswer) {
        answers[answer.id] = answer
        if (step < questions.lastIndex) step++ else onAnswer(questions.map { answers[it.id] ?: QuestionAnswer(it.id, emptyList()) })
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp)
            .clip(RoundedCornerShape(22.dp)).background(Ink.Surface).border(1.dp, Ink.Line, RoundedCornerShape(22.dp))
            .animateContentSize().padding(top = 14.dp, bottom = 10.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 2.dp)) {
                val label = listOfNotNull(question.header, if (questions.size > 1) "${step + 1} of ${questions.size}" else null).joinToString(" · ")
                if (label.isNotEmpty()) Text(label, color = Ink.Muted, style = MaterialTheme.typography.labelMedium)
                Text(question.question, style = MaterialTheme.typography.titleMedium)
                question.detail?.takeIf(String::isNotBlank)?.let { Text(it, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp)) }
            }
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Hide question", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Hide question", tint = Ink.Muted, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.size(10.dp))
        QuestionBody(question, key = "${pending.callId}:${question.id}", onAnswer = ::record)
    }
}

@Composable
private fun QuestionBody(question: Question, key: String, onAnswer: (QuestionAnswer) -> Unit) {
    val picked = remember(key) { mutableStateListOf<String>() }
    var custom by remember(key) { mutableStateOf("") }
    val multi = question.multiSelect

    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        question.options.forEachIndexed { index, option ->
            val chosen = option.label in picked
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (chosen) Ink.Raised else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(onClickLabel = option.label) {
                        if (multi) { if (chosen) picked.remove(option.label) else picked.add(option.label) }
                        else onAnswer(QuestionAnswer(question.id, listOf(option.label)))
                    }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(if (chosen) Ink.Action else Ink.Raised),
                    contentAlignment = Alignment.Center,
                ) {
                    if (chosen) Icon(Icons.Rounded.Check, null, tint = Ink.OnAction, modifier = Modifier.size(16.dp))
                    else Text(letter(index), color = Ink.Muted, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(option.label, style = MaterialTheme.typography.bodyLarge)
                    option.description?.takeIf(String::isNotBlank)?.let { Text(it, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        // Free text: the only input for an open question, "something else" otherwise.
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(14.dp)).border(1.dp, Ink.Line, RoundedCornerShape(14.dp))
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (custom.isEmpty()) Text(if (question.options.isEmpty()) "Your answer" else "Something else…", color = Ink.Faint, style = MaterialTheme.typography.bodyLarge)
                BasicTextField(
                    value = custom,
                    onValueChange = { custom = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                    cursorBrush = SolidColor(Ink.Text),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (custom.isNotBlank() || picked.isNotEmpty()) onAnswer(QuestionAnswer(question.id, picked.toList(), custom.trim().ifEmpty { null })) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val ready = custom.isNotBlank() || (multi && picked.isNotEmpty())
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (ready) Ink.Action else Ink.Raised)
                    .clickable(enabled = ready, onClickLabel = "Send answer") { onAnswer(QuestionAnswer(question.id, picked.toList(), custom.trim().ifEmpty { null })) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.ArrowUpward, "Send answer", tint = if (ready) Ink.OnAction else Ink.Faint, modifier = Modifier.size(20.dp))
            }
        }
    }
}
