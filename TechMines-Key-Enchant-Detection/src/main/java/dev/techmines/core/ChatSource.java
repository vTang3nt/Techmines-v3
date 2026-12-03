package dev.techmines.core;

/** Where a chat message came from, as reported by the game's packet type. */
public enum ChatSource {
    /** Server/system message (plugin-formatted chat usually arrives here too). */
    SYSTEM,
    /** Signed vanilla player chat. Never trusted for any detection. */
    PLAYER,
    /** Action bar text. Never used for detection. */
    OVERLAY
}
