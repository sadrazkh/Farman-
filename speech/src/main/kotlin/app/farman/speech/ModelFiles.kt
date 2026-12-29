package app.farman.speech

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * One gzipped model of the app. [size] is that of the unpacked file. [version] changes with the content: it is part of
 * the file's name, so an update of the app never loads the previous model.
 */
internal data class ModelAsset(val asset: String, val name: String, val version: String, val size: Long) {
    val fileName get() = "$name-$version"
}

internal class NoSpace : IOException()

/** The unpacked models in [dir], which belongs to this class alone. */
internal class ModelFiles(private val dir: File, private val open: (asset: String) -> InputStream) {

    /** The files of [models] in the same order, unpacked where one is missing or was cut short. */
    fun unpack(models: List<ModelAsset>): List<File> {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        // earlier versions, and what a power cut left behind
        val wanted = models.map { it.fileName }
        dir.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
        return models.map(::unpack)
    }

    /** For files that have the right size but cannot be loaded. */
    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun unpack(model: ModelAsset): File {
        val file = File(dir, model.fileName)
        if (file.length() == model.size) return file
        file.delete()
        if (dir.usableSpace < model.size + SPARE_BYTES) throw NoSpace()
        val temp = File(dir, "${model.fileName}.tmp")
        try {
            FileOutputStream(temp).use { out ->
                // GZIPInputStream checks the content's CRC when it reaches the end
                GZIPInputStream(open(model.asset), BUFFER).use { it.copyTo(out, BUFFER) }
                // on the disk before the name says it is complete
                out.fd.sync()
            }
            if (temp.length() != model.size) throw IOException("${model.asset}: ${temp.length()} bytes")
            if (!temp.renameTo(file)) throw IOException("cannot rename $temp")
        } finally {
            temp.delete()
        }
        return file
    }

    private companion object {
        const val BUFFER = 1 shl 16
        const val SPARE_BYTES = 10L shl 20
    }
}

internal val ASR_MODEL = ModelAsset("asr/fa.tzf.gzip", "fa.tzf", "a80a02ad", 40_114_515)
internal val VAD_MODEL = ModelAsset("asr/silero_vad.onnx.gzip", "silero_vad.onnx", "f6f4407b", 2_204_103)
