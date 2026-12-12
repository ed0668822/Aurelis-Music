// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.settings

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

/**
 * Profile stored on this device. Listen Together can share the selected name and
 * a small copy of the photo when the user creates or joins a room.
 *
 * Also caches the signed-in account's display name, email, and local avatar file
 * so the Account & Integrations screen remains populated with an offline status
 * badge when the device has no internet connection.
 */
object LocalProfile {
    private const val PREFS = "aurelis_local_profile"
    private const val NAME = "display_name"
    private const val PHOTO = "photo_uri"
    private const val CACHED_ACCOUNT_NAME = "cached_account_name"
    private const val CACHED_ACCOUNT_EMAIL = "cached_account_email"
    private const val CACHED_ACCOUNT_PHOTO = "cached_account_photo_file"
    private const val CACHED_ACCOUNT_PHOTO_URL = "cached_account_photo_url"
    private const val MAX_PHOTO_BYTES = 8L * 1024 * 1024
    private lateinit var application: Context

    val displayName = MutableStateFlow("")
    val photoUri = MutableStateFlow<String?>(null)

    val cachedAccountName = MutableStateFlow("")
    val cachedAccountEmail = MutableStateFlow("")
    val cachedAccountPhotoUri = MutableStateFlow<String?>(null)

    fun init(context: Context) {
        application = context.applicationContext
        reload()
    }

    fun reload() {
        if (!::application.isInitialized) return
        val preferences = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        displayName.value = preferences.getString(NAME, "").orEmpty()
        cachedAccountName.value = preferences.getString(CACHED_ACCOUNT_NAME, "").orEmpty()
        cachedAccountEmail.value = preferences.getString(CACHED_ACCOUNT_EMAIL, "").orEmpty()
        // Older builds saved an absolute file:// URI; newer builds persist only
        // the basename so Android's device-to-device restore can relocate the
        // private app directory without losing the photo.
        val dir = File(application.filesDir, "aurelis_profile").canonicalFile
        val saved = preferences.getString(PHOTO, null)
        val resolved = saved?.let { value ->
            val candidate = if (value.startsWith("file:")) {
                Uri.parse(value).path?.let(::File)
            } else {
                File(dir, value)
            }
            candidate?.takeIf { image ->
                image.canonicalFile.parentFile == dir && image.isFile
            }
        }
        photoUri.value = resolved?.let { Uri.fromFile(it).toString() }
        if (resolved != null && saved != resolved.name) {
            preferences.edit().putString(PHOTO, resolved.name).apply()
        }

        val cachedPhotoName = preferences.getString(CACHED_ACCOUNT_PHOTO, null)
        val resolvedCached = cachedPhotoName?.let { File(dir, it) }
            ?.takeIf { it.canonicalFile.parentFile == dir && it.isFile }
        cachedAccountPhotoUri.value = resolvedCached?.let { Uri.fromFile(it).toString() }
    }

    fun setName(value: String) {
        if (!::application.isInitialized) return
        val safe = value.trim().take(40)
        displayName.value = safe
        application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(NAME, safe).apply()
    }

    /**
     * Persists the active online account's name, email, and a local copy of its avatar
     * so offline sessions still display the authenticated profile.
     */
    suspend fun cacheSignedInAccount(
        context: Context,
        name: String?,
        email: String?,
        remotePhotoUrl: String?,
    ) {
        if (!::application.isInitialized) init(context)
        val prefs = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val safeName = name?.trim()?.take(80).orEmpty()
        val safeEmail = email?.trim()?.take(120).orEmpty()
        if (safeName.isNotEmpty()) {
            cachedAccountName.value = safeName
            prefs.edit().putString(CACHED_ACCOUNT_NAME, safeName).apply()
        }
        if (safeEmail.isNotEmpty()) {
            cachedAccountEmail.value = safeEmail
            prefs.edit().putString(CACHED_ACCOUNT_EMAIL, safeEmail).apply()
        }
        if (remotePhotoUrl.isNullOrBlank()) return
        val lastUrl = prefs.getString(CACHED_ACCOUNT_PHOTO_URL, null)
        val dir = File(application.filesDir, "aurelis_profile").apply { mkdirs() }
        val target = File(dir, "cached_account_avatar.img")
        if (lastUrl == remotePhotoUrl && target.isFile) {
            cachedAccountPhotoUri.value = Uri.fromFile(target).toString()
            return
        }
        withContext(Dispatchers.IO) {
            val tmp = File(dir, "cached_account_avatar.tmp")
            val downloaded = runCatching {
                val conn = URL(remotePhotoUrl).openConnection().apply {
                    connectTimeout = 5_000
                    readTimeout = 5_000
                }
                conn.getInputStream().use { input ->
                    tmp.outputStream().buffered().use { output ->
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            require(total <= MAX_PHOTO_BYTES) { "Avatar too large" }
                            output.write(buf, 0, n)
                        }
                    }
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tmp.absolutePath, bounds)
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid avatar image" }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    require(tmp.renameTo(target)) { "Could not save cached avatar" }
                }
            }
            if (downloaded.isSuccess) {
                prefs.edit()
                    .putString(CACHED_ACCOUNT_PHOTO, target.name)
                    .putString(CACHED_ACCOUNT_PHOTO_URL, remotePhotoUrl)
                    .apply()
                cachedAccountPhotoUri.value = Uri.fromFile(target).toString()
            } else {
                tmp.delete()
            }
        }
    }

    /** Clears the offline-cached signed-in account metadata when the user explicitly signs out. */
    fun clearCachedAccount() {
        if (!::application.isInitialized) return
        val prefs = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(CACHED_ACCOUNT_NAME)
            .remove(CACHED_ACCOUNT_EMAIL)
            .remove(CACHED_ACCOUNT_PHOTO)
            .remove(CACHED_ACCOUNT_PHOTO_URL)
            .apply()
        cachedAccountName.value = ""
        cachedAccountEmail.value = ""
        cachedAccountPhotoUri.value = null
        val dir = File(application.filesDir, "aurelis_profile")
        File(dir, "cached_account_avatar.img").takeIf { it.isFile }?.delete()
    }

    /** Copies a photo selected with the system picker into private app storage. */
    fun setPhoto(context: Context, source: Uri): Boolean {
        if (!::application.isInitialized) init(context)
        val dir = File(application.filesDir, "aurelis_profile").apply { mkdirs() }
        val file = File.createTempFile("avatar_", ".img", dir)
        val saved = runCatching {
            val input = context.contentResolver.openInputStream(source)
                ?: error("The selected photo is not readable")
            input.use { from ->
                file.outputStream().buffered().use { to ->
                    val chunk = ByteArray(8192)
                    var copied = 0L
                    while (true) {
                        val n = from.read(chunk)
                        if (n < 0) break
                        copied += n
                        require(copied <= MAX_PHOTO_BYTES) { "Image is too large" }
                        to.write(chunk, 0, n)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid image" }
            val previous = photoUri.value
            val newUri = Uri.fromFile(file).toString()
            application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(PHOTO, file.name).apply()
            photoUri.value = newUri
            previous?.let { old ->
                Uri.parse(old).path?.let { oldPath ->
                    File(oldPath).takeIf { it.parentFile == dir }?.delete()
                }
            }
        }
        if (saved.isFailure) file.delete()
        return saved.isSuccess
    }

    /** Returns only the non-sensitive local display name for portable JSON backups. */
    fun exportDisplayName(): String = displayName.value

    /** Updates the existing profile during import without touching its image. */
    fun importDisplayName(context: Context, name: String) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        check(editor.putString(NAME, name.trim().take(40)).commit()) { "Could not save profile" }
    }

    fun clearPhoto() {
        if (!::application.isInitialized) return
        val previous = photoUri.value
        application.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(PHOTO).apply()
        photoUri.value = null
        previous?.let { old ->
            Uri.parse(old).path?.let { path ->
                val f = File(path)
                if (f.parentFile == File(application.filesDir, "aurelis_profile")) f.delete()
            }
        }
    }
}
