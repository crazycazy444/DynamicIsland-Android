package com.example.dynamicisland

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract

/**
 * Looks up a caller's name and photo on this phone, only when the person has allowed the Contacts permission
 * and turned the option on. Nothing is stored or sent anywhere. If the call notification already shows a name,
 * this is not used.
 */
object Contacts {
    class Hit(val name: String, val photo: Bitmap?)

    private var lastNumber = ""
    private var lastHit: Hit? = null

    fun granted(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** True when the text looks like a phone number rather than a name. */
    fun looksLikeNumber(s: String): Boolean {
        val digits = s.count { it.isDigit() }
        return digits >= 5 && s.all { it.isDigit() || it in "+-() ." }
    }

    fun lookup(ctx: Context, raw: String): Hit? {
        if (!looksLikeNumber(raw) || !granted(ctx)) return null
        if (raw == lastNumber) return lastHit
        var result: Hit? = null
        try {
            val number = raw.filter { it.isDigit() || it == '+' }
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            val cols = arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI)
            val c = ctx.contentResolver.query(uri, cols, null, null, null)
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        val name = c.getString(0)
                        val photoUri = c.getString(1)
                        if (!name.isNullOrBlank()) {
                            var bmp: Bitmap? = null
                            if (photoUri != null) {
                                val ins = ctx.contentResolver.openInputStream(Uri.parse(photoUri))
                                if (ins != null) {
                                    try {
                                        bmp = BitmapFactory.decodeStream(ins)
                                    } finally {
                                        ins.close()
                                    }
                                }
                            }
                            result = Hit(name, bmp)
                        }
                    }
                } finally {
                    c.close()
                }
            }
        } catch (e: Exception) {
            result = null
        }
        lastNumber = raw
        lastHit = result
        return result
    }

    fun forget() {
        lastNumber = ""
        lastHit = null
    }
}
