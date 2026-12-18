package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Which voice model a live call talks through: [GptLive], OpenAI's through the gateway (`voice.voice_chat_mode:
 * gpt-live`), as before; or [Qwen], Alibaba's Qwen-Audio realtime model on a server the user set up (its address and
 * key are in the device's encrypted store, `QwenLiveServers`). Either way requests go to Hermes in the open chat.
 */
enum class LiveCallEngine { GptLive, Qwen }

/** Round 4 call engines ([AppSettings.engines4]): this device's only, since the Qwen server's key is. */
@Serializable
data class Engines4Settings(
    /** GPT-Live until another engine is picked: nothing changes until then. */
    val liveEngine: LiveCallEngine = LiveCallEngine.GptLive,
)
