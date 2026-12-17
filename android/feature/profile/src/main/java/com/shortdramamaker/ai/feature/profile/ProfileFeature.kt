package com.shortdramamaker.ai.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.domain.AuthRepository
import com.shortdramamaker.ai.core.domain.SettingsRepository
import com.shortdramamaker.ai.core.domain.ThemeMode
import com.shortdramamaker.ai.core.domain.UserRepository
import com.shortdramamaker.ai.core.model.AppNotification
import com.shortdramamaker.ai.core.model.CreditTransaction
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileUi(
    val transactions: List<CreditTransaction> = emptyList(),
    val notifications: List<AppNotification> = emptyList(),
    val message: String? = null,
    val error: String? = null,
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val users: UserRepository,
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val user = users.user
    val theme = settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
    private val _ui = MutableStateFlow(ProfileUi())
    val ui: StateFlow<ProfileUi> = _ui.asStateFlow()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        users.refresh()
        _ui.update { it.copy(transactions = users.transactions().getOrNull().orEmpty(),
            notifications = users.notifications().getOrNull().orEmpty()) }
    }

    fun claimDaily() = viewModelScope.launch {
        when (val r = users.claimDailyReward()) {
            is AppResult.Success -> { _ui.update { it.copy(message = "+${r.data.amount} credits") }; refresh() }
            is AppResult.Failure -> _ui.update { it.copy(error = r.error.message) }
        }
    }
    fun rename(name: String) = viewModelScope.launch { users.updateProfile(name, null) }
    fun setTrainingOptIn(v: Boolean) = viewModelScope.launch { users.updateProfile(null, v) }
    fun setTheme(m: ThemeMode) = viewModelScope.launch { settings.setThemeMode(m) }
    fun signOut() = viewModelScope.launch { auth.signOut() }
    fun deleteAccount() = viewModelScope.launch {
        (auth.deleteAccount() as? AppResult.Failure)?.let { f -> _ui.update { it.copy(error = f.error.message) } }
    }
}

@Composable
fun ProfileScreen(
    contentPadding: PaddingValues,
    onBuyCredits: () -> Unit,
    onCharacters: () -> Unit,
    onSeries: () -> Unit,
    onSignUp: () -> Unit,
    onOpenUrl: (String) -> Unit,
    vm: ProfileViewModel = hiltViewModel(),
) {
    val user by vm.user.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    var editingName by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, contentPadding.calculateTopPadding() + 8.dp, 16.dp,
        contentPadding.calculateBottomPadding() + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(user?.displayName ?: if (user?.isGuest == true) "Guest" else "Your profile", style = MaterialTheme.typography.headlineMedium)
            Text(user?.email.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ui.error?.let { item { ErrorBanner(it) } }
        ui.message?.let { item { Text(it, color = MaterialTheme.colorScheme.tertiary) } }
        if (user?.isGuest == true) item {
            SdmCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("You're using a guest account", style = MaterialTheme.typography.titleMedium)
                Text("Create an account to keep your projects, sync across devices and get more free credits.")
                GradientButton("Create account", onClick = onSignUp, modifier = Modifier.fillMaxWidth())
            } }
        }
        item {
            SdmCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${user?.creditBalance ?: 0} credits", style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::claimDaily, enabled = user?.isGuest == false) { Text("Daily reward") }
                    GradientButton("Get credits", onClick = onBuyCredits)
                }
            } }
        }
        item { ListItem(headlineContent = { Text("Character library") }, supportingContent = { Text("Reusable characters, looks and voices") }, trailingContent = { TextButton(onClick = onCharacters) { Text("Open") } }) }
        item { ListItem(headlineContent = { Text("Series") }, supportingContent = { Text("Episodes and story bibles") }, trailingContent = { TextButton(onClick = onSeries) { Text("Open") } }) }
        item { ListItem(headlineContent = { Text("Display name") }, trailingContent = { TextButton(onClick = { editingName = true }) { Text("Edit") } }) }
        item {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { m -> FilterChip(theme == m, { vm.setTheme(m) }, label = { Text(m.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
            }
        }
        item {
            ListItem(headlineContent = { Text("Help improve AI models") },
                supportingContent = { Text("Off by default. We never use your private uploads for training unless you turn this on.") },
                trailingContent = { Switch(user?.trainingOptIn == true, vm::setTrainingOptIn) })
        }
        item { HorizontalDivider() }
        item { Text("Notifications", style = MaterialTheme.typography.titleMedium) }
        if (ui.notifications.isEmpty()) item { Text("No notifications yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(ui.notifications.take(10), key = { it.id }) { n -> ListItem(headlineContent = { Text(n.title) }, supportingContent = { Text(n.body) }) }
        item { Text("Credit history", style = MaterialTheme.typography.titleMedium) }
        items(ui.transactions.take(30), key = { it.id }) { t ->
            ListItem(headlineContent = { Text("${if (t.amount > 0) "+" else ""}${t.amount} · ${t.kind.replace('_', ' ')}") },
                supportingContent = { Text(t.createdAt.take(16).replace('T', ' ')) },
                trailingContent = { Text("${t.balanceAfter}") })
        }
        item { HorizontalDivider() }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("All videos you create are AI-generated and include an “AI-generated” label by default.",
                    style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { onOpenUrl("privacy") }) { Text("Privacy policy") }
                TextButton(onClick = { onOpenUrl("terms") }) { Text("Terms & conditions") }
                OutlinedButton(onClick = vm::signOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
                TextButton(onClick = { confirmDelete = true }) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (editingName) {
        var name by remember { mutableStateOf(user?.displayName.orEmpty()) }
        AlertDialog(onDismissRequest = { editingName = false }, title = { Text("Display name") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(name.trim()); editingName = false }) { Text("Save") } })
    }
    if (confirmDelete) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete your account?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This permanently deletes your projects, characters, uploads and remaining credits. It can't be undone.")
                OutlinedTextField(typed, { typed = it }, label = { Text("Type DELETE to confirm") }, singleLine = true)
            } },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteAccount() }, enabled = typed == "DELETE") {
                Text("Delete forever", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    }
}

