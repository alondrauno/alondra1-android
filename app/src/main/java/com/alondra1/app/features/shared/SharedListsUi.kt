package com.alondra1.app.features.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.alondra1.app.auth.ApiException
import com.alondra1.app.data.repository.SharedListsRepository
import com.alondra1.app.domain.Frequency
import com.alondra1.app.domain.Recurrence
import com.alondra1.app.domain.SharedLists
import java.time.LocalDate
import kotlinx.coroutines.launch

// Shared lists on Android (shared lists spec V2.1 §3.7): a section in Lists (no new tab), a sheet per list, New shared
// list and Join with a code. The server decides every permission. This device keeps a copy per account (§3.5,
// SharedListsRepository): it opens offline, and ticks, new tasks and comments made offline are sent later.

private fun messageOf(e: Throwable): String = when {
    e is ApiException && e.isNetwork -> "This needs a connection. Try again when you're online."
    e is ApiException -> e.message ?: "Something went wrong. Try again."
    e is java.io.IOException -> "This needs a connection. Try again when you're online."
    else -> "Something went wrong. Try again."
}

/** An invitation code from a link that opened the app (MainActivity), waiting for Shared lists to show it. */
object SharedInvites {
    val pending = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}

/** The "Shared lists" part of the Lists screen. */
@Composable
fun SharedListsSection(repo: SharedListsRepository?, signedIn: Boolean, onSignIn: () -> Unit) {
    var lists by remember { mutableStateOf<List<SharedLists.SharedList>>(emptyList()) }
    var open by remember { mutableStateOf<SharedLists.SharedList?>(null) }
    var creating by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }
    var emailSettings by remember { mutableStateOf(false) }
    var invite by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val pendingInvite by SharedInvites.pending.collectAsState()
    // Opened from an invitation link: the Join dialog shows it at once (signed in), or waits for signing in.
    LaunchedEffect(pendingInvite, signedIn) {
        val token = pendingInvite ?: return@LaunchedEffect
        if (repo == null || !signedIn) return@LaunchedEffect
        invite = token; joining = true
        SharedInvites.pending.value = null
    }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(signedIn, reload) {
        if (repo == null || !signedIn) { lists = emptyList(); return@LaunchedEffect }
        lists = repo.cachedLists() // this device's copy first
        try { lists = repo.lists(); error = null } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = messageOf(e) }
    }
    Column(Modifier.fillMaxWidth().testTag("sharedLists")) {
        com.alondra1.app.design.SectionLabel("Shared lists", modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        if (repo == null || !signedIn) {
            Text(if (pendingInvite != null) "To join the shared list you were invited to, sign in with the email address the invitation was sent to. Joining is free."
                else "Share lists with family and friends. It's free with an Hey Genda account.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp).testTag("sharedSignInNote"))
            TextButton(onClick = onSignIn, modifier = Modifier.testTag("sharedSignIn")) { Text("Sign in") }
            return@Column
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp)) }
        lists.forEach { l ->
            com.alondra1.app.design.ListRow(Icons.Outlined.Group, l.name, if (l.memberCount > 1) l.memberCount else 0, onClick = { open = l },
                modifier = Modifier.testTag("shared:${l.name}"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            OutlinedButton(onClick = { creating = true }, modifier = Modifier.testTag("newSharedList")) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("New shared list")
            }
            TextButton(onClick = { joining = true }, modifier = Modifier.testTag("joinSharedList")) { Text("Join with a code") }
        }
        TextButton(onClick = { emailSettings = true }, modifier = Modifier.testTag("sharedEmailSettings")) { Text("Email settings") }
    }
    if (repo == null) return
    if (creating) NewSharedListDialog(repo, onDismiss = { creating = false }) { made -> creating = false; reload++; open = made }
    if (joining) JoinSharedListDialog(repo, invite, onDismiss = { joining = false; invite = null }) { joined -> joining = false; invite = null; reload++; open = joined }
    open?.let { l -> SharedListSheet(repo, l, onDismiss = { open = null; reload++ }) }
    if (emailSettings) EmailSettingsDialog(repo, onDismiss = { emailSettings = false })
}

@Composable
private fun NewSharedListDialog(repo: SharedListsRepository, onDismiss: () -> Unit, onCreated: (SharedLists.SharedList) -> Unit) {
    val telemetry = com.alondra1.app.ui.LocalContainer.current.telemetry
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(SharedLists.Mode.COLLABORATIVE) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New shared list") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("A new, empty list that you can share. Your other lists stay private; nothing else is uploaded.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = name, onValueChange = { name = it.take(100) }, singleLine = true, label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("sharedName"))
                Text("How do people work on it?", style = MaterialTheme.typography.labelLarge)
                SharedLists.Mode.entries.forEach { m ->
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = mode == m, onClick = { mode = m }, role = Role.RadioButton).padding(vertical = 4.dp).testTag("mode:${m.label}")) {
                        RadioButton(selected = mode == m, onClick = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(m.label, style = MaterialTheme.typography.bodyLarge)
                            Text(m.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text("This can't be changed later.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    try { val created = repo.create(name, mode); telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.SharedListCreated(mode.wire)); onCreated(created) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = messageOf(e) }
                    busy = false
                }
            }, modifier = Modifier.testTag("createShared")) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun JoinSharedListDialog(repo: SharedListsRepository, initial: String?, onDismiss: () -> Unit, onJoined: (SharedLists.SharedList) -> Unit) {
    val telemetry = com.alondra1.app.ui.LocalContainer.current.telemetry
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(initial.orEmpty()) }
    var preview by remember { mutableStateOf<SharedLists.Preview?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun attempt(block: suspend () -> Unit) = scope.launch {
        try { error = null; block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = messageOf(e) }
    }
    // From an invitation link: show what it is for at once; joining stays the person's choice.
    LaunchedEffect(initial) { if (initial != null) attempt { preview = repo.preview(initial) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join a shared list") },
        text = {
            Column {
                Text("Paste the code or the link from the invitation email. Sign in with the address it was sent to.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = code, onValueChange = { code = it; preview = null }, singleLine = true, label = { Text("Invitation code or link") },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("joinCode"))
                preview?.let { p ->
                    Text("${p.listName} · ${p.mode.label}", style = MaterialTheme.typography.titleSmall)
                    Text(p.mode.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${p.invitedBy} invited you as ${p.role.label.lowercase()}. They will see your email address; you'll see this list and nothing else of theirs.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
            }
        },
        confirmButton = {
            if (preview == null) TextButton(enabled = code.isNotBlank(), onClick = { attempt { preview = repo.preview(SharedLists.tokenFrom(code)) } },
                modifier = Modifier.testTag("showInvite")) { Text("Show the invitation") }
            else TextButton(onClick = { attempt { val joined = repo.accept(SharedLists.tokenFrom(code)); telemetry.track(com.alondra1.app.data.telemetry.Telemetry.Event.SharedListJoined); onJoined(joined) } }, modifier = Modifier.testTag("joinList")) { Text("Join the list") }
        },
        dismissButton = {
            if (preview == null) TextButton(onClick = onDismiss) { Text("Cancel") }
            else TextButton(onClick = { attempt { repo.decline(SharedLists.tokenFrom(code)); onDismiss() } }) { Text("Decline") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedListSheet(repo: SharedListsRepository, initial: SharedLists.SharedList, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var detail by remember { mutableStateOf<SharedLists.Detail?>(null) }
    var tasks by remember { mutableStateOf<List<SharedLists.Task>>(emptyList()) }
    var progress by remember { mutableStateOf<SharedLists.Progress?>(null) }
    var invites by remember { mutableStateOf<List<SharedLists.Invite>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("") }
    var assignee by remember { mutableStateOf<SharedLists.Member?>(null) }
    var email by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(SharedLists.Role.PARTICIPANT) }
    var confirm by remember { mutableStateOf<Pair<String, suspend () -> Unit>?>(null) }
    var due by remember { mutableStateOf<LocalDate?>(null) }
    var repeat by remember { mutableStateOf<Frequency?>(null) }
    var pickDue by remember { mutableStateOf(false) }
    var openTask by remember { mutableStateOf<String?>(null) }
    var thread by remember { mutableStateOf<String?>(null) }
    var comments by remember { mutableStateOf<List<SharedLists.Comment>>(emptyList()) }
    var pendingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var syncedAt by remember { mutableStateOf("") }
    var waiting by remember { mutableIntStateOf(0) }
    var notices by remember { mutableStateOf<List<String>>(emptyList()) }
    var offline by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        fun show(c: com.alondra1.app.data.repository.SharedListCopy) {
            detail = c.detail; tasks = c.tasks; progress = c.progress; invites = c.invites; pendingIds = c.pendingTaskIds; syncedAt = c.syncedAt
        }
        try {
            repo.cached(initial.id)?.let(::show) // this device's copy first (also offline)
            val copy = repo.refresh(initial.id)
            if (copy == null) { onDismiss(); return@LaunchedEffect } // no longer available: removed from this device
            show(copy)
            val d = copy.detail
            val seesAll = SharedLists.seesAll(d.list, progress)
            if (thread == null && seesAll) thread = progress?.people.orEmpty().firstOrNull { it.label != "you" }?.userId?.takeIf { it.isNotEmpty() }
            val opened = tasks.firstOrNull { it.id == openTask }
            if (opened == null) openTask = null
            val forUser = if (d.list.mode == SharedLists.Mode.INDIVIDUAL && seesAll) thread.orEmpty() else ""
            comments = if (opened != null && SharedLists.hasThread(d.list, opened, seesAll, thread)) {
                repo.cachedThread(initial.id, opened.id, forUser)?.let { comments = it }
                repo.refreshThread(initial.id, opened.id, forUser)
            } else emptyList()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            error = messageOf(e)
        }
        waiting = repo.pending(); notices = repo.notices(); offline = repo.offline
    }
    fun act(done: String? = null, block: suspend () -> Unit) = scope.launch {
        error = null; notice = null
        try { block(); notice = done } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = messageOf(e) }
        reload++
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        val d = detail
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp).testTag("sharedSheet")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d?.list?.name ?: initial.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }
            if (d == null) {
                Text(error ?: "Loading…", color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val list = d.list
            val me = d.members.firstOrNull { it.isMe }
            val others = list.memberCount - 1
            Text("${list.mode.label} · you are ${list.role.label.lowercase()} · " +
                (if (others <= 0) "shared with nobody yet" else "shared with $others ${if (others == 1) "person" else "people"}") + ". ${list.mode.help}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            progress?.takeIf { it.total > 0 }?.let { p ->
                LinearProgressIndicator(progress = { p.completed.toFloat() / p.total }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Text("${p.completed} of ${p.total} done", style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
            notice?.let { Text(it, modifier = Modifier.padding(top = 4.dp)) }
            if (offline || waiting > 0) {
                val when_ = runCatching { java.time.Instant.parse(syncedAt).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)) }.getOrNull()
                Text((if (offline) "Offline. Showing this device's copy${when_?.let { " from $it" } ?: ""}. " else "") +
                    (if (waiting > 0) "$waiting ${if (waiting == 1) "change waits" else "changes wait"} to be sent" + (if (offline) "; they are sent when you're back online." else ".") else ""),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp).testTag("sharedSyncStatus"))
            }
            if (notices.isNotEmpty()) {
                notices.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
                TextButton(onClick = { scope.launch { repo.dismissNotices(); notices = emptyList() } }) { Text("Dismiss") }
            }

            if (SharedLists.canEdit(list.role)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it.take(500) }, singleLine = true, label = { Text("Add a task") },
                        modifier = Modifier.weight(1f).testTag("sharedTaskTitle"))
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = title.isNotBlank(), onClick = {
                        val t = title; val on = due?.toString(); val every = if (due != null) repeat else null
                        title = ""; due = null; repeat = null
                        act { repo.addTask(list, t, assignee?.userId, on, every) }
                    }, modifier = Modifier.testTag("sharedAdd")) { Text("Add") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { pickDue = true }, modifier = Modifier.testTag("sharedDue")) { Text(due?.let { "Due $it" } ?: "Add a due date") }
                    if (due != null) {
                        var menu by remember { mutableStateOf(false) }
                        TextButton(onClick = { menu = true }, modifier = Modifier.testTag("sharedRepeat")) { Text(repeat?.let { "Repeats ${it.name.lowercase()}" } ?: "Doesn't repeat") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Doesn't repeat") }, onClick = { repeat = null; menu = false })
                            Frequency.entries.forEach { f -> DropdownMenuItem(text = { Text(f.name) }, onClick = { repeat = f; menu = false }, modifier = Modifier.testTag("repeat:${f.name}")) }
                        }
                        TextButton(onClick = { due = null; repeat = null }) { Text("No date") }
                    }
                }
                if (list.mode == SharedLists.Mode.ASSIGNED) {
                    var menu by remember { mutableStateOf(false) }
                    TextButton(onClick = { menu = true }) { Text("Assign to: ${assignee?.label ?: "nobody"}") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Not assigned") }, onClick = { assignee = null; menu = false })
                        d.members.filter { it.role != SharedLists.Role.VIEWER }.forEach { m ->
                            DropdownMenuItem(text = { Text(m.label) }, onClick = { assignee = m; menu = false })
                        }
                    }
                }
            }

            if (tasks.isEmpty()) Text(if (SharedLists.canEdit(list.role)) "No tasks yet. Add the first one above." else "No tasks yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            tasks.forEach { t ->
                val done = SharedLists.stateFor(list.mode, t) == SharedLists.State.COMPLETED
                val who = if (list.mode == SharedLists.Mode.ASSIGNED && t.assigneeUserId != null)
                    " · " + (d.members.firstOrNull { it.userId == t.assigneeUserId }?.label ?: "a member") else ""
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sharedTask:${t.title}")) {
                    Checkbox(checked = done, enabled = SharedLists.canTick(list, me?.userId, t), onCheckedChange = {
                        tasks = tasks.map { x -> if (x.id != t.id) x else if (list.mode == SharedLists.Mode.INDIVIDUAL) x.copy(myState = if (done) SharedLists.State.NOT_STARTED else SharedLists.State.COMPLETED) else x.copy(state = if (done) SharedLists.State.NOT_STARTED else SharedLists.State.COMPLETED) }
                        act { repo.setState(list.id, t.id, if (done) SharedLists.State.NOT_STARTED else SharedLists.State.COMPLETED) }
                    })
                    Column(Modifier.weight(1f)) {
                        Text(t.title + who, textDecoration = if (done) TextDecoration.LineThrough else null)
                        val meta = listOfNotNull(t.dueDate?.let { "Due $it" }, t.recurrence?.let { Recurrence.describe(it) },
                            t.commentCount.takeIf { it > 0 }?.let { "$it ${if (it == 1) "comment" else "comments"}" }, t.reopenReason?.let { "Reopened: $it" },
                            "Waiting to sync".takeIf { t.id in pendingIds })
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { openTask = if (openTask == t.id) null else t.id; reload++ }, modifier = Modifier.testTag("sharedDetails:${t.title}")) {
                        Text(if (openTask == t.id) "Hide" else "Details")
                    }
                    if (SharedLists.canEdit(list.role)) TextButton(onClick = { confirm = "Delete “${t.title}” for everyone?" to suspend { repo.deleteTask(list.id, t.id) } }) { Text("Delete") }
                }
                if (openTask == t.id) SharedTaskDetail(list, t, progress, thread, comments,
                    onThread = { thread = it; reload++ }, act = { done, block -> act(done, block) }, repo = repo)
            }

            progress?.takeIf { it.people.size > 1 }?.let { p ->
                com.alondra1.app.design.SectionLabel("Progress by person", modifier = Modifier.padding(top = 8.dp))
                p.people.forEach { Text("${it.label}: ${it.completed} of ${it.total}") }
            }

            com.alondra1.app.design.SectionLabel("People", modifier = Modifier.padding(top = 12.dp))
            d.members.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)) {
                    Text("${m.label} · ${m.role.label}", modifier = Modifier.weight(1f))
                    if (list.role == SharedLists.Role.OWNER && m.role != SharedLists.Role.OWNER)
                        TextButton(onClick = { confirm = "Remove ${m.label} from the list?" to suspend { repo.removeMember(list.id, m.userId) } }) { Text("Remove") }
                }
            }

            if (list.role == SharedLists.Role.OWNER) {
                com.alondra1.app.design.SectionLabel("Invite by email", modifier = Modifier.padding(top = 12.dp))
                OutlinedTextField(value = email, onValueChange = { email = it }, singleLine = true, label = { Text("Email address") },
                    modifier = Modifier.fillMaxWidth().testTag("inviteEmail"))
                SharedLists.Role.entries.filter { it != SharedLists.Role.OWNER }.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .selectable(selected = role == r, onClick = { role = r }, role = Role.RadioButton)) {
                        RadioButton(selected = role == r, onClick = null)
                        Text("${r.label} (${r.help})", modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Button(enabled = email.isNotBlank(), onClick = { val to = email.trim(); email = ""; act("Invitation sent to $to. It works for 7 days.") { repo.invite(list.id, to, role) } },
                    modifier = Modifier.testTag("sendInvite")) { Text("Invite") }
                Text("Joining is free. People sign in with the invited address; nothing else of yours is shared. Attachments are not part of shared lists.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                invites.forEach { i ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("${i.email} · ${i.role.label}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { act { repo.revokeInvite(list.id, i.id) } }) { Text("Revoke") }
                    }
                }
            }

            var muted by remember(list.id, list.muted) { mutableStateOf(list.muted) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp)
                .selectable(selected = !muted, role = Role.Switch, onClick = {
                    muted = !muted
                    val m = muted
                    act { repo.setMuted(list.id, m) }
                }).testTag("sharedEmails")) {
                Text("Email me about this list (what is assigned or given to me, feedback, due today)", modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = !muted, onCheckedChange = null)
            }
            Text("This list is kept on this device, so you can read it and tick tasks offline. If you lose access, the copy is removed the next time this device is online; a device that stays offline keeps its copy until then. Logging out removes it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
            Row(Modifier.padding(vertical = 16.dp)) {
                if (list.role == SharedLists.Role.OWNER)
                    OutlinedButton(onClick = { confirm = "Delete “${list.name}” for everyone? This can't be undone." to suspend { repo.delete(list.id); onDismiss() } }) { Text("Delete shared list") }
                else if (me != null)
                    OutlinedButton(onClick = { confirm = "Leave “${list.name}”?" to suspend { repo.removeMember(list.id, me.userId); onDismiss() } }) { Text("Leave list") }
            }
        }
    }
    if (pickDue) com.alondra1.app.ui.DatePickerDialogFor(due ?: LocalDate.now(), onDismiss = { pickDue = false }, onPicked = { due = it }, title = "Due date")
    confirm?.let { (question, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(question) },
            confirmButton = { TextButton(onClick = { confirm = null; act { action() } }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

/**
 * A shared task opened in its list: instructions, the repeat rule and its comments (§3.4). In "each on their own" lists
 * each participant talks with the owner in their own thread; the owner picks whose and can ask for corrections.
 */
@Composable
internal fun SharedTaskDetail(
    list: SharedLists.SharedList, t: SharedLists.Task, progress: SharedLists.Progress?, thread: String?, comments: List<SharedLists.Comment>,
    onThread: (String) -> Unit, act: (String?, suspend () -> Unit) -> Unit, repo: SharedListsRepository,
) {
    val individual = list.mode == SharedLists.Mode.INDIVIDUAL
    val seesAll = SharedLists.seesAll(list, progress)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var text by remember(t.id) { mutableStateOf("") }
    var submission by remember(t.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 48.dp, bottom = 8.dp).testTag("sharedDetail:${t.title}")) {
        if (t.notes.isNotBlank()) Text(t.notes, style = MaterialTheme.typography.bodyMedium)
        t.recurrence?.let { rule ->
            Text("${Recurrence.describe(rule)}. When this one is done or its date has passed, the next one appears as a separate task; this one keeps its history.",
                style = MaterialTheme.typography.bodySmall, color = muted)
            if (SharedLists.canEdit(list.role)) TextButton(onClick = { act(null) { repo.stopRepeating(list.id, t) } }) { Text("Stop repeating") }
        } ?: t.seriesId?.let { Text("An earlier instance of a repeating task.", style = MaterialTheme.typography.bodySmall, color = muted) }

        com.alondra1.app.design.SectionLabel("Comments", modifier = Modifier.padding(top = 4.dp))
        if (individual && seesAll) {
            val others = progress?.people.orEmpty().filter { it.label != "you" && it.userId.isNotEmpty() }
            if (others.isEmpty()) Text("Nobody has this task yet.", style = MaterialTheme.typography.bodySmall, color = muted)
            else {
                var menu by remember { mutableStateOf(false) }
                TextButton(onClick = { menu = true }, modifier = Modifier.testTag("sharedThread")) { Text("Thread with: ${others.firstOrNull { it.userId == thread }?.label ?: others.first().label}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    others.forEach { p -> DropdownMenuItem(text = { Text(p.label) }, onClick = { menu = false; onThread(p.userId) }) }
                }
            }
        }
        if (!SharedLists.hasThread(list, t, seesAll, thread)) {
            Text("In this list, comments are between each participant and the owner.", style = MaterialTheme.typography.bodySmall, color = muted)
            return@Column
        }
        if (individual) Text("Only ${if (seesAll) "this participant" else "you"}, the owner and editors allowed to see progress can read this thread.",
            style = MaterialTheme.typography.bodySmall, color = muted)
        if (comments.isEmpty()) Text("No comments yet.", style = MaterialTheme.typography.bodySmall, color = muted)
        comments.forEach { c ->
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Column(Modifier.weight(1f)) {
                    val time = runCatching { java.time.OffsetDateTime.parse(c.createdAt).atZoneSameInstant(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)) }.getOrDefault("")
                    Text(listOf(if (c.mine) "You" else c.author, if (c.pending) "Waiting to send" else time, c.kind.label).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = muted)
                    Text(c.body, style = MaterialTheme.typography.bodyMedium)
                }
                if (!c.pending && (c.mine || list.role == SharedLists.Role.OWNER)) TextButton(onClick = { act(null) { repo.deleteComment(list.id, t.id, c.id) } }) { Text("Delete") }
            }
        }
        if (!SharedLists.canComment(list)) return@Column
        val forUser = if (individual && seesAll) thread else null
        OutlinedTextField(value = text, onValueChange = { text = it.take(2000) }, label = { Text("Write a comment") },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("sharedComment"))
        if (individual && list.role == SharedLists.Role.PARTICIPANT) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected = submission, onClick = { submission = !submission }, role = Role.Checkbox)) {
                Checkbox(checked = submission, onCheckedChange = null)
                Text("This is my submission note", modifier = Modifier.padding(start = 8.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = text.isNotBlank(), onClick = { val body = text; val kind = submission; text = ""; submission = false
                act(null) { repo.addComment(list.id, t.id, body, kind, forUser) } }, modifier = Modifier.testTag("sendComment")) { Text("Send") }
            if (individual && seesAll && SharedLists.canEdit(list.role) && thread != null) {
                OutlinedButton(enabled = text.isNotBlank(), onClick = { val reason = text; text = ""
                    act("Their task is open again, with your reason in the thread.") { repo.askForCorrections(list.id, t.id, thread, reason) } }) { Text("Ask for corrections") }
            }
        }
    }
}

/**
 * Which shared-list emails this account gets (§3.7): only about what concerns the person, at most one every 10 minutes;
 * lists everyone ticks together send none per change. Saved with this device's time zone.
 */
@Composable
private fun EmailSettingsDialog(repo: SharedListsRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var prefs by remember { mutableStateOf<SharedLists.EmailPrefs?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try { prefs = repo.emailPrefs() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = messageOf(e) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Shared list emails") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Emails go only to the person a change concerns, at most one every 10 minutes. Lists everyone ticks together send none.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val p = prefs
                if (p == null && error == null) Text("Loading…")
                if (p != null) {
                    @Composable fun option(label: String, on: Boolean, tag: String, change: (Boolean) -> SharedLists.EmailPrefs) =
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = on, role = Role.Checkbox, onClick = { prefs = change(!on) }).testTag(tag)) {
                            Checkbox(checked = on, onCheckedChange = null)
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    option("A task is assigned or given to me", p.assigned, "emailAssigned") { p.copy(assigned = it) }
                    option("Feedback for me, or a submission note on my list", p.feedback, "emailFeedback") { p.copy(feedback = it) }
                    option("A task of mine is due today (in the morning)", p.due, "emailDue") { p.copy(due = it) }
                    Text("Summary of completed tasks in lists I manage", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    listOf("off" to "Never", "daily" to "Daily", "weekly" to "Weekly").forEach { (value, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            .selectable(selected = p.digest == value, role = Role.RadioButton, onClick = { prefs = p.copy(digest = value) }).testTag("digest:$value")) {
                            RadioButton(selected = p.digest == value, onClick = null)
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = prefs != null, onClick = {
                val p = prefs ?: return@TextButton
                scope.launch {
                    try { repo.setEmailPrefs(p); onDismiss() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = messageOf(e) }
                }
            }, modifier = Modifier.testTag("saveEmailSettings")) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
