package com.kmworks.kmreader.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSourceLicensesTest {

    @Test
    fun `each license has a unique id, a source URL and a full notice`() {
        assertEquals(openSourceLicenses.size, openSourceLicenses.map { it.id }.toSet().size)
        openSourceLicenses.forEach { license ->
            assertTrue(license.name.isNotBlank())
            assertTrue(license.sourceUrl.startsWith("https://"))
            // A detail page must show the license text, not just the SPDX identifier.
            assertTrue("${license.id} has no full notice", license.notice.length > 500)
        }
    }

    @Test
    fun `native upscaling and archive dependencies are listed`() {
        val ids = openSourceLicenses.map { it.id }.toSet()
        listOf(
            "waifu2x",
            "waifu2x-ncnn-vulkan",
            "mihon-img-upscale",
            "ncnn",
            "glslang",
            "llvm-openmp",
            "libarchive",
            "libarchive-android",
            "jsoup",
            "coil",
            "okhttp",
            "retrofit",
            "hilt",
        ).forEach { assertTrue("$it is missing", it in ids) }
    }

    @Test
    fun `manga translation runtimes models and metadata directory are listed`() {
        val ids = openSourceLicenses.map { it.id }.toSet()
        listOf(
            "onnxruntime",
            "tensorflow-lite",
            "manga-ocr",
            "comic-text-bubble-detector",
            "kemolate-ocr",
            "hayai-ocr",
            "koharu-layout-highres",
            "models-dev",
        ).forEach { assertTrue("$it is missing", it in ids) }
    }
}
