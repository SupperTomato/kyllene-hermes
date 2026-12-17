package dev.hermeskotlin.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.hermeskotlin.core.phone.access.PeopleBook
import dev.hermeskotlin.core.phone.access.PersonDetail
import dev.hermeskotlin.core.phone.access.PhonePerson
import dev.hermeskotlin.ui.phoneaccess.PhoneHealthRecords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

@Composable
actual fun rememberPhoneAccessPlatform(onPicked: (List<PhonePerson>) -> Unit): PhoneAccessPlatform {
    val context = LocalContext.current
    val picked by rememberUpdatedState(onPicked)
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    val picker = rememberLauncherForActivityResult(PickPeople()) { uri ->
        if (uri != null) scope.launch {
            val people = withContext(Dispatchers.IO) { runCatching { PickedPeople(context).read(uri) }.getOrDefault(emptyList()) }
            if (people.isNotEmpty()) picked(people)
        }
    }
    val healthPrompt = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { version++ }
    val granted by produceState<Set<String>?>(null, version) {
        value = if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) emptySet() else
            runCatching { HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
    }
    return remember(granted) {
        object : PhoneAccessPlatform {
            override val pickPeople: (() -> Unit) = { picker.launch(PeopleBook.MAX_PEOPLE) }

            private fun needed(read: Set<String>, write: Set<String>) =
                PhoneHealthRecords.readPermissions(read) + PhoneHealthRecords.writePermissions(write)

            override fun healthMissing(read: Set<String>, write: Set<String>): Boolean {
                val have = granted ?: return false
                return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE && !have.containsAll(needed(read, write))
            }

            override fun requestHealth(read: Set<String>, write: Set<String>) {
                val have = granted.orEmpty()
                val missing = needed(read, write) - have
                if (missing.isNotEmpty()) healthPrompt.launch(missing)
            }
        }
    }
}

/**
 * Picks people to tell Hermes about, at most the number given. On Android 17 and later, the system contact picker:
 * several at once, sharing only the fields asked for, with no contacts permission. Earlier, the classic picker's one
 * contact, whose details need contacts access (without it, only the name is read).
 */
private class PickPeople : ActivityResultContract<Int, Uri?>() {
    override fun createIntent(context: Context, input: Int): Intent = if (Build.VERSION.SDK_INT >= ANDROID_17) {
        Intent(ACTION_PICK_CONTACTS)
            .putExtra(EXTRA_USE_SYSTEM_CONTACTS_PICKER, true)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .putExtra(EXTRA_SELECTION_LIMIT, input.coerceIn(1, SYSTEM_PICKER_MAX))
            .putExtra(EXTRA_MATCH_ALL_DATA_FIELDS, false)
            .putStringArrayListExtra(EXTRA_REQUESTED_DATA_FIELDS, PICKED_FIELDS)
    } else {
        Intent(Intent.ACTION_PICK, Contacts.CONTENT_URI)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data.takeIf { resultCode == Activity.RESULT_OK }

    companion object {
        // ContactsPickerSessionContract's and Intent's names, as Android 17 defines them; spelled out so older Android
        // never loads the class.
        const val ANDROID_17 = 37
        const val ACTION_PICK_CONTACTS = "android.provider.action.PICK_CONTACTS"
        const val EXTRA_USE_SYSTEM_CONTACTS_PICKER = "android.intent.extra.USE_SYSTEM_CONTACTS_PICKER"
        const val EXTRA_SELECTION_LIMIT = "android.provider.extra.PICK_CONTACTS_SELECTION_LIMIT"
        const val EXTRA_MATCH_ALL_DATA_FIELDS = "android.provider.extra.PICK_CONTACTS_MATCH_ALL_DATA_FIELDS"
        const val EXTRA_REQUESTED_DATA_FIELDS = "android.provider.extra.PICK_CONTACTS_REQUESTED_DATA_FIELDS"

        /** The most the system picker takes in one go: it closes at once when asked for more. */
        const val SYSTEM_PICKER_MAX = 100

        /** What Hermes is told about a person: asked of the system picker, which shares nothing else. */
        val PICKED_FIELDS = arrayListOf(
            Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, Event.CONTENT_ITEM_TYPE, Nickname.CONTENT_ITEM_TYPE,
            Organization.CONTENT_ITEM_TYPE, StructuredPostal.CONTENT_ITEM_TYPE,
        )
    }
}

/** Reads the people a picker returned: the system picker's session (one row per shared field), or one contact. */
private class PickedPeople(private val context: Context) {

    fun read(picked: Uri): List<PhonePerson> = if (isSession(picked)) readSession(picked) else listOfNotNull(readContact(picked))

    private fun readSession(session: Uri): List<PhonePerson> {
        val columns = arrayOf(Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3)
        val people = LinkedHashMap<String, Rows>()
        context.contentResolver.query(session, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val lookup = c.getString(0) ?: continue
                people.getOrPut(lookup) { Rows(lookup, c.getString(1)) }.add(c.row(2, 3, 4, 5))
            }
        }
        return people.values.mapNotNull(Rows::build)
    }

    /** The classic picker's contact: its name always, its details only with contacts access. */
    private fun readContact(contact: Uri): PhonePerson? {
        var lookup: String? = null
        var name: String? = null
        context.contentResolver.query(contact, arrayOf(Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) {
                lookup = it.getString(0)
                name = it.getString(1)
            }
        }
        val person = Rows(lookup ?: contact.lastPathSegment ?: return null, name)
        runCatching {
            val data = Uri.withAppendedPath(contact, Contacts.Entity.CONTENT_DIRECTORY)
            val columns = arrayOf(Contacts.Entity.MIMETYPE, Contacts.Entity.DATA1, Contacts.Entity.DATA2, Contacts.Entity.DATA3)
            context.contentResolver.query(data, columns, null, null, null)?.use { c -> while (c.moveToNext()) person.add(c.row(0, 1, 2, 3)) }
        }
        return person.build()
    }

    private fun Cursor.row(mime: Int, value: Int, type: Int, custom: Int) =
        Row(getString(mime), getString(value)?.trim().orEmpty(), if (isNull(type)) 0 else getInt(type), getString(custom))

    private class Row(val mime: String?, val value: String, val type: Int, val custom: String?)

    private inner class Rows(private val key: String, name: String?) {
        private val displayName = name?.trim()?.take(NAME_CHARS)?.takeIf { it.isNotEmpty() }
        private var nickname: String? = null
        private var organization: String? = null
        private var birthday: String? = null
        private var address: String? = null
        private val phones = mutableListOf<PersonDetail>()
        private val emails = mutableListOf<PersonDetail>()

        fun add(row: Row) {
            val value = row.value
            if (value.isEmpty()) return
            when (row.mime) {
                Phone.CONTENT_ITEM_TYPE -> if (DIALABLE.matches(value) && phones.size < MAX_VALUES && phones.none { it.value == value }) {
                    phones += PersonDetail(value, Phone.getTypeLabel(context.resources, row.type, row.custom)?.toString()?.take(LABEL_CHARS))
                }
                Email.CONTENT_ITEM_TYPE -> if ('@' in value && ' ' !in value && value.length <= EMAIL_CHARS && emails.size < MAX_VALUES &&
                    emails.none { it.value == value }
                ) {
                    emails += PersonDetail(value, Email.getTypeLabel(context.resources, row.type, row.custom)?.toString()?.take(LABEL_CHARS))
                }
                Nickname.CONTENT_ITEM_TYPE -> nickname = value.take(NICKNAME_CHARS)
                Organization.CONTENT_ITEM_TYPE -> organization = value.take(NAME_CHARS)
                Event.CONTENT_ITEM_TYPE -> if (row.type == Event.TYPE_BIRTHDAY) birthday = PeopleBook.birthdayOrNull(value)
                StructuredPostal.CONTENT_ITEM_TYPE -> if (address == null) address = value.replace(Regex("\\s*\\n\\s*"), ", ").take(ADDRESS_CHARS)
            }
        }

        fun build(): PhonePerson? {
            val name = displayName ?: return null
            // The same contact picked again keeps its entry: an id from its lookup key, never the key itself.
            val id = "p_" + MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(ID_BYTES).joinToString("") { "%02x".format(it) }
            return PhonePerson(id, name, nickname, null, organization?.takeIf { it != name }, phones, emails, birthday, address)
        }
    }

    private companion object {
        const val SESSION_AUTHORITY = "com.android.contacts.picker.sessions"
        const val NAME_CHARS = 120
        const val NICKNAME_CHARS = 60
        const val EMAIL_CHARS = 254
        const val LABEL_CHARS = 30
        const val ADDRESS_CHARS = 300
        const val MAX_VALUES = 10
        const val ID_BYTES = 8
        val DIALABLE = Regex("^[0-9+()*#.,;/ -]{1,40}$")

        /** The system picker's session; its authority can carry the user it's for (`0@…`). */
        fun isSession(picked: Uri) = picked.authority?.substringAfterLast('@') == SESSION_AUTHORITY
    }
}
