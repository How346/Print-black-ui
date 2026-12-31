package com.vani.offlineassistant.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

class ContactsRepository(private val context: Context) {

    @Volatile
    private var cachedContacts: List<ContactEntry> = emptyList()

    fun loadContacts(forceRefresh: Boolean = false): List<ContactEntry> {
        if (!forceRefresh && cachedContacts.isNotEmpty()) return cachedContacts

        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return emptyList()

        val result = LinkedHashMap<String, ContactEntry>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone._ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)

            while (cursor.moveToNext()) {
                val id = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx)?.trim().orEmpty()
                val rawPhone = cursor.getString(numIdx)?.trim().orEmpty()
                if (name.isEmpty() || rawPhone.isEmpty()) continue

                val normalized = normalizeIndianPhone(rawPhone)
                val dedupKey = "${name.lowercase()}|$normalized"
                if (!result.containsKey(dedupKey)) {
                    result[dedupKey] = ContactEntry(
                        id = id,
                        name = name,
                        phone = rawPhone,
                        normalizedPhone = normalized
                    )
                }
            }
        }

        cachedContacts = result.values.toList()
        return cachedContacts
    }

    companion object {
        fun normalizeIndianPhone(raw: String): String {
            val digits = raw.filter { it.isDigit() }
            return when {
                digits.length == 10 -> "91$digits"
                digits.length == 11 && digits.startsWith("0") -> "91${digits.substring(1)}"
                digits.startsWith("91") && digits.length == 12 -> digits
                else -> digits
            }
        }
    }
}
