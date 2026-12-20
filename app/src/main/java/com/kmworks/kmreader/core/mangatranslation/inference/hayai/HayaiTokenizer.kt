package com.kmworks.kmreader.core.mangatranslation.inference.hayai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream

/** Greedy-token ByteLevel BPE decoder; encoding/BPE merges are not needed for OCR inference. */
class HayaiTokenizer(jsonText: String) {
    private val tokenBytes = HashMap<Int, ByteArray>()

    init {
        val root = Json.parseToJsonElement(jsonText).jsonObject
        val vocab = root.getValue("model").jsonObject.getValue("vocab").jsonObject
        val special = mutableSetOf("[PAD]", "[UNK]", "[BOS]", "[EOS]", "<pad>", "<bos>", "<eos>", "<unk>")
        (root["added_tokens"] as? JsonArray)?.forEach { element ->
            val token = element as? JsonObject ?: return@forEach
            if (token["special"]?.jsonPrimitive?.booleanOrNull == true) {
                token["content"]?.jsonPrimitive?.contentOrNull?.let(special::add)
            }
        }
        for ((token, idElement) in vocab) {
            if (token in special) continue
            val bytes = ByteArrayOutputStream()
            var offset = 0
            while (offset < token.length) {
                val codePoint = token.codePointAt(offset)
                val byte = BYTE_LEVEL_DECODER[codePoint] ?: break
                bytes.write(byte)
                offset += Character.charCount(codePoint)
            }
            if (offset == token.length) tokenBytes[idElement.jsonPrimitive.int] = bytes.toByteArray()
        }
        require(tokenBytes.isNotEmpty()) { "Hayai tokenizer vocabulary is empty" }
    }

    fun decode(ids: List<Int>): String {
        val bytes = ByteArrayOutputStream()
        ids.forEach { id -> tokenBytes[id]?.let { bytes.write(it, 0, it.size) } }
        var text = String(bytes.toByteArray(), Charsets.UTF_8)
        while (text.endsWith('\uFFFD')) text = text.dropLast(1)
        return text.trim()
    }

    companion object {
        private val BYTE_LEVEL_DECODER: Map<Int, Int> = buildMap {
            val direct = buildList {
                addAll('!'.code..'~'.code)
                addAll(0xA1..0xAC)
                addAll(0xAE..0xFF)
            }
            direct.forEach { put(it, it) }
            val directSet = direct.toSet()
            var next = 0
            for (byte in 0..255) {
                if (byte !in directSet) {
                    put(256 + next, byte)
                    next++
                }
            }
        }
    }
}
