package com.shortdramamaker.ai.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.getOrNull
import com.shortdramamaker.ai.core.domain.ConfigRepository
import com.shortdramamaker.ai.core.domain.ProjectRepository
import com.shortdramamaker.ai.core.domain.TemplateRepository
import com.shortdramamaker.ai.core.domain.UserRepository
import com.shortdramamaker.ai.core.model.Catalog
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.Template
import com.shortdramamaker.ai.core.model.User
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val user: User? = null,
    val featured: List<Template> = emptyList(),
    val trending: List<Template> = emptyList(),
    val recent: List<Project> = emptyList(),
    val styles: List<String> = Catalog.styles.take(8),
    val demoMode: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val users: UserRepository,
    private val templates: TemplateRepository,
    private val projects: ProjectRepository,
    private val config: ConfigRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        _ui.update { it.copy(loading = true, error = null) }
        val u = async { users.refresh() }
        val f = async { templates.templates(featured = true) }
        val t = async { templates.templates(sort = "trending") }
        val p = async { projects.list(sort = "updated") }
        val c = async { config.refresh() }
        val userRes = u.await()
        val cfg = c.await().getOrNull()
        _ui.update {
            it.copy(
                loading = false,
                user = userRes.getOrNull(),
                featured = f.await().getOrNull().orEmpty(),
                trending = t.await().getOrNull().orEmpty().filter { tpl -> tpl.usageCount > 0 }.take(10),
                recent = p.await().getOrNull().orEmpty().take(10),
                styles = cfg?.styles?.takeIf { s -> s.isNotEmpty() }?.take(8) ?: it.styles,
                demoMode = cfg?.generationMode == "demo",
                error = (userRes as? AppResult.Failure)?.error?.message,
            )
        }
    }
}
