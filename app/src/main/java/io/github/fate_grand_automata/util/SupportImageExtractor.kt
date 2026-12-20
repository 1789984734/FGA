package io.github.fate_grand_automata.util

import android.content.Context
import android.content.res.AssetManager
import io.github.fate_grand_automata.SupportImageKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

class SupportImageExtractor(val context: Context, val storageProvider: StorageProvider) {
    private val SupportImageKind.assetFolder
        get() = "Support/" + when (this) {
            SupportImageKind.Servant -> "servant"
            SupportImageKind.CE -> "ce"
            SupportImageKind.Friend -> "friend"
        }

    private fun extract(kind: SupportImageKind, writer: SupportImageWriter) {
        val assetFolder = kind.assetFolder
        val assets = context.assets

        val assetFileNames = assets.list(assetFolder) ?: run {
            Timber.w("Asset folder $assetFolder not found")
            return
        }

        for (assetFileName in assetFileNames) {
            val assetPath = "$assetFolder/$assetFileName"
            val subFiles = assets.list(assetPath) ?: emptyArray()

            // This is a folder
            if (subFiles.isNotEmpty()) {
                for (subFileName in subFiles) {
                    val subAssetPath = "$assetPath/$subFileName"
                    val subOutName = "$assetFileName/$subFileName"

                    copyAssetToFile(
                        assets,
                        subAssetPath,
                        writer,
                        kind,
                        subOutName,
                    )
                }
            } else {
                copyAssetToFile(
                    assets,
                    assetPath,
                    writer,
                    kind,
                    assetFileName,
                )
            }
        }
    }

    private fun copyAssetToFile(
        Assets: AssetManager,
        AssetPath: String,
        writer: SupportImageWriter,
        kind: SupportImageKind,
        fileName: String,
    ) {
        val originalDigest = MessageDigest.getInstance("SHA-256")
        val copiedFileDigest = MessageDigest.getInstance("SHA-256")

        repeat(MAX_COPY_ATTEMPTS) { attempt ->
            originalDigest.reset()
            copiedFileDigest.reset()

            val assetStream = DigestInputStream(Assets.open(AssetPath), originalDigest)
            assetStream.use {
                val outStream = DigestOutputStream(writer.write(fileName), copiedFileDigest)
                outStream.use {
                    assetStream.copyTo(outStream)
                }
            }
            if (MessageDigest.isEqual(originalDigest.digest(), copiedFileDigest.digest())) {
                return
            }

            Timber.w("Digests were not equal (attempt ${attempt + 1}/$MAX_COPY_ATTEMPTS)")
        }

        throw KnownException(KnownException.Reason.CouldNotOpenSupportFileForWriting(kind, fileName))
    }

    suspend fun extract() =
        // Concurrent extractions would both create missing files, leading to "name (1).png" duplicates
        extractionLock.withLock {
            withContext(Dispatchers.IO) {
                // Extracts again if another folder was picked meanwhile, so the folder in use gets the images
                do {
                    // Both folders are resolved up front, so picking another folder meanwhile can't split the images
                    val root = storageProvider.rootUri
                    val servantWriter = storageProvider.supportImageWriter(SupportImageKind.Servant)
                    val ceWriter = storageProvider.supportImageWriter(SupportImageKind.CE)

                    storageProvider.createNoMediaFile()
                    extract(SupportImageKind.Servant, servantWriter)
                    extract(SupportImageKind.CE, ceWriter)
                } while (storageProvider.rootUri != root)

                storageProvider.markSupportImagesExtracted()
            }
        }

    companion object {
        private const val MAX_COPY_ATTEMPTS = 3
        private val extractionLock = Mutex()
    }
}
