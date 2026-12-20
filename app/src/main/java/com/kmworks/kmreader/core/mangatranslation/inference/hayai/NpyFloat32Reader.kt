package com.kmworks.kmreader.core.mangatranslation.inference.hayai

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Minimal NumPy v1/v2 little-endian float32 2-D array reader for pos_embedding.npy. */
object NpyFloat32Reader {
    data class Matrix(val rows: Int, val columns: Int, val values: FloatArray)

    fun read(bytes: ByteArray): Matrix {
        require(bytes.size > 10 && bytes.copyOfRange(0, 6).contentEquals(byteArrayOf(0x93.toByte(), 0x4E, 0x55, 0x4D, 0x50, 0x59)))
        val major = bytes[6].toInt() and 0xFF
        val headerLength = when (major) {
            1 -> (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
            else -> ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
        }
        val headerStart = if (major == 1) 10 else 12
        val header = String(bytes, headerStart, headerLength, Charsets.US_ASCII)
        require(header.contains("'descr': '<f4'") || header.contains("\"descr\": \"<f4\""))
        require(header.contains("'fortran_order': False") || header.contains("\"fortran_order\": False"))
        val shape = Regex("\\((\\d+),\\s*(\\d+)\\)").find(header)
            ?: throw IllegalArgumentException("NPY shape is not 2-D")
        val rows = shape.groupValues[1].toInt()
        val columns = shape.groupValues[2].toInt()
        val dataStart = headerStart + headerLength
        require(rows > 0 && columns > 0 && bytes.size - dataStart == rows * columns * 4)
        val buffer = ByteBuffer.wrap(bytes, dataStart, rows * columns * 4).order(ByteOrder.LITTLE_ENDIAN)
        return Matrix(rows, columns, FloatArray(rows * columns) { buffer.float })
    }
}
