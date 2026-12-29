package com.nexcontrol.feature.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

/** Third-party components shipped in the app and their licences (also listed in README.md). */
private val LICENSES = listOf(
    "AndroidX, Jetpack Compose, Material Components" to "Apache License 2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache License 2.0",
    "Dagger / Hilt" to "Apache License 2.0",
    "sshj (SSH client)" to "Apache License 2.0",
    "Bouncy Castle" to "MIT-style Bouncy Castle Licence",
    "SLF4J" to "MIT License",
    "OkHttp, Okio" to "Apache License 2.0",
    "PostgreSQL JDBC driver (pgjdbc)" to "BSD 2-Clause License",
    "MariaDB Connector/J (MySQL, MariaDB)" to "GNU LGPL 2.1",
    "JetBrains Mono font" to "SIL Open Font License 1.1",
    "Space Grotesk font" to "SIL Open Font License 1.1",
    "Home Assistant Companion for Android (portions, adapted)" to "Apache License 2.0 — source: github.com/home-assistant/android (commit 2116802)",
    "FreeRDP 3.32.2 (remote desktop engine)" to "Apache License 2.0",
    "FreeRDP Android JNI layer (libfreerdp-android)" to "Mozilla Public License 2.0 and Apache License 2.0 — source: github.com/FreeRDP/FreeRDP (tag 3.32.2)",
    "OpenSSL 4.0.1" to "Apache License 2.0",
    "cJSON 1.7.19" to "MIT License",
    "uriparser 1.0.2" to "BSD 3-Clause License",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.licenses_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(com.nexcontrol.core.ui.R.string.ui_back)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            items(LICENSES) { (name, license) -> ListItem(headlineContent = { Text(name) }, supportingContent = { Text(license) }) }
        }
    }
}
