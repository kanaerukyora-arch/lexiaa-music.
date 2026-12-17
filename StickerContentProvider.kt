package com.lexiaa.music

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/** WhatsApp's documented third-party sticker ContentProvider bridge. */
class StickerContentProvider : ContentProvider() {
    companion object {
        private const val AUTHORITY = "com.lexiaa.music.stickerprovider"
        private const val META = "metadata"
        private const val STICKERS = "stickers"
        private const val ASSET = "stickers_asset"

        private const val PACK_ID = "sticker_pack_identifier"
        private const val PACK_NAME = "sticker_pack_name"
        private const val PACK_PUBLISHER = "sticker_pack_publisher"
        private const val PACK_ICON = "sticker_pack_icon"
        private const val ANDROID_LINK = "android_play_store_link"
        private const val IOS_LINK = "ios_app_download_link"
        private const val EMAIL = "sticker_pack_publisher_email"
        private const val WEBSITE = "sticker_pack_publisher_website"
        private const val PRIVACY = "sticker_pack_privacy_policy_website"
        private const val LICENSE = "sticker_pack_license_agreement_website"
        private const val IMAGE_VERSION = "image_data_version"
        private const val AVOID_CACHE = "whatsapp_will_not_cache_stickers"
        private const val ANIMATED = "animated_sticker_pack"
        private const val FILE_NAME = "sticker_file_name"
        private const val EMOJI = "sticker_emoji"
        private const val ACCESSIBILITY = "sticker_accessibility_text"
    }

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val ctx = context ?: throw IllegalStateException("Provider context unavailable")
        val parts = uri.pathSegments
        return when {
            parts.size == 1 && parts[0] == META -> metadataCursor(ctx, WhatsAppStickerStore.all(ctx))
            parts.size == 2 && parts[0] == META -> metadataCursor(ctx, listOfNotNull(WhatsAppStickerStore.get(ctx, parts[1])))
            parts.size == 2 && parts[0] == STICKERS -> stickersCursor(ctx, parts[1])
            else -> throw IllegalArgumentException("Unknown sticker provider URI: $uri")
        }.also { it.setNotificationUri(ctx.contentResolver, uri) }
    }

    private fun metadataCursor(ctx: Context, packs: List<org.json.JSONObject>): Cursor {
        val cursor = MatrixCursor(arrayOf(PACK_ID, PACK_NAME, PACK_PUBLISHER, PACK_ICON, ANDROID_LINK, IOS_LINK, EMAIL, WEBSITE, PRIVACY, LICENSE, IMAGE_VERSION, AVOID_CACHE, ANIMATED))
        packs.forEach { p ->
            cursor.addRow(arrayOf(p.optString("id"), p.optString("name"), p.optString("publisher"), p.optString("tray"), "", "", "", "", "", "", "1", 0, 0))
        }
        return cursor
    }

    private fun stickersCursor(ctx: Context, id: String): Cursor {
        val cursor = MatrixCursor(arrayOf(FILE_NAME, EMOJI, ACCESSIBILITY))
        val pack = WhatsAppStickerStore.get(ctx, id) ?: return cursor
        val stickers = pack.optJSONArray("stickers") ?: return cursor
        for (i in 0 until stickers.length()) {
            val sticker = stickers.optJSONObject(i) ?: continue
            cursor.addRow(arrayOf(sticker.optString("file"), sticker.optString("emoji", "😀"), sticker.optString("accessibility", "Sticker")))
        }
        return cursor
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val parts = uri.pathSegments
        if (parts.size != 3 || parts[0] != ASSET) throw FileNotFoundException("Unknown sticker asset URI")
        val packId = parts[1]
        val fileName = parts[2]
        val pack = WhatsAppStickerStore.get(ctx, packId) ?: throw FileNotFoundException("Sticker pack not found")
        val allowed = fileName == pack.optString("tray") || run {
            val arr = pack.optJSONArray("stickers") ?: return@run false
            (0 until arr.length()).any { arr.optJSONObject(it)?.optString("file") == fileName }
        }
        if (!allowed || fileName.contains("/") || fileName.contains("..")) throw FileNotFoundException("Sticker file is not registered")
        val file = File(File(ctx.filesDir, "whatsapp_stickers/$packId"), fileName)
        if (!file.isFile) throw FileNotFoundException("Sticker file missing")
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, file.length())
    }

    override fun getType(uri: Uri): String {
        val parts = uri.pathSegments
        return when {
            parts.size == 1 && parts[0] == META -> "vnd.android.cursor.dir/vnd.$AUTHORITY.$META"
            parts.size == 2 && parts[0] == META -> "vnd.android.cursor.item/vnd.$AUTHORITY.$META"
            parts.size == 2 && parts[0] == STICKERS -> "vnd.android.cursor.dir/vnd.$AUTHORITY.$STICKERS"
            parts.size == 3 && parts[0] == ASSET && parts[2].endsWith(".webp", true) -> "image/webp"
            parts.size == 3 && parts[0] == ASSET && parts[2].endsWith(".png", true) -> "image/png"
            else -> "application/octet-stream"
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Not supported")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Not supported")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Not supported")
}
