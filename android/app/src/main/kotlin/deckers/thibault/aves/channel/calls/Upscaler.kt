package deckers.thibault.aves.channel.calls

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.nio.FloatBuffer

/**
 * Tiled Real-ESRGAN style upscaling through ONNX Runtime.
 *
 * The model takes one NCHW float tensor of RGB values in [0, 1] and returns the
 * same tensor at [NATIVE_SCALE] times the size. Input sizes are dynamic, so the
 * image is cut into tiles: each tile is read with a small halo of neighbouring
 * pixels, and only the core of the upscaled tile is copied back. That keeps peak
 * memory to one tile's tensors instead of the whole image, which matters on a
 * 4 GB phone, and leaves no visible seams because the halo gives the model the
 * context its convolutions need at the tile edges.
 *
 * The model is a 4x one, but the user can ask for other factors. Rather than
 * running the model again at a different size, the 4x result of each tile is
 * resampled straight into the requested factor while it is copied out: 2x and 3x
 * are the model's own detail, sampled down, and they cost the memory of the
 * smaller output rather than of a 4x one.
 */
object Upscaler {
    /** Input tile edge in pixels. The model reads one tile of this size at a time. */
    private const val TILE = 192

    /** Pixels of context read around each tile and discarded after inference. */
    private const val HALO = 8

    /** Every tile the model sees is this square, edges included, so it is one shape. */
    private const val PAD = TILE + 2 * HALO

    /** What the bundled model actually does. Every other factor is derived from it. */
    const val NATIVE_SCALE = 4

    /** The factors the app offers. 8x is two passes, so it costs much more. */
    val TARGET_SCALES = intArrayOf(2, 3, 4, 8)

    class Result(
        val bitmap: Bitmap,
        val scale: Int,
        val tiles: Int,
    )

    /**
     * Upscales [source] to [targetScale] times its size.
     *
     * The caller owns the memory budget: [maxOutputPixels] is the most the device
     * can hold for this operation, and it is checked before anything large is
     * allocated so a photo that cannot fit fails with a sentence instead of an
     * out-of-memory kill.
     */
    fun upscale(
        source: Bitmap,
        modelPath: String,
        targetScale: Int,
        maxOutputPixels: Long,
        onTile: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Result {
        require(targetScale in 1..8) { "unsupported scale $targetScale" }
        val width = source.width
        val height = source.height
        val outWidth = width * targetScale
        val outHeight = height * targetScale
        val outPixels = outWidth.toLong() * outHeight
        if (outPixels > maxOutputPixels) {
            throw IllegalStateException(
                "at ${targetScale}x this photo would be $outWidth x $outHeight, which is more than this phone can hold",
            )
        }

        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val session = env.createSession(modelPath, options)
        val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        try {
            val inputName = session.inputNames.first()
            val outputName = session.outputNames.first()

            val tilesX = (width + TILE - 1) / TILE
            val tilesY = (height + TILE - 1) / TILE
            val total = tilesX * tilesY
            var done = 0
            // 4x pixels per output pixel, so a 4x model can serve any smaller factor.
            val step = NATIVE_SCALE.toDouble() / targetScale

            for (ty in 0 until tilesY) {
                for (tx in 0 until tilesX) {
                    val coreX = tx * TILE
                    val coreY = ty * TILE
                    val coreW = minOf(TILE, width - coreX)
                    val coreH = minOf(TILE, height - coreY)

                    // Every tile is read at exactly [PAD] x [PAD], with the
                    // window nudged inside the photo and the pixels past its
                    // edges repeated. Two reasons: the model then sees one input
                    // shape for the whole run, so the runtime plans and sizes its
                    // buffers once instead of once per edge case, and the halo
                    // never runs short on a tile at the border.
                    val readX = (coreX - HALO).coerceIn(0, maxOf(0, width - PAD))
                    val readY = (coreY - HALO).coerceIn(0, maxOf(0, height - PAD))

                    val region = IntArray(PAD * PAD)
                    for (ry in 0 until PAD) {
                        val sy = (readY + ry).coerceIn(0, height - 1)
                        val firstX = maxOf(0, -readX)
                        val pastX = minOf(PAD, width - readX)
                        if (pastX > firstX) {
                            source.getPixels(region, ry * PAD + firstX, PAD, readX + firstX, sy, pastX - firstX, 1)
                        }
                        for (rx in 0 until firstX) region[ry * PAD + rx] = region[ry * PAD + firstX]
                        for (rx in maxOf(pastX, firstX) until PAD) region[ry * PAD + rx] = region[ry * PAD + pastX - 1]
                    }

                    val plane = PAD * PAD
                    val input = FloatArray(3 * plane)
                    for (i in 0 until plane) {
                        val pixel = region[i]
                        input[i] = ((pixel shr 16) and 0xFF) / 255f
                        input[plane + i] = ((pixel shr 8) and 0xFF) / 255f
                        input[2 * plane + i] = (pixel and 0xFF) / 255f
                    }

                    val tensor = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(input),
                        longArrayOf(1, 3, PAD.toLong(), PAD.toLong()),
                    )
                    try {
                        session.run(mapOf(inputName to tensor)).use { outputs ->
                            val outputTensor = outputs.get(0) as OnnxTensor
                            val buffer = outputTensor.floatBuffer
                            val tileW4 = PAD * NATIVE_SCALE
                            val tileH4 = PAD * NATIVE_SCALE
                            val outPlane = tileW4 * tileH4

                            val coreOutW = coreW * targetScale
                            val coreOutH = coreH * targetScale
                            val band = IntArray(coreOutW * coreOutH)
                            for (y in 0 until coreOutH) {
                                val gy = ((coreY * targetScale + y) * step) - readY * NATIVE_SCALE
                                for (x in 0 until coreOutW) {
                                    val gx = ((coreX * targetScale + x) * step) - readX * NATIVE_SCALE
                                    val r = sample(buffer, gx, gy, 0, tileW4, tileH4)
                                    val g = sample(buffer, gx, gy, outPlane, tileW4, tileH4)
                                    val b = sample(buffer, gx, gy, 2 * outPlane, tileW4, tileH4)
                                    band[y * coreOutW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                                }
                            }
                            out.setPixels(band, 0, coreOutW, coreX * targetScale, coreY * targetScale, coreOutW, coreOutH)
                        }
                    } finally {
                        tensor.close()
                    }

                    done++
                    onTile(done, total)
                }
            }
            return Result(out, targetScale, total)
        } catch (t: Throwable) {
            out.recycle()
            throw t
        } finally {
            session.close()
        }
    }

    /**
     * One channel of one output pixel, read from the model's 4x tile with bilinear
     * sampling. At 4x the sample lands exactly on a pixel; below that it averages
     * the neighbours instead of picking one, so the smaller factor keeps the
     * model's detail without aliasing it.
     */
    private fun sample(buffer: FloatBuffer, fx: Double, fy: Double, offset: Int, width: Int, height: Int): Int {
        val x0 = fx.toInt().coerceIn(0, width - 1)
        val y0 = fy.toInt().coerceIn(0, height - 1)
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val tx = (fx - x0).coerceIn(0.0, 1.0)
        val ty = (fy - y0).coerceIn(0.0, 1.0)
        val p00 = buffer.get(offset + y0 * width + x0)
        val p10 = buffer.get(offset + y0 * width + x1)
        val p01 = buffer.get(offset + y1 * width + x0)
        val p11 = buffer.get(offset + y1 * width + x1)
        val top = p00 + (p10 - p00) * tx
        val bottom = p01 + (p11 - p01) * tx
        return toByte(top + (bottom - top) * ty)
    }

    private fun toByte(value: Double): Int {
        val v = (value * 255.0 + .5).toInt()
        return if (v < 0) 0 else if (v > 255) 255 else v
    }
}
