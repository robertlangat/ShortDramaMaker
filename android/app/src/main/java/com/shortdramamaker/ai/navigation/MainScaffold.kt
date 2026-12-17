package com.shortdramamaker.ai.navigation

import android.net.Uri
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shortdramamaker.ai.core.designsystem.SdmCard
import com.shortdramamaker.ai.core.designsystem.SdmColors
import com.shortdramamaker.ai.core.model.CreateMode
import com.shortdramamaker.ai.core.model.Project
import com.shortdramamaker.ai.core.model.Template
import com.shortdramamaker.ai.feature.billing.BillingScreen
import com.shortdramamaker.ai.feature.characters.CharactersScreen
import com.shortdramamaker.ai.feature.editor.EditorScreen
import com.shortdramamaker.ai.feature.generation.AudioToVideoScreen
import com.shortdramamaker.ai.feature.generation.GenerationProgressScreen
import com.shortdramamaker.ai.feature.generation.PhotoToDramaScreen
import com.shortdramamaker.ai.feature.generation.ProductionJobScreen
import com.shortdramamaker.ai.feature.generation.QuickGenerateScreen
import com.shortdramamaker.ai.feature.home.HomeScreen
import com.shortdramamaker.ai.feature.home.icon
import com.shortdramamaker.ai.feature.profile.ProfileScreen
import com.shortdramamaker.ai.feature.projects.ExportScreen
import com.shortdramamaker.ai.feature.projects.ProjectsScreen
import com.shortdramamaker.ai.feature.script.CreateWizardScreen
import com.shortdramamaker.ai.feature.script.ProductionActions
import com.shortdramamaker.ai.feature.series.SeriesScreen
import com.shortdramamaker.ai.feature.storyboard.StoryboardScreen
import com.shortdramamaker.ai.feature.templates.TemplatesScreen
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "Home", Icons.Outlined.Home),
    Tab("templates", "Templates", Icons.Outlined.ViewModule),
    Tab("create", "Create", Icons.Filled.Add),
    Tab("projects", "My Projects", Icons.Outlined.Folder),
    Tab("profile", "Profile", Icons.Outlined.Person),
)

private fun enc(s: String?) = Uri.encode(s.orEmpty())

fun NavHostController.openCreate(mode: CreateMode, idea: String? = null, genre: String? = null, style: String? = null,
                                 templateId: String? = null) {
    when (mode) {
        CreateMode.AI_DRAMA -> navigate("wizard?idea=${enc(idea)}&genre=${enc(genre)}&style=${enc(style)}")
        CreateMode.PHOTO, CreateMode.IMAGE_TO_VIDEO -> navigate("photo?mode=${mode.name}&templateId=${enc(templateId)}")
        CreateMode.AUDIO -> navigate("audio")
        CreateMode.CONTINUE -> navigate("series")
        CreateMode.EDITOR -> navigate("projects")
        else -> navigate("quick?mode=${mode.name}&idea=${enc(idea)}&genre=${enc(genre)}&style=${enc(style)}")
    }
}

fun NavHostController.openProject(p: Project) = when {
    p.status == "generating" -> navigate("storyboard/${p.id}")
    p.finalVideoUrl != null -> navigate("export/${p.id}")
    p.sceneCount > 0 -> navigate("storyboard/${p.id}")
    else -> navigate("wizard?projectId=${p.id}")
}

fun NavHostController.openTemplate(t: Template) {
    val idea = t.data["idea"]?.jsonPrimitive?.contentOrNull
    val genre = t.data["genre"]?.jsonPrimitive?.contentOrNull
    if (t.kind == "photo") openCreate(CreateMode.PHOTO, templateId = t.id) else openCreate(CreateMode.AI_DRAMA, idea, genre)
}

@Composable
fun MainScaffold(openProjectId: String?) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val topLevel = route in setOf("home", "templates", "projects", "profile")
    var createSheet by remember { mutableStateOf(false) }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    LaunchedEffect(openProjectId) { openProjectId?.let { nav.navigate("export/$it") } }

    fun selectTab(t: Tab) {
        if (t.route == "create") { createSheet = true; return }
        nav.navigate(t.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
    }

    Row(Modifier.fillMaxSize()) {
        if (wide && topLevel) NavigationRail(header = {
            FloatingActionButton(onClick = { createSheet = true }, containerColor = SdmColors.ElectricPurple) { Icon(Icons.Filled.Add, "Create") }
        }) {
            TABS.filter { it.route != "create" }.forEach { t ->
                NavigationRailItem(selected = route == t.route, onClick = { selectTab(t) }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            bottomBar = { if (topLevel && !wide) BottomBar(route) { selectTab(it) } },
        ) { pad -> AppNavHost(nav, if (topLevel) pad else PaddingValues(0.dp)) }
    }
    if (createSheet) CreateSheet(onDismiss = { createSheet = false }) { mode -> createSheet = false; nav.openCreate(mode) }
}

@Composable
private fun BottomBar(route: String?, onSelect: (Tab) -> Unit) {
    Box {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            TABS.forEach { t ->
                if (t.route == "create") NavigationBarItem(selected = false, onClick = { onSelect(t) }, icon = { Spacer(Modifier.size(40.dp)) },
                    label = { Text("Create") })
                else NavigationBarItem(selected = route == t.route, onClick = { onSelect(t) }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
            }
        }
        // Larger, distinctive centre Create button.
        FloatingActionButton(
            onClick = { onSelect(TABS[2]) },
            shape = CircleShape,
            containerColor = Color.Transparent,
            elevation = FloatingActionButtonDefaults.elevation(6.dp),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp).size(60.dp),
        ) {
            Box(Modifier.fillMaxSize().background(SdmColors.PrimaryGradient, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, contentDescription = "Create", tint = Color.White, modifier = Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun CreateSheet(onDismiss: () -> Unit, onPick: (CreateMode) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(16.dp)) {
            Text("What would you like to make?", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().height(520.dp)) {
                items(CreateMode.entries.toList()) { m ->
                    SdmCard(onClick = { onPick(m) }) {
                        Column {
                            Icon(m.icon(), contentDescription = null, tint = SdmColors.ElectricPurple)
                            Spacer(Modifier.width(6.dp))
                            Text(m.label, style = MaterialTheme.typography.titleMedium)
                            Text(m.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppNavHost(nav: NavHostController, pad: PaddingValues) {
    val str = { name: String -> navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null } }
    val back: () -> Unit = { nav.popBackStack() }
    val toProgress: (String) -> Unit = { id -> nav.navigate("progress/$id") }
    NavHost(nav, startDestination = "home",
        enterTransition = { slideInHorizontally { it / 4 } + fadeIn() },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() }) {
        composable("home") {
            HomeScreen(onCreate = { nav.openCreate(it) }, onTemplate = { nav.openTemplate(it) }, onProject = { nav.openProject(it) },
                onStyle = { nav.openCreate(CreateMode.AI_DRAMA, style = it) }, onSeeAllProjects = { nav.navigate("projects") },
                onSeeAllTemplates = { nav.navigate("templates") }, onNotifications = { nav.navigate("profile") },
                onProfile = { nav.navigate("profile") }, contentPadding = pad)
        }
        composable("templates") { TemplatesScreen(onOpen = { nav.openTemplate(it) }, contentPadding = pad) }
        composable("projects") {
            ProjectsScreen(onOpen = { nav.openProject(it) }, onOpenDraft = { nav.navigate("wizard?draftId=$it") }, contentPadding = pad)
        }
        composable("profile") {
            ProfileScreen(contentPadding = pad, onBuyCredits = { nav.navigate("billing") }, onCharacters = { nav.navigate("characters") },
                onSeries = { nav.navigate("series") }, onSignUp = { nav.navigate("upgrade") }, onOpenUrl = { nav.navigate("legal/$it") })
        }
        composable("wizard?draftId={draftId}&projectId={projectId}&idea={idea}&genre={genre}&style={style}",
            arguments = listOf(str("draftId"), str("projectId"), str("idea"), str("genre"), str("style"))) {
            CreateWizardScreen(onBack = back, actions = ProductionActions(
                characters = { nav.navigate("characters?projectId=$it") },
                storyboard = { nav.navigate("storyboard/$it") },
                generateClips = { nav.navigate("production/$it/videos") },
                voicesAndMusic = { nav.navigate("production/$it/voices") },
                editor = { nav.navigate("editor/$it") },
                export = { nav.navigate("export/$it") },
            ))
        }
        composable("quick?mode={mode}&idea={idea}&genre={genre}&style={style}",
            arguments = listOf(str("mode"), str("idea"), str("genre"), str("style"))) {
            QuickGenerateScreen(onBack = back, onStarted = toProgress)
        }
        composable("photo?mode={mode}&templateId={templateId}", arguments = listOf(str("mode"), str("templateId"))) {
            PhotoToDramaScreen(onBack = back, onStarted = toProgress)
        }
        composable("audio") { AudioToVideoScreen(onBack = back, onStarted = toProgress) }
        composable("progress/{jobId}") {
            GenerationProgressScreen(onBack = back, onOpenProject = { nav.navigate("storyboard/$it") },
                onOpenEditor = { nav.navigate("editor/$it") }, onExport = { nav.navigate("export/$it") })
        }
        composable("characters?projectId={projectId}", arguments = listOf(str("projectId"))) { e ->
            val pid = e.arguments?.getString("projectId")
            CharactersScreen(onBack = back, onContinue = pid?.let { { nav.navigate("storyboard/$it") } })
        }
        composable("storyboard/{projectId}") { StoryboardScreen(onBack = back, onOpenEditor = { nav.navigate("editor/$it") }) }
        composable("production/{projectId}/{kind}") { e ->
            val kind = e.arguments?.getString("kind")
            ProductionJobScreen(onBack = back, onNext = { pid ->
                if (kind == "videos") nav.navigate("production/$pid/voices") else nav.navigate("editor/$pid")
            })
        }
        composable("editor/{projectId}") { EditorScreen(onBack = back, onExport = { nav.navigate("export/$it") { launchSingleTop = true } }) }
        composable("export/{projectId}") {
            ExportScreen(onBack = back, onEdit = { nav.navigate("editor/$it") }, onStoryboard = { nav.navigate("storyboard/$it") },
                onSequel = { nav.navigate("series?projectId=$it") })
        }
        composable("series?projectId={projectId}", arguments = listOf(str("projectId"))) {
            SeriesScreen(onBack = back, onOpenEpisode = { nav.openProject(it) }, onStarted = toProgress)
        }
        composable("billing") { BillingScreen(onBack = back) }
        // Guests upgrade in place: registering links the anonymous account, keeping projects and credits.
        composable("upgrade") {
            com.shortdramamaker.ai.feature.authentication.AuthScreen(googleWebClientId = null,
                onOpenTerms = { nav.navigate("legal/terms") }, onOpenPrivacy = { nav.navigate("legal/privacy") })
        }
        composable("legal/{doc}") { e -> LegalScreen(e.arguments?.getString("doc") ?: "terms", onBack = back) }
    }
}
