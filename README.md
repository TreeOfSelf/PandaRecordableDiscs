# Panda Recordable Discs

Record the sounds around you onto a music disc, then play it back in any jukebox. Note block songs, mobs, explosions,
doors, footsteps, and (with Simple Voice Chat) voices.

Fully server-side: players join with a vanilla client. Built on Polymer, works for Bedrock players through Geyser.

## How it works

1. Craft a **Blank Music Disc**: black dye + iron ingot + redstone (shapeless).
2. Hold it and use it to start recording. The action bar shows the time.
3. Use it again to stop. It is now a **Recorded Music Disc** with your name and the length on it.
4. Put it in a jukebox to play it back. Every sound plays at the same spot relative to the jukebox as it was relative
   to you while recording, in the Jukebox/Note Blocks volume slider.

Copy a disc like a written book: one recorded disc plus up to 8 blank discs in a crafting grid. The original stays.
Rename discs in an anvil.

A recording follows the player who started it and stops when the disc leaves their inventory, when they log off, or
after the maximum length.

## What gets recorded

Every sound the server sends: block sounds (note blocks, doors, breaking and placing), entity sounds (mobs, players,
footsteps of other players), explosions and sound-only world events. Sounds the client makes by itself (ambience,
rain, music, item pickup) are never sent by the server, so they are not recorded.

## Simple Voice Chat (optional)

With [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) on the server, voices of players near the
recorder are recorded too, and play back from the jukebox for everyone who has the voice chat mod. Players without it
just hear the game sounds. Players in a voice chat group are never recorded. Playback has its own "Recorded Discs"
volume slider in the voice chat settings.

While a recording runs, other players in range see "X is recording nearby" on their action bar.

## Config

`config/PandaRecordableDiscs.json`

| Option | Default | |
|---|---|---|
| `recordRange` | 16 | Blocks around the recorder that are captured |
| `maxRecordingSeconds` | 600 | A recording stops by itself after this long |
| `recordVoice` | true | Record Simple Voice Chat voices |
| `notifyNearby` | true | Show "X is recording nearby" to other players in range |

Recordings are stored in `world/panda-recordable-discs/` (one small file per recording, shared by all its copies).
