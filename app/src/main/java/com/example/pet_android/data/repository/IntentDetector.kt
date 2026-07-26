package com.example.pet_android.data.repository

import android.util.Log
import com.example.pet_android.BuildConfig
import com.example.pet_android.data.model.Agent
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Detects user intent in group chat — determines which agent(s) the user is
 * talking to by calling the DashScope Qwen API.
 *
 * Mirrors the Electron frontend's intent detection logic:
 * - Uses qwen3.5-flash model via DashScope Responses API
 * - Chains multi-turn context via previous_response_id
 * - Resolves agent IDs from nicknames
 */
class IntentDetector {
    companion object {
        private const val TAG = "IntentDetector"
        private const val API_URL = "https://dashscope.aliyuncs.com/compatible-mode/v1/responses"
        private val API_KEY = BuildConfig.DASHSCOPE_API_KEY
        private const val MODEL = "qwen3.5-flash"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    /** Previous response ID for multi-turn context chaining. */
    private var previousResponseId: String? = null

    /** Nickname → agentId mapping for fuzzy resolution. */
    private val nicknameMap: Map<String, String> = buildNicknameMap()

    private fun buildNicknameMap(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val nicknames = mapOf(
            "aya" to listOf("彩彩", "小彩", "彩酱", "丸山彩", "aya"),
            "chisato" to listOf("小千", "千圣酱", "千圣", "白鹭千圣", "白鷺千聖", "chisato"),
            "kasumi" to listOf("香澄", "小香澄", "香澄酱", "户山香澄", "戸山香澄", "kasumi"),
            "thanos" to listOf("灭霸", "萨诺斯", "thanos", "Thanos", "泰坦")
        )
        for ((agentId, names) in nicknames) {
            map[agentId.lowercase()] = agentId
            val agent = Agent.findById(agentId)
            if (agent != null) map[agent.displayName.lowercase()] = agentId
            for (name in names) {
                map[name.lowercase()] = agentId
            }
        }
        return map
    }

    /**
     * Resolve a raw agent identifier to a valid agentId.
     * Handles agentId, displayName, and nickname.
     */
    private fun resolveAgentId(raw: String): String? {
        val lower = raw.trim().lowercase()
        // Direct match
        nicknameMap[lower]?.let { return it }
        // Partial match
        for ((key, agentId) in nicknameMap) {
            if (lower.contains(key) || key.contains(lower)) return agentId
        }
        return null
    }

    /**
     * Detect which agent(s) the user is talking to in group chat.
     *
     * @param text The user's message
     * @param excludeAgentId Optional agent to exclude from results
     * @return List of target agentIds, empty if no specific target
     */
    suspend fun detectIntent(
        text: String,
        excludeAgentId: String? = null
    ): IntentResult = withContext(Dispatchers.IO) {
        try {
            val agentProfiles = Agent.ALL.joinToString("\n") { agent ->
                val nicks = nicknameMap.entries
                    .filter { it.value == agent.agentId && it.key != agent.agentId }
                    .map { it.key }
                    .take(5)
                "- ID: \"${agent.agentId}\" (${agent.displayName}): nicknames=[${nicks.joinToString(", ")}]"
            }

            val agentIds = Agent.ALL
                .filter { it.agentId != excludeAgentId }
                .map { it.agentId }

            val systemPrompt = """You are an intent router. A user sends a message in a group chat with these virtual characters:
$agentProfiles

Decide which character(s) the user is **talking to** (i.e. who should reply). Rules:
1. Focus on the speaker's intent, not just name mentions — e.g. "彩彩帮我叫一下千圣" is directed at 彩彩, not 千圣.
2. If the user addresses EVERYONE (e.g. "大家", "你们", "所有人", "各位", "everyone"), return ["all"].
3. Return [] ONLY if the message is a vague statement with no clear audience (rare).
4. When in doubt, prefer ["all"] over [] — it's better for everyone to reply than for no one to reply.
Only use IDs from: [${agentIds.joinToString(", ")}] or the special value "all".

Reply with ONLY a JSON object, no extra text:
{"agents":["id1"],"reason":"brief reason"}"""

            // Build request body
            val requestBody = mutableMapOf<String, Any>(
                "model" to MODEL,
                "instructions" to systemPrompt,
                "input" to text,
                "temperature" to 0,
                "max_output_tokens" to 200,
                "enable_thinking" to false
            )
            previousResponseId?.let { requestBody["previous_response_id"] = it }

            Log.d(TAG, "[REQ] text=\"$text\", prev_id=${previousResponseId ?: "(new)"}")

            val jsonBody = gson.toJson(requestBody)
            val request = Request.Builder()
                .url(API_URL)
                .post(jsonBody.toRequestBody("application/json".toMediaType()))
                .addHeader("Authorization", "Bearer $API_KEY")
                .addHeader("x-dashscope-session-cache", "enable")
                .build()

            val response = client.newCall(request).execute()

            if (!response.isSuccessful) {
                val errBody = response.body?.string() ?: ""
                Log.e(TAG, "API error: ${response.code}, body=$errBody")
                // If previous_response_id expired, reset session
                if (response.code == 400 && errBody.contains("previous_response_id")) {
                    Log.w(TAG, "previous_response_id expired, resetting session")
                    previousResponseId = null
                }
                return@withContext IntentResult(ok = false, agents = emptyList(), reason = "API error: ${response.code}")
            }

            val responseBody = response.body?.string() ?: ""
            val data = JsonParser.parseString(responseBody).asJsonObject

            // Save response ID for context chaining
            if (data.has("id")) {
                previousResponseId = data.get("id").asString
            }

            // Extract content from Responses API response
            var content = ""
            if (data.has("output") && data.get("output").isJsonArray) {
                // Format A: output is array
                for (item in data.getAsJsonArray("output")) {
                    val obj = item.asJsonObject
                    if (obj.get("type")?.asString == "message" && obj.has("content")) {
                        for (block in obj.getAsJsonArray("content")) {
                            val blockObj = block.asJsonObject
                            val blockType = blockObj.get("type")?.asString
                            if (blockType == "output_text" || blockType == "text") {
                                content += blockObj.get("text")?.asString ?: ""
                            }
                        }
                    }
                }
            } else if (data.has("output") && data.get("output").isJsonObject) {
                // Format B: output is object
                val output = data.getAsJsonObject("output")
                content = output.get("text")?.asString ?: ""
            }
            if (content.isEmpty() && data.has("choices")) {
                // Format C: chat-completions compatible
                content = data.getAsJsonArray("choices")
                    .get(0).asJsonObject
                    .getAsJsonObject("message")
                    .get("content")?.asString ?: ""
            }

            Log.d(TAG, "[RES] raw_content=$content")

            // Strip think blocks and code fences
            content = content.replace(Regex("<think>[\\s\\S]*?</think>"), "").trim()
            content = content.replace(Regex("```json\\s*"), "").replace(Regex("```\\s*"), "").trim()

            // Parse JSON
            val result = try {
                JsonParser.parseString(content).asJsonObject
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse JSON: $content")
                return@withContext IntentResult(ok = false, agents = emptyList(), reason = "JSON parse failed")
            }

            val rawAgents = if (result.has("agents") && result.get("agents").isJsonArray) {
                result.getAsJsonArray("agents").map { it.asString }
            } else {
                emptyList()
            }

            val reason = result.get("reason")?.asString ?: ""

            // Resolve agent identifiers
            // Handle "all" keyword — means all agents should reply
            if (rawAgents.any { it.trim().lowercase() == "all" }) {
                Log.d(TAG, "[RESULT] 'all' detected, targeting all agents (reason: $reason)")
                val allAgentIds = Agent.ALL
                    .map { it.agentId }
                    .filter { it != excludeAgentId }
                return@withContext IntentResult(ok = true, agents = allAgentIds, reason = reason)
            }

            val resolvedAgents = rawAgents
                .mapNotNull { resolveAgentId(it) }
                .filter { it != excludeAgentId }
                .distinct()

            Log.d(TAG, "[RESULT] raw=$rawAgents -> resolved=$resolvedAgents (reason: $reason)")
            IntentResult(ok = true, agents = resolvedAgents, reason = reason)

        } catch (e: Exception) {
            Log.e(TAG, "detectIntent failed: ${e.message}", e)
            IntentResult(ok = false, agents = emptyList(), reason = e.message ?: "Unknown error")
        }
    }

    /**
     * Reset the intent detection session (clear previous_response_id).
     */
    fun resetSession() {
        previousResponseId = null
        Log.d(TAG, "Session reset")
    }
}

/**
 * Result of intent detection.
 */
data class IntentResult(
    val ok: Boolean,
    val agents: List<String>,
    val reason: String = ""
)
