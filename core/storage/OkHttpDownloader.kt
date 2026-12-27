package com.amresalehin.emregallery.core.storage

import android.content.Context
import android.os.Environment
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttp client and storage directory helpers for Coil and File Explorer.
 */
object OkHttpDownloader {

    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val requestBuilder = original.newBuilder()
                if (original.header("User-Agent").isNullOrBlank()) {
                    requestBuilder.header("User-Agent", DEFAULT_USER_AGENT)
                }
                chain.proceed(requestBuilder.build())
            }
            .build()
    }

    fun getTargetStorageDir(context: Context, subfolder: String? = null): File {
        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val emreDir = File(publicDownloads, "Emre")
        if (!emreDir.exists()) {
            emreDir.mkdirs()
        }
        val baseDir = if (emreDir.exists() && emreDir.canWrite()) {
            emreDir
        } else {
            val appExternal = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            val fallbackFolder = File(appExternal ?: context.filesDir, "Emre")
            if (!fallbackFolder.exists()) fallbackFolder.mkdirs()
            fallbackFolder
        }
        val cleanSub = subfolder?.trim()?.takeIf { it.isNotEmpty() && it != "." && it != ".." }
        return if (cleanSub != null) {
            val subDir = File(baseDir, cleanSub)
            val baseCanonical = runCatching { baseDir.canonicalPath }.getOrNull()
            val subCanonical = runCatching { subDir.canonicalPath }.getOrNull()
            val withinBase = baseCanonical != null && subCanonical != null &&
                subCanonical.startsWith(baseCanonical + File.separator)
            if (!withinBase) {
                baseDir
            } else {
                if (!subDir.exists()) subDir.mkdirs()
                if (subDir.exists() && subDir.canWrite()) subDir else baseDir
            }
        } else {
            baseDir
        }
    }
}
