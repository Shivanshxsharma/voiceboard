// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ondevice

import android.content.Context
import java.io.File

/** One file of a model, pinned to an exact revision and checked by SHA-256 after download or import. */
data class ModelFile(val name: String, val bytes: Long, val sha256: String, val role: Role) {
    enum class Role { ENCODER, DECODER, TOKENS }
}

/** A Whisper model converted for sherpa-onnx (int8). Downloaded on demand, never bundled. */
data class OnDeviceModel(
    val id: String,
    /** Whisper size name, also the prefix of its files ("tiny-encoder.int8.onnx"). */
    val size: String,
    val repo: String,
    val revision: String,
    val files: List<ModelFile>,
) {
    val totalBytes get() = files.sumOf { it.bytes }
    fun url(file: ModelFile) = "https://huggingface.co/$repo/resolve/$revision/${file.name}"
    /** Page where the user can download the files in a browser (the offline build can't download itself). */
    val pageUrl get() = "https://huggingface.co/$repo/tree/$revision"
    fun file(role: ModelFile.Role) = files.first { it.role == role }
}

object OnDeviceModels {
    private const val TOKENS_SHA = "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"
    private const val TOKENS_BYTES = 816_730L

    private fun whisper(size: String, revision: String, encoder: Pair<Long, String>, decoder: Pair<Long, String>) = OnDeviceModel(
        id = "whisper-$size",
        size = size,
        repo = "csukuangfj/sherpa-onnx-whisper-$size",
        revision = revision,
        files = listOf(
            ModelFile("$size-encoder.int8.onnx", encoder.first, encoder.second, ModelFile.Role.ENCODER),
            ModelFile("$size-decoder.int8.onnx", decoder.first, decoder.second, ModelFile.Role.DECODER),
            ModelFile("$size-tokens.txt", TOKENS_BYTES, TOKENS_SHA, ModelFile.Role.TOKENS),
        ),
    )

    /** Checked against Hugging Face on 2026-11-29 (OpenAI Whisper, MIT licence; sherpa-onnx export). */
    val all = listOf(
        whisper(
            "tiny", "65176e2deb88badc814a94058666cadccc29b61c",
            12_937_772L to "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434",
            89_855_401L to "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925",
        ),
        whisper(
            "base", "bb53ee204431c90d314c1cc08d28d23e5b7927cc",
            29_120_534L to "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11",
            130_672_026L to "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d",
        ),
        whisper(
            "small", "8f3c18b358db4d1f2fc1eae49d75cd20989e4309",
            112_442_483L to "4cbe7b22fa9026b843b60a68640c747de05bafb1a11b57edc0e66c232d9f33a9",
            262_226_114L to "acad50b5c782696e91b55914cc5ab4f756f1532f76e22aa6fc615f39fb69a8ee",
        ),
    )

    fun get(id: String?) = all.firstOrNull { it.id == id }

    /** Models live in no-backup, credential-encrypted app storage. */
    fun dir(context: Context, model: OnDeviceModel) = File(File(context.noBackupFilesDir, "models"), model.id)

    /** Installed = every file present with the expected size (hashes are checked when the files arrive). */
    fun isInstalled(context: Context, model: OnDeviceModel): Boolean {
        val dir = dir(context, model)
        return model.files.all { File(dir, it.name).length() == it.bytes }
    }

    fun installed(context: Context) = all.filter { isInstalled(context, it) }
}
