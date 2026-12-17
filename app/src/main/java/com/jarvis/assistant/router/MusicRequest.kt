package com.jarvis.assistant.router

/** Parse explicit playback requests locally without asking the chat model to choose an action. */
data class MusicRequest(val kind: Kind, val title: String = "", val artist: String = "") {
    enum class Kind { TRACK, ALBUM, ARTIST, PLAYLIST, SEARCH, RESUME, PAUSE, NEXT, PREVIOUS, DEVICES, TRANSFER }
    val query get() = listOf(title, artist).filter(String::isNotEmpty).joinToString(" ")

    companion object {
        private val launch = Regex("""^(?:open|launch|start) spotify (?:and then |and |then )?(play|search for|search|find) (.+)$""")
        private val suffix = Regex("""^(.+?) (?:on|in|from|using|with) spotify$""")
        private val device = Regex("""^(?:switch|move|transfer|connect) spotify(?: playback)? to (.+)$""")
        private val category = Regex("""^(?:(?:the|my|a) )?(song|track|album|playlist|artist) (?:called |named )?(.+)$""")
        private val control = mapOf(
            "resume" to Kind.RESUME, "play" to Kind.RESUME, "play music" to Kind.RESUME,
            "play a song" to Kind.RESUME, "play some music" to Kind.RESUME, "play a track" to Kind.RESUME, "resume music" to Kind.RESUME,
            "pause" to Kind.PAUSE, "pause music" to Kind.PAUSE, "stop" to Kind.PAUSE,
            "skip to the next song" to Kind.NEXT, "skip to the next track" to Kind.NEXT, "next" to Kind.NEXT, "skip" to Kind.NEXT, "next song" to Kind.NEXT,
            "next track" to Kind.NEXT, "skip song" to Kind.NEXT, "skip track" to Kind.NEXT,
            "previous" to Kind.PREVIOUS, "previous song" to Kind.PREVIOUS, "previous track" to Kind.PREVIOUS,
        )

        fun followUp(raw: String): MusicRequest? {
            val t = Lexicon.clean(raw)
            if (!t.startsWith("play ") || "spotify" in t ||
                Regex("""\b(youtube|netflix|podcast|video|game|movie|apple music|amazon music)\b""").containsMatchIn(t)) return null
            return parse("spotify $t", raw)
        }

        fun parse(t: String, raw: String): MusicRequest? {
            val opened = launch.matchEntire(t)
            val steps = MultiStep.steps(raw)
            val address = steps.firstOrNull() == "spotify" && t.startsWith("spotify ")
            if (steps.size > (if (opened != null || address) 2 else 1)) return null
            if (t in setOf("spotify devices", "show spotify devices", "open spotify connect", "show spotify connect devices"))
                return MusicRequest(Kind.DEVICES)
            device.matchEntire(t)?.let { return MusicRequest(Kind.TRANSFER, it.groupValues[1]) }
            val action = when {
                opened != null -> opened.groupValues[1] + " " + opened.groupValues[2]
                t.startsWith("search spotify for ") -> "search for " + t.removePrefix("search spotify for ")
                t.startsWith("spotify ") -> t.removePrefix("spotify ")
                suffix.matches(t) -> suffix.matchEntire(t)!!.groupValues[1]
                t.endsWith(" spotify") -> return control[t.removeSuffix(" spotify")]?.let { MusicRequest(it) }
                else -> return null
            }
            control[action]?.let { return MusicRequest(it) }
            for (prefix in listOf("search for ", "search ", "find ")) {
                if (action.startsWith(prefix)) {
                    val q = action.removePrefix(prefix)
                    return if (q in setOf("songs", "albums", "playlists", "artists", "tracks")) null else MusicRequest(Kind.SEARCH, q)
                }
            }
            if (!action.startsWith("play ")) return null
            val name = action.removePrefix("play ").removePrefix("me ")
            if (name.startsWith("some ") && name.length > 5) return MusicRequest(Kind.ARTIST, name.removePrefix("some "))
            if (name.startsWith("music by ") || name.startsWith("songs by ") || name.startsWith("something by "))
                return MusicRequest(Kind.ARTIST, name.substringAfter(" by "))
            val typed = category.matchEntire(name)
            val kind = when (typed?.groupValues?.get(1)) {
                "album" -> Kind.ALBUM
                "artist" -> Kind.ARTIST
                "playlist" -> Kind.PLAYLIST
                else -> Kind.TRACK
            }
            val query = typed?.groupValues?.get(2) ?: name
            if (kind == Kind.ARTIST) return MusicRequest(kind, query)
            return MusicRequest(kind, query.substringBeforeLast(" by "), query.substringAfterLast(" by ", ""))
        }
    }
}
