package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.hayai.BilinearResizer
import com.kmworks.kmreader.core.mangatranslation.inference.hayai.HayaiConfig
import com.kmworks.kmreader.core.mangatranslation.inference.hayai.HayaiPreprocessor
import com.kmworks.kmreader.core.mangatranslation.inference.hayai.HayaiTokenizer
import com.kmworks.kmreader.core.mangatranslation.inference.hayai.NpyFloat32Reader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

class HayaiComponentsTest {
    @Test
    fun `config parses the published ONNX metadata`() {
        val config = HayaiConfig.parse(
            """{"bos_token_id":16001,"eos_token_id":16002,"pad_token_id":16000,"patch_size":16,"min_patches":64,"max_scale":4.0,"pad_to_multiple_of":8,"text_rope_offset":64.0}""",
        )
        assertEquals(16001, config.bosTokenId)
        assertEquals(8, config.padToMultipleOf)
    }

    @Test
    fun `npy reader loads little endian float matrices`() {
        val header = "{'descr': '<f4', 'fortran_order': False, 'shape': (1, 2), }"
        val prefix = byteArrayOf(0x93.toByte(), 0x4E, 0x55, 0x4D, 0x50, 0x59, 1, 0, header.length.toByte(), 0)
        val values = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(1.5f).putFloat(-2f).array()
        val matrix = NpyFloat32Reader.read(prefix + header.toByteArray(Charsets.US_ASCII) + values)
        assertEquals(1, matrix.rows)
        assertEquals(2, matrix.columns)
        assertArrayEquals(floatArrayOf(1.5f, -2f), matrix.values, 0f)
    }

    @Test
    fun `naflex target sizes and tiers match the reference examples`() {
        val preprocessor = preprocessor()
        val target = preprocessor.targetSize(100, 200, 128)
        assertEquals(256, target.width)
        assertEquals(128, target.height)
        assertEquals(16, target.gridWidth)
        assertEquals(8, target.gridHeight)
        assertEquals(256, preprocessor.selectPatchTier(100, 200))
        assertEquals(384, preprocessor.selectPatchTier(512, 512))
    }

    @Test
    fun `position interpolation weights are normalized`() {
        val preprocessor = preprocessor()
        val weights = preprocessor.antialiasedWeights(output = 8, input = 16)
        weights.forEach { row -> assertEquals(1f, row.sum(), 1e-4f) }
        val embeds = preprocessor.positionEmbeds(8, 16)
        assertEquals(8 * 16 * 768, embeds.size)
        assertEquals(0f, embeds.sum(), 0f)
    }

    @Test
    fun `byte level tokenizer decodes text and skips special tokens`() {
        val tokenizer = HayaiTokenizer(
            """{"added_tokens":[{"content":"[BOS]","special":true}],"model":{"vocab":{"hello":0,"Ġworld":1,"[BOS]":2}}}""",
        )
        assertEquals("hello world", tokenizer.decode(listOf(0, 1, 2)))
    }

    @Test
    fun `real crop preprocessing matches the Python resized pixels when fixtures are available`() {
        val directory = System.getenv("HAYAI_ONNX_DIR")?.let(::File)
        Assume.assumeTrue(directory?.isDirectory == true)
        val sourceImage = ImageIO.read(File(directory, "crop.png"))
        val expectedImage = ImageIO.read(File(directory, "crop-resized.png"))
        val source = IntArray(sourceImage.width * sourceImage.height) { sourceImage.getRGB(it % sourceImage.width, it / sourceImage.width) }
        val expected = IntArray(expectedImage.width * expectedImage.height) { expectedImage.getRGB(it % expectedImage.width, it / expectedImage.width) }
        val actual = BilinearResizer.resizePixels(
            source, sourceImage.width, sourceImage.height, expectedImage.width, expectedImage.height,
        )
        val differences = actual.indices.map { index ->
            val a = actual[index]
            val e = expected[index]
            listOf(16, 8, 0).maxOf { shift -> kotlin.math.abs(((a shr shift) and 0xFF) - ((e shr shift) and 0xFF)) }
        }
        val mismatch = differences.count { it != 0 }
        assertTrue("maxChannelDelta=${differences.max()}", differences.max() <= 1)
        assertTrue("mismatched pixels=$mismatch/${actual.size}", mismatch < actual.size / 10)

        val config = HayaiConfig.parse(File(directory, "hayai_onnx_config.json").readText())
        val positions = NpyFloat32Reader.read(File(directory, "pos_embedding.npy").readBytes())
        val prepared = HayaiPreprocessor(config, positions).preparePixels(source, sourceImage.width, sourceImage.height)
        assertEquals(384, prepared.patchTier)
        assertArrayEquals(longArrayOf(19, 20), prepared.spatialShapes)
        assertEquals(384, prepared.paddedPatchCount)
        assertEquals(100, prepared.visionTokenCount)

        val tokenizer = HayaiTokenizer(File(directory, "tokenizer.json").readText())
        assertEquals("ファイアパンチになって", tokenizer.decode(listOf(3338, 419, 530, 4296, 715, 4460)))
    }

    private fun preprocessor() = HayaiPreprocessor(
        HayaiConfig(),
        NpyFloat32Reader.Matrix(256, 768, FloatArray(256 * 768)),
    )
}
