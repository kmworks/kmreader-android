package com.kmworks.kmreader.core.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Decodes the GitHub release payload; every field the check does not use is ignored. */
internal val UpdateJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
}

/** The subset of `GET /repos/{owner}/{repo}/releases/latest` the update check reads. */
@Serializable
internal data class UpdateReleaseDto(
    @SerialName("tag_name") val tagName: String,
    @SerialName("name") val name: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<UpdateAssetDto> = emptyList(),
) {
    @Serializable
    data class UpdateAssetDto(
        val name: String,
        @SerialName("browser_download_url") val downloadUrl: String = "",
    )
}

/** A published release newer than the installed build: what to show and where to get it. */
data class UpdateInfo(
    /** Release version without the tag's `v`, e.g. `1.3.0`. */
    val version: String,
    val title: String? = null,
    /** Release notes as the release body carries them (markdown). */
    val notes: String? = null,
    /** GitHub release page; the fallback when the release has no APK asset. */
    val releaseUrl: String? = null,
    /** Direct APK download for the device ABI, or the universal asset when no split matches. */
    val downloadUrl: String? = null,
    val publishedAt: String? = null,
)

/** Maps a release payload to [UpdateInfo], or null when its tag is not a readable version. */
internal fun UpdateReleaseDto.toUpdateInfo(supportedAbis: List<String> = emptyList()): UpdateInfo? {
    val version = AppVersion.parse(tagName) ?: return null
    val versionName = tagName.trim().removePrefix("v").removePrefix("V")
    // SUPPORTED_ABIS is ordered by device preference. Split assets intentionally use a prefix the
    // old updater did not match: an old install must keep selecting the universal APK, never an
    // arbitrary ABI. Exact names also prevent checksums or another version from becoming the URL.
    val apk = supportedAbis.asSequence()
        .mapNotNull { abi -> assets.findApk("kmreader-$abi-$versionName") }
        .firstOrNull()
        ?: assets.findApk("kmreader-android-$versionName")
    return UpdateInfo(
        version = versionName,
        title = name?.takeIf { it.isNotBlank() },
        notes = body?.takeIf { it.isNotBlank() },
        releaseUrl = htmlUrl?.takeIf { it.isNotBlank() },
        downloadUrl = apk?.downloadUrl,
        publishedAt = publishedAt,
    ).takeIf { version.segments.isNotEmpty() }
}

private fun List<UpdateReleaseDto.UpdateAssetDto>.findApk(stem: String): UpdateReleaseDto.UpdateAssetDto? =
    firstOrNull { asset ->
        (asset.name.equals("$stem.apk", ignoreCase = true) ||
            asset.name.equals("$stem-debug.apk", ignoreCase = true)) &&
            asset.downloadUrl.isNotBlank()
    }
