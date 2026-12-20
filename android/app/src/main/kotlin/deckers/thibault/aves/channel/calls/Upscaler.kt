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
 * same tensor scaled by [scale] (4 for the RealESRGAN x4 models). Input sizes are
 * dynamic, so the image is cut into tiles: each tile is read with a small halo of
 * neighbouring pixels, and only the core of the upscaled tile is copied back. That
 * keeps peak memory to one tile's tensors instead of the whole image, which matters
 * on a 4 GB phone, and leaves no visible seams because the halo gives the model the
 * context its convolutions need at the tile edges.
 */
object Upscaler {
    /** Input tile edge in pixels. Output per tile is [TILE] * scale. */
    private const val TILE = 192

    /** Pixels of context read around each tile and discarded after inference. */
    private const val HALO = 8

    /**
     * Long edge cap for the source image. At scale 4 this bounds the output at
     * 3072 px and keeps both the output bitmap and its int buffer near 37 MB.
     */
    const val MAX_INPUT_EDGE = 768

    class Result(
        val bitmap: Bitmap,
        val scale: Int,
        val tiles: Int,
    )

    fun upscale(
        source: Bitmap,
        modelPath: String,
        scale: Int,
        onTile: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Result {
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val session = env.createSession(modelPath, options)
        try {
            val inputName = session.inputNames.first()
            val outputName = session.outputNames.first()

            val width = source.width
            val height = source.height
            val outWidth = width * scale
            val outHeight = height * scale
            val outPixels = IntArray(outWidth * outHeight)

            val tilesX = (width + TILE - 1) / TILE
            val tilesY = (height + TILE - 1) / TILE
            val total = tilesX * tilesY
            var done = 0

            for (ty in 0 until tilesY) {
                for (tx in 0 until tilesX) {
                    val coreX = tx * TILE
                    val coreY = ty * TILE
                    val coreW = minOf(TILE, width - coreX)
                    val coreH = minOf(TILE, height - coreY)

                    // Region read for this tile, extended by the halo where the image allows.
                    val readX = maxOf(0, coreX - HALO)
                    val readY = maxOf(0, coreY - HALO)
                    val readW = minOf(width, coreX + coreW + HALO) - readX
                    val readH = minOf(height, coreY + coreH + HALO) - readY

                    val region = IntArray(readW * readH)
                    source.getPixels(region, 0, readW, readX, readY, readW, readH)

                    val plane = readW * readH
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
                        longArrayOf(1, 3, readH.toLong(), readW.toLong()),
                    )
                    try {
                        // The result owns the output tensor: read it inside this block.
                        // Closing the result closes the tensor, which is why reading the
                        // buffer afterwards threw "Trying to use a closed OnnxValue".
                        session.run(mapOf(inputName to tensor)).use { outputs ->
                            val outputTensor = outputs.get(0) as OnnxTensor
                            val buffer = outputTensor.floatBuffer
                            val outPlane = readW * scale * readH * scale
                            // Copy only the core area into the destination, skipping the halo.
                            val skipX = (coreX - readX) * scale
                            val skipY = (coreY - readY) * scale
                            val coreOutW = coreW * scale
                            val rowWidth = readW * scale
                            for (y in 0 until coreH * scale) {
                                val srcRow = (skipY + y) * rowWidth + skipX
                                val dstRow = (coreY * scale + y) * outWidth + coreX * scale
                                for (x in 0 until coreOutW) {
                                    val r = toByte(buffer.get(srcRow + x))
                                    val g = toByte(buffer.get(outPlane + srcRow + x))
                                    val b = toByte(buffer.get(2 * outPlane + srcRow + x))
                                    outPixels[dstRow + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                                }
                            }
                        }
                    } finally {
                        tensor.close()
                    }

                    done++
                    onTile(done, total)
                }
            }

            val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
            out.setPixels(outPixels, 0, outWidth, 0, 0, outWidth, outHeight)
            return Result(out, scale, total)
        } finally {
            session.close()
        }
    }

    private fun toByte(value: Float): Int {
        val v = (value * 255f + .5f).toInt()
        return if (v < 0) 0 else if (v > 255) 255 else v
    }
}
