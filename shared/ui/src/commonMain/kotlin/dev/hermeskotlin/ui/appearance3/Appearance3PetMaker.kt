package dev.hermeskotlin.ui.appearance3

import dev.hermeskotlin.core.appearance3.Appearance3Generation
import dev.hermeskotlin.core.appearance3.Appearance3HatchProgress
import dev.hermeskotlin.core.appearance3.Appearance3HatchedPet
import dev.hermeskotlin.core.appearance3.Appearance3PetDrafts
import dev.hermeskotlin.core.appearance3.Appearance3PetStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The gateway's pet generation as the maker uses it, so tests can stand in for it. */
interface Appearance3PetGenerator {
    suspend fun status(): Appearance3PetStatus
    suspend fun drafts(prompt: String, reference: ByteArray?, provider: String?, onToken: (String) -> Unit, onDraft: (Int, ByteArray) -> Unit): Appearance3PetDrafts
    suspend fun hatch(token: String, index: Int, name: String, prompt: String, provider: String?, cancelToken: String, onProgress: (Appearance3HatchProgress) -> Unit): Appearance3HatchedPet
    suspend fun cancel(token: String)
    suspend fun remove(slug: String, profile: String?)
}

/** [Appearance3Generation] as a [Appearance3PetGenerator]. */
internal class Appearance3GatewayPets(private val generation: Appearance3Generation) : Appearance3PetGenerator {
    override suspend fun status() = generation.petStatus()
    override suspend fun drafts(prompt: String, reference: ByteArray?, provider: String?, onToken: (String) -> Unit, onDraft: (Int, ByteArray) -> Unit) =
        generation.generatePet(prompt, reference, provider, onToken = onToken, onDraft = onDraft)
    override suspend fun hatch(token: String, index: Int, name: String, prompt: String, provider: String?, cancelToken: String, onProgress: (Appearance3HatchProgress) -> Unit) =
        generation.hatch(token, index, name, prompt, provider, cancelToken, onProgress)
    override suspend fun cancel(token: String) = generation.cancel(token)
    override suspend fun remove(slug: String, profile: String?) = generation.remove(slug, profile)
}

/** Where making a pet stands (Desktop's generator: describe, four drafts, pick, hatch, name, adopt). */
sealed interface Appearance3PetStep {
    /** Asking the gateway whether it can draw pets at all. */
    data object Checking : Appearance3PetStep

    /** It can't: no image backend that takes a reference picture. */
    data object Unavailable : Appearance3PetStep

    /** Writing the description; nothing has been asked for yet. */
    data object Describe : Appearance3PetStep

    /** Four drafts on their way; [drafts] fill in as they land. */
    data class Drafting(val drafts: Map<Int, ByteArray>) : Appearance3PetStep

    /** The drafts are in: one to pick, then a name. */
    data class Picking(val token: String, val drafts: Map<Int, ByteArray>, val picked: Int?) : Appearance3PetStep

    /** Drawing the full pet from draft [index] of [token]'s [drafts]: [progress] rows so far. */
    data class Hatching(val token: String, val drafts: Map<Int, ByteArray>, val index: Int, val progress: Appearance3HatchProgress?) : Appearance3PetStep {
        val draft: ByteArray? get() = drafts[index]
    }

    /** Hatched and installed on the gateway, not adopted yet. */
    data class Hatched(val pet: Appearance3HatchedPet, val draft: ByteArray?) : Appearance3PetStep

    /** Adopted: it's the profile's pet now. */
    data class Adopted(val name: String) : Appearance3PetStep
}

data class Appearance3PetMakerState(
    val step: Appearance3PetStep = Appearance3PetStep.Checking,
    val status: Appearance3PetStatus? = null,
    /** The provider picked; null for the gateway's default. */
    val provider: String? = null,
    val prompt: String = "",
    val reference: ByteArray? = null,
    val error: String? = null,
)

/**
 * Making a new pet on the gateway, step by step. Every paid step — four drafts, then a hatch — starts only from the
 * user's tap ([generate], [hatch]) and runs once: nothing here retries or starts anything by itself. Stop cancels on the
 * gateway ([stop]); a hatch that isn't kept is taken off it ([discard]).
 */
class Appearance3PetMaker(
    private val generator: Appearance3PetGenerator,
    private val scope: CoroutineScope,
    /** Adopts a hatched pet for the chat's profile; its name. */
    private val adopt: suspend (slug: String) -> String,
    private val profile: String? = null,
) {
    private val _state = MutableStateFlow(Appearance3PetMakerState())
    val state: StateFlow<Appearance3PetMakerState> = _state.asStateFlow()

    private var job: Job? = null
    private var runToken: String? = null
    private var hatchToken: String? = null
    private var hatchCount = 0

    /** Asks whether the gateway can draw pets (free: nothing is drawn). */
    fun check() {
        job?.cancel()
        _state.update { it.copy(step = Appearance3PetStep.Checking, error = null) }
        job = scope.launch {
            try {
                val status = generator.status()
                _state.update { it.copy(status = status, step = if (status.available) Appearance3PetStep.Describe else Appearance3PetStep.Unavailable) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(step = Appearance3PetStep.Unavailable, error = e.message) }
            }
        }
    }

    fun setPrompt(prompt: String) = _state.update { it.copy(prompt = prompt) }
    fun setReference(picture: ByteArray?) = _state.update { it.copy(reference = picture) }
    fun setProvider(name: String?) = _state.update { it.copy(provider = name) }

    /** The user's tap on Generate: four drafts, once. */
    fun generate() {
        val now = _state.value
        if (now.step != Appearance3PetStep.Describe || (now.prompt.isBlank() && now.reference == null)) return
        _state.update { it.copy(step = Appearance3PetStep.Drafting(emptyMap()), error = null) }
        runToken = null
        job = scope.launch {
            try {
                val drafts = generator.drafts(
                    now.prompt, now.reference, now.provider,
                    onToken = { runToken = it },
                    onDraft = { index, image ->
                        _state.update { s -> (s.step as? Appearance3PetStep.Drafting)?.let { s.copy(step = it.copy(drafts = it.drafts + (index to image))) } ?: s }
                    },
                )
                runToken = drafts.token
                _state.update { it.copy(step = Appearance3PetStep.Picking(drafts.token, drafts.drafts, drafts.drafts.keys.minOrNull())) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(step = Appearance3PetStep.Describe, error = e.message) }
            }
        }
    }

    fun pick(index: Int) = _state.update { s -> (s.step as? Appearance3PetStep.Picking)?.let { s.copy(step = it.copy(picked = index)) } ?: s }

    /** The user's tap on Hatch: the full pet from the picked draft, named [name], once. */
    fun hatch(name: String) {
        val now = _state.value
        val picking = now.step as? Appearance3PetStep.Picking ?: return
        val index = picking.picked ?: return
        if (name.isBlank()) return
        val cancelToken = "hatch-" + picking.token + "-" + (++hatchCount)
        hatchToken = cancelToken
        _state.update { it.copy(step = Appearance3PetStep.Hatching(picking.token, picking.drafts, index, null), error = null) }
        job = scope.launch {
            try {
                val pet = generator.hatch(picking.token, index, name, now.prompt, now.provider, cancelToken) { progress ->
                    _state.update { s -> (s.step as? Appearance3PetStep.Hatching)?.let { s.copy(step = it.copy(progress = progress)) } ?: s }
                }
                hatchToken = null
                _state.update { it.copy(step = Appearance3PetStep.Hatched(pet, picking.drafts[index])) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                hatchToken = null
                _state.update { it.copy(step = picking, error = e.message) }
            }
        }
    }

    /** Stop: cancels the drafts or the hatch on the gateway and goes back a step. */
    fun stop() {
        val now = _state.value
        val token = when (now.step) {
            is Appearance3PetStep.Drafting -> runToken
            is Appearance3PetStep.Hatching -> hatchToken
            else -> null
        }
        job?.cancel()
        scope.launch { if (token != null) runCatching { generator.cancel(token) } }
        _state.update {
            when (val step = it.step) {
                is Appearance3PetStep.Drafting -> it.copy(step = Appearance3PetStep.Describe)
                is Appearance3PetStep.Hatching -> it.copy(step = Appearance3PetStep.Picking(step.token, step.drafts, step.index))
                else -> it
            }
        }
    }

    /** Adopts the hatched pet for the profile. */
    fun adoptHatched() {
        val hatched = _state.value.step as? Appearance3PetStep.Hatched ?: return
        job = scope.launch {
            try {
                val name = adopt(hatched.pet.slug)
                _state.update { it.copy(step = Appearance3PetStep.Adopted(name), error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    /** Takes the hatched pet off the gateway instead of keeping it, and starts over. */
    fun discard() {
        val hatched = _state.value.step as? Appearance3PetStep.Hatched ?: return
        job = scope.launch {
            runCatching { generator.remove(hatched.pet.slug, profile) }
            _state.update { it.copy(step = Appearance3PetStep.Describe) }
        }
    }

    /** Back to the description, keeping it (after a pet was adopted, or to try again). */
    fun restart() = _state.update { it.copy(step = Appearance3PetStep.Describe, error = null) }

    /** The sheet closed: whatever runs is stopped on the gateway too. */
    fun close() {
        val running = _state.value.step
        if (running is Appearance3PetStep.Drafting || running is Appearance3PetStep.Hatching) stop()
    }
}
