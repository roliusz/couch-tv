# The Home Assistant side

What the TV home needs in Home Assistant, and the keys it reads from `ha.json`. `ha.json` and
`ha-token.txt` are yours and git ignores them; `tv-home/tools/apply.sh` merges the token into the
JSON and sends it to the TV, so every key below goes in `ha.json`.

## ha.json

| Key | What it is |
| --- | --- |
| `url`, `token` | the Home Assistant address, and the long-lived token from `ha-token.txt` |
| `room` | the room card: its `lights`, `climate`, `covers` and `scenes` |
| `scenes`, `players`, `media` | the sidebar's scenes, the Now Playing speakers, the speakers per room |
| `doorbell` | the `helper` flag, the `camera` and the name on the card |
| `rain`, `snow` | the weather entity and the flags behind the window effects |
| `vpn` | an `input_boolean` the launcher turns on while a VPN tunnel is up on the TV, so a remote can show it |
| `now` | a `media_player` the launcher tells what is playing (below) |

## `now`: what the TV is playing

The TV knows what it is playing and the Remote 3 cannot ask it: the Android TV Remote protocol
carries no media metadata, so the remote's own entity for the set reports the app in the foreground
as the title and the app's icon as the artwork. Android's media sessions have the real thing, and
the launcher is already listening to them for Keep watching (`WatchLog.kt`); `NowShare.kt` sends the
one that matters on to Home Assistant.

It needs somewhere to send it, because no built-in integration owns a media player that can simply
be told things - `universal` reads a title only from a real child player. `custom_components/tv_now`
here is that player: copy it into your Home Assistant `custom_components/`, add

```yaml
media_player:
  - platform: tv_now
    name: Living Room TV Media
    unique_id: tv_now_living_room
```

to `configuration.yaml`, restart, and put the entity id in `ha.json` as `now`. The launcher then
calls `tv_now.set` with the title, the line under it, the length, the position, the app and the
poster whenever a session changes, and `state: idle` with the fields cleared when nothing is playing
- so whoever reads it falls back to the app's own name rather than showing the last programme for
ever.

Nothing commands this player; it only answers what is playing.

### The poster

A media session carries its artwork as a bitmap in the TV's memory, not as an address, so there has
to be somewhere to fetch it from. An app that does name its artwork by address (`METADATA_KEY_ART_URI`
and friends) is taken at its word; for the rest, `ArtServe.kt` holds that one bitmap as a JPEG and
serves it on **port 8099** of the TV, at an address that carries the programme's name hashed, so a
new programme is a new address and nothing shows the last one's poster. It is read only, one picture,
on the home network: anything but a GET of the current picture is a 404, and nothing there reads a
file. The server starts with the first poster there is to serve and stops with the launcher.

Home Assistant and the remote both fetch it from the TV directly, so they have to be able to reach
it - which they do on one home network, and would not across a VLAN. Where the TV has no address, or
the app no artwork, the picture field is left empty and the remote falls back to the app's icon as
before.
