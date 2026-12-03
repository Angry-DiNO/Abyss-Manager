package com.abyss.manager.ui.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.abyss.manager.AppGraph
import com.abyss.manager.data.local.AuthMode
import com.abyss.manager.data.network.ApiException
import com.abyss.manager.ui.Routes
import com.abyss.manager.ui.common.apiResult
import kotlinx.coroutines.launch

@Composable
fun ConnectScreen(graph: AppGraph, nav: NavController) {
    val saved by graph.settings.flow.collectAsState(initial = graph.settings.current)
    val scope = rememberCoroutineScope()

    var mode by rememberSaveable { mutableStateOf(saved.authMode) }
    var apiBase by rememberSaveable { mutableStateOf(saved.apiBase) }
    var uploadBase by rememberSaveable { mutableStateOf(saved.uploadBase) }
    var key by remember { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ApiException?>(null) }

    fun connect() {
        scope.launch {
            busy = true
            error = null
            graph.settings.setAuthMode(mode)
            graph.settings.setApiBase(apiBase)
            graph.settings.setUploadBase(uploadBase)
            val result = apiResult {
                if (mode == AuthMode.API_KEY) graph.repository.saveApiKey(key)
                else graph.repository.login(email.trim(), password)
                graph.repository.about(forceRefresh = true)
            }
            busy = false
            result
                .onSuccess {
                    graph.filesChanged.tryEmit(Unit)
                    nav.navigate("home") {
                        popUpTo(Routes.CONNECT) { inclusive = true }
                        launchSingleTop = true
                    }
                }
                .onFailure { error = it as ApiException }
        }
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Connect to Abyss.to", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Credentials are stored encrypted on this device only. They are never part of the app or its source code.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == AuthMode.API_KEY, onClick = { mode = AuthMode.API_KEY }, label = { Text("API key") })
            FilterChip(selected = mode == AuthMode.PROXY_JWT, onClick = { mode = AuthMode.PROXY_JWT }, label = { Text("Backend login") })
        }

        if (mode == AuthMode.API_KEY) {
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text("Abyss.to API key") },
                singleLine = true,
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showSecret = !showSecret }) {
                        Icon(if (showSecret) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Toggle visibility")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            OutlinedTextField(
                value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        OutlinedTextField(
            value = apiBase, onValueChange = { apiBase = it },
            label = { Text(if (mode == AuthMode.API_KEY) "API base URL" else "Backend base URL (serves /auth/login and /v1/*)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = uploadBase, onValueChange = { uploadBase = it },
            label = { Text(if (mode == AuthMode.API_KEY) "Upload base URL" else "Backend upload endpoint URL") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            supportingText = {
                Text(
                    if (mode == AuthMode.API_KEY) "The API key is appended as the final path segment: <upload base>/<key>"
                    else "Used as-is with your Bearer token."
                )
            },
        )

        error?.let {
            Text(it.userMessage + (it.detail?.let { d -> " ($d)" } ?: ""), color = MaterialTheme.colorScheme.error)
        }

        Button(
            onClick = { connect() },
            enabled = !busy && (if (mode == AuthMode.API_KEY) key.isNotBlank() else email.isNotBlank() && password.isNotEmpty()),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Connect")
        }
    }
}
