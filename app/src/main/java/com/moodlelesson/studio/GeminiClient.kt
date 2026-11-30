package com.moodlelesson.studio

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class LessonSection(
    val tabLabel: String,
    val heading: String,
    val summary: String,
    val points: List<String>,
    val examples: List<String>
)

data class LessonQuiz(
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String
)

data class GeneratedLesson(
    val grade: String,
    val subject: String,
    val week: String,
    val lessonTitle: String,
    val scormTitle: String,
    val subtitle: String,
    val objectives: List<String>,
    val sections: List<LessonSection>,
    val quiz: LessonQuiz,
    val assignmentTitle: String,
    val assignmentDescription: String,
    val forumTitle: String,
    val forumPrompt: String,
    val posterPrompt: String
)

object GeminiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private fun buildSchema(): JSONObject {
        val sectionProps = JSONObject()
            .put("tabLabel", JSONObject().put("type", "string"))
            .put("heading", JSONObject().put("type", "string"))
            .put("summary", JSONObject().put("type", "string"))
            .put("points", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
            .put("examples", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))

        val quizProps = JSONObject()
            .put("question", JSONObject().put("type", "string"))
            .put("options", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
            .put("correctIndex", JSONObject().put("type", "integer"))
            .put("explanation", JSONObject().put("type", "string"))

        val props = JSONObject()
            .put("grade", JSONObject().put("type", "string"))
            .put("subject", JSONObject().put("type", "string"))
            .put("week", JSONObject().put("type", "string"))
            .put("lessonTitle", JSONObject().put("type", "string"))
            .put("scormTitle", JSONObject().put("type", "string"))
            .put("subtitle", JSONObject().put("type", "string"))
            .put("objectives", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
            .put("sections", JSONObject().put("type", "array").put("items", JSONObject()
                .put("type", "object")
                .put("properties", sectionProps)
                .put("required", JSONArray(listOf("tabLabel", "heading", "summary", "points", "examples")))))
            .put("quiz", JSONObject()
                .put("type", "object")
                .put("properties", quizProps)
                .put("required", JSONArray(listOf("question", "options", "correctIndex", "explanation"))))
            .put("assignmentTitle", JSONObject().put("type", "string"))
            .put("assignmentDescription", JSONObject().put("type", "string"))
            .put("forumTitle", JSONObject().put("type", "string"))
            .put("forumPrompt", JSONObject().put("type", "string"))
            .put("posterPrompt", JSONObject().put("type", "string"))

        return JSONObject()
            .put("type", "object")
            .put("properties", props)
            .put("required", JSONArray(listOf(
                "grade", "subject", "week", "lessonTitle", "scormTitle", "subtitle",
                "objectives", "sections", "quiz", "assignmentTitle", "assignmentDescription",
                "forumTitle", "forumPrompt", "posterPrompt"
            )))
    }

    fun generateLessonFromPdf(apiKey: String, pdfBytes: ByteArray): GeneratedLesson {
        val pdfBase64 = Base64.encodeToString(pdfBytes, Base64.NO_WRAP)
        val prompt = """
            أنت معلم خبير ومصمم تعليمي مبدع.
            اقرأ ملف الـ PDF المرفق بدقة، واستخرج منه خطة تعليمية متكاملة مناسبة لعمر الطلاب وبأسلوب واضح على شاشات الجوال:
            1. week: اسم الأسبوع فقط بدون اسم المادة مثل (الأسبوع التاسع) أو (الأسبوع الحادي عشر).
            2. شرح تفاعلي (SCORM) مقسّم إلى 2-3 أقسام واضحة جداً، مع أمثلة من البطاقة، وسؤال واحد بسيط فقط للتحقق من الفهم.
            3. واجب يحتوي على سؤالين فقط من صميم الدرس، بصياغة قصيرة واضحة ليسلّم الطالب إجابته نصياً.
            4. منتدى نقاش بسؤال تفاعلي ممتع يشارك فيه الطلاب ويردون على بعضهم.
            5. posterPrompt بالإنجليزية لتوليد بوستر كرتوني تعليمي جميل بنسبة 16:9 يضم لافتة عربية واضحة فيها عنوان الأسبوع وعنوان الدرس فقط، ويُظهر طلاباً كرتونيين بعمر مناسب تماماً للصف الدراسي وبمشهد يناسب الدرس، مع منع ظهور أي معلم أو معلمة ومنع استخدام الحيوانات كشخصيات.
        """.trimIndent()

        val inputArray = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(JSONObject().put("type", "document").put("data", pdfBase64).put("mime_type", "application/pdf"))

        val body = JSONObject()
            .put("model", "gemini-3.8-flash")
            .put("input", inputArray)
            .put("response_format", JSONObject()
                .put("type", "text")
                .put("mime_type", "application/json")
                .put("schema", buildSchema()))

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/interactions")
            .addHeader("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { res ->
            val raw = res.body?.string() ?: throw IllegalStateException("Empty response")
            if (!res.isSuccessful) throw IllegalStateException("Gemini API Error (${res.code}): $raw")
            val json = JSONObject(raw)
            val text = extractOutputText(json)
            return parseLesson(JSONObject(text))
        }
    }

    fun generatePosterImage(apiKey: String, posterPrompt: String, outFile: File): File {
        val enforced = "$posterPrompt\n\nIMPORTANT RULES: Friendly cartoon illustration style depicting human students ONLY, accurately matching the age of the target grade level. Do NOT include any teacher (male or female) or adult instructor, and do NOT depict animals."
        val body = JSONObject()
            .put("model", "gemini-3.1-flash-image")
            .put("input", enforced)

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/interactions")
            .addHeader("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { res ->
            val raw = res.body?.string() ?: throw IllegalStateException("Empty image response")
            if (!res.isSuccessful) throw IllegalStateException("Image API Error (${res.code}): $raw")
            val json = JSONObject(raw)
            val b64 = extractOutputImageBase64(json)
                ?: throw IllegalStateException("لم يُرجع النموذج صورة صالحة للبوستر.")
            outFile.writeBytes(Base64.decode(b64, Base64.DEFAULT))
            return outFile
        }
    }

    private fun extractOutputText(interaction: JSONObject): String {
        val steps = interaction.optJSONArray("steps") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            if (step.optString("type") == "model_output") {
                val content = step.optJSONArray("content") ?: continue
                for (j in 0 until content.length()) {
                    val part = content.getJSONObject(j)
                    if (part.optString("type") == "text") {
                        sb.append(part.optString("text"))
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    private fun extractOutputImageBase64(interaction: JSONObject): String? {
        val steps = interaction.optJSONArray("steps") ?: JSONArray()
        var lastB64: String? = null
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            if (step.optString("type") == "model_output") {
                val content = step.optJSONArray("content") ?: continue
                for (j in 0 until content.length()) {
                    val part = content.getJSONObject(j)
                    if (part.optString("type") == "image") {
                        val d = part.optString("data")
                        if (d.isNotEmpty()) lastB64 = d
                    }
                }
            }
        }
        return lastB64
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).map { optString(it) }
    }

    private fun parseLesson(j: JSONObject): GeneratedLesson {
        val secArr = j.optJSONArray("sections") ?: JSONArray()
        val sections = (0 until secArr.length()).map { i ->
            val s = secArr.getJSONObject(i)
            LessonSection(
                tabLabel = s.optString("tabLabel"),
                heading = s.optString("heading"),
                summary = s.optString("summary"),
                points = s.optJSONArray("points").toStringList(),
                examples = s.optJSONArray("examples").toStringList()
            )
        }
        val q = j.optJSONObject("quiz") ?: JSONObject()
        return GeneratedLesson(
            grade = j.optString("grade"),
            subject = j.optString("subject"),
            week = j.optString("week"),
            lessonTitle = j.optString("lessonTitle"),
            scormTitle = j.optString("scormTitle"),
            subtitle = j.optString("subtitle"),
            objectives = j.optJSONArray("objectives").toStringList(),
            sections = sections,
            quiz = LessonQuiz(
                question = q.optString("question"),
                options = q.optJSONArray("options").toStringList(),
                correctIndex = q.optInt("correctIndex", 0),
                explanation = q.optString("explanation")
            ),
            assignmentTitle = j.optString("assignmentTitle"),
            assignmentDescription = j.optString("assignmentDescription"),
            forumTitle = j.optString("forumTitle"),
            forumPrompt = j.optString("forumPrompt"),
            posterPrompt = j.optString("posterPrompt")
        )
    }
}
