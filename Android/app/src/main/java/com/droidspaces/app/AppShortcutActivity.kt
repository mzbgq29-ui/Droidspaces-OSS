// SPDX-License-Identifier: GPL-3.0-or-later
package com.droidspaces.app

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.droidspaces.app.util.ContainerAppsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Translucent trampoline activity invoked by pinned home-screen shortcuts for
 * Linux desktop applications inside Droidspaces containers.
 */
class AppShortcutActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val containerName = intent.getStringExtra(EXTRA_CONTAINER_NAME).orEmpty()
        val user = intent.getStringExtra(EXTRA_USER).orEmpty()
        val appName = intent.getStringExtra(EXTRA_APP_NAME).orEmpty()
        val exec = intent.getStringExtra(EXTRA_EXEC).orEmpty()
        val terminal = intent.getBooleanExtra(EXTRA_TERMINAL, false)

        if (containerName.isBlank() || exec.isBlank()) {
            finish()
            return
        }

        val appContext = applicationContext
        scope.launch {
            val result = ContainerAppsManager.launchApp(
                containerName = containerName,
                user = user,
                exec = exec,
                terminal = terminal,
            )
            if (result.isFailure) {
                withContext(Dispatchers.Main) {
                    val label = appName.ifBlank { exec }
                    Toast.makeText(
                        appContext,
                        appContext.getString(R.string.apps_launch_failed, label),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            finish()
        }
    }

    companion object {
        const val EXTRA_CONTAINER_NAME = "container_name"
        const val EXTRA_USER = "user"
        const val EXTRA_APP_NAME = "app_name"
        const val EXTRA_EXEC = "exec"
        const val EXTRA_TERMINAL = "terminal"
    }
}
