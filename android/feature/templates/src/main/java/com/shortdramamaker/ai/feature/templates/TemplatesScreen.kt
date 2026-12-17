package com.shortdramamaker.ai.feature.templates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.shortdramamaker.ai.core.common.AppResult
import com.shortdramamaker.ai.core.common.titleCaseFromSnake
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.SkeletonList
import com.shortdramamaker.ai.core.designsystem.StyleThumbnail
import com.shortdramamaker.ai.core.domain.TemplateRepository
import com.shortdramamaker.ai.core.model.Template
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TemplatesUi(
    val kind: String = "drama",
    val category: String? = null,
    val sort: String = "featured",
    val items: List<Template> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

@HiltViewModel
class TemplatesViewModel @Inject constructor(private val repo: TemplateRepository) : ViewModel() {
    private val _ui = MutableStateFlow(TemplatesUi())
    val ui: StateFlow<TemplatesUi> = _ui.asStateFlow()
    init { load() }

    fun setKind(kind: String) { _ui.update { it.copy(kind = kind, category = null) }; load() }
    fun setCategory(c: String?) = _ui.update { it.copy(category = c) }
    fun setSort(s: String) { _ui.update { it.copy(sort = s) }; load() }

    fun load() = viewModelScope.launch {
        _ui.update { it.copy(loading = true, error = null) }
        when (val r = repo.templates(kind = _ui.value.kind, sort = _ui.value.sort)) {
            is AppResult.Success -> _ui.update { it.copy(loading = false, items = r.data) }
            is AppResult.Failure -> _ui.update { it.copy(loading = false, error = r.error.message) }
        }
    }

    fun use(t: Template) = viewModelScope.launch { repo.markUsed(t.id) }
}

@Composable
fun TemplatesScreen(onOpen: (Template) -> Unit, contentPadding: PaddingValues, vm: TemplatesViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val shown = ui.items.filter { ui.category == null || it.category == ui.category }
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Text("Templates", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(16.dp))
        PrimaryTabRow(selectedTabIndex = if (ui.kind == "drama") 0 else 1) {
            Tab(ui.kind == "drama", onClick = { vm.setKind("drama") }, text = { Text("Drama ideas") })
            Tab(ui.kind == "photo", onClick = { vm.setKind("photo") }, text = { Text("Photo to drama") })
        }
        LazyRow(contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(ui.sort == "trending", onClick = { vm.setSort(if (ui.sort == "trending") "featured" else "trending") },
                label = { Text("Trending") }) }
            item { FilterChip(ui.category == null, onClick = { vm.setCategory(null) }, label = { Text("All") }) }
            items(ui.items.map { it.category }.distinct()) { c ->
                FilterChip(ui.category == c, onClick = { vm.setCategory(c) }, label = { Text(c.titleCaseFromSnake()) })
            }
        }
        ui.error?.let { ErrorBanner(it, onRetry = { vm.load() }, modifier = Modifier.padding(16.dp)) }
        if (ui.loading && ui.items.isEmpty()) SkeletonList(modifier = Modifier.padding(16.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, contentPadding.calculateBottomPadding() + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shown, key = { it.id }) { t ->
                SdmCard(onClick = { vm.use(t); onOpen(t) }, contentPadding = PaddingValues(0.dp)) {
                    Column {
                        if (t.thumbnailUrl != null) AsyncImage(t.thumbnailUrl, contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                        else StyleThumbnail(t.category, "", Modifier.fillMaxWidth().aspectRatio(1f))
                        Column(Modifier.padding(10.dp)) {
                            Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.description, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (t.usageCount > 0) Text("${t.usageCount} uses", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }
        }
    }
}
