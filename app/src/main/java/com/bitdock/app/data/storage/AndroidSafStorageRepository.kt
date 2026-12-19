package com.bitdock.app.data.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.system.Os
import androidx.documentfile.provider.DocumentFile
import com.bitdock.app.di.UsbIoDispatcher
import com.bitdock.app.domain.model.DapFileEntry
import com.bitdock.app.domain.model.DapTrackEntry
import com.bitdock.app.domain.model.SourceTrackEntry
import com.bitdock.app.domain.model.StorageInfo
import com.bitdock.app.domain.repository.SafStorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Storage Access Framework (SAF) implementation strictly using content:// URIs and DocumentFile.
 * Never constructs or reads raw /storage/ file paths. All I/O runs sequentially on [usbIoDispatcher].
 */
@Singleton
class AndroidSafStorageRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @UsbIoDispatcher private val usbIoDispatcher: CoroutineDispatcher
) : SafStorageRepository {

    override suspend fun takePersistablePermission(treeUri: String) {
        withContext(usbIoDispatcher) {
            val uri = Uri.parse(treeUri)
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }.onFailure {
                // Fall back to read-only if the selected provider forbids write grants (e.g. read-only source).
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }

    override suspend fun resolveTreeDisplayName(treeUri: String): String? =
        withContext(usbIoDispatcher) {
            val uri = Uri.parse(treeUri)
            val doc = DocumentFile.fromTreeUri(context, uri)
            val name = doc?.name?.takeIf { it.isNotBlank() }
            if (name != null) return@withContext name
            runCatching {
                val docId = DocumentsContract.getTreeDocumentId(uri)
                docId.substringAfter(':', missingDelimiterValue = docId).ifBlank { docId }
            }.getOrNull()
        }

    override suspend fun isTreeAccessible(treeUri: String): Boolean =
        withContext(usbIoDispatcher) {
            runCatching {
                val uri = Uri.parse(treeUri)
                val doc = DocumentFile.fromTreeUri(context, uri) ?: return@runCatching false
                doc.exists() && doc.isDirectory && doc.canRead()
            }.getOrDefault(false)
        }

    override suspend fun listPlaylistFolders(rootTreeUri: String): List<String> =
        withContext(usbIoDispatcher) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(rootTreeUri))
                ?: return@withContext emptyList()
            if (!root.exists() || !root.isDirectory) return@withContext emptyList()

            root.listFiles()
                .asSequence()
                .filter { it.isDirectory }
                .mapNotNull { it.name?.trim() }
                .filter { name ->
                    name.isNotEmpty() &&
                        !name.startsWith('.') &&
                        name.uppercase(Locale.ROOT) !in IGNORED_FOLDER_NAMES
                }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
                .toList()
        }

    override suspend fun listSourceTracks(
        rootTreeUri: String,
        playlistName: String
    ): List<SourceTrackEntry> = withContext(usbIoDispatcher) {
        val folder = findChildDirectoryIgnoreCase(rootTreeUri, playlistName)
            ?: return@withContext emptyList()

        folder.listFiles()
            .asSequence()
            .filter { it.isFile }
            .mapNotNull { file ->
                val name = file.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (name.startsWith('.')) return@mapNotNull null
                val extension = name.substringAfterLast('.', missingDelimiterValue = "")
                    .lowercase(Locale.ROOT)
                if (extension !in SUPPORTED_AUDIO_EXTENSIONS) return@mapNotNull null
                SourceTrackEntry(
                    uri = file.uri.toString(),
                    playlistName = playlistName,
                    originalFileName = name,
                    sizeBytes = file.length().coerceAtLeast(0L),
                    extension = extension,
                    mimeType = file.type
                )
            }
            .sortedBy { it.originalFileName.lowercase(Locale.ROOT) }
            .toList()
    }

    override suspend fun listDapTracks(
        rootTreeUri: String,
        playlistName: String
    ): List<DapTrackEntry> = withContext(usbIoDispatcher) {
        val folder = findChildDirectoryIgnoreCase(rootTreeUri, playlistName)
            ?: return@withContext emptyList()

        folder.listFiles()
            .asSequence()
            .filter { it.isFile }
            .mapNotNull { file ->
                val name = file.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (name.startsWith('.')) return@mapNotNull null
                val extension = name.substringAfterLast('.', missingDelimiterValue = "")
                    .lowercase(Locale.ROOT)
                if (extension !in SUPPORTED_AUDIO_EXTENSIONS) return@mapNotNull null
                DapTrackEntry(
                    uri = file.uri.toString(),
                    playlistName = playlistName,
                    fileName = name,
                    sizeBytes = file.length().coerceAtLeast(0L)
                )
            }
            .sortedBy { it.fileName.lowercase(Locale.ROOT) }
            .toList()
    }

    override suspend fun listAllDapFilesRecursive(
        rootTreeUri: String,
        playlistName: String
    ): List<DapFileEntry> = withContext(usbIoDispatcher) {
        val folder = findChildDirectoryIgnoreCase(rootTreeUri, playlistName)
            ?: return@withContext emptyList()
        val results = mutableListOf<DapFileEntry>()
        collectFilesRecursive(folder, playlistName, results)
        results.sortedWith(
            compareBy<DapFileEntry> { it.playlistName.lowercase(Locale.ROOT) }
                .thenBy { it.fileName.lowercase(Locale.ROOT) }
        )
    }

    private fun collectFilesRecursive(
        directory: DocumentFile,
        relativePlaylistPath: String,
        out: MutableList<DapFileEntry>
    ) {
        val children = directory.listFiles()
        for (child in children) {
            val name = child.name?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (child.isDirectory) {
                if (name.startsWith('.') || name.uppercase(Locale.ROOT) in IGNORED_FOLDER_NAMES) {
                    continue
                }
                collectFilesRecursive(child, "$relativePlaylistPath/$name", out)
            } else if (child.isFile) {
                val extension = name.substringAfterLast('.', missingDelimiterValue = "")
                    .lowercase(Locale.ROOT)
                out.add(
                    DapFileEntry(
                        uri = child.uri.toString(),
                        playlistName = relativePlaylistPath,
                        fileName = name,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        extension = extension
                    )
                )
            }
        }
    }

    override suspend fun ensurePlaylistFolder(
        dapTreeUri: String,
        playlistName: String
    ): String = withContext(usbIoDispatcher) {
        val existing = findChildDirectoryIgnoreCase(dapTreeUri, playlistName)
        if (existing != null) {
            return@withContext existing.uri.toString()
        }
        val root = DocumentFile.fromTreeUri(context, Uri.parse(dapTreeUri))
            ?: throw IOException("DAP SD Card Root URI is invalid or unavailable.")
        val created = root.createDirectory(playlistName)
            ?: throw IOException("Could not create playlist folder '$playlistName' on DAP.")
        created.uri.toString()
    }

    override suspend fun copyTrack(
        source: SourceTrackEntry,
        dapPlaylistFolderUri: String,
        targetFileName: String,
        onBytesCopied: (Long) -> Unit
    ): String = withContext(usbIoDispatcher) {
        val input = context.contentResolver.openInputStream(Uri.parse(source.uri))
            ?: throw IOException("Cannot open source track '${source.originalFileName}'.")
        streamToDapDocument(
            inputStream = input,
            dapPlaylistFolderUri = dapPlaylistFolderUri,
            targetFileName = targetFileName,
            onBytesCopied = onBytesCopied
        )
    }

    override suspend fun copyLocalFile(
        localFilePath: String,
        dapPlaylistFolderUri: String,
        targetFileName: String,
        onBytesCopied: (Long) -> Unit
    ): String = withContext(usbIoDispatcher) {
        val file = File(localFilePath)
        if (!file.exists() || file.length() <= 0L) {
            throw IOException("Converted cache file is missing or empty for '$targetFileName'.")
        }
        streamToDapDocument(
            inputStream = FileInputStream(file),
            dapPlaylistFolderUri = dapPlaylistFolderUri,
            targetFileName = targetFileName,
            onBytesCopied = onBytesCopied
        )
    }

    private fun streamToDapDocument(
        inputStream: InputStream,
        dapPlaylistFolderUri: String,
        targetFileName: String,
        onBytesCopied: (Long) -> Unit
    ): String {
        val resolver = context.contentResolver
        return inputStream.use { inStream ->
            val folderUri = Uri.parse(dapPlaylistFolderUri)
            // folderUri is the exact playlist subfolder document URI returned by ensurePlaylistFolder.
            // Using application/octet-stream prevents SAF providers from appending duplicate extensions
            // (e.g., ".flac.flac" or ".m4a.mp3") when the target name already carries an extension.
            val createdUri = DocumentsContract.createDocument(
                resolver,
                folderUri,
                SAFE_CREATE_MIME_TYPE,
                targetFileName
            ) ?: throw IOException("Failed to create '$targetFileName' on DAP.")

            var completedCleanly = false
            try {
                val output = resolver.openOutputStream(createdUri, "w")
                    ?: throw IOException("Cannot open destination file '$targetFileName' for writing.")

                output.use { outStream ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var read: Int
                    while (inStream.read(buffer).also { read = it } != -1) {
                        outStream.write(buffer, 0, read)
                        if (read > 0) {
                            onBytesCopied(read.toLong())
                        }
                    }
                    outStream.flush()
                }
                completedCleanly = true
                createdUri.toString()
            } finally {
                if (!completedCleanly) {
                    runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
                }
            }
        }
    }

    override suspend fun deleteTrack(trackUri: String): Boolean = withContext(usbIoDispatcher) {
        runCatching {
            val uri = Uri.parse(trackUri)
            val doc = DocumentFile.fromSingleUri(context, uri)
            if (doc != null && doc.exists()) {
                doc.delete()
            } else {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }
        }.getOrDefault(false)
    }

    override suspend fun renameTrack(trackUri: String, newFileName: String): String? =
        withContext(usbIoDispatcher) {
            runCatching {
                DocumentsContract.renameDocument(
                    context.contentResolver,
                    Uri.parse(trackUri),
                    newFileName
                )?.toString()
            }.getOrNull()
        }

    override suspend fun getFileSizeBytes(trackUri: String): Long? = withContext(usbIoDispatcher) {
        runCatching {
            val uri = Uri.parse(trackUri)
            val docSize = DocumentFile.fromSingleUri(context, uri)?.length()
            if (docSize != null && docSize > 0L) {
                return@runCatching docSize
            }
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        return@runCatching cursor.getLong(idx)
                    }
                }
            }
            docSize
        }.getOrNull()
    }

    override suspend fun getStorageInfo(treeUri: String): StorageInfo? =
        withContext(usbIoDispatcher) {
            val uri = Uri.parse(treeUri)
            val fromRoots = queryStorageFromDocumentsRoots(uri)
            if (fromRoots != null) return@withContext fromRoots
            queryStorageViaStatVfs(uri)
        }

    private fun queryStorageFromDocumentsRoots(treeUri: Uri): StorageInfo? {
        return runCatching {
            val authority = treeUri.authority ?: return null
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val expectedRootId = treeDocId.substringBefore(':', missingDelimiterValue = treeDocId)
            val rootsUri = DocumentsContract.buildRootsUri(authority)
            val projection = arrayOf(
                DocumentsContract.Root.COLUMN_ROOT_ID,
                DocumentsContract.Root.COLUMN_AVAILABLE_BYTES,
                DocumentsContract.Root.COLUMN_CAPACITY_BYTES
            )

            context.contentResolver.query(rootsUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Root.COLUMN_ROOT_ID)
                val availIdx = cursor.getColumnIndex(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES)
                val capIdx = cursor.getColumnIndex(DocumentsContract.Root.COLUMN_CAPACITY_BYTES)

                while (cursor.moveToNext()) {
                    val rootId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    if (rootId.equals(expectedRootId, ignoreCase = true)) {
                        val available = if (availIdx >= 0 && !cursor.isNull(availIdx)) {
                            cursor.getLong(availIdx)
                        } else {
                            return@use null
                        }
                        val total = if (capIdx >= 0 && !cursor.isNull(capIdx)) {
                            cursor.getLong(capIdx)
                        } else {
                            available
                        }
                        if (available >= 0L && total > 0L) {
                            return@use StorageInfo(
                                totalBytes = total,
                                availableBytes = available.coerceAtMost(total)
                            )
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun queryStorageViaStatVfs(treeUri: Uri): StorageInfo? {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.openFileDescriptor(docUri, "r")?.use { pfd ->
                val stat = Os.fstatvfs(pfd.fileDescriptor)
                val total = stat.f_blocks * stat.f_frsize
                val available = stat.f_bavail * stat.f_frsize
                if (total > 0L && available >= 0L) {
                    StorageInfo(totalBytes = total, availableBytes = available.coerceAtMost(total))
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun findChildDirectoryIgnoreCase(
        rootTreeUri: String,
        folderName: String
    ): DocumentFile? {
        val root = DocumentFile.fromTreeUri(context, Uri.parse(rootTreeUri)) ?: return null
        if (!root.exists() || !root.isDirectory) return null
        return root.listFiles().firstOrNull {
            it.isDirectory && it.name.equals(folderName, ignoreCase = true)
        }
    }

    companion object {
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val SAFE_CREATE_MIME_TYPE = "application/octet-stream"

        private val IGNORED_FOLDER_NAMES = setOf(
            "ANDROID",
            "LOST.DIR",
            "SYSTEM VOLUME INFORMATION"
        )

        val SUPPORTED_AUDIO_EXTENSIONS = setOf(
            "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus",
            "wma", "alac", "aiff", "aif", "ape", "dsf", "dff", "wv"
        )
    }
}
