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
    val edition: String = "standard",
    val minAndroidSdk: Int = 26,
    val publishedAt: String = ""
)

sealed class ApkVerificationResult {
    data object Verified : ApkVerificationResult()
    data class Failed(val reason: String) : ApkVerificationResult()
}

/**
 * Strict GitHub Releases update selector and pre-install APK verifier (Wallet 3.0 hardened):
 * - NEVER falls back to a different edition's APK (Standard vs Auto Capture).
 * - REQUIRES a valid 64-hex SHA-256 digest matching the requested edition.
 * - Verifies SHA-256 checksum, package name, trusted signing certificate digest, and strictly increasing versionCode.
 */
object UpdateVerifier {

    private val json = Json { ignoreUnknownKeys = true }
    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")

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
            channelOk &&
                rel.versionCode > currentVersionCode &&
                deviceSdk >= rel.minAndroidSdk &&
                SHA256_REGEX.matches(rel.expectedSha256)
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
        val edition = preferredEdition.trim().lowercase().ifBlank { "standard" }
        val otherEdition = if (edition == "autocapture") "standard" else "autocapture"

        // Strict edition matching: NEVER fall back to the other edition's APK!
        val exactEditionApk = validApks.firstOrNull { a ->
            val name = a["name"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
            name.contains(edition)
        }
        // Only allow an un-suffixed legacy APK (e.g. `wallet-v2.0.1.apk`) if the release contains NO edition-tagged APKs at all
        val legacyUnsuffixedApk = if (exactEditionApk == null && validApks.none {
                val n = it["name"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                n.contains("standard") || n.contains("autocapture")
            }) {
            validApks.firstOrNull()
        } else null

        val apkAsset = exactEditionApk ?: legacyUnsuffixedApk ?: return null
        val apkName = apkAsset["name"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
        if (apkName.contains(otherEdition)) return null

        val apkUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null
        val apkSize = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L

        val versionCode = Regex("(?i)versionCode\\s*[:=]\\s*(\\d+)").find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: deriveVersionCodeFromTag(tag)

        // Require exact edition-specific SHA-256 when edition-specific digests exist; never cross-match the other edition's digest!
        val editionSha = Regex("(?i)${Regex.escape(edition)}[-_ ]*sha-?256\\s*[:=]\\s*([a-f0-9]{64})")
            .find(body)?.groupValues?.getOrNull(1)?.lowercase()
        val otherEditionShaPresent = Regex("(?i)${Regex.escape(otherEdition)}[-_ ]*sha-?256\\s*[:=]\\s*([a-f0-9]{64})")
            .containsMatchIn(body)
        val genericSha = if (!otherEditionShaPresent) {
            Regex("(?i)(?:^|\\n)\\s*[-*]?\\s*sha-?256\\s*[:=]\\s*([a-f0-9]{64})")
                .find(body)?.groupValues?.getOrNull(1)?.lowercase()
        } else null

        val sha256 = editionSha ?: genericSha ?: return null
        if (!SHA256_REGEX.matches(sha256)) return null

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
            edition = edition,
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
        val trimmed = expectedHex.trim()
        if (!SHA256_REGEX.matches(trimmed)) return false
        val actual = WalletCrypto.sha256Hex(fileBytes)
        return actual.equals(trimmed, ignoreCase = true)
    }

    /**
     * Full pre-install verification:
     * 1. Mandatory 64-hex SHA-256 checksum matches expected release digest.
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
        if (!SHA256_REGEX.matches(expectedSha256.trim())) {
            return ApkVerificationResult.Failed("Missing or malformed SHA-256 release digest. Update aborted for security.")
        }

        val bytes = apkFile.readBytes()
        if (!verifySha256(bytes, expectedSha256)) {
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
