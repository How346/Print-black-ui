package com.vani.offlineassistant.voice

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException

class VoskVoiceController(private val context: Context) {

    private var model: Model? = null
    private var speechService: SpeechService? = null

    val isModelLoaded: Boolean
        get() = model != null

    fun initModel(
        onReady: () -> Unit,
        onMissingOrError: (String) -> Unit
    ) {
        if (model != null) {
            onReady()
            return
        }

        // Verify assets/model-offline exists before unpacking
        val assetList = try {
            context.assets.list(ASSET_MODEL_DIR)
        } catch (_: Exception) {
            null
        }

        if (assetList.isNullOrEmpty()) {
            onMissingOrError("Offline speech model not bundled in assets/$ASSET_MODEL_DIR. Build via GitHub Actions to auto-bundle Vosk model, or type commands below.")
            return
        }

        StorageService.unpack(
            context,
            ASSET_MODEL_DIR,
            "vani-vosk-model",
            StorageService.Callback<Model> { unpackedModel ->
                model = unpackedModel
                onReady()
            },
            StorageService.Callback<IOException> { ex ->
                onMissingOrError(ex.message ?: "Failed to unpack offline Vosk model.")
            }
        )
    }

    fun startListening(
        onPartial: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        val loadedModel = model ?: run {
            onError("Offline voice model ready nahi hai.")
            return false
        }

        stopListening()

        return try {
            val recognizer = Recognizer(loadedModel, 16000.0f)
            speechService = SpeechService(recognizer, 16000.0f).apply {
                startListening(object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val partial = extractJsonField(hypothesis, "partial")
                        if (partial.isNotBlank()) onPartial(partial)
                    }

                    override fun onResult(hypothesis: String?) {
                        val text = extractJsonField(hypothesis, "text")
                        if (text.isNotBlank()) {
                            stopListening()
                            onFinalResult(text)
                        }
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        val text = extractJsonField(hypothesis, "text")
                        if (text.isNotBlank()) {
                            onFinalResult(text)
                        }
                    }

                    override fun onError(exception: Exception?) {
                        stopListening()
                        onError(exception?.message ?: "Microphone error")
                    }

                    override fun onTimeout() {
                        stopListening()
                    }
                })
            }
            true
        } catch (e: Exception) {
            onError(e.message ?: "Unable to start offline microphone")
            false
        }
    }

    fun stopListening() {
        try {
            speechService?.stop()
            speechService?.shutdown()
        } catch (_: Exception) {
        }
        speechService = null
    }

    fun release() {
        stopListening()
        try {
            model?.close()
        } catch (_: Exception) {
        }
        model = null
    }

    private fun extractJsonField(json: String?, key: String): String {
        if (json.isNullOrBlank()) return ""
        return try {
            JSONObject(json).optString(key, "").trim()
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        const val ASSET_MODEL_DIR = "model-offline"
    }
}
