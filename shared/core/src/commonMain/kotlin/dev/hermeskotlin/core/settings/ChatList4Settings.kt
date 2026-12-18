package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * The chat list and the bots across gateways (chatlist4, round 4): one value at the end of [AppSettings]
 * (`chatList4`). Another signed-in gateway is read only while the chat list or the Bots roster is on screen, never in
 * the background; with one gateway signed in, nothing here changes anything.
 */
@Serializable
data class ChatList4Settings(
    /** The other signed-in gateways' chats are listed with this one's, each row naming its gateway and profile. */
    val otherGatewaysChats: Boolean = true,
    /** The Bots roster lists the other signed-in gateways' bots under their gateway's name. */
    val otherGatewaysBots: Boolean = true,
)
