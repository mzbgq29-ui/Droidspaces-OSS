package com.droidspaces.app.util

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** The Anland 5.x consumer app and Anland 6.x (Anland Next) host app. */
object AnlandUtils {

    private const val CONSUMER_PACKAGE = "com.anland.consumer"
    private const val CONSUMER_ACTIVITY = "com.anland.consumer.SecondaryActivity"
    private const val V6_PACKAGE = "com.anlandnext"
    private const val V6_ACTIVITY = "com.anlandnext.MainActivity"
    // Matches MainActivity.EXTRA_SOCKET_PATH / EXTRA_WINDOW_NAME in the consumer app.
    private const val EXTRA_SOCKET_PATH = "socket_path"
    private const val EXTRA_WINDOW_NAME = "window_name"

    /**
     * Opens the consumer's window for this container's display socket, titled with
     * the container name. Every launch is its own task; the consumer dedups by
     * socket path on its side. Returns false when the consumer app is missing or
     * refuses the intent, so the caller can say so.
     */
    fun launchWindow(context: Context, containerName: String, socketPath: String): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(CONSUMER_PACKAGE, CONSUMER_ACTIVITY)
            putExtra(EXTRA_SOCKET_PATH, socketPath)
            putExtra(EXTRA_WINDOW_NAME, containerName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /** Opens the Anland 6.x (Anland Next) host app window manager. */
    fun launchV6(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(V6_PACKAGE)
            ?: Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(V6_PACKAGE, V6_ACTIVITY)
            }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }
}
