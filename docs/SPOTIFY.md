# Spotify playback in Jarvis 0.1.1

Install the ARM64 update over the baseline. Keep Spotify installed and signed in, choose Auto or Online in Jarvis and enable Phone control for the fallback. No Spotify developer key or additional Android permission is required.

## Try these commands

- “Play Hotel California by Eagles on Spotify.”
- “Open Spotify and play the album Discovery by Daft Punk.”
- “Play music by Miles Davis on Spotify.”
- “Play my playlist Road Trip on Spotify.”
- “Search Spotify for Nina Simone.”
- “Pause Spotify.” “Resume Spotify.” “Next track on Spotify.” “Previous song on Spotify.”
- “Show Spotify devices.” “Switch Spotify to Kitchen Speaker.”

With Spotify in front, try “Play Hello by Adele.” Include the artist for more precise results. Use the name shown in Spotify's device list for a transfer. Device selection needs an existing player and a visible, uniquely named output. It cannot pair a new Bluetooth device.

## How to check the result

First pause other audio and ask for a specific song. Check the song and artist on Spotify's player. Next try switching songs during playback. Task history shows which steps Jarvis attempted. A report that audio started establishes a change in Android audio activity, not the identity of the track.

Jarvis sends an Android play-from-search intent scoped to the installed Spotify app. When that cannot start playback, it can use the existing phone-control service to find Search, enter the query, inspect visible results and press a matching row. Named transport and device commands use the player controls. No Spotify SDK or Web API is used. Generic “pause music” and “next track” remain Android media commands for the current session.

Keep the phone unlocked during testing. The fallback depends on English control labels, Spotify's layout and Android's ability to expose controls. A remote speaker may play successfully without Android reporting local audio. When a match is missing, check the current screen and Task history. Do not include account details or private notifications in reports.
