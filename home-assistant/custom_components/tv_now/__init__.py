"""A media player that is told what it is playing.

An Android TV says nothing about the programme over the Android TV Remote protocol: the remote's
driver reports the app in the foreground as the title, a duration of zero and the app's launcher
icon as the artwork. What does know is the television itself - every video app publishes an Android
media session with the title, the length and the position, which is what the set's own playback
controls read.

The launcher on the television (couch-tv, WatchLog.kt) follows those sessions already. This gives
it somewhere to put what it finds: a media player with no device behind it, whose metadata arrives
by `tv_now.set`. Home Assistant then has a player that knows the programme, and anything reading
Home Assistant - the Remote 3 among them - can show it.
"""

DOMAIN = "tv_now"
