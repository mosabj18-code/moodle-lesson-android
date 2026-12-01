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

data class LessonQuestion(
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String
)

data class ExerciseGuide(
    val title: String,
    val explanation: String,
    val solvedExample: String
)

data class GeneratedLesson(
    val grade: String,
    val subject: String,
    val week: String,
    val lessonTitle: String,
    val scormTitle: String,
    val subtitle: String,
    val objectives: List<String>,
    val lessonContentTitle: String,
    val lessonContentParagraphs: List<String>,
    val exercisesGuide: List<ExerciseGuide>,
    val practiceQuestion: LessonQuestion,
    val comprehensiveQuestions: List<LessonQuestion>,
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

    private fun questionSchema(): JSONObject {
        val qProps = JSONObject()
            .put("question", JSONObject().put("type", "string"))
            .put("options", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
            .put("correctIndex", JSONObject().put("type", "integer"))
            .put("explanation", JSONObject().put("type", "string"))
        return JSONObject()
            .put("type", "object")
            .put("properties", qProps)
            .put("required", JSONArray(listOf("question", "options", "correctIndex", "explanation")))
    }

    private fun buildSchema(): JSONObject {
        val exProps = JSONObject()
            .put("title", JSONObject().put("type", "string"))
            .put("explanation", JSONObject().put("type", "string"))
            .put("solvedExample", JSONObject().put("type", "string"))

        val props = JSONObject()
            .put("grade", JSONObject().put("type", "string"))
            .put("subject", JSONObject().put("type", "string"))
            .put("week", JSONObject().put("type", "string"))
            .put("lessonTitle", JSONObject().put("type", "string"))
            .put("scormTitle", JSONObject().put("type", "string"))
            .put("subtitle", JSONObject().put("type", "string"))
            .put("objectives", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
            .put("lessonContentTitle", JSONObject().put("type", "string"))
            .put("lessonContentParagraphs", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
            .put("exercisesGuide", JSONObject().put("type", "array").put("items", JSONObject()
                .put("type", "object")
                .put("properties", exProps)
                .put("required", JSONArray(listOf("title", "explanation", "solvedExample")))))
            .put("practiceQuestion", questionSchema())
            .put("comprehensiveQuestions", JSONObject().put("type", "array").put("items", questionSchema()))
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
                "objectives", "lessonContentTitle", "lessonContentParagraphs", "exercisesGuide",
                "practiceQuestion", "comprehensiveQuestions", "assignmentTitle",
                "assignmentDescription", "forumTitle", "forumPrompt", "posterPrompt"
            )))
    }

    fun generateLessonFromPdf(
        apiKey: String,
        pdfBytes: ByteArray,
        gradeHint: String = "",
        subjectHint: String = "",
        weekHint: String = "",
        customPrompt: String = ""
    ): GeneratedLesson {
        val pdfBase64 = Base64.encodeToString(pdfBytes, Base64.NO_WRAP)
        val teacherOverrides = buildString {
            if (gradeHint.isNotBlank()) appendLine("- الصف المحدد من المعلم (التزم به): $gradeHint")
            if (subjectHint.isNotBlank()) appendLine("- المادة المحددة من المعلم (التزم بها): $subjectHint")
            if (weekHint.isNotBlank()) appendLine("- الأسبوع المحدد من المعلم (استخدمه حرفياً في السكورم والبوستر ولا تخمن غيره): $weekHint")
            if (customPrompt.isNotBlank()) appendLine("- توجيه إضافي من المعلم: $customPrompt")
        }

        val prompt = """
            أنت معلم خبير ومصمم تعليمي ومدقق لغوي وعلمي.
            اقرأ ملف الـ PDF المرفق بدقة متناهية، وابنِ المحتوى وفقاً للمادة التعليمية المحددة والفئة العمرية للصف، مع الالتزام الصارم بهذه القواعد:
            $teacherOverrides
            قواعد بناء السكورم:
            1. الأهداف (objectives): اعرض أهداف الدرس كما وردت في البطاقة بوضوح.
            2. الدرس (lessonContentTitle + lessonContentParagraphs): اعرض نص الدرس / القصة / القاعدة / النشيد كما هو موجود في البطاقة بدقة (إذا وُجد).
            3. شرح التدريبات (exercisesGuide): إذا وجدت تدريبات في البطاقة، اشرح فكرة كل تدريب وقدم توضيحاً ومثالاً محلولاً حسب الموجود في البطاقة.
            4. سؤال تأكيد الفهم (practiceQuestion): ضع سؤالاً واحداً مشابهاً للتدريب لتأكيد الفهم.
            5. أسئلة شاملة (comprehensiveQuestions): ضع 2 إلى 3 أسئلة شاملة مشابهة لتدريبات الدرس في النهاية.
            6. التدقيق الصارم: تحرَّ صحة اللغة العربية/الإنجليزية والنحو والإملاء وصحة الأرقام والحسابات، وتأكد أن correctIndex (يبدأ من 0) يطابق الإجابة الصحيحة 100%.

            قواعد الواجب والمنتدى والبوستر:
            - assignmentDescription: سؤالان فقط من صميم الدرس بصياغة واضحة ومناسبة للجوال.
            - forumPrompt: سؤال نقاشي ممتع ومناسب لعمر الطلاب يشاركون فيه ويردون على زملائهم.
            - posterPrompt: وصف بالإنجليزية لتوليد بوستر كرتوني تعليمي 16:9 يضم لافتة عربية واضحة فيها العنوان الدقيق للأسبوع (${weekHint.ifBlank { "الأسبوع من الدرس" }}) وعنوان الدرس فقط، مع شخصيات طلاب كرتونية بعمر الصف المحدد فقط (يُمنع ظهور أي معلم أو معلمة، ويُمنع استخدام الحيوانات).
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
            val parsed = parseLesson(JSONObject(text))
            return parsed.copy(
                grade = gradeHint.ifBlank { parsed.grade },
                subject = subjectHint.ifBlank { parsed.subject },
                week = weekHint.ifBlank { parsed.week }
            )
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
                    if (part.optString("type") == "text") sb.append(part.optString("text"))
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

    private fun parseQuestion(q: JSONObject): LessonQuestion = LessonQuestion(
        question = q.optString("question"),
        options = q.optJSONArray("options").toStringList(),
        correctIndex = q.optInt("correctIndex", 0),
        explanation = q.optString("explanation")
    )

    private fun parseLesson(j: JSONObject): GeneratedLesson {
        val exArr = j.optJSONArray("exercisesGuide") ?: JSONArray()
        val exercises = (0 until exArr.length()).map { i ->
            val e = exArr.getJSONObject(i)
            ExerciseGuide(
                title = e.optString("title"),
                explanation = e.optString("explanation"),
                solvedExample = e.optString("solvedExample")
            )
        }
        val compArr = j.optJSONArray("comprehensiveQuestions") ?: JSONArray()
        val compQuestions = (0 until compArr.length()).map { parseQuestion(compArr.getJSONObject(it)) }

        return GeneratedLesson(
            grade = j.optString("grade"),
            subject = j.optString("subject"),
            week = j.optString("week"),
            lessonTitle = j.optString("lessonTitle"),
            scormTitle = j.optString("scormTitle"),
            subtitle = j.optString("subtitle"),
            objectives = j.optJSONArray("objectives").toStringList(),
            lessonContentTitle = j.optString("lessonContentTitle"),
            lessonContentParagraphs = j.optJSONArray("lessonContentParagraphs").toStringList(),
            exercisesGuide = exercises,
            practiceQuestion = parseQuestion(j.optJSONObject("practiceQuestion") ?: JSONObject()),
            comprehensiveQuestions = compQuestions,
            assignmentTitle = j.optString("assignmentTitle"),
            assignmentDescription = j.optString("assignmentDescription"),
            forumTitle = j.optString("forumTitle"),
            forumPrompt = j.optString("forumPrompt"),
            posterPrompt = j.optString("posterPrompt")
        )
    }
}
