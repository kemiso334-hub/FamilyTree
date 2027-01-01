package com.family.tree.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import com.family.tree.data.photoFile
import kotlinx.coroutines.*
import java.util.UUID
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.family.tree.R
import com.family.tree.domain.*

@Composable
fun ListScreen(f: Family, open: (Long) -> Unit, add: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    Column {
        Field(q, R.string.search) { q = it }
        Button(add) { Text(text(R.string.add)) }
        val found = f.people.filter { "${it.name} ${it.nick}".contains(q.trim(), true) }
        if (found.isEmpty()) Text(text(if (f.people.isEmpty()) R.string.empty else R.string.none), Modifier.padding(24.dp))
        LazyColumn {
            items(found, key = { it.id }) { Row(it.name) { open(it.id) } }
        }
    }
}

@Composable private fun Row(label: String, click: () -> Unit) =
    Text(label, Modifier.fillMaxWidth().clickable(onClick = click).padding(12.dp))

@Composable private fun Field(value: String, label: Int, change: (String) -> Unit) =
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(text(label)) })

@Composable private fun Check(value: Boolean, label: Int, change: () -> Unit) =
    FilterChip(value, change, { Text(text(label)) })

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonScreen(vm: FamilyViewModel, f: Family, p: Person, go: (String) -> Unit, back: () -> Unit) {
    var adding by rememberSaveable { mutableStateOf("") }
    var adopted by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var union by remember { mutableStateOf<Union?>(null) }
    var kinshipPicker by rememberSaveable { mutableStateOf(false) }
    var kinshipResult by remember { mutableStateOf<String?>(null) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Photo(p.photo)
        Text(p.name, style = MaterialTheme.typography.headlineMedium)
        listOf(R.string.nick to p.nick, R.string.birth to p.birth, R.string.death to p.death, R.string.place to p.birthPlace, R.string.notes to p.notes)
            .filter { it.second.isNotEmpty() }.forEach { Text("${text(it.first)}: ${it.second}") }
        FlowRow {
            TextButton({ go("edit/${p.id}/0/none") }) { Text(text(R.string.edit)) }
            TextButton({ deleting = true }) { Text(text(R.string.delete)) }
            TextButton({ go("tree/${p.id}") }) { Text(text(R.string.tree)) }
            TextButton({ kinshipPicker = true }) { Text(text(R.string.kinship)) }
        }
        f.links.filter { it.childId == p.id || it.parentId == p.id }.forEach { l ->
            val up = l.childId == p.id
            val other = f.byId[if (up) l.parentId else l.childId] ?: return@forEach
            val kind = if (!up) R.string.child else if (other.male) R.string.father else R.string.mother
            Row("${text(kind)}: ${other.name}" + if (l.adopted) " (${text(R.string.adopted)})" else "") { go("person/${other.id}") }
            TextButton({ vm.run { remove(l) } }) { Text(text(R.string.remove)) }
        }
        f.unions.filter { it.husbandId == p.id || it.wifeId == p.id }.forEach { u ->
            val other = f.byId[if (u.husbandId == p.id) u.wifeId else u.husbandId] ?: return@forEach
            Row("${text(R.string.spouse)}: ${other.name} - ${text(label(u.status))} ${u.date}") { go("person/${other.id}") }
            TextButton({ union = u }) { Text(text(R.string.edit)) }
        }
        Rules.siblings(f, p.id).forEach { (s, kind) ->
            val res = when (kind) { Sibling.FULL -> R.string.full; Sibling.PATERNAL -> R.string.paternal; Sibling.MATERNAL -> R.string.maternal; else -> R.string.sibling }
            Row("${text(res)}: ${s.name}") { go("person/${s.id}") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("father" to R.string.father, "mother" to R.string.mother, "spouse" to R.string.spouse, "child" to R.string.child)
                .forEach { (rel, res) -> OutlinedButton({ adding = rel; adopted = false }) { Text("+ " + text(res)) } }
        }
    }
    if (kinshipPicker) AlertDialog(
        onDismissRequest = { kinshipPicker = false },
        confirmButton = { TextButton({ kinshipPicker = false }) { Text(text(R.string.cancel)) } },
        title = { Text(text(R.string.kinship_choose)) },
        text = { LazyColumn { items(f.people.filter { it.id != p.id }, key = { it.id }) { other ->
            Row(other.name) { kinshipResult = kinshipKey(f, p.id, other.id); kinshipPicker = false }
        } } }
    )
    kinshipResult?.let { result -> AlertDialog(
        onDismissRequest = { kinshipResult = null },
        confirmButton = { TextButton({ kinshipResult = null }) { Text(text(R.string.cancel)) } },
        title = { Text(text(R.string.kinship)) }, text = { Text(kinshipText(result)) }
    ) }
    if (adding.isNotEmpty()) AlertDialog({ adding = "" }, { TextButton({ adding = "" }) { Text(text(R.string.cancel)) } }, text = {
        val male = when (adding) { "father" -> true; "mother" -> false; "spouse" -> !p.male; else -> null }
        LazyColumn {
            if (adding != "spouse") item { Check(adopted, R.string.adopted) { adopted = !adopted } }
            item { Button({ go("edit/0/${p.id}/$adding${if (adopted) "_a" else ""}"); adding = "" }) { Text(text(R.string.new_person)) } }
            items(f.people.filter { it.id != p.id && (male == null || it.male == male) }) { o ->
                Row(o.name) { val rel = adding; vm.run { link(p.id, o.id, rel, adopted) }; adding = "" }
            }
        }
    })
    if (deleting) AlertDialog({ deleting = false },
        { TextButton({ deleting = false; vm.run(back) { delete(p) } }) { Text(text(R.string.delete)) } },
        dismissButton = { TextButton({ deleting = false }) { Text(text(R.string.cancel)) } },
        text = { Text(text(R.string.confirm)) })
    union?.let { u ->
        var date by remember(u) { mutableStateOf(u.date) }
        var status by remember(u) { mutableStateOf(u.status) }
        AlertDialog({ union = null },
            { TextButton({ vm.run({ union = null }) { update(u, status, date) } }) { Text(text(R.string.save)) } },
            dismissButton = { TextButton({ vm.run { remove(u) }; union = null }) { Text(text(R.string.remove)) } },
            text = { Column { Field(date, R.string.marriage) { date = it }; Status.entries.forEach { s -> Check(s == status, label(s)) { status = s } } } })
    }
}

private fun label(s: Status) = when (s) { Status.MARRIED -> R.string.married; Status.DIVORCED -> R.string.divorced; Status.WIDOWED -> R.string.widowed }

@Composable
fun EditScreen(vm: FamilyViewModel, old: Person?, of: Long, relation: String, back: () -> Unit) {
    val rel = relation.removeSuffix("_a")
    var p by remember(old?.id) { mutableStateOf(old ?: Person(male = rel != "mother")) }
    var saving by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val name = UUID.randomUUID().toString()
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)!!.use { i -> photoFile(context, name).outputStream().use { i.copyTo(it) } } }.isSuccess
            }
            if (ok) p = p.copy(photo = name)
        }
    }
    LaunchedEffect(vm.error) { if (vm.error != null) saving = false }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Photo(p.photo)
        TextButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(text(R.string.photo)) }
        Field(p.first, R.string.first) { p = p.copy(first = it) }
        Field(p.last, R.string.last) { p = p.copy(last = it) }
        Field(p.nick, R.string.nick) { p = p.copy(nick = it) }
        FlowChips(p.male) { p = p.copy(male = it) }
        Field(p.birth, R.string.birth) { p = p.copy(birth = it.trim()) }
        Field(p.death, R.string.death) { p = p.copy(death = it.trim()) }
        Field(p.birthPlace, R.string.place) { p = p.copy(birthPlace = it) }
        Field(p.notes, R.string.notes) { p = p.copy(notes = it) }
        Button({ saving = true; vm.run(back) { save(p, of, rel, relation.endsWith("_a")) } }, enabled = !saving) { Text(text(R.string.save)) }
    }
}

@Composable private fun FlowChips(male: Boolean, set: (Boolean) -> Unit) = androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Check(male, R.string.male) { set(true) }
    Check(!male, R.string.female) { set(false) }
}

@Composable private fun Photo(name: String) {
    if (name.isNotEmpty()) AsyncImage(photoFile(LocalContext.current, name), null, Modifier.size(120.dp))
}

@Composable private fun kinshipText(key: String): String = text(when (key) {
    "self" -> R.string.kin_self
    "father" -> R.string.kin_father
    "mother" -> R.string.kin_mother
    "son" -> R.string.kin_son
    "daughter" -> R.string.kin_daughter
    "spouse" -> R.string.kin_spouse
    "sibling_full" -> R.string.kin_full
    "sibling_paternal" -> R.string.kin_paternal
    "sibling_maternal" -> R.string.kin_maternal
    "sibling" -> R.string.kin_sibling
    "ancestor_or_descendant" -> R.string.kin_lineal
    "relative" -> R.string.kin_relative
    else -> R.string.kin_unrelated
})
