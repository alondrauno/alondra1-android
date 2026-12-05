package com.alondra1.app.features.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.alondra1.app.design.AppSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alondra1.app.AppContainer
import com.alondra1.app.BuildConfig
import com.alondra1.app.core.Ids
import com.alondra1.app.data.repository.PlanningException
import com.alondra1.app.data.repository.TodoRepository
import com.alondra1.app.domain.Planning
import com.alondra1.app.domain.TagRules
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Where a saved plan went, so the caller can open it and offer Undo. */
data class PlanSaved(val saved: TodoRepository.SavedPlan, val myDay: Boolean)

private data class Failure(val message: String, val code: String? = null, val question: String? = null, val resetsAt: String? = null)

private enum class Stage { INPUT, WORKING, PREVIEW }

private const val NEW_LIST = "new"
private const val MY_DAY = "myday"

/**
 * Plan for me as a bottom sheet from Lists (FEATURES_EXTENSION Part A §3–§4 and C.2): describe a need, get an editable
 * preview and save the selected tasks as a new list, into a list or My Day. Nothing is saved until the user saves.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlanForMeSheet(container: AppContainer, onDismiss: () -> Unit, onSaved: (PlanSaved) -> Unit, onUsage: () -> Unit) {
    val planning = container.planning
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lists by container.todo.observeLists().collectAsStateWithLifecycle(initialValue = emptyList())
    val tags by container.tags.observeTags().collectAsStateWithLifecycle(initialValue = emptyList())
    val session = container.cloud?.session?.state?.collectAsStateWithLifecycle()
    val signedInNow = session?.value?.signedIn == true
    // The space's plan has no Plan for me (analytics spec §8.1): the plan banner instead of a working form.
    var planGate by remember { mutableStateOf(false) }
    LaunchedEffect(signedInNow) {
        if (planning == null || !signedInNow) return@LaunchedEffect
        planGate = try { !Planning.entitled(planning.quota()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
    }
    val canGenerate = planning != null && signedInNow && !planGate

    var stage by remember { mutableStateOf(Stage.INPUT) }
    var topic by rememberSaveable { mutableStateOf("") }
    var period by rememberSaveable { mutableStateOf(Planning.Period.AUTOMATIC) }
    var detail by rememberSaveable { mutableStateOf(Planning.Detail.BALANCED) }
    var options by rememberSaveable { mutableStateOf(false) }
    var moreExamples by rememberSaveable { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Failure?>(null) }
    var draft by remember { mutableStateOf<Planning.Draft?>(null) }
    var previous by remember { mutableStateOf<Planning.Draft?>(null) }
    var edited by remember { mutableStateOf(false) }
    var instruction by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf(NEW_LIST) }
    var includeDates by remember { mutableStateOf(false) }
    var tagId by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmClose by remember { mutableStateOf(false) }
    var saveId by remember { mutableStateOf(Ids.newId()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val generation = remember { mutableIntStateOf(0) } // a cancelled request's late answer is ignored

    fun close() {
        if (stage == Stage.PREVIEW && edited) confirmClose = true else { job?.cancel(); onDismiss() }
    }

    fun edit(change: (Planning.Draft) -> Planning.Draft) { draft = draft?.let(change); edited = true }
    fun row(key: String, change: (Planning.DraftTask) -> Planning.DraftTask) = edit { d -> d.copy(tasks = d.tasks.map { if (it.key == key) change(it) else it }) }

    fun generate(mode: Planning.Mode) {
        val repo = planning ?: return
        val mine = ++generation.intValue
        val back = if (draft != null) Stage.PREVIEW else Stage.INPUT
        failure = null
        stage = Stage.WORKING
        val body = Planning.requestBody(
            topic = topic.ifBlank { draft?.title.orEmpty() }, period = period, detail = detail, mode = mode,
            locale = Locale.getDefault().toLanguageTag(), timeZone = ZoneId.systemDefault().id,
            instruction = instruction, previous = draft,
        )
        job = scope.launch {
            try {
                val next = Planning.draftOf(repo.generate(body))
                if (mine != generation.intValue) return@launch
                if (draft != null && mode != Planning.Mode.CREATE) previous = draft
                if (draft != null) container.telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.PlanResult("regenerated"))
                draft = next; edited = false; instruction = ""; saveId = Ids.newId(); stage = Stage.PREVIEW
            } catch (e: PlanningException) {
                if (mine != generation.intValue) return@launch
                stage = back
                if (e.code == "PLAN_REQUIRED") { planGate = true; return@launch }
                failure = Failure(Planning.errorMessage(e.code, e.message), e.code, e.question, e.resetsAt)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine != generation.intValue) return@launch
                stage = back
                failure = Failure("The plan could not be made. Try again.")
            }
        }
    }

    fun save() {
        val d = draft ?: return
        if (saving) return
        saving = true
        failure = null
        scope.launch {
            try {
                val myDay = destination == MY_DAY
                val listId = when (destination) { NEW_LIST -> null; MY_DAY -> container.todo.ensureDefaultList().id; else -> destination }
                val saved = container.todo.savePlan(saveId, if (destination == NEW_LIST) d.title else null, listId, d.tasks, includeDates, myDay)
                tagId?.let { id -> runCatching { container.tags.setTag(TagRules.TASK, saved.taskIds, id, true) } }
                container.telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.PlanResult("saved"))
                onSaved(PlanSaved(saved, myDay))
            } catch (e: Exception) {
                failure = Failure(e.message ?: "The plan could not be saved.")
                saving = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = { close() }, sheetState = sheet, modifier = Modifier.testTag("planSheet")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(if (stage == Stage.PREVIEW) "Your plan" else "Plan for me", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { close() }) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }

            if (stage != Stage.PREVIEW) {
                Text("Tell us what you have in mind.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = topic, onValueChange = { topic = it.take(Planning.MAX_TOPIC + 1) }, enabled = stage == Stage.INPUT,
                    placeholder = { Text("I want to...") }, minLines = 3, isError = topic.length > Planning.MAX_TOPIC,
                    supportingText = { if (topic.length > Planning.MAX_TOPIC) Text("Keep it under ${Planning.MAX_TOPIC} characters.") },
                    modifier = Modifier.fillMaxWidth().testTag("planTopic").semantics { contentDescription = "What do you want to plan?" },
                )
                Text("Looking for inspiration?", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (if (moreExamples) Planning.EXAMPLES else Planning.EXAMPLES.take(6)).forEach { x ->
                        AssistChip(onClick = { topic = x.text }, label = { Text(x.label) }, enabled = stage == Stage.INPUT, modifier = Modifier.testTag("example:${x.label}"))
                    }
                    if (!moreExamples) TextButton(onClick = { moreExamples = true }) { Text("More ideas") }
                }
                TextButton(onClick = { options = !options }) { Text(if (options) "Hide options" else "Options") }
                if (options) {
                    Text("Time", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Planning.Period.entries.forEach { p -> FilterChip(selected = period == p, onClick = { period = p }, label = { Text(p.label) }) }
                    }
                    Text("Detail", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Planning.Detail.entries.forEach { d -> FilterChip(selected = detail == d, onClick = { detail = d }, label = { Text(d.label) }) }
                    }
                }
                Text(
                    "AI-assisted suggestions. You're always in control. What you type here is sent to the Hey Genda planning service and its " +
                        "AI provider (Azure OpenAI) to make the plan; nothing else from your account is sent. Don't enter confidential information.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (planning == null || !signedInNow) MagicGate(container, "account", Planning.GATE_ACCOUNT_TITLE, Planning.GATE_ACCOUNT_BODY + " Sign in or create an account in Settings → Account.", Modifier.testTag("planSignIn"))
                else if (planGate) MagicGate(container, "plan", Planning.GATE_PLAN_TITLE, Planning.GATE_PLAN_BODY, Modifier.testTag("planGate"))
                failure?.let { FailureText(it, onUsage) }
                if (stage == Stage.WORKING) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Putting your plan together…", modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { generation.intValue++; job?.cancel(); stage = if (draft != null) Stage.PREVIEW else Stage.INPUT }) { Text("Cancel") }
                    }
                } else {
                    Button(
                        onClick = { generate(Planning.Mode.CREATE) },
                        enabled = canGenerate && topic.isNotBlank() && topic.length <= Planning.MAX_TOPIC,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("createPlan"),
                    ) { Text("Create my plan") }
                }
            }

            val d = draft
            if (stage == Stage.PREVIEW && d != null) {
                previous?.let { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("This is a new plan.", modifier = Modifier.weight(1f))
                        TextButton(onClick = { draft = p; previous = null }) { Text("Previous plan") }
                    }
                }
                OutlinedTextField(value = d.title, onValueChange = { v -> edit { it.copy(title = v.take(120)) } }, label = { Text("List name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("planTitle"))
                if (d.description.isNotBlank()) Text(d.description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${d.selected.size} of ${d.tasks.size} tasks selected", modifier = Modifier.weight(1f).testTag("planCount"))
                    TextButton(onClick = { edit { x -> x.copy(tasks = x.tasks.map { it.copy(include = true) }) } }) { Text("All") }
                    TextButton(onClick = { edit { x -> x.copy(tasks = x.tasks.map { it.copy(include = false) }) } }) { Text("None") }
                }
                d.tasks.forEachIndexed { i, t ->
                    Column(Modifier.fillMaxWidth().testTag("planRow:$i")) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = t.include, onCheckedChange = { c -> row(t.key) { it.copy(include = c) } },
                                modifier = Modifier.semantics { contentDescription = "Include ${t.title}" })
                            OutlinedTextField(value = t.title, onValueChange = { v -> row(t.key) { it.copy(title = v.take(200)) } }, singleLine = true,
                                modifier = Modifier.weight(1f).testTag("planTask:$i"))
                            IconButton(onClick = { expanded = if (expanded == t.key) null else t.key }) {
                                Text("⋯", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { contentDescription = "Details of ${t.title}" })
                            }
                        }
                        val meta = listOfNotNull(t.date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)), t.minutes?.let { "$it min" },
                            t.subtasks.size.takeIf { it > 0 }?.let { "$it steps" }).joinToString(" · ")
                        if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 48.dp))
                        if (expanded == t.key) Column(Modifier.padding(start = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = t.description, onValueChange = { v -> row(t.key) { it.copy(description = v) } }, label = { Text("Details") }, modifier = Modifier.fillMaxWidth())
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Important", modifier = Modifier.weight(1f))
                                AppSwitch(checked = t.important, onCheckedChange = { c -> row(t.key) { it.copy(important = c) } })
                            }
                            t.subtasks.forEachIndexed { j, s ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(value = s, onValueChange = { v -> row(t.key) { x -> x.copy(subtasks = x.subtasks.mapIndexed { k, o -> if (k == j) v else o }) } },
                                        singleLine = true, label = { Text("Step ${j + 1}") }, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { row(t.key) { x -> x.copy(subtasks = x.subtasks.filterIndexed { k, _ -> k != j }) } }) { Icon(Icons.Filled.Close, "Remove step ${j + 1}") }
                                }
                            }
                            Row {
                                if (t.subtasks.size < 10) TextButton(onClick = { row(t.key) { it.copy(subtasks = it.subtasks + "") } }) { Text("Add step") }
                                if (t.date != null) TextButton(onClick = { row(t.key) { it.copy(date = null) } }) { Text("Remove date") }
                                IconButton(onClick = { edit { x -> x.copy(tasks = x.tasks.move(i, -1)) } }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, "Move up") }
                                IconButton(onClick = { edit { x -> x.copy(tasks = x.tasks.move(i, 1)) } }, enabled = i < d.tasks.size - 1) { Icon(Icons.Filled.ArrowDownward, "Move down") }
                                TextButton(onClick = { edit { x -> x.copy(tasks = x.tasks.filterNot { it.key == t.key }) } }) { Text("Remove") }
                            }
                        }
                    }
                }
                TextButton(onClick = { edit { it.copy(tasks = it.tasks + Planning.DraftTask(title = "")) } }) { Text("+ Add a task") }

                OutlinedTextField(value = instruction, onValueChange = { instruction = it.take(2000) }, label = { Text("Adjust my plan") },
                    placeholder = { Text("For example: make it cheaper") }, modifier = Modifier.fillMaxWidth().testTag("planInstruction"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { generate(Planning.Mode.REFINE) }, enabled = instruction.isNotBlank()) { Text("Adjust my plan") }
                    OutlinedButton(onClick = { generate(Planning.Mode.ALTERNATIVE) }) { Text("Try another plan") }
                }

                Picker("Save to", when (destination) { NEW_LIST -> "A new list"; MY_DAY -> "My Day"; else -> lists.firstOrNull { it.id == destination }?.name ?: "A new list" },
                    listOf(NEW_LIST to "A new list", MY_DAY to "My Day") + lists.map { it.id to it.name }) { destination = it }
                if (tags.isNotEmpty()) Picker("Tag", tags.firstOrNull { it.id == tagId }?.let { "#" + it.name } ?: "No tag",
                    listOf("" to "No tag") + tags.map { it.id to "#" + it.name }) { tagId = it.ifEmpty { null } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Include suggested due dates", modifier = Modifier.weight(1f))
                    AppSwitch(checked = includeDates, onCheckedChange = { includeDates = it }, modifier = Modifier.testTag("planDates"))
                }
                failure?.let { FailureText(it, onUsage) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { close() }, modifier = Modifier.weight(1f)) { Text("Not now") }
                    Button(onClick = { save() }, enabled = !saving && d.selected.isNotEmpty() && (destination != NEW_LIST || d.title.isNotBlank()),
                        modifier = Modifier.weight(1f).testTag("savePlan")) {
                        if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(if (destination == NEW_LIST) "Save as a list" else "Add to my list")
                    }
                }
            }
        }
    }

    if (confirmClose) AlertDialog(
        onDismissRequest = { confirmClose = false },
        title = { Text("Close without saving?") },
        text = { Text("Your edits to this plan are discarded.") },
        confirmButton = { TextButton(onClick = { confirmClose = false; container.telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.PlanResult("discarded")); onDismiss() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Keep editing") } },
    )
}

private fun <T> List<T>.move(index: Int, delta: Int): List<T> {
    val target = (index + delta).coerceIn(0, size - 1)
    if (target == index) return this
    return toMutableList().apply { add(target, removeAt(index)) }
}

@Composable
private fun FailureText(f: Failure, onUsage: () -> Unit) {
    Column(Modifier.testTag("planError")) {
        Text(if (f.code == "CLARIFICATION_REQUIRED" && f.question != null) "One more detail: ${f.question} Add it to your text and try again." else f.message,
            color = MaterialTheme.colorScheme.error)
        if (f.code == "QUOTA_EXCEEDED") TextButton(onClick = onUsage) { Text("Usage & limits") }
    }
}

@Composable
private fun Picker(label: String, current: String, choices: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        androidx.compose.foundation.layout.Box {
            TextButton(onClick = { open = true }, modifier = Modifier.testTag("picker:$label")) { Text(current) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                choices.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onPick(id) }) }
            }
        }
    }
}

/** Settings → Usage & limits: the account's Plan for me allowance (counts only). */
@Composable
fun PlanUsageSection(container: AppContainer) {
    val planning = container.planning
    val signedIn = container.cloud?.session?.state?.collectAsStateWithLifecycle()?.value?.signedIn == true
    var lines by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(signedIn) {
        if (planning == null || !signedIn) return@LaunchedEffect
        error = null
        try {
            val fmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            lines = Planning.usageLines(planning.usage()) { iso ->
                runCatching { java.time.Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate().format(fmt) }.getOrDefault(iso)
            }
        } catch (e: PlanningException) {
            error = if (e.code == "NETWORK") "You're offline; usage shows when you're back online." else "Usage is unavailable right now."
        }
    }
    Column(Modifier.padding(vertical = 8.dp).testTag("planUsage"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Plan for me", style = MaterialTheme.typography.titleSmall)
        when {
            planning == null || !signedIn -> Text("Sign in to see your Plan for me allowance.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            error != null -> Text(error!!, color = MaterialTheme.colorScheme.onSurfaceVariant)
            lines == null -> Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> lines!!.forEach { Text(it) }
        }
    }
}

/** The inline unlock banner in the feature surface (analytics spec §8.2), never a start-up pop-up. */
@Composable
private fun MagicGate(container: AppContainer, gate: String, title: String, body: String, modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    // Counted once per display with usage statistics on (analytics spec §8.2); leaving without a choice is dismissed.
    val chose = remember(gate) { booleanArrayOf(false) }
    androidx.compose.runtime.DisposableEffect(gate) {
        container.telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.GateShown(gate))
        onDispose { if (!chose[0]) container.telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.GateDismissed(gate)) }
    }
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = {
                chose[0] = true
                container.telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.GateClicked(gate, "view_plans"))
                runCatching { uri.openUri("${BuildConfig.WEBSITE_ORIGIN}/pricing/") }
            }) { Text("View plans") }
        }
    }
}
