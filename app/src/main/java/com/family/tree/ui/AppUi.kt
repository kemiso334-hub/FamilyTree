package com.family.tree.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import com.family.tree.data.Backup
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import com.family.tree.R
import com.family.tree.data.Repository
import com.family.tree.domain.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FamilyViewModel @Inject constructor(val repo: Repository, private val backup: Backup) : ViewModel() {
    var message by mutableStateOf<Int?>(null)
    fun transfer(uri: Uri, import: Boolean, ged: Boolean = false) {
        viewModelScope.launch {
            message = try { if (ged) { if (import) backup.importGedcom(uri) else backup.exportGedcom(uri) }
                else { if (import) backup.import(uri) else backup.export(uri) }
                R.string.done }
            catch (e: Exception) { R.string.failed }
        }
    }
    val family = repo.family.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Family())
    var error by mutableStateOf<Rule?>(null)
    fun run(done: () -> Unit = {}, block: suspend Repository.() -> Unit) {
        viewModelScope.launch {
            try { repo.block(); done() } catch (e: RuleException) { error = e.rule }
        }
    }
}

@Composable fun text(id: Int) = stringResource(id)

@Composable
fun AppUi(vm: FamilyViewModel = hiltViewModel()) {
    val f by vm.family.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val prefs = LocalContext.current.getSharedPreferences("app", 0)
    var seen by remember { mutableStateOf(prefs.getBoolean("seen", false)) }
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding().padding(12.dp)) {
                if (!seen) Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text(text(R.string.app), style = MaterialTheme.typography.headlineLarge)
                    Text(text(R.string.welcome))
                    Button({ seen = true; prefs.edit().putBoolean("seen", true).apply() }) { Text(text(R.string.start)) }
                } else NavHost(nav, "list") {
                    composable("list") { Column { BackupBar(vm); ListScreen(f, { nav.navigate("person/$it") }, { nav.navigate("edit/0/0/none") }) } }
                    composable("person/{id}") { e ->
                        f.byId[e.arguments?.getString("id")?.toLong()]?.let { PersonScreen(vm, f, it, { route -> nav.navigate(route) }, { nav.popBackStack() }) }
                    }
                    composable("edit/{id}/{of}/{rel}") { e ->
                        fun arg(k: String) = e.arguments?.getString(k).orEmpty()
                        val id = arg("id").toLong()
                        if (id == 0L || id in f.byId) EditScreen(vm, f, f.byId[id], arg("of").toLong(), arg("rel")) { nav.popBackStack() }
                    }
                    composable("tree/{id}") { e ->
                        val id = e.arguments?.getString("id")?.toLongOrNull() ?: f.people.firstOrNull()?.id ?: 0L
                        TreeScreen(f, id) { nav.navigate("person/$it") }
                    }
                }
            }
            vm.message?.let { m -> AlertDialog({ vm.message = null }, { TextButton({ vm.message = null }) { Text("OK") } }, text = { Text(text(m)) }) }
            vm.error?.let { rule ->
                val res = LocalStrings(rule)
                AlertDialog({ vm.error = null }, { TextButton({ vm.error = null }) { Text("OK") } }, text = { Text(text(res)) })
            }
        }
    }
}

@Composable private fun BackupBar(vm: FamilyViewModel) {
    var pending by remember { mutableStateOf<Uri?>(null) }
    var ged by remember { mutableStateOf(false) }
    val gedOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let { u -> vm.transfer(u, false, true) } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let { u -> vm.transfer(u, false) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it; ged = false }
    val openGed = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it; ged = true }
    Row {
        TextButton({ gedOut.launch("family.ged") }) { Text("GEDCOM ↑") }
        TextButton({ openGed.launch(arrayOf("*/*")) }) { Text("GEDCOM ↓") }
    }
    Row {
        TextButton({ export.launch("family.zip") }) { Text(text(R.string.export)) }
        TextButton({ open.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text(text(R.string.restore)) }
    }
    pending?.let { uri -> AlertDialog({ pending = null },
        { TextButton({ pending = null; vm.transfer(uri, true, ged) }) { Text(text(R.string.restore)) } },
        dismissButton = { TextButton({ pending = null }) { Text(text(R.string.cancel)) } },
        text = { Text(text(R.string.replace)) }) }
}

private fun LocalStrings(r: Rule) = when (r) {
    Rule.NAME -> R.string.NAME; Rule.DATE -> R.string.DATE; Rule.SELF -> R.string.SELF; Rule.CYCLE -> R.string.CYCLE
    Rule.PARENT -> R.string.PARENT; Rule.DUPLICATE -> R.string.DUPLICATE; Rule.GENDER -> R.string.GENDER; Rule.INCEST -> R.string.incest; Rule.BIRTH_ORDER -> R.string.birth_order
}
