package dev.hermeskotlin.core.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The picture the user chose to stand for the app's mark (a 256 px square PNG), or none to draw the summit. */
class AppMarkPicture(val image: ByteArray?)

/**
 * Holds the [AppMarkPicture], kept on the device like the chat background: null until the stored copy is read. An
 * image is too big for the key/value store, so it gets a file of its own. Changes show at once and are saved behind.
 */
class AppMarkStore(private val file: BlobFile, private val scope: CoroutineScope) {

    private val _picture = MutableStateFlow<AppMarkPicture?>(null)
    val picture: StateFlow<AppMarkPicture?> = _picture.asStateFlow()

    private val writes = Mutex()

    init {
        scope.launch {
            val stored = runCatching { file.read() }.getOrNull()
            // A change made before the read finished wins over the stored copy.
            _picture.compareAndSet(null, AppMarkPicture(stored))
        }
    }

    fun set(image: ByteArray) = change(AppMarkPicture(image))

    fun clear() = change(AppMarkPicture(null))

    private fun change(next: AppMarkPicture) {
        _picture.value = next
        scope.launch {
            writes.withLock {
                // Only the newest picture matters if several writes queue up.
                if (_picture.value !== next) return@withLock
                runCatching { next.image?.let { file.write(it) } ?: file.delete() }
            }
        }
    }
}
