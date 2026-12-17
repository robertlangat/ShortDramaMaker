package com.shortdramamaker.ai.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Bundled copies of the privacy policy and terms (also hosted on the web; see docs/legal). */
@Composable
fun LegalScreen(doc: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val text = remember(doc) {
        runCatching { context.assets.open("legal/$doc.txt").bufferedReader().use { it.readText() } }
            .getOrDefault("This document is not available offline.")
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(if (doc == "privacy") "Privacy policy" else "Terms & conditions") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad -> Text(text, Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) }
}
