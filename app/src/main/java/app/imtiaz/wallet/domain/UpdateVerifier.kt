package app.imtiaz.wallet.domain

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.imtiaz.wallet.core.model.ReleaseChannel
import app.imtiaz.wallet.core.security.WalletCrypto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

@Serializable
data class ReleaseUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val tagName: String,
    val isPrerelease: Boolean,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String,
    val minAndroidSdk: Int = 26,
    val publishedAt: String = ""
)

sealed class ApkVerificationResult {
    data object Verified : ApkVerificationResult()
    data class Failed(val reason: String) : ApkVerificationResult()
}

/**
 * Handles GitHub Releases update metadata parsing, versionCode eligibility checks,
 * SHA-256 verification, and Android APK package + signing certificate verification.
 * Never embeds private tokens or bypasses Android security restrictions.
 */
object UpdateVerifier {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses either our custom `update-metadata.json` asset or the standard GitHub Releases API response.
     */
    fun parseUpdateMetadataJson(rawJson: String): ReleaseUpdateInfo? = runCatching {
        json.decodeFromString<ReleaseUpdateInfo>(rawJson)
    }.getOrNull()

    fun selectBestReleaseFromGitHubApi(
        releasesArrayJson: String,
        channel: ReleaseChannel,
        currentVersionCode: Int,
        deviceSdk: Int = Build.VERSION.SDK_INT,
        preferredEdition: String = "standard"
    ): ReleaseUpdateInfo? {
        val arr = runCatching { json.parseToJsonElement(releasesArrayJson).jsonArray }.getOrNull()
            ?: return null

        val candidates = arr.mapNotNull { el ->
            parseGitHubReleaseObject(el.jsonObject, preferredEdition)
        }.filter { rel ->
            val channelOk = channel == ReleaseChannel.BETA || !rel.isPrerelease
            channelOk && rel.versionCode > currentVersionCode && deviceSdk >= rel.minAndroidSdk
        }
        return candidates.maxByOrNull { it.versionCode }
    }

    fun parseGitHubReleaseObject(obj: JsonObject, preferredEdition: String = "standard"): ReleaseUpdateInfo? {
        if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) return null
        val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val isPre = obj["prerelease"]?.jsonPrimitive?.booleanOrNull ?: false
        val body = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val publishedAt = obj["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val assets = (obj["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        val validApks = assets.filter { a ->
            val name = a["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            name.endsWith(".apk", ignoreCase = true) && !name.contains("test-bank", ignoreCase = true)
        }
        val apkAsset = validApks.firstOrNull { a ->
            a["name"]?.jsonPrimitive?.contentOrNull.orEmpty().contains(preferredEdition, ignoreCase = true)
        } ?: validApks.firstOrNull() ?: return null

        val apkUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null
        val apkSize = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L

        // Extract versionCode & edition-specific SHA-256 from release body metadata block
        val versionCode = Regex("(?i)versionCode\\s*[:=]\\s*(\\d+)").find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: deriveVersionCodeFromTag(tag)
        val editionSha = Regex("(?i)${Regex.escape(preferredEdition)}[-_ ]*sha-?256\\s*[:=]\\s*([a-f0-9]{64})")
            .find(body)?.groupValues?.getOrNull(1)?.lowercase()
        val sha256 = editionSha
            ?: Regex("(?i)sha-?256\\s*[:=]\\s*([a-f0-9]{64})").find(body)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
        val minSdk = Regex("(?i)minSdk\\s*[:=]\\s*(\\d+)").find(body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 26

        return ReleaseUpdateInfo(
            versionCode = versionCode,
            versionName = tag.removePrefix("v"),
            tagName = tag,
            isPrerelease = isPre,
            releaseNotes = body,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            expectedSha256 = sha256,
            minAndroidSdk = minSdk,
            publishedAt = publishedAt
        )
    }

    fun deriveVersionCodeFromTag(tag: String): Int {
        val m = Regex("v?(\\d+)\\.(\\d+)\\.(\\d+)").find(tag) ?: return 0
        val major = m.groupValues[1].toIntOrNull() ?: 0
        val minor = m.groupValues[2].toIntOrNull() ?: 0
        val patch = m.groupValues[3].toIntOrNull() ?: 0
        return major * 10000 + minor * 100 + patch
    }

    fun verifySha256(fileBytes: ByteArray, expectedHex: String): Boolean {
        if (expectedHex.isBlank()) return false
        val actual = WalletCrypto.sha256Hex(fileBytes)
        return actual.equals(expectedHex.trim(), ignoreCase = true)
    }

    /**
     * Full pre-install verification (Section 21 steps 6–8):
     * 1. SHA-256 checksum matches expected release hash.
     * 2. Downloaded APK package name matches installed package.
     * 3. Downloaded APK signing certificate SHA-256 matches installed app certificate.
     * 4. Downloaded APK versionCode is strictly greater than installed versionCode.
     */
    fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSha256: String,
        installedVersionCode: Int
    ): ApkVerificationResult {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            return ApkVerificationResult.Failed("Downloaded APK file is missing or empty")
        }

        val bytes = apkFile.readBytes()
        if (expectedSha256.isNotBlank() && !verifySha256(bytes, expectedSha256)) {
            return ApkVerificationResult.Failed("SHA-256 checksum mismatch. Update aborted for security.")
        }

        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: return ApkVerificationResult.Failed("Unable to read downloaded APK package metadata")

        if (archiveInfo.packageName != context.packageName) {
            return ApkVerificationResult.Failed("APK package name (${archiveInfo.packageName}) does not match installed app (${context.packageName})")
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode
        }
        if (archiveVersionCode <= installedVersionCode) {
            return ApkVerificationResult.Failed("APK versionCode ($archiveVersionCode) is not newer than installed ($installedVersionCode)")
        }

        val installedInfo = pm.getPackageInfo(context.packageName, flags)
        val installedCerts = extractSignerDigests(installedInfo)
        val archiveCerts = extractSignerDigests(archiveInfo)

        if (installedCerts.isEmpty() || archiveCerts.isEmpty() || installedCerts != archiveCerts) {
            return ApkVerificationResult.Failed("Signing certificate mismatch. APK was not signed with the trusted Wallet release key.")
        }

        return ApkVerificationResult.Verified
    }

    private fun extractSignerDigests(info: android.content.pm.PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { si ->
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return signatures.orEmpty().map { sig -> WalletCrypto.sha256Hex(sig.toByteArray()) }.toSet()
    }
}
