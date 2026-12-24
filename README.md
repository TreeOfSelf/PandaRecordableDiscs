# Panda Recordable Discs

## Idea by THEBOMB73853

Record the sounds around you onto a music disc, then play it back in any jukebox. Note block songs, mobs, explosions,
doors, footsteps, and (with Simple Voice Chat) voices.

Fully server-side: players join with a vanilla client. Built on Polymer, works for Bedrock players through Geyser.

## How it works

1. Craft a **Blank Music Disc**: black dye + iron ingot + redstone (shapeless).
2. Hold it and use it to start recording. The action bar shows the time.
3. Use it again to stop. It is now a **Recorded Music Disc** with your name and the length on it, and a menu opens to
   pick which vanilla disc it looks like.
4. Put it in a jukebox to play it back, in the Jukebox/Note Blocks volume slider.

Recorded discs work with hoppers, droppers, redstone, comparators and jukebox playlists like any music disc. The comparator
output is the one of the disc it looks like.

The disc works like a microphone where you stand: every sound is recorded as loud as you would hear it from there, so
something far away is quiet on the disc. Playback comes out of the jukebox and carries 64 blocks, like any music disc.

Copy a disc like a written book: one recorded disc plus up to 8 blank discs in a crafting grid makes one copy per craft (shift-click to use them all). The original stays. Discs stack to 1 like vanilla discs.
Rename discs in an anvil.

A recording follows the player who started it and stops when the disc leaves their inventory, when they log off, or
after the maximum length.

## What gets recorded

Everything a player standing there would hear from the server: block sounds (note blocks, doors, breaking and placing),
entity sounds (mobs, players, footsteps of other players), explosions, raid horns, sound-only world events, and the wither spawn,
dragon death and end portal sounds that every player hears.

Jukeboxes are recorded too:

- Recorded discs, with their voices. Play one while recording to layer new sounds on top of it.
- Vanilla discs, when the song starts during the recording. A client can only play a song from its beginning, so a song
  that is already playing is not picked up. Its loudness is set when it starts, and it ends on the disc when it is taken
  out of the jukebox or you walk out of its range. A song recorded from more than 16 blocks away plays back over 16 blocks
  instead of 64.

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
itself is not (furnace and fire crackles, portal hum, lava pops, blaze crackle, cave and biome sounds), nor background
music or personal sounds like elytra wind.

Limits: a recording keeps at most 100 sounds per tick and `maxVoiceMegabytes` of voice (64 MB is about 2 hours of
speech), and stops after `maxRecordingSeconds`. The disc item only holds the recording's id, so a long recording never makes the item bigger.

## Simple Voice Chat (optional)

With [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) on the server, voices of players near the
recorder are recorded too, quieter the further away they are, and mixed into one track. They play back from the jukebox for
everyone who has the voice chat mod. Players without it
just hear the game sounds. Players in a voice chat group are never recorded. Playback has its own "Recorded Discs"
volume slider in the voice chat settings.

While a recording runs, other players in voice range see "X is recording nearby" on their action bar.

## Config

`config/PandaRecordableDiscs.json`

| Option | Default | |
|---|---|---|
| `maxRecordingSeconds` | 600 | A recording stops by itself after this long |
| `maxVoiceMegabytes` | 64 | Voice a recording keeps, across all speakers (about 2 hours of speech) |
| `recordVoice` | true | Record Simple Voice Chat voices |
| `notifyNearby` | true | Show "X is recording nearby" to other players in voice range |
| `maxPlaybackSoundsPerPlayerTick` | 150 | Most disc sounds one player gets per tick from all jukeboxes together, so a wall of jukeboxes can't flood anyone off the server |
| `maxVoicePlaybacksNearby` | 4 | Most discs with voices playing within 64 blocks of each other; more play without their voices |

Recordings are stored in `world/panda-recordable-discs/` (one small file per recording, shared by all its copies).
