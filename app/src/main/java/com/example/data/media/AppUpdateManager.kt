package com.example.data.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val apkSha256: String? = null
)

data class ApkInspectionResult(
    val filePath: String,
    val fileName: String,
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long,
    val fileSizeBytes: Long,
    val matchesAppPackage: Boolean,
    val isNewerThanInstalled: Boolean,
    val isSameVersionAsInstalled: Boolean,
    val signatureMatchesInstalled: Boolean?,
    val sha256Hex: String? = null,
    val sourceLabel: String = "Internal Storage"
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data class UpToDate(val currentVersion: String, val checkedTag: String?) : AppUpdateState()
    data class UpdateAvailable(val release: GitHubReleaseInfo) : AppUpdateState()
    data class Downloading(
        val fileName: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val progressPercent: Int,
        val releaseUrl: String? = null
    ) : AppUpdateState()
    data class ReadyToInstall(
        val inspection: ApkInspectionResult,
        val releaseUrl: String? = null,
        val digestVerified: Boolean? = null
    ) : AppUpdateState()
    data class Error(val message: String, val releaseUrl: String? = null) : AppUpdateState()
}

private val GITHUB_REPO_SLUG_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

fun normalizeGitHubRepoSlug(rawInput: String): String? {
    val trimmed = rawInput.trim()
        .removeSuffix("/")
        .removeSuffix(".git")
    if (trimmed.isBlank() || trimmed.any { it.isWhitespace() }) return null

    val withoutScheme = trimmed
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")

    val path = if (withoutScheme.startsWith("github.com/", ignoreCase = true)) {
        val rest = withoutScheme.substringAfter("github.com/").substringBefore('?').substringBefore('#')
        val parts = rest.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        "${parts[0]}/${parts[1]}"
    } else {
        withoutScheme.substringBefore('?').substringBefore('#')
    }

    return path.takeIf { GITHUB_REPO_SLUG_REGEX.matches(it) }
}

fun compareVersionNames(candidateRaw: String, currentRaw: String): Int {
    fun extractParts(raw: String): Pair<List<Int>, String> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('+')
        val core = cleaned.substringBefore('-')
        val preRelease = if (cleaned.contains('-')) cleaned.substringAfter('-') else ""
        val nums = core.split('.')
            .map { part -> part.filter { it.isDigit() }.toIntOrNull() ?: 0 }
            .ifEmpty { listOf(0) }
        return nums to preRelease
    }

    val (aNums, aPre) = extractParts(candidateRaw)
    val (bNums, bPre) = extractParts(currentRaw)
    val maxLen = maxOf(aNums.size, bNums.size)
    for (i in 0 until maxLen) {
        val aVal = aNums.getOrElse(i) { 0 }
        val bVal = bNums.getOrElse(i) { 0 }
        if (aVal != bVal) return aVal.compareTo(bVal)
    }
    return when {
        aPre.isEmpty() && bPre.isNotEmpty() -> 1
        aPre.isNotEmpty() && bPre.isEmpty() -> -1
        else -> aPre.compareTo(bPre, ignoreCase = true)
    }
}

private val updateJson = Json { ignoreUnknownKeys = true }

internal fun parseGitHubReleaseJson(jsonText: String): GitHubReleaseInfo? {
    return runCatching {
        val root = updateJson.parseToJsonElement(jsonText)
        when (root) {
            is JsonObject -> parseSingleReleaseObject(root)
            is JsonArray -> {
                root.asSequence()
                    .mapNotNull { it as? JsonObject }
                    .filterNot { (it["draft"] as? JsonPrimitive)?.contentOrNull.equals("true", ignoreCase = true) }
                    .firstNotNullOfOrNull(::parseSingleReleaseObject)
            }
            else -> null
        }
    }.getOrNull()
}

private fun parseSingleReleaseObject(obj: JsonObject): GitHubReleaseInfo? {
    val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    if (tag.isBlank()) return null
    val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifBlank { tag }
    val body = (obj["body"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val htmlUrl = (obj["html_url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val publishedAt = (obj["published_at"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    val assets = obj["assets"] as? JsonArray ?: return null
    val apkAsset = assets.asSequence()
        .mapNotNull { it as? JsonObject }
        .firstOrNull { asset ->
            val assetName = (asset["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            assetName.endsWith(".apk", ignoreCase = true)
        } ?: return null

    val apkName = (apkAsset["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val apkUrl = (apkAsset["browser_download_url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val apkSize = (apkAsset["size"] as? JsonPrimitive)?.longOrNull ?: 0L
    val rawDigest = (apkAsset["digest"] as? JsonPrimitive)?.contentOrNull?.trim()
    val sha256 = rawDigest
        ?.takeIf { it.startsWith("sha256:", ignoreCase = true) }
        ?.substringAfter(':')
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.length == 64 }

    if (apkName.isBlank() || apkUrl.isBlank()) return null

    val normalizedVersion = tag.removePrefix("v").removePrefix("V").trim()
    return GitHubReleaseInfo(
        tagName = tag,
        versionName = normalizedVersion.ifBlank { tag },
        releaseTitle = name,
        releaseNotes = body,
        htmlUrl = htmlUrl,
        publishedAt = publishedAt,
        apkName = apkName,
        apkDownloadUrl = apkUrl,
        apkSizeBytes = apkSize,
        apkSha256 = sha256
    )
}

object AppUpdateManager {
    private const val UPDATES_SUBDIR = "app_updates"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun updatesDir(context: Context): File =
        File(context.filesDir, UPDATES_SUBDIR).apply { mkdirs() }

    suspend fun checkGitHubLatestRelease(repoSlug: String): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = normalizeGitHubRepoSlug(repoSlug)
                ?: error("Enter a valid GitHub repository (owner/repo or URL)")

            fun fetchEndpoint(url: String): GitHubReleaseInfo? {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "OfflineVideoTube-Android-Updater")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (response.code == 404) return null
                    if (!response.isSuccessful) {
                        error("GitHub returned HTTP ${response.code}")
                    }
                    val body = response.body?.string() ?: return null
                    return parseGitHubReleaseJson(body)
                }
            }

            val latest = fetchEndpoint("https://api.github.com/repos/$normalized/releases/latest")
                ?: fetchEndpoint("https://api.github.com/repos/$normalized/releases?per_page=10")
                ?: error("No release with an .apk asset was found in $normalized")
            latest
        }
    }

    suspend fun downloadApkWithProgress(
        context: Context,
        downloadUrl: String,
        fileName: String,
        expectedSha256: String? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit
    ): Result<Pair<File, Boolean?>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeMediaDisplayTitle(fileName.removeSuffix(".apk"), "OfflineVideoTube_update") + ".apk"
            val dir = updatesDir(context)
            val tempFile = File(dir, "$safeName.part")
            val targetFile = File(dir, safeName)

            val request = Request.Builder()
                .url(downloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "OfflineVideoTube-Android-Updater")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("APK download failed (HTTP ${response.code})")
                }
                val body = response.body ?: error("Empty APK response body")
                val totalBytes = body.contentLength().coerceAtLeast(0L)
                var downloaded = 0L
                var lastReportedPercent = -1

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val percent = if (totalBytes > 0L) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }
                            if (percent != lastReportedPercent || downloaded == totalBytes) {
                                lastReportedPercent = percent
                                onProgress(downloaded, totalBytes, percent.coerceAtLeast(0))
                            }
                        }
                    }
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            require(targetFile.exists() && targetFile.length() > 0L) {
                "Downloaded APK file is empty"
            }

            val digestVerified = if (!expectedSha256.isNullOrBlank()) {
                val actual = sha256Hex(targetFile)
                actual.equals(expectedSha256, ignoreCase = true)
            } else {
                null
            }

            // Mirror a permanent copy into Downloads/OfflineVideoTube for easy manual/Files access
            runCatching { saveApkCopyToDownloads(context, targetFile, safeName) }

            targetFile to digestVerified
        }
    }

    private fun saveApkCopyToDownloads(context: Context, sourceApk: File, displayName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relativeFolder = "${Environment.DIRECTORY_DOWNLOADS}/OfflineVideoTube"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, relativeFolder)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(collection, values) ?: return
            resolver.openOutputStream(itemUri)?.use { out ->
                sourceApk.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
        }
    }

    suspend fun copyApkUriToInternalUpdates(context: Context, uri: Uri, displayName: String?): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val baseName = displayName?.substringBeforeLast('.')?.ifBlank { "selected_update" } ?: "selected_update"
                val safeName = sanitizeMediaDisplayTitle(baseName, "selected_update") + ".apk"
                val outFile = File(updatesDir(context), safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                } ?: error("Unable to read selected APK file")
                require(outFile.exists() && outFile.length() > 0L) { "Selected APK file is empty" }
                outFile
            }
        }

    fun inspectApkFile(
        context: Context,
        apkFile: File,
        sourceLabel: String = "Internal Storage"
    ): ApkInspectionResult {
        val pm = context.packageManager
        val installedInfo = getInstalledPackageInfo(pm, context.packageName)
        val installedVersionCode = installedInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
        val installedSigHashes = installedInfo?.let { extractSignerSha256Set(it) }.orEmpty()

        val archiveFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(archiveFlags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, archiveFlags)
        }

        val archivePkgName = archiveInfo?.packageName
        val archiveVersionName = archiveInfo?.versionName
        val archiveVersionCode = archiveInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
        val matchesPkg = archivePkgName == null || archivePkgName == context.packageName
        val archiveSigHashes = archiveInfo?.let { extractSignerSha256Set(it) }.orEmpty()
        val sigMatches = if (installedSigHashes.isNotEmpty() && archiveSigHashes.isNotEmpty()) {
            archiveSigHashes.any { it in installedSigHashes }
        } else {
            null
        }

        return ApkInspectionResult(
            filePath = apkFile.absolutePath,
            fileName = apkFile.name,
            packageName = archivePkgName,
            versionName = archiveVersionName,
            versionCode = archiveVersionCode,
            fileSizeBytes = apkFile.length(),
            matchesAppPackage = matchesPkg,
            isNewerThanInstalled = archiveVersionCode > installedVersionCode,
            isSameVersionAsInstalled = archiveVersionCode == installedVersionCode && archiveVersionCode > 0L,
            signatureMatchesInstalled = sigMatches,
            sha256Hex = runCatching { sha256Hex(apkFile) }.getOrNull(),
            sourceLabel = sourceLabel
        )
    }

    suspend fun scanInternalAndDownloadsApks(context: Context): List<ApkInspectionResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<ApkInspectionResult>()
        val seenNames = mutableSetOf<String>()

        updatesDir(context).listFiles()
            ?.filter { it.isFile && it.extension.equals("apk", ignoreCase = true) && it.length() > 0L }
            ?.forEach { file ->
                if (seenNames.add("${file.name}:${file.length()}")) {
                    results.add(inspectApkFile(context, file, sourceLabel = "App Updates Folder"))
                }
            }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val resolver = context.contentResolver
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val projection = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.RELATIVE_PATH
                )
                val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
                val args = arrayOf("%.apk")
                resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Downloads._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Downloads.SIZE)
                    val relCol = cursor.getColumnIndex(MediaStore.Downloads.RELATIVE_PATH)
                    while (cursor.moveToNext()) {
                        val id = if (idCol >= 0) cursor.getLong(idCol) else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else continue
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val rel = if (relCol >= 0) cursor.getString(relCol).orEmpty().trimEnd('/') else "Downloads"
                        if (size <= 0L || !seenNames.add("$name:$size")) continue
                        val contentUri = ContentUris.withAppendedId(collection, id)
                        val copied = copyApkUriToInternalUpdates(context, contentUri, name).getOrNull() ?: continue
                        val inspected = inspectApkFile(context, copied, sourceLabel = "$rel/$name")
                        if (inspected.matchesAppPackage) {
                            results.add(inspected)
                        }
                    }
                }
            }
        }

        results.sortedWith(
            compareByDescending<ApkInspectionResult> { it.matchesAppPackage }
                .thenByDescending { it.versionCode }
                .thenByDescending { it.fileSizeBytes }
        )
    }

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openExternalUrl(context: Context, url: String): Boolean {
        val cleaned = url.trim()
        if (!cleaned.startsWith("http://", ignoreCase = true) && !cleaned.startsWith("https://", ignoreCase = true)) {
            return false
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleaned)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun getInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        }.getOrNull()
    }

    private fun extractSignerSha256Set(info: PackageInfo): Set<String> {
        val md = MessageDigest.getInstance("SHA-256")
        val rawSigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()

        return rawSigs.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
