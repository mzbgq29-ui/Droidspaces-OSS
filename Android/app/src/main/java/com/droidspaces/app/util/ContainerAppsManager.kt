// SPDX-License-Identifier: GPL-3.0-or-later
package com.droidspaces.app.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.droidspaces.app.AppShortcutActivity
import com.droidspaces.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class ContainerAppEntry(
    val id: String,
    val name: String,
    val comment: String,
    val exec: String,
    val iconName: String,
    val categories: Set<String>,
    val terminal: Boolean,
    val desktopFile: String,
)

/**
 * Discovers, caches, resolves icons for, and launches Linux GUI applications
 * inside a running Droidspaces container (Anland v6 / Anland v5 / Termux:X11).
 */
object ContainerAppsManager {
    private val appCache = mutableMapOf<String, List<ContainerAppEntry>>()
    private val iconCache = object : LruCache<String, Bitmap>(64) {}
    private val missingIcons = mutableSetOf<String>()

    private fun cacheKey(containerName: String, user: String) = "$containerName:$user"

    /**
     * Scan .desktop files inside the container in one root call.
     * Higher-priority paths (/usr/local/share/applications, ~/.local/share/applications)
     * override /usr/share/applications entries of the same filename.
     */
    suspend fun listApps(
        containerName: String,
        user: String,
        useCache: Boolean = true,
    ): List<ContainerAppEntry> = withContext(Dispatchers.IO) {
        val key = cacheKey(containerName, user)
        if (useCache) {
            appCache[key]?.let { return@withContext it }
        }

        val userQuoted = ContainerCommandBuilder.quote(user)
        val scanScript = """
            U=$userQuoted
            H=$(getent passwd "${'$'}U" 2>/dev/null | cut -d: -f6)
            [ -n "${'$'}H" ] || H="/home/${'$'}U"
            for d in "/usr/local/share/applications" "${'$'}H/.local/share/applications" "/usr/share/applications"; do
                [ -d "${'$'}d" ] || continue
                for f in "${'$'}d"/*.desktop; do
                    [ -f "${'$'}f" ] || continue
                    awk -v f="${'$'}f" '
                        BEGIN { in_entry=0; type=""; nodisp=""; hidden=""; name=""; name_zh=""; comment=""; comment_zh=""; exec=""; icon=""; cats=""; term="" }
                        /^\[Desktop Entry\]/ { in_entry=1; next }
                        /^\[/ { in_entry=0; next }
                        !in_entry { next }
                        /^Type=/ && type=="" { type=substr(${'$'}0, 6) }
                        /^NoDisplay=/ && nodisp=="" { nodisp=substr(${'$'}0, 11) }
                        /^Hidden=/ && hidden=="" { hidden=substr(${'$'}0, 8) }
                        /^Name=/ && name=="" { name=substr(${'$'}0, 6) }
                        /^Name\[zh_CN\]=/ && name_zh=="" { name_zh=substr(${'$'}0, 13) }
                        /^Name\[zh\]=/ && name_zh=="" { name_zh=substr(${'$'}0, 10) }
                        /^Comment=/ && comment=="" { comment=substr(${'$'}0, 9) }
                        /^Comment\[zh_CN\]=/ && comment_zh=="" { comment_zh=substr(${'$'}0, 16) }
                        /^GenericName=/ && comment=="" { comment=substr(${'$'}0, 13) }
                        /^GenericName\[zh_CN\]=/ && comment_zh=="" { comment_zh=substr(${'$'}0, 20) }
                        /^Exec=/ && exec=="" { exec=substr(${'$'}0, 6) }
                        /^Icon=/ && icon=="" { icon=substr(${'$'}0, 6) }
                        /^Categories=/ && cats=="" { cats=substr(${'$'}0, 12) }
                        /^Terminal=/ && term=="" { term=substr(${'$'}0, 10) }
                        END {
                            if (type != "Application") exit
                            if (tolower(nodisp) == "true" || tolower(hidden) == "true") exit
                            if (name == "" || exec == "") exit
                            gsub(/\t|\r|\n/, " ", name)
                            gsub(/\t|\r|\n/, " ", name_zh)
                            gsub(/\t|\r|\n/, " ", comment)
                            gsub(/\t|\r|\n/, " ", comment_zh)
                            gsub(/\t|\r|\n/, " ", exec)
                            gsub(/\t|\r|\n/, " ", icon)
                            gsub(/\t|\r|\n/, " ", cats)
                            printf "%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n", f, name, name_zh, comment, comment_zh, exec, icon, cats, term
                        }
                    ' "${'$'}f"
                done
            done
        """.trimIndent()

        val cmd = "${Constants.DROIDSPACES_BINARY_PATH} --name=${ContainerCommandBuilder.quote(containerName)} run ${ContainerCommandBuilder.quote(scanScript)}"
        val result = Root.read(cmd, timeoutMs = 15_000L)
        if (!result.isSuccess && result.out.isEmpty()) {
            return@withContext appCache[key].orEmpty()
        }

        val preferZh = Locale.getDefault().language.startsWith("zh")
        val seenIds = LinkedHashSet<String>()
        val entries = mutableListOf<ContainerAppEntry>()

        for (rawLine in result.out) {
            val parts = rawLine.split('\t')
            if (parts.size < 9) continue
            val path = parts[0].trim()
            val fileName = path.substringAfterLast('/')
            val id = fileName.removeSuffix(".desktop")
            if (id.isEmpty() || !seenIds.add(id)) continue

            val rawName = parts[1].trim()
            val zhName = parts[2].trim()
            val displayName = if (preferZh && zhName.isNotEmpty()) zhName else rawName

            val rawComment = parts[3].trim()
            val zhComment = parts[4].trim()
            val displayComment = if (preferZh && zhComment.isNotEmpty()) zhComment else rawComment

            val cleanedExec = cleanExecLine(parts[5])
            if (cleanedExec.isEmpty()) continue

            val icon = parts[6].trim()
            val categories = parts[7]
                .split(';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            val terminal = parts[8].trim().equals("true", ignoreCase = true)

            entries.add(
                ContainerAppEntry(
                    id = id,
                    name = displayName,
                    comment = displayComment,
                    exec = cleanedExec,
                    iconName = icon,
                    categories = categories,
                    terminal = terminal,
                    desktopFile = path,
                )
            )
        }

        val sorted = entries.sortedBy { it.name.lowercase(Locale.getDefault()) }
        appCache[key] = sorted
        sorted
    }

    /** Strip freedesktop field codes (%u, %U, %f, %F, %i, %c, %k, etc.) while preserving %% as %. */
    internal fun cleanExecLine(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '%' && i + 1 < raw.length) {
                val next = raw[i + 1]
                if (next == '%') {
                    sb.append('%')
                    i += 2
                    continue
                }
                if (next in "fFuUdDnNickvm") {
                    i += 2
                    continue
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** Load a PNG icon bitmap for [iconName] from inside the running container (cached in LRU). */
    suspend fun loadIconBitmap(containerName: String, iconName: String): Bitmap? = withContext(Dispatchers.IO) {
        if (iconName.isBlank()) return@withContext null
        val key = "$containerName:$iconName"
        iconCache.get(key)?.let { return@withContext it }
        synchronized(missingIcons) {
            if (key in missingIcons) return@withContext null
        }

        val iconQuoted = ContainerCommandBuilder.quote(iconName)
        val script = """
            IC=$iconQuoted
            P=""
            case "${'$'}IC" in
                /*)
                    [ -f "${'$'}IC" ] && P="${'$'}IC"
                    ;;
                *)
                    for cand in \
                        "/usr/share/icons/hicolor/128x128/apps/${'$'}IC.png" \
                        "/usr/share/icons/hicolor/96x96/apps/${'$'}IC.png" \
                        "/usr/share/icons/hicolor/64x64/apps/${'$'}IC.png" \
                        "/usr/share/icons/hicolor/256x256/apps/${'$'}IC.png" \
                        "/usr/share/icons/hicolor/48x48/apps/${'$'}IC.png" \
                        "/usr/share/icons/breeze/apps/64/${'$'}IC.png" \
                        "/usr/share/icons/breeze/apps/48/${'$'}IC.png" \
                        "/usr/share/pixmaps/${'$'}IC.png" \
                        "/usr/share/pixmaps/${'$'}IC"
                    do
                        if [ -f "${'$'}cand" ]; then P="${'$'}cand"; break; fi
                    done
                    ;;
            esac
            case "${'$'}P" in
                *.png|*.PNG|*.jpg|*.jpeg|*.webp)
                    [ -r "${'$'}P" ] && base64 "${'$'}P" | tr -d '\n'
                    ;;
            esac
        """.trimIndent()

        val cmd = "${Constants.DROIDSPACES_BINARY_PATH} --name=${ContainerCommandBuilder.quote(containerName)} run ${ContainerCommandBuilder.quote(script)}"
        val result = Root.read(cmd, timeoutMs = 4_000L)
        val b64 = result.out.joinToString("").trim()
        if (b64.isEmpty()) {
            synchronized(missingIcons) { missingIcons.add(key) }
            return@withContext null
        }

        val bitmap = runCatching {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()

        if (bitmap != null) {
            iconCache.put(key, bitmap)
        } else {
            synchronized(missingIcons) { missingIcons.add(key) }
        }
        bitmap
    }

    /**
     * Launch [exec] as [user] inside [containerName] with full Anland v6 / Xwayland / Wayland
     * session environment, detached via `systemd-run --user` (with `nohup` fallback).
     */
    suspend fun launchApp(
        containerName: String,
        user: String,
        exec: String,
        terminal: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val targetCmd = if (terminal) {
            "if command -v konsole >/dev/null 2>&1; then exec konsole -e sh -lc ${ContainerCommandBuilder.quote(exec)}; else exec sh -lc ${ContainerCommandBuilder.quote(exec)}; fi"
        } else {
            exec
        }

        val innerScript = """
            set -e
            [ -r /etc/environment ] && set -a && . /etc/environment && set +a || true
            [ -r /run/droidspaces.env ] && . /run/droidspaces.env || true
            export XDG_RUNTIME_DIR="${'$'}{XDG_RUNTIME_DIR:-/run/user/${'$'}(id -u)}"
            if [ -r "${'$'}HOME/.anlandx-env" ]; then
                while IFS= read -r l; do
                    case "${'$'}l" in ''|'#'*) ;; *=*) export "${'$'}l" ;; esac
                done < "${'$'}HOME/.anlandx-env"
            fi
            if [ -r "${'$'}HOME/.anlandx" ]; then
                d=""
                IFS= read -r d < "${'$'}HOME/.anlandx" || true
                case "${'$'}d" in :[0-9]*) export DISPLAY="${'$'}d" ;; esac
            fi
            if [ -z "${'$'}{WAYLAND_DISPLAY:-}" ]; then
                rt="${'$'}{ANLAND_RUNTIME_DIR:-/run/anland}"
                if [ -S "${'$'}XDG_RUNTIME_DIR/wayland-anland" ]; then
                    export WAYLAND_DISPLAY=wayland-anland
                elif [ -S "${'$'}rt/wayland-0" ]; then
                    export WAYLAND_DISPLAY="${'$'}rt/wayland-0"
                fi
            fi
            [ -S "${'$'}XDG_RUNTIME_DIR/bus" ] && export DBUS_SESSION_BUS_ADDRESS="unix:path=${'$'}XDG_RUNTIME_DIR/bus"
            export XDG_SESSION_TYPE="${'$'}{XDG_SESSION_TYPE:-wayland}"
            CMD=${ContainerCommandBuilder.quote(targetCmd)}
            if command -v systemd-run >/dev/null 2>&1 && [ -S "${'$'}XDG_RUNTIME_DIR/bus" ]; then
                systemd-run --user --quiet --collect --property=Type=exec -- /bin/sh -lc "${'$'}CMD" </dev/null >/dev/null 2>&1 && exit 0
            fi
            nohup /bin/sh -lc "${'$'}CMD" </dev/null >/dev/null 2>&1 &
        """.trimIndent()

        val b64 = Base64.encodeToString(innerScript.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val runAsUser = if (user.isBlank() || user == "root") {
            "printf '%s' '$b64' | base64 -d | /bin/sh"
        } else {
            "su - ${ContainerCommandBuilder.quote(user)} -c ${ContainerCommandBuilder.quote("printf '%s' '$b64' | base64 -d | /bin/sh")}"
        }

        val cmd = "${Constants.DROIDSPACES_BINARY_PATH} --name=${ContainerCommandBuilder.quote(containerName)} run ${ContainerCommandBuilder.quote(runAsUser)}"
        val result = Root.read(cmd, timeoutMs = 10_000L)
        if (result.isSuccess) {
            Result.success(Unit)
        } else {
            val detail = (result.err + result.out).joinToString("\n").trim().ifEmpty { "exit code ${result.code}" }
            Result.failure(Exception(detail))
        }
    }

    /** Pin a Linux application shortcut directly to the Android home screen. */
    fun pinShortcut(
        context: Context,
        containerName: String,
        user: String,
        app: ContainerAppEntry,
        iconBitmap: Bitmap?,
    ): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val intent = Intent(context, AppShortcutActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(AppShortcutActivity.EXTRA_CONTAINER_NAME, containerName)
            putExtra(AppShortcutActivity.EXTRA_USER, user)
            putExtra(AppShortcutActivity.EXTRA_APP_NAME, app.name)
            putExtra(AppShortcutActivity.EXTRA_EXEC, app.exec)
            putExtra(AppShortcutActivity.EXTRA_TERMINAL, app.terminal)
        }
        val icon = if (iconBitmap != null) {
            IconCompat.createWithBitmap(iconBitmap)
        } else {
            IconCompat.createWithResource(context, R.mipmap.ic_launcher)
        }
        val shortcut = ShortcutInfoCompat.Builder(context, "ds_app_${containerName}_${app.id}")
            .setShortLabel(app.name)
            .setLongLabel("${app.name} ($containerName)")
            .setIcon(icon)
            .setIntent(intent)
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }

    fun clearCache(containerName: String) {
        val prefix = "$containerName:"
        appCache.keys.removeAll { it.startsWith(prefix) }
    }
}
