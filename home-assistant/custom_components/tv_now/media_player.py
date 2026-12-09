"""The pushed media player itself. See __init__.py for why it exists."""

from __future__ import annotations

import voluptuous as vol

from homeassistant.components.media_player import (
    MediaPlayerDeviceClass,
    MediaPlayerEntity,
    MediaPlayerEntityFeature,
    MediaPlayerState,
)
from homeassistant.const import CONF_NAME, CONF_UNIQUE_ID
from homeassistant.core import HomeAssistant
from homeassistant.helpers import config_validation as cv, entity_platform
from homeassistant.helpers.typing import ConfigType, DiscoveryInfoType
from homeassistant.util import dt as dt_util

SERVICE_SET = "set"

# Only the states a programme can be in. "off" and "idle" both mean nothing is playing; the
# difference is kept because a reader may want to tell a set that is off from one sitting on a menu.
STATES = {
    "playing": MediaPlayerState.PLAYING,
    "paused": MediaPlayerState.PAUSED,
    "buffering": MediaPlayerState.BUFFERING,
    "idle": MediaPlayerState.IDLE,
    "off": MediaPlayerState.OFF,
}

# The generic platform schema from the helpers, not the media_player component's own: that one is
# on its way out for integrations that live outside Home Assistant.
PLATFORM_SCHEMA = cv.PLATFORM_SCHEMA.extend(
    {
        vol.Required(CONF_NAME): cv.string,
        vol.Optional(CONF_UNIQUE_ID): cv.string,
    }
)

# Every field is optional and every one may be cleared by sending null, so a caller can send only
# what changed - a position every few seconds, a title when the programme does.
SET_SCHEMA = {
    vol.Optional("state"): vol.In(list(STATES)),
    vol.Optional("title"): vol.Any(None, cv.string),
    vol.Optional("artist"): vol.Any(None, cv.string),
    vol.Optional("album"): vol.Any(None, cv.string),
    vol.Optional("app"): vol.Any(None, cv.string),
    vol.Optional("image"): vol.Any(None, cv.string),
    vol.Optional("duration"): vol.Any(None, vol.Coerce(int)),
    vol.Optional("position"): vol.Any(None, vol.Coerce(int)),
}


async def async_setup_platform(
    hass: HomeAssistant,
    config: ConfigType,
    async_add_entities,
    discovery_info: DiscoveryInfoType | None = None,
) -> None:
    """Set up one pushed player, and the service that tells it what is playing."""
    async_add_entities([PushedPlayer(config[CONF_NAME], config.get(CONF_UNIQUE_ID))])

    entity_platform.async_get_current_platform().async_register_entity_service(
        SERVICE_SET, SET_SCHEMA, "async_set_now_playing"
    )


class PushedPlayer(MediaPlayerEntity):
    """What a television is playing, as something on the television reported it."""

    _attr_should_poll = False
    _attr_device_class = MediaPlayerDeviceClass.TV
    # Nothing to command: the remote that can command this set already has an entity for it, and
    # this player only answers what is playing. A command sent here would have nowhere to go.
    _attr_supported_features = MediaPlayerEntityFeature(0)

    def __init__(self, name: str, unique_id: str | None) -> None:
        self._attr_name = name
        self._attr_unique_id = unique_id
        self._attr_state = MediaPlayerState.OFF
        self._attr_app_name = None
        self._attr_media_title = None
        self._attr_media_artist = None
        self._attr_media_album_name = None
        self._attr_media_image_url = None
        self._attr_media_duration = None
        self._attr_media_position = None
        self._attr_media_position_updated_at = None

    @property
    def media_image_remotely_accessible(self) -> bool:
        """The picture is served by whatever reported it, not proxied through here."""
        return True

    async def async_set_now_playing(self, **fields) -> None:
        """Take what the television said. Absent fields are left as they were."""
        if "state" in fields:
            self._attr_state = STATES[fields["state"]]

        for field, attribute in (
            ("title", "_attr_media_title"),
            ("artist", "_attr_media_artist"),
            ("album", "_attr_media_album_name"),
            ("app", "_attr_app_name"),
            ("image", "_attr_media_image_url"),
            ("duration", "_attr_media_duration"),
        ):
            if field in fields:
                setattr(self, attribute, fields[field] or None)

        # A position is only worth anything with the moment it was read: Home Assistant carries it
        # forward from there while the programme plays, so one reading a minute draws a bar that
        # moves every second.
        if "position" in fields:
            self._attr_media_position = fields["position"]
            self._attr_media_position_updated_at = (
                dt_util.utcnow() if fields["position"] is not None else None
            )

        self.async_write_ha_state()
