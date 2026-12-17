package com.jarvis.assistant.apps

import android.app.SearchManager
import android.content.Context
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.Settings
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.router.FastActionExecutor
import com.jarvis.assistant.router.FastCommand
import com.jarvis.assistant.router.FastCommandRouter
import com.jarvis.assistant.router.MusicRequest
import com.jarvis.assistant.router.MusicRequest.Kind
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpotifyActionTest {
    private fun request(raw: String) = (FastCommandRouter.parse(raw) as FastCommand.Spotify).request

    @Test fun namedTracks() {
        val expected = MusicRequest(Kind.TRACK, "hotel california", "eagles")
        assertEquals(expected, request("Hey Jarvis, play Hotel California by Eagles on Spotify."))
        assertEquals(expected, request("Open Spotify and play the song Hotel California by Eagles"))
        assertEquals(expected, MusicRequest.followUp("Play Hotel California by Eagles"))
        assertEquals("nothing else matters", request("Spotify, play Nothing Else Matters").query)
    }

    @Test fun contextsAndSearch() {
        assertEquals(MusicRequest(Kind.ARTIST, "daft punk"), request("Play music by Daft Punk on Spotify"))
        assertEquals(MusicRequest(Kind.ALBUM, "discovery", "daft punk"), request("Play the album Discovery by Daft Punk on Spotify"))
        assertEquals(MusicRequest(Kind.PLAYLIST, "road trip"), request("Play my playlist Road Trip on Spotify"))
        assertEquals(MusicRequest(Kind.SEARCH, "miles davis"), request("Search Spotify for Miles Davis"))
    }

    @Test fun transportAndDevices() {
        assertEquals(Kind.PAUSE, request("Pause Spotify").kind)
        assertEquals(Kind.RESUME, request("Resume on Spotify").kind)
        assertEquals(Kind.NEXT, request("Next track on Spotify").kind)
        assertEquals(Kind.PREVIOUS, request("Spotify previous song").kind)
        assertEquals(Kind.DEVICES, request("Show Spotify devices").kind)
        assertEquals(MusicRequest(Kind.TRANSFER, "kitchen speaker"), request("Switch Spotify to Kitchen Speaker"))
    }

    @Test fun unrelatedAndCompoundCommands() {
        assertEquals(FastCommand.OpenApp("spotify"), FastCommandRouter.parse("Open Spotify"))
        assertNull(MusicRequest.followUp("Play a video on YouTube"))
        assertNull(MusicRequest.followUp("Play music and send a message"))
        assertNull(FastCommandRouter.parse("Open Spotify and play Hello and call Anna"))
        assertNull(FastCommandRouter.parse("Play Hello on Spotify then open Maps"))
    }

    @Test fun targetsOnlySpotify() {
        val intent = SpotifyAction.playIntent(request("Play Hello by Adele on Spotify"))
        assertEquals("com.spotify.music", intent.`package`)
        assertEquals(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, intent.action)
        assertEquals("hello adele", intent.getStringExtra(SearchManager.QUERY))
        assertEquals("hello", intent.getStringExtra(MediaStore.EXTRA_MEDIA_TITLE))
        assertEquals("adele", intent.getStringExtra(MediaStore.EXTRA_MEDIA_ARTIST))
        val album = SpotifyAction.playIntent(request("Play album 25 by Adele on Spotify"))
        assertEquals("25", album.getStringExtra(MediaStore.EXTRA_MEDIA_ALBUM))
        assertEquals("vnd.android.cursor.item/album", album.getStringExtra(MediaStore.EXTRA_MEDIA_FOCUS))
    }

    @Test fun resultMustMatchCategoryTitleAndArtist() {
        val r = request("Play Hello by Adele on Spotify")
        assertTrue(SpotifyAction.matches(r, "hello song adele"))
        assertTrue(SpotifyAction.matches(r, "track hello by adele"))
        for (other in listOf("hello song lionel richie", "hello album adele", "more options hello song adele",
                "say hello song adele", "hello song adelaide", "hello playlist adele"))
            assertFalse(other, SpotifyAction.matches(r, other))
    }

    @Test fun respectsOfflineAndCancellation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = Settings(context).apply { aiMode = AiMode.OFFLINE }
        val executor = FastActionExecutor(context, settings) { null }
        val cmd = FastCommandRouter.parse("Play Hello on Spotify")!!
        val offline = executor.execute(cmd)
        assertFalse(offline.success)
        assertTrue(offline.message.contains("Online"))
        assertEquals("Task stopped.", executor.execute(cmd, {}, { false }, null).message)
        settings.aiMode = AiMode.AUTO
        assertTrue(executor.execute(cmd).message.contains("couldn't find the Spotify app"))
    }
}
