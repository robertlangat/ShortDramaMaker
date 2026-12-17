package com.shortdramamaker.ai.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.shortdramamaker.ai.core.common.titleCaseFromSnake
import com.shortdramamaker.ai.core.designsystem.AppLogo
import com.shortdramamaker.ai.core.designsystem.ErrorBanner
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.SdmColors
import com.shortdramamaker.ai.core.designsystem.SectionHeader
import com.shortdramamaker.ai.core.designsystem.Shimmer
import com.shortdramamaker.ai.core.designsystem.StatusChip
import com.shortdramamaker.ai.core.designsystem.StyleThumbnail
import com.shortdramamaker.ai.core.model.CreateMode
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.Template

fun CreateMode.icon(): ImageVector = when (this) {
    CreateMode.AI_DRAMA -> Icons.Outlined.Movie
    CreateMode.QUICK -> Icons.Outlined.Bolt
    CreateMode.PHOTO -> Icons.Outlined.PhotoCamera
    CreateMode.TEXT_TO_VIDEO -> Icons.Outlined.TextFields
    CreateMode.IMAGE_TO_VIDEO -> Icons.Outlined.Image
    CreateMode.SCRIPT_TO_VIDEO -> Icons.Outlined.Description
    CreateMode.ANIMATION -> Icons.Outlined.Animation
    CreateMode.CONTINUE -> Icons.Outlined.PlayCircle
    CreateMode.AUDIO -> Icons.Outlined.Mic
    CreateMode.EDITOR -> Icons.Outlined.ContentCut
}

@Composable
fun HomeScreen(
    onCreate: (CreateMode) -> Unit,
    onTemplate: (Template) -> Unit,
    onProject: (Project) -> Unit,
    onStyle: (String) -> Unit,
    onSeeAllProjects: () -> Unit,
    onSeeAllTemplates: () -> Unit,
    onNotifications: () -> Unit,
    onProfile: () -> Unit,
    contentPadding: PaddingValues,
    vm: HomeViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    PullToRefreshBox(isRefreshing = ui.loading, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 150.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppLogo(Modifier.weight(1f))
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = SdmColors.Cyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${ui.user?.creditBalance ?: "–"}", fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = onNotifications) { Icon(Icons.Outlined.Notifications, contentDescription = "Notifications") }
                    IconButton(onClick = onProfile) {
                        val photo = ui.user?.photoUrl
                        if (photo != null) AsyncImage(photo, contentDescription = "Profile", modifier = Modifier.size(32.dp).clip(CircleShape))
                        else Icon(Icons.Outlined.Person, contentDescription = "Profile")
                    }
                }
            }
            ui.error?.let { item(span = { GridItemSpan(maxLineSpan) }) { ErrorBanner(it, onRetry = { vm.refresh() }) } }
            if (ui.demoMode) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Demo mode: AI providers aren't connected yet, so results use labelled sample media.",
                    style = MaterialTheme.typography.labelMedium, color = SdmColors.Warning)
            }
            item(span = { GridItemSpan(maxLineSpan) }) { FeaturedCarousel(ui.featured, ui.loading, onTemplate) }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Create") }
            items(CreateMode.entries.toList(), key = { it.name }) { mode ->
                CreateTile(mode, highlighted = mode == CreateMode.AI_DRAMA || mode == CreateMode.QUICK) { onCreate(mode) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Recent projects", "See all", onSeeAllProjects) }
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (ui.recent.isEmpty() && !ui.loading) {
                    Text("Your projects will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(ui.recent, key = { it.id }) { ProjectCard(it) { onProject(it) } }
                    }
                }
            }
            if (ui.trending.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Trending templates", "See all", onSeeAllTemplates) }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(ui.trending, key = { it.id }) { TemplateCard(it, Modifier.width(160.dp)) { onTemplate(it) } }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Recommended styles") }
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(ui.styles) { s ->
                        SdmCard(onClick = { onStyle(s) }, contentPadding = PaddingValues(0.dp)) {
                            StyleThumbnail(s, s.titleCaseFromSnake(), Modifier.width(120.dp).aspectRatio(0.75f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedCarousel(items: List<Template>, loading: Boolean, onClick: (Template) -> Unit) {
    if (loading && items.isEmpty()) {
        Shimmer(Modifier.fillMaxWidth().height(180.dp)); return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items, key = { it.id }) { t ->
            SdmCard(onClick = { onClick(t) }, modifier = Modifier.width(300.dp).height(180.dp),
                contentPadding = PaddingValues(0.dp)) {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(SdmColors.ElectricPurple, SdmColors.VibrantPink)))) {
                    t.thumbnailUrl?.let {
                        AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                        Text("FEATURED", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                        Text(t.title, style = MaterialTheme.typography.titleLarge, color = Color.White)
                        Text(t.description, style = MaterialTheme.typography.bodyMedium, color = Color.White,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateTile(mode: CreateMode, highlighted: Boolean, onClick: () -> Unit) {
    SdmCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(
                    if (highlighted) SdmColors.PrimaryGradient else SdmColors.CoolGradient,
                ),
                contentAlignment = Alignment.Center,
            ) { Icon(mode.icon(), contentDescription = null, tint = Color.White) }
            Spacer(Modifier.height(10.dp))
            Text(mode.label, style = MaterialTheme.typography.titleMedium)
            Text(mode.description, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ProjectCard(p: Project, onClick: () -> Unit) {
    SdmCard(onClick = onClick, modifier = Modifier.width(150.dp), contentPadding = PaddingValues(0.dp)) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(9f / 12f).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                p.thumbnailUrl?.let { AsyncImage(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                StatusChip(p.status, Modifier.align(Alignment.TopStart).padding(8.dp))
            }
            Text(p.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp))
        }
    }
}

@Composable
fun TemplateCard(t: Template, modifier: Modifier = Modifier, onClick: () -> Unit) {
    SdmCard(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(0.dp)) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                if (t.thumbnailUrl != null) AsyncImage(t.thumbnailUrl, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else StyleThumbnail(t.category, "", Modifier.fillMaxSize())
            }
            Column(Modifier.padding(10.dp)) {
                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.category.titleCaseFromSnake(), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
