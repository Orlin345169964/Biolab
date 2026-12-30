package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.DetectedObjectItem
import com.example.data.VisionAnalysisResult
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "BioSenseAiRepo"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class BioSenseAiRepository {

    private val visionSchema = Schema.obj(
        properties = mapOf(
            "sceneSummary" to Schema.string(description = "One concise sentence describing what is visible in the camera frame"),
            "detectedObjects" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Short object or subject name"),
                        "position" to Schema.string(description = "Where it appears, e.g. center, left, background"),
                        "note" to Schema.string(description = "Brief observable detail or state")
                    )
                ),
                description = "Up to 6 prominent objects, people, or instruments visible"
            ),
            "alertFlag" to Schema.boolean(description = "True if something unusual, hazardous, or worth triggering an alert is observed"),
            "recommendedResponse" to Schema.string(description = "Short practical response or observation (under 18 words)")
        )
    )

    private fun createTextModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are BioSense Lab's concise real-time sensor & vision analyst. " +
                        "Respond directly in plain English (2 to 4 crisp sentences). " +
                        "Describe patterns in heart rate (PPG), breathing cadence, sound dBFS, proximity, motion, and any attached frame. " +
                        "Never diagnose medical conditions; note when readings look noisy or need better sensor placement."
                )
            }
        )

    private fun createVisionModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = visionSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "Inspect the camera frame and live telemetry context. " +
                        "Identify prominent visible objects accurately and keep every text field brief and factual."
                )
            }
        )

    private val primaryTextModel by lazy {
        createTextModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }

    private val fallbackTextModel by lazy {
        createTextModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL)
    }

    private val primaryVisionModel by lazy {
        createVisionModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW)
    }

    private val fallbackVisionModel by lazy {
        createVisionModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                block(primary, PRIMARY_MODEL_NAME)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) {
            block(fallback, FALLBACK_MODEL_NAME)
        }
    }

    suspend fun streamSampleAnalysis(
        sampleSummary: String,
        userQuestion: String,
        frameBitmap: Bitmap?,
        onChunk: (accumulatedText: String, modelName: String) -> Unit
    ): Triple<String, String, Long> {
        val startMs = System.currentTimeMillis()
        val promptContent = content {
            if (frameBitmap != null && !frameBitmap.isRecycled) {
                image(frameBitmap)
            }
            text(
                buildString {
                    appendLine("Live Phone Sensor Snapshot:")
                    appendLine(sampleSummary)
                    appendLine()
                    append("User request: ")
                    append(userQuestion.ifBlank { "Summarize what stands out in this sample and suggest one useful trigger rule." })
                }
            )
        }

        val (fullText, usedModel) = runWithFallback(
            primary = primaryTextModel,
            fallback = fallbackTextModel
        ) { model, modelName ->
            val accumulated = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString(), modelName)
                }
            }
            accumulated.toString() to modelName
        }

        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        return Triple(fullText, usedModel, elapsedMs)
    }

    suspend fun analyzeVisionFrame(
        frameBitmap: Bitmap,
        telemetryContext: String
    ): VisionAnalysisResult {
        val startMs = System.currentTimeMillis()
        val promptContent = content {
            image(frameBitmap)
            text(
                "Analyze this live camera frame for visible objects and scene state.\n" +
                    "Current sensor readings: $telemetryContext"
            )
        }

        val (rawJson, usedModel) = runWithFallback(
            primary = primaryVisionModel,
            fallback = fallbackVisionModel
        ) { model, modelName ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString() to modelName
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Vision model returned an empty response.")
        }

        val json = JSONObject(rawJson)
        val sceneSummary = json.optString("sceneSummary", "No scene description returned.")
        val alertFlag = json.optBoolean("alertFlag", false)
        val recommendedResponse = json.optString("recommendedResponse", "No action needed.")
        val objArray = json.optJSONArray("detectedObjects")
        val objects = buildList {
            if (objArray != null) {
                for (i in 0 until objArray.length()) {
                    val item = objArray.optJSONObject(i) ?: continue
                    add(
                        DetectedObjectItem(
                            name = item.optString("name", "Object"),
                            position = item.optString("position", "center"),
                            note = item.optString("note", "")
                        )
                    )
                }
            }
        }

        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        return VisionAnalysisResult(
            sceneSummary = sceneSummary,
            detectedObjects = objects,
            alertFlag = alertFlag,
            recommendedResponse = recommendedResponse,
            modelUsed = usedModel,
            latencyMs = elapsedMs,
            timestampMs = System.currentTimeMillis()
        )
    }
}
