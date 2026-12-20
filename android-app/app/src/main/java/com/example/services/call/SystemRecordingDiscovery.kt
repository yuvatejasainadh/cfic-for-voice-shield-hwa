package com.example.services.call

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.example.data.repository.DeviceProfileConfig
import com.example.data.repository.SettingsRepository
import java.io.File
import java.util.ArrayDeque

data class CandidateRecording(
    val uri: Uri,
    val displayName: String,
    val filePath: String?,
    val size: Long,
    val dateModifiedMs: Long,
    val durationMs: Long,
    val isSafUri: Boolean = false,
    val parentFolder: String? = null
)

data class DiscoveryStats(
    val directoriesVisited: Int = 0,
    val audioFilesFound: Int = 0,
    val aacFilesFound: Int = 0,
    val candidateCount: Int = 0,
    val details: String = ""
)

class SystemRecordingDiscovery(private val context: Context) {

    companion object {
        private const val TAG = "VoiceShield"
        private const val MAX_SAF_DIRECTORY_DEPTH_ROOT = 1
        private const val MAX_SAF_DIRECTORY_DEPTH_SUBFOLDER = 5
        private const val MAX_SAF_DIRECTORIES_TO_VISIT = 150
    }

    private val settingsRepository = SettingsRepository(context)

    var lastStats: DiscoveryStats = DiscoveryStats()
        private set

    fun resolveRecordingDocId(rootDocId: String, recordingFolder: String?): Pair<String?, String> {
        if (recordingFolder.isNullOrBlank()) {
            return Pair(rootDocId, "UNCONFIGURED")
        }

        val normalizedFolder = recordingFolder.trim().trim('/')
        val folderSegments = normalizedFolder.split('/')
        val lastSegment = folderSegments.last()

        val docPath = if (rootDocId.contains(":")) rootDocId.substringAfter(":") else rootDocId
        val volumePrefix = if (rootDocId.contains(":")) rootDocId.substringBefore(":") + ":" else ""

        // Case B: Tree URI already points directly to the configured folder or its child
        if (docPath.endsWith(normalizedFolder, ignoreCase = true) || docPath.endsWith(lastSegment, ignoreCase = true)) {
            Log.d(TAG, "[VS-MAPPING] status=RESOLVED configuredFolder=$recordingFolder resolvedDiscoveryRoot=$rootDocId")
            return Pair(rootDocId, "RESOLVED")
        }

        // Case A / C: Tree URI is a parent (e.g. "primary:" or "primary:Music")
        if (docPath.isEmpty() || docPath == "/" || normalizedFolder.startsWith(docPath, ignoreCase = true)) {
            val targetDocId = "$volumePrefix$normalizedFolder"
            Log.d(TAG, "[VS-MAPPING] status=RESOLVED configuredFolder=$recordingFolder resolvedDiscoveryRoot=$targetDocId")
            return Pair(targetDocId, "RESOLVED")
        }

        // Case D: Unrelated directory selected (e.g. "Download")
        Log.w(TAG, "[VS-MAPPING] status=MISMATCH configuredFolder=$recordingFolder authorizedTree=$rootDocId")
        return Pair(null, "MISMATCH")
    }

    fun discoverCandidateRecordings(
        callStartTimestamp: Long,
        callEndTimestamp: Long,
        safTreeUriString: String? = null,
        customProfileConfig: DeviceProfileConfig? = null
    ): List<CandidateRecording> {
        val candidates = mutableListOf<CandidateRecording>()
        var totalDirsVisited = 0
        var totalAudioFiles = 0
        var totalAacFiles = 0

        val profileConfig = customProfileConfig ?: settingsRepository.getDeviceProfileSync()
        val allowedExts = profileConfig.extensions.map { it.removePrefix(".").lowercase() }.toSet().ifEmpty {
            setOf("m4a", "aac", "wav", "3gp", "amr")
        }
        val isSubFolderScope = (profileConfig.profile?.uppercase() == "SUB_FOLDER" || profileConfig.searchScope?.uppercase() == "SUB_FOLDER")
        val maxDepth = if (isSubFolderScope) MAX_SAF_DIRECTORY_DEPTH_SUBFOLDER else MAX_SAF_DIRECTORY_DEPTH_ROOT

        Log.d(TAG, "[VS-MAPPING] profile=${profileConfig.profile} recordingFolder=${profileConfig.recordingFolder}")
        Log.d(TAG, "[VS-DISCOVERY] started callStart=$callStartTimestamp callEnd=$callEndTimestamp profile=${profileConfig.profile} scope=${profileConfig.searchScope} folder=${profileConfig.recordingFolder} exts=$allowedExts maxDepth=$maxDepth")

        // 1. Primary Discovery: Check SAF Tree Permission & query user-authorized recording tree
        if (!safTreeUriString.isNullOrEmpty()) {
            val isSafGranted = isSafPermissionGranted(safTreeUriString)
            if (isSafGranted) {
                Log.d(TAG, "[VS-SAF] mapping=VALID safTreeUri=$safTreeUriString")
                try {
                    val (safCandidates, dirsVisited, audioCount, aacCount) = querySafTreeRecursively(
                        safTreeUriString,
                        callStartTimestamp,
                        callEndTimestamp,
                        allowedExts,
                        maxDepth,
                        profileConfig.recordingFolder
                    )
                    totalDirsVisited += dirsVisited
                    totalAudioFiles += audioCount
                    totalAacFiles += aacCount

                    safCandidates.forEach { safCand ->
                        if (candidates.none { isSameCandidate(it, safCand) }) {
                            candidates.add(safCand)
                        }
                    }
                    Log.d(TAG, "[VS-DISCOVERY] SAF tree scan complete. dirs=$dirsVisited audio=$audioCount candidates=${safCandidates.size}")
                } catch (e: Exception) {
                    Log.e(TAG, "[VS-SAF] Error during SAF traversal: ${e.message}", e)
                }
            } else {
                Log.w(TAG, "[VS-SAF] mapping=INVALID_OR_REVOKED fallback=ENABLED root=$safTreeUriString")
            }
        } else {
            Log.d(TAG, "[VS-SAF] mapping=NOT_CONFIGURED fallback=ENABLED (using standard MediaStore / Filesystem)")
        }

        // 2. Secondary Fallback: Search standard filesystem & MediaStore ONLY if SAF is unconfigured or returned 0 candidates
        if (candidates.isEmpty()) {
            Log.d(TAG, "[VS-SAF] Running fallback filesystem & MediaStore discovery...")
            try {
                val (fileCandidates, dirsVisited, audioCount, aacCount) = queryStandardFilePathsRecursively(
                    callStartTimestamp,
                    callEndTimestamp,
                    allowedExts,
                    maxDepth
                )
                totalDirsVisited += dirsVisited
                totalAudioFiles += audioCount
                totalAacFiles += aacCount

                fileCandidates.forEach { fileCand ->
                    if (candidates.none { isSameCandidate(it, fileCand) }) {
                        candidates.add(fileCand)
                    }
                }
                Log.d(TAG, "[VS-DISCOVERY] Filesystem scan complete. dirs=$dirsVisited audio=$audioCount candidates=${fileCandidates.size}")
            } catch (e: Exception) {
                Log.w(TAG, "[VS-DISCOVERY] Filesystem query exception: ${e.message}")
            }

            try {
                val (mediaStoreCandidates, audioCount, aacCount) = queryMediaStore(callStartTimestamp, callEndTimestamp, allowedExts)
                totalAudioFiles += audioCount
                totalAacFiles += aacCount

                mediaStoreCandidates.forEach { msCand ->
                    if (candidates.none { isSameCandidate(it, msCand) }) {
                        candidates.add(msCand)
                    }
                }
                Log.d(TAG, "[VS-DISCOVERY] MediaStore scan complete. audio=$audioCount candidates=${mediaStoreCandidates.size}")
            } catch (e: Exception) {
                Log.w(TAG, "[VS-DISCOVERY] MediaStore query exception: ${e.message}")
            }
        }

        lastStats = DiscoveryStats(
            directoriesVisited = totalDirsVisited,
            audioFilesFound = totalAudioFiles,
            aacFilesFound = totalAacFiles,
            candidateCount = candidates.size,
            details = "Directories: $totalDirsVisited, Audio: $totalAudioFiles, Candidates: ${candidates.size}"
        )

        Log.d(
            TAG,
            "[VS-DISCOVERY] profile=${profileConfig.profile} scope=${profileConfig.searchScope} folder=${profileConfig.recordingFolder} directoriesVisited=$totalDirsVisited audioFilesFound=$totalAudioFiles candidatesFound=${candidates.size}"
        )
        return candidates
    }

    private fun isSameCandidate(a: CandidateRecording, b: CandidateRecording): Boolean {
        if (a.displayName == b.displayName && a.size == b.size) return true
        if (a.filePath != null && b.filePath != null && a.filePath == b.filePath) return true
        if (a.uri == b.uri) return true
        return false
    }

    private fun isSafPermissionGranted(uriString: String): Boolean {
        return try {
            val requested = Uri.parse(uriString).normalizeScheme()
            if (!DocumentsContract.isTreeUri(requested)) return false
            val persisted = context.contentResolver.persistedUriPermissions
            persisted.any { it.uri.normalizeScheme() == requested && it.isReadPermission }
        } catch (_: Exception) {
            false
        }
    }

    private fun querySafTreeRecursively(
        treeUriString: String,
        callStartTimestamp: Long,
        callEndTimestamp: Long,
        allowedExts: Set<String>,
        maxDepth: Int,
        configuredRecordingFolder: String? = null
    ): SafTraversalResult {
        val candidates = mutableListOf<CandidateRecording>()
        var directoriesVisited = 0
        var audioFilesFound = 0
        var aacFilesFound = 0

        val treeUri = Uri.parse(treeUriString)
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (e: Exception) {
            Log.w(TAG, "[VS-SAF] Failed getting tree document ID from URI $treeUriString: ${e.message}")
            return SafTraversalResult(candidates, 0, 0, 0)
        }

        val (targetDocId, status) = resolveRecordingDocId(rootDocId, configuredRecordingFolder)
        if (status == "MISMATCH" || targetDocId == null) {
            Log.w(TAG, "[VS-MAPPING] status=MISMATCH configuredFolder=$configuredRecordingFolder authorizedTree=$rootDocId")
            Log.w(TAG, "[VS-SAF] CONFIGURED_FOLDER_NOT_FOUND inside authorized tree")
            return SafTraversalResult(candidates, 0, 0, 0)
        }

        val visitedDocIds = mutableSetOf<String>()
        val dirQueue = ArrayDeque<Pair<String, Int>>() // Pair of (DocId, Depth)
        dirQueue.add(Pair(targetDocId, 0))
        visitedDocIds.add(targetDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val minTimeMs = callStartTimestamp - 180_000L
        val maxTimeMs = callEndTimestamp + 300_000L

        while (dirQueue.isNotEmpty() && directoriesVisited < MAX_SAF_DIRECTORIES_TO_VISIT) {
            val (currentDocId, depth) = dirQueue.pollFirst() ?: break
            directoriesVisited++

            val childrenUri = try {
                DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
            } catch (e: Exception) {
                Log.w(TAG, "[VS-MAPPING] status=NOT_FOUND configuredFolder=$configuredRecordingFolder targetDocId=$currentDocId error=${e.message}")
                Log.w(TAG, "[VS-SAF] Exception querying childrenUri: ${e.message}")
                continue
            }

            try {
                context.contentResolver.query(
                    childrenUri,
                    projection,
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    if (idCol == -1 || nameCol == -1) return@use

                    while (cursor.moveToNext()) {
                        val docChildId = cursor.getString(idCol) ?: continue
                        val name = cursor.getString(nameCol) ?: "recording"
                        val mimeType = if (mimeCol != -1) cursor.getString(mimeCol) else ""
                        val size = if (sizeCol != -1) cursor.getLong(sizeCol) else 0L
                        val lastMod = if (modCol != -1) cursor.getLong(modCol) else 0L

                        val isDirectory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR ||
                                mimeType == "vnd.android.document/directory"

                        if (isDirectory) {
                            if (depth < maxDepth && visitedDocIds.add(docChildId)) {
                                dirQueue.add(Pair(docChildId, depth + 1))
                            }
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            val isAudioExt = ext in allowedExts
                            val isAudioMime = mimeType?.startsWith("audio/") == true

                            if (isAudioExt || isAudioMime) {
                                audioFilesFound++
                                if (ext == "aac") aacFilesFound++

                                val filenameTimestamp = RecordingMatcher.extractTimestampFromFilename(name)
                                val matchesTime = (filenameTimestamp != null && filenameTimestamp in minTimeMs..maxTimeMs) ||
                                        (lastMod in minTimeMs..maxTimeMs) ||
                                        (filenameTimestamp != null && lastMod == 0L)

                                if (matchesTime || filenameTimestamp != null) {
                                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docChildId)
                                    candidates.add(
                                        CandidateRecording(
                                            uri = docUri,
                                            displayName = name,
                                            filePath = null,
                                            size = size,
                                            dateModifiedMs = if (lastMod > 0) lastMod else (filenameTimestamp ?: 0L),
                                            durationMs = 0L,
                                            isSafUri = true,
                                            parentFolder = currentDocId
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "[VS-MAPPING] status=NOT_FOUND configuredFolder=$configuredRecordingFolder targetDocId=$currentDocId error=${e.message}")
                Log.w(TAG, "[VS-SAF] Exception querying childrenUri: ${e.message}")
            }
        }

        return SafTraversalResult(candidates, directoriesVisited, audioFilesFound, aacFilesFound)
    }

    private data class SafTraversalResult(
        val candidates: List<CandidateRecording>,
        val directoriesVisited: Int,
        val audioFilesFound: Int,
        val aacFilesFound: Int
    )

    private data class FileTraversalResult(
        val candidates: List<CandidateRecording>,
        val directoriesVisited: Int,
        val audioFilesFound: Int,
        val aacFilesFound: Int
    )

    private fun queryStandardFilePathsRecursively(
        callStartTimestamp: Long,
        callEndTimestamp: Long,
        allowedExts: Set<String>,
        maxDepth: Int
    ): FileTraversalResult {
        val list = mutableListOf<CandidateRecording>()
        var dirsVisited = 0
        var audioCount = 0
        var aacCount = 0

        val searchDirs = listOf(
            File("/storage/emulated/0/Music/PhoneRecord"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "PhoneRecord"),
            File(Environment.getExternalStorageDirectory(), "Music/PhoneRecord"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RECORDINGS), "Call"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Recordings/Call"),
            File(Environment.getExternalStorageDirectory(), "Recordings/Call"),
            File(Environment.getExternalStorageDirectory(), "PhoneRecord")
        )

        val minTimeMs = callStartTimestamp - 180_000L
        val maxTimeMs = callEndTimestamp + 300_000L

        for (dir in searchDirs) {
            if (dir.exists() && dir.isDirectory) {
                val stats = scanLocalDirectory(dir, list, minTimeMs, maxTimeMs, allowedExts, maxDepth, depth = 0)
                dirsVisited += stats.first
                audioCount += stats.second
                aacCount += stats.third
            }
        }

        return FileTraversalResult(list, dirsVisited, audioCount, aacCount)
    }

    private fun scanLocalDirectory(
        dir: File,
        results: MutableList<CandidateRecording>,
        minTimeMs: Long,
        maxTimeMs: Long,
        allowedExts: Set<String>,
        maxDepth: Int,
        depth: Int
    ): Triple<Int, Int, Int> {
        if (depth > maxDepth) return Triple(1, 0, 0)
        var dirsVisited = 1
        var audioCount = 0
        var aacCount = 0

        val files = dir.listFiles() ?: return Triple(dirsVisited, 0, 0)
        for (file in files) {
            if (file.isDirectory) {
                val subStats = scanLocalDirectory(file, results, minTimeMs, maxTimeMs, allowedExts, maxDepth, depth + 1)
                dirsVisited += subStats.first
                audioCount += subStats.second
                aacCount += subStats.third
            } else if (file.isFile && file.length() > 0) {
                val ext = file.extension.lowercase()
                if (ext in allowedExts) {
                    audioCount++
                    if (ext == "aac") aacCount++

                    val lastMod = file.lastModified()
                    val filenameTimestamp = RecordingMatcher.extractTimestampFromFilename(file.name)
                    val matchesTime = (filenameTimestamp != null && filenameTimestamp in minTimeMs..maxTimeMs) ||
                            (lastMod in minTimeMs..maxTimeMs)

                    if (matchesTime || (filenameTimestamp != null && (maxTimeMs - filenameTimestamp) in -300_000L..1800_000L)) {
                        results.add(
                            CandidateRecording(
                                uri = Uri.fromFile(file),
                                displayName = file.name,
                                filePath = file.absolutePath,
                                size = file.length(),
                                dateModifiedMs = if (lastMod > 0) lastMod else (filenameTimestamp ?: 0L),
                                durationMs = 0L,
                                isSafUri = false,
                                parentFolder = dir.name
                            )
                        )
                    }
                }
            }
        }
        return Triple(dirsVisited, audioCount, aacCount)
    }

    private data class MediaStoreResult(
        val candidates: List<CandidateRecording>,
        val audioCount: Int,
        val aacCount: Int
    )

    private fun queryMediaStore(
        callStartTimestamp: Long,
        callEndTimestamp: Long,
        allowedExts: Set<String>
    ): MediaStoreResult {
        val list = mutableListOf<CandidateRecording>()
        var audioCount = 0
        var aacCount = 0

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DURATION
        )

        val minTimeSec = (callStartTimestamp - 180_000L) / 1000L
        val maxTimeSec = (callEndTimestamp + 300_000L) / 1000L

        val selection = "(${MediaStore.Audio.Media.DATE_MODIFIED} >= ? AND ${MediaStore.Audio.Media.DATE_MODIFIED} <= ?) OR ${MediaStore.Audio.Media.DATA} LIKE ?"
        val selectionArgs = arrayOf(minTimeSec.toString(), maxTimeSec.toString(), "%PhoneRecord%")
        val sortOrder = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        context.contentResolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val dataColumn = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val dateModifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

            while (cursor.moveToNext()) {
                audioCount++
                val id = cursor.getLong(idColumn)
                val name = cursor.getString(nameColumn) ?: "recording"
                val path = if (dataColumn != -1) cursor.getString(dataColumn) else null
                val size = cursor.getLong(sizeColumn)
                val dateModifiedSec = cursor.getLong(dateModifiedColumn)
                val duration = if (durationColumn != -1) cursor.getLong(durationColumn) else 0L

                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in allowedExts) {
                    if (ext == "aac") aacCount++

                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val dateModMs = dateModifiedSec * 1000L
                    val filenameTimestamp = RecordingMatcher.extractTimestampFromFilename(name)

                    val minTimeMs = callStartTimestamp - 180_000L
                    val maxTimeMs = callEndTimestamp + 300_000L

                    val isMatchTime = (dateModMs in minTimeMs..maxTimeMs) ||
                            (filenameTimestamp != null && filenameTimestamp in minTimeMs..maxTimeMs)

                    if (isMatchTime || (path != null && path.contains("PhoneRecord"))) {
                        list.add(
                            CandidateRecording(
                                uri = contentUri,
                                displayName = name,
                                filePath = path,
                                size = size,
                                dateModifiedMs = if (dateModMs > 0) dateModMs else (filenameTimestamp ?: 0L),
                                durationMs = duration,
                                isSafUri = false,
                                parentFolder = path?.substringBeforeLast('/')?.substringAfterLast('/')
                            )
                        )
                    }
                }
            }
        }
        return MediaStoreResult(list, audioCount, aacCount)
    }
}
