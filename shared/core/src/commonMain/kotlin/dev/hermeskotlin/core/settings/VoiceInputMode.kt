package dev.hermeskotlin.core.settings

/**
 * How the chained voice chat (listen, send, read aloud) takes what you say.
 *
 * - [Automatic]: hands-free. It listens on its own and sends once you pause; talking over the reply cuts in.
 * - [PushToTalk]: it listens only from a press of its button (or the earphones') to the press that sends, however long
 *   the pauses, so road or wind noise neither sends anything nor cuts in. A press while Hermes talks or works holds the
 *   voice and what's said cuts in.
 * - [Talk]: one request at a time, recorded from the press until Send; its reply is read, and the chat then waits at
 *   Ready, its microphone shut and its audio let go, for the next press. Nothing listens over the reply.
 *
 * A live call (GPT-Live) is full duplex and ignores it, as does a call that rings, which has no button to press.
 */
enum class VoiceInputMode { Automatic, PushToTalk, Talk }
