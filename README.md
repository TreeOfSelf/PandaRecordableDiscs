# Panda Recordable Discs

## Idea by THEBOMB73853 and pierkkty

Record the sounds around you onto a music disc, then play it back in any jukebox. Note block songs, mobs, explosions,
doors, footsteps, and (with Simple Voice Chat) voices.

Fully server-side: players join with a vanilla client. Built on Polymer, works for Bedrock players through Geyser.

## How it works

1. Craft a **Blank Music Disc**: black dye + iron ingot + redstone (shapeless).
2. Hold it and use it to start recording. The action bar shows the time.
3. Use it again to stop. It is now a **Recorded Music Disc** with your name and the length on it, and a menu opens to
   pick which vanilla disc it looks like.
4. Put it in a jukebox to play it back. Every sound plays at the same spot relative to the jukebox as it was relative
   to you while recording, in the Jukebox/Note Blocks volume slider.

Copy a disc like a written book: one recorded disc plus up to 8 blank discs in a crafting grid makes one copy per craft (shift-click to use them all). The original stays. Discs stack to 1 like vanilla discs.
Rename discs in an anvil.

A recording follows the player who started it and stops when the disc leaves their inventory, when they log off, or
after the maximum length.

## What gets recorded

Every sound the server sends: block sounds (note blocks, doors, breaking and placing), entity sounds (mobs, players,
footsteps of other players), explosions and sound-only world events.

Some sounds are never sent by the server because each client makes them itself. The recorder recreates those the way
the vanilla client does, as if a player stood where the recorder is:

- Rain (the same rain sounds a client plays around itself)
- Thunder and lightning impact
- Totem pops, firework blasts and twinkles, evoker fangs, zombie villagers being cured, armor stand hits
- Tools and armor breaking, item and experience pickups, sniffers digging
- Looping sounds: bees buzzing, minecarts rolling, the guardian beam. The server can only send one-shot sounds, so
  these restart each time their sound file would end, at the volume and pitch the client would use. When the source
  stops (a minecart hits a wall, a bee lands), playback cuts the sound off at the same moment

The rule: steady sounds every player nearby hears the same way are recorded. Random ambience that each client rolls for
itself is not (furnace and fire crackles, portal hum, lava pops, blaze crackle, cave and biome sounds), nor music or
personal sounds like elytra wind.

Limits: a recording keeps at most 100 sounds per tick and `maxVoiceMegabytes` of voice (64 MB is about 4 hours across all
speakers), and stops after `maxRecordingSeconds`. The disc item only holds the recording's id, so a long recording never makes the item bigger.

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
| `maxVoiceMegabytes` | 64 | Voice a recording keeps, across all speakers (about 4 hours of speech) |
| `recordVoice` | true | Record Simple Voice Chat voices |
| `notifyNearby` | true | Show "X is recording nearby" to other players in range |
| `maxPlaybackSoundsPerPlayerTick` | 150 | Most disc sounds one player gets per tick from all jukeboxes together, so a wall of jukeboxes can't flood anyone off the server |
| `maxVoicePlaybacksNearby` | 4 | Most discs with voices playing within 64 blocks of each other; more play without their voices |

Recordings are stored in `world/panda-recordable-discs/` (one small file per recording, shared by all its copies).
