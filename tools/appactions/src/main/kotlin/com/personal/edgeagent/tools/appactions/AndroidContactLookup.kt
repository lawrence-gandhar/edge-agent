package com.personal.edgeagent.tools.appactions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.core.content.ContextCompat
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.ContactLookup
import com.personal.edgeagent.domain.tools.ContactNumber

private const val MAX_ROWS = 20
private const val NEEDS_CONTACTS = "Allow Contacts for Edge Agent in Permissions, then ask again"

/**
 * Reads the name and number of the contacts whose name contains the words asked for, and nothing else: one query per
 * request, a limit on the rows, no list kept. Needs the Contacts permission; without it the answer says so.
 */
class AndroidContactLookup(private val context: Context) : ContactLookup {
    override fun find(name: String): AppResult<List<ContactNumber>> {
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            !allowed -> failure(AppError.PermissionRequired(NEEDS_CONTACTS))
            words.isEmpty() -> failure(AppError.InvalidArgument("No contact name was given"))
            else -> AppResult.Success(query(words))
        }
    }

    private fun query(words: List<String>): List<ContactNumber> {
        val selection = words.joinToString(" AND ") { "${Phone.DISPLAY_NAME} LIKE ?" }
        val arguments = words.map { "%$it%" }.toTypedArray()
        val rows = mutableListOf<ContactNumber>()
        context.contentResolver.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            selection,
            arguments,
            "${Phone.DISPLAY_NAME} ASC",
        )?.use { cursor ->
            while (cursor.moveToNext() && rows.size < MAX_ROWS) {
                rows += ContactNumber(cursor.getString(0).orEmpty(), cursor.getString(1).orEmpty())
            }
        }
        return rows
    }
}
