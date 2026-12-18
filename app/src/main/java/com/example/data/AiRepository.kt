package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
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

class AiRepository {
    companion object {
        private const val TAG = "AiRepository"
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
            "deadline exceeded"
        )
    }

    private val devotionalSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Inspirational title of the devotional"),
            "scripture" to Schema.string(description = "Bible verse reference and full verse quote"),
            "historicalContext" to Schema.string(description = "Brief historical and theological background of the passage"),
            "reflection" to Schema.string(description = "Deep pastoral spiritual insight and encouragement"),
            "actionSteps" to Schema.array(
                items = Schema.string(),
                description = "3 practical daily steps to live out this message"
            ),
            "prayer" to Schema.string(description = "A heartfelt prayer for the congregation")
        )
    )

    private fun createStructuredConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = devotionalSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun createChatConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStructuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = createStructuredConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackStructuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = createStructuredConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun createChatModel(modelName: String, level: ThinkingLevel, skillLevel: BiblicalSkillLevel): GenerativeModel {
        val instruction = content {
            text(
                """
                You are a biblically sound, warm, and faithful Christian Bible Study Mentor for Will of the Son Ministry.
                Always ground every answer in authentic Scripture (citing exact book, chapter, and verse), historical/canonical context, and historic orthodox Christian theology centered on Jesus Christ.
                Never invent Bible verses or stray from biblical truth.

                The student is currently at:
                Level ${skillLevel.levelNumber}: ${skillLevel.title} (${skillLevel.subtitle} — ${skillLevel.scriptureAnchor}).
                Focus for this skill level: ${skillLevel.focusDescription}

                Tailor your teaching depth, cross-references, and closing reflection question to match Level ${skillLevel.levelNumber} (${skillLevel.title}):
                - Level 1 (Seeker): Clear, warm, jargon-free Gospel clarity; explain biblical terms gently.
                - Level 2 (Disciple): Practical obedience, prayer habits, and concrete application of Jesus' words.
                - Level 3 (Berean): Encourage checking Scripture with Scripture using 2-3 cross-references and context.
                - Level 4 (Worker): Teach sound hermeneutics, original covenant context, and accurate textual handling.
                - Level 5 (Shepherd-Teacher): Deep theological synthesis, apologetic clarity, and how to disciple/teach others.

                Keep responses focused, encouraging, and under 220 words unless asked for more, ending with one thoughtful study question for their level.
                """.trimIndent()
            )
        }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = createChatConfig(level),
            systemInstruction = instruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; falling back to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generateDailyDevotional(topic: String, skillLevel: BiblicalSkillLevel): DevotionalInsight {
        val prompt =
            "Generate a biblically sound Christian devotional and study guide for Will of the Son Ministry on the theme: '$topic'. Tailor the reflection depth to Level ${skillLevel.levelNumber} (${skillLevel.title} — ${skillLevel.scriptureAnchor}: ${skillLevel.focusDescription})."

        val jsonString = runWithFallback(primaryStructuredModel, fallbackStructuredModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty response. Please try again.")
        }

        val json = JSONObject(jsonString)
        val stepsArray = json.optJSONArray("actionSteps")
        val steps = if (stepsArray != null) {
            (0 until stepsArray.length()).mapNotNull { i ->
                stepsArray.optString(i).takeIf { it.isNotBlank() }
            }
        } else {
            emptyList()
        }

        return DevotionalInsight(
            title = json.optString("title", "Walking in Faith"),
            scripture = json.optString("scripture", "Proverbs 3:5-6"),
            historicalContext = json.optString("historicalContext", ""),
            reflection = json.optString("reflection", ""),
            actionSteps = steps,
            prayer = json.optString("prayer", "Lord, guide our steps today in Your grace.")
        )
    }

    suspend fun streamBibleChatReply(
        skillLevel: BiblicalSkillLevel,
        history: List<BibleChatMessage>,
        userMessage: String,
        onStreamingText: (String) -> Unit
    ): String {
        val primaryChatModel = createChatModel("gemini-4-hydrogen", ThinkingLevel.LOW, skillLevel)
        val fallbackChatModel = createChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, skillLevel)

        val chatHistory: List<Content> = history.map { msg ->
            content(if (msg.isUser) "user" else "model") { text(msg.text) }
        }

        val fullReply = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val chat = model.startChat(history = chatHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(userMessage).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onStreamingText(accumulated.toString())
                }
            }
            accumulated.toString()
        }

        if (fullReply.isBlank()) {
            throw IllegalStateException("AI mentor returned an empty response. Please try again.")
        }
        return fullReply
    }
}
