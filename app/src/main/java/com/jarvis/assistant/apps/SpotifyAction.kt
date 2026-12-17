package com.jarvis.assistant.apps

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.assistant.accessibility.JarvisAccessibilityService
import com.jarvis.assistant.agent.SensitiveActions
import com.jarvis.assistant.router.FastActionExecutor.Result
import com.jarvis.assistant.router.Lexicon
import com.jarvis.assistant.router.MusicRequest
import com.jarvis.assistant.router.MusicRequest.Kind

/** Uses Android media intents and local controls. No Spotify credentials or network client. */
internal class SpotifyAction(
    private val context: Context,
    private val service: JarvisAccessibilityService?,
    private val start: (Intent) -> Boolean,
    private val canAct: () -> Boolean,
    private val step: (String) -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private fun fail(message: String) = Result(true, false, message)
    private fun done(message: String) = Result(true, true, message)

    fun execute(r: MusicRequest): Result {
        val launcher = context.packageManager.getLaunchIntentForPackage(PACKAGE)
            ?: return fail("I couldn't find the Spotify app.")
        if (!canAct()) return fail("Task stopped.")
        if (r.kind in playable) {
            val alreadyPlaying = audio.isMusicActive
            if (start(playIntent(r))) {
                step("Sent a play-from-search request to Spotify.")
                // Existing audio alone is never evidence that the requested song started.
                if (alreadyPlaying) {
                    if (service == null || r.kind != Kind.TRACK)
                        return fail("I sent the request, but can't verify what Spotify is playing.")
                    if (await(3500) { items().any { it.isPlayer && it.label == r.title } && audio.isMusicActive })
                        return done("Spotify shows ${r.title} in the player.")
                }
                if (!alreadyPlaying && await(4000) { audio.isMusicActive }) return done("Audio started after the Spotify request.")
            }
        }
        val svc = service ?: return fail("Enable Phone control in Jarvis so I can use Spotify's controls.")
        if (!canAct()) return fail("Task stopped.")
        if (svc.rootInActiveWindow?.packageName?.toString() != PACKAGE && !start(launcher))
            return fail("I couldn't launch Spotify.")
        if (!await(5000) { svc.rootInActiveWindow?.packageName?.toString() == PACKAGE })
            return fail("I couldn't reach Spotify. Check that you're signed in.")
        return when (r.kind) {
            Kind.DEVICES, Kind.TRANSFER -> devices(r)
            Kind.RESUME, Kind.PAUSE, Kind.NEXT, Kind.PREVIOUS -> transport(r.kind)
            else -> search(r)
        }
    }

    private fun transport(kind: Kind): Result {
        val names = when (kind) {
            Kind.PAUSE -> setOf("pause", "pause playback")
            Kind.RESUME -> setOf("play", "resume", "resume playback")
            Kind.NEXT -> setOf("next", "next song", "next track", "skip to next")
            else -> setOf("previous", "previous song", "previous track", "skip to previous")
        }
        if (!clickControl(names, 1200, player = true) &&
            !(openPlayer() && clickControl(names, 2500, player = true)))
            return fail("I couldn't find that Spotify player control. Start a song first.")
        return done("Sent ${kind.name.lowercase()} to Spotify.")
    }

    private fun openPlayer() = click(1200) {
        it.id.contains("now_playing_bar") || it.id.contains("now_playing_title") ||
            it.label.startsWith("now playing ") || it.label == "open now playing"
    }

    private fun devices(r: MusicRequest): Result {
        val picker = setOf("connect to a device", "devices available", "available devices",
            "select a device", "connect to device", "spotify connect", "device picker")
        if (!clickControl(picker, 1500) && !(openPlayer() && clickControl(picker, 2000)))
            return fail("I couldn't find Spotify's device picker. Start a song first.")
        step("Opened the Spotify device picker.")
        if (r.kind == Kind.DEVICES) return done("Spotify's device picker is open.")
        val selected = await(3500) {
            val screen = items()
            val pickerOpen = screen.any { it.label in picker || it.label == "current device" ||
                it.label == "devices on this network" || it.label == "other devices" }
            val choice = screen.singleOrNull { it.label == r.title && !it.node.isEditable &&
                it.label !in excludedDevices && it.label !in picker && !it.isPlayer }
            pickerOpen && choice != null && tap(choice)
        }
        return if (selected) done("Selected ${r.title} in Spotify. Check the audio output.")
            else fail("I couldn't identify a unique device named ${r.title}. Choose one in Spotify.")
    }

    private fun search(r: MusicRequest): Result {
        val field = findField() ?: return fail("I couldn't find Spotify's search field. Check that you're signed in.")
        if (!canAct() || !field.valid()) return fail("The search screen changed.")
        val typed = service!!.typeText(field.index, r.query, submit = false)
        if (!typed.startsWith("Typed")) return fail("I couldn't enter the Spotify search.")
        step("Entered the search in Spotify.")
        if (r.kind == Kind.SEARCH) return done("Searched Spotify for ${r.query}.")
        Thread.sleep(550)
        val wasPlaying = audio.isMusicActive
        if (!click(5500, firstMatch = true) { it.matchesResult(r) })
            return fail("I couldn't match ${r.query} in Spotify. The search results are open.")
        step("Selected a matching Spotify result.")
        if (r.kind != Kind.TRACK) {
            if (!click(3500) { !it.isPlayer && (it.label == "play" || it.label == "play ${r.title}" ||
                    it.label == "play ${r.kind.name.lowercase()}" || it.label == "play ${r.kind.name.lowercase()} ${r.title}") })
                return fail("I opened the result but couldn't find its Play button.")
            step("Pressed Play on the Spotify result.")
        }
        if (wasPlaying && r.kind == Kind.TRACK && await(3000) {
                items().any { it.isPlayer && it.label == r.title } && audio.isMusicActive
            }) return done("Spotify shows ${r.title} in the player.")
        if (!wasPlaying && await(4500) { audio.isMusicActive }) return done("Spotify started audio.")
        return fail("I selected ${r.title}, but couldn't verify playback.")
    }

    private fun findField(): Item? {
        var tappedTab = false
        var tappedField = false
        var found: Item? = null
        await(6000) {
            val screen = items()
            found = screen.firstOrNull { it.node.isEditable && !it.node.isPassword &&
                (SensitiveActions.isSearchField(it.node) || it.id.contains("search") ||
                    it.node.hintText?.toString()?.contains("what do you want to listen", true) == true) }
            if (found != null) return@await true
            val box = screen.firstOrNull { !it.node.isEditable &&
                (it.label.startsWith("what do you want to listen") || it.label == "artists songs or podcasts" ||
                    it.id == "search_bar" || it.id == "search_input") }
            if (!tappedField && box != null) tappedField = tap(box)
            else if (!tappedTab && !tappedField) {
                val tab = screen.firstOrNull { it.label == "search" || it.label == "search tab" }
                if (tab != null) tappedTab = tap(tab)
            }
            false
        }
        return found
    }

    private fun clickControl(labels: Set<String>, timeout: Long, player: Boolean = false) =
        click(timeout) { it.label in labels && (!player || it.isPlayer || it.label != "play") }

    private fun click(timeout: Long, firstMatch: Boolean = false, matches: (Item) -> Boolean): Boolean =
        await(timeout) {
            val candidates = items().filter { !it.node.isEditable && matches(it) }
            val target = if (firstMatch) candidates.firstOrNull() else candidates.singleOrNull()
            target != null && tap(target)
        }

    private fun items(): List<Item> {
        val screen = service!!.readScreen()
        if (screen.foregroundPackage != PACKAGE) return emptyList()
        return screen.elements.mapNotNull { (index, node) ->
            if (node.packageName?.toString() != PACKAGE || node.windowId != screen.windowId ||
                !node.isEnabled || node.isPassword) null else Item(index, node)
        }
    }

    private fun tap(item: Item): Boolean {
        if (!canAct() || !item.valid() || SensitiveActions.needsConfirmation(item.label)) return false
        var node = item.node
        repeat(5) {
            if (node.packageName?.toString() != PACKAGE || !node.isEnabled || node.isEditable ||
                SensitiveActions.needsConfirmation(labelOf(node))) return false
            if (node.isClickable) return canAct() && item.valid() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            node = node.parent ?: return false
        }
        return false
    }

    private inner class Item(val index: Int, val node: AccessibilityNodeInfo) {
        val label = labelOf(node)
        val id = node.viewIdResourceName.orEmpty().substringAfterLast('/')
        val isPlayer by lazy {
            generateSequence(node) { it.parent }.take(6).any {
                val key = it.viewIdResourceName.orEmpty()
                "now_playing" in key || "mini_player" in key || "player_controls" in key
            }
        }

        fun valid() = service!!.rootInActiveWindow?.windowId == node.windowId && node.refresh() &&
            node.packageName?.toString() == PACKAGE && node.isVisibleToUser && node.isEnabled &&
            label == labelOf(node) && !node.isPassword

        fun matchesResult(r: MusicRequest): Boolean {
            if (isPlayer || !label.contains(r.title) || node.isSelected) return false
            // Spotify can expose the whole row as one description or separate title and subtitle nodes.
            if (matches(r, label)) return true
            if (label != r.title) return false
            val parent = node.parent ?: return false
            if (parent.childCount > 8 || parent.isScrollable) return false
            val parts = (0 until parent.childCount).mapNotNull {
                parent.getChild(it)?.takeIf { child -> child.isVisibleToUser && !child.isPassword }?.let(::labelOf)
            }
            return matches(r, parts.joinToString(" "))
        }
    }

    private fun await(timeout: Long, check: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeout
        while (canAct() && SystemClock.elapsedRealtime() < end) {
            if (check()) return true
            Thread.sleep(250)
        }
        return false
    }

    companion object {
        const val PACKAGE = "com.spotify.music"
        private val playable = setOf(Kind.TRACK, Kind.ARTIST, Kind.ALBUM, Kind.PLAYLIST)
        private val excludedDevices = setOf("cancel", "close", "settings", "help", "start a jam", "join", "add device")
        private fun labelOf(node: AccessibilityNodeInfo) =
            Lexicon.normalize(node.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: node.text?.toString().orEmpty())

        fun matches(r: MusicRequest, label: String): Boolean {
            val kinds = if (r.kind == Kind.TRACK) listOf("song", "track") else listOf(r.kind.name.lowercase())
            val line = " $label "
            return kinds.any { line.startsWith(" ${r.title} $it ") || line.startsWith(" $it ${r.title} ") } &&
                (r.artist.isEmpty() || line.contains(" ${r.artist} "))
        }

        @Suppress("DEPRECATION") // Playlist metadata for older Android media handlers.
        fun playIntent(r: MusicRequest) = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .setPackage(PACKAGE)
            .putExtra(SearchManager.QUERY, r.query)
            .apply {
                val (focus, extra) = when (r.kind) {
                    Kind.ARTIST -> "vnd.android.cursor.item/artist" to MediaStore.EXTRA_MEDIA_ARTIST
                    Kind.ALBUM -> "vnd.android.cursor.item/album" to MediaStore.EXTRA_MEDIA_ALBUM
                    Kind.PLAYLIST -> "vnd.android.cursor.item/playlist" to MediaStore.EXTRA_MEDIA_PLAYLIST
                    else -> "vnd.android.cursor.item/audio" to MediaStore.EXTRA_MEDIA_TITLE
                }
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, focus)
                putExtra(extra, r.title)
                if (r.artist.isNotEmpty()) putExtra(MediaStore.EXTRA_MEDIA_ARTIST, r.artist)
            }
    }
}
