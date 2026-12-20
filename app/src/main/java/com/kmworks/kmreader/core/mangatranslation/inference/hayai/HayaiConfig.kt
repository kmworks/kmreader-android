package com.kmworks.kmreader.core.mangatranslation.inference.hayai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class HayaiConfig(
    @SerialName("bos_token_id") val bosTokenId: Int = 16001,
    @SerialName("eos_token_id") val eosTokenId: Int = 16002,
    @SerialName("pad_token_id") val padTokenId: Int = 16000,
    @SerialName("patch_size") val patchSize: Int = 16,
    @SerialName("min_patches") val minPatches: Int = 64,
    @SerialName("max_scale") val maxScale: Double = 4.0,
    @SerialName("pad_to_multiple_of") val padToMultipleOf: Int = 8,
    @SerialName("text_rope_offset") val textRopeOffset: Double = 64.0,
) {
    init {
        require(patchSize > 0 && patchSize * patchSize * 3 == VISION_DIMENSION)
        require(minPatches > 0 && maxScale > 0 && padToMultipleOf > 0)
    }

    companion object {
        const val VISION_DIMENSION = 768
        const val MAX_NEW_TOKENS = 128
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): HayaiConfig = json.decodeFromString(HayaiConfig.serializer(), text)
    }
}
