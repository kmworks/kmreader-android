package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.inference.ModelDownloadRetryPolicy
import com.kmworks.kmreader.core.mangatranslation.inference.ModelDownloadWorker
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDownloadRetryPolicyTest {
    @Test
    fun `network failures retry only within attempt budget`() {
        val error = IOException("connection reset")
        assertTrue(ModelDownloadRetryPolicy.shouldRetry(error, 0))
        assertFalse(ModelDownloadRetryPolicy.shouldRetry(error, ModelDownloadWorker.MAX_RETRIES))
    }

    @Test
    fun `server http failures retry but client http failures do not`() {
        assertTrue(ModelDownloadRetryPolicy.shouldRetry(httpError(503), 0))
        assertFalse(ModelDownloadRetryPolicy.shouldRetry(httpError(404), 0))
    }

    @Test
    fun `integrity and unknown failures are terminal`() {
        val checksum = ModelDownloadException(
            R.string.manga_translation_error_model_checksum_mismatch,
            listOf("model.onnx"),
        )
        assertFalse(ModelDownloadRetryPolicy.shouldRetry(checksum, 0))
        assertFalse(ModelDownloadRetryPolicy.shouldRetry(IllegalStateException("bad model"), 0))
    }

    private fun httpError(code: Int) = ModelDownloadException(
        R.string.manga_translation_error_download_http,
        listOf(code, "model.onnx"),
    )
}
