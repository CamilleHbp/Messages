package com.anindra.messages.data

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.PermissionChecker

internal object SenderContacts {
    fun isAbsent(context: Context, address: String): Boolean {
        if (address.isBlank() || PermissionChecker.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PermissionChecker.PERMISSION_GRANTED) return false
        val base = if ('@' in address) ContactsContract.CommonDataKinds.Email.ENTERPRISE_CONTENT_LOOKUP_URI
            else ContactsContract.PhoneLookup.ENTERPRISE_CONTENT_FILTER_URI
        return try {
            context.contentResolver.query(Uri.withAppendedPath(base, Uri.encode(address)),
                arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { !it.moveToFirst() } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
