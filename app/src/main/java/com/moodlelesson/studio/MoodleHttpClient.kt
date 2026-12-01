package com.moodlelesson.studio

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.File
import java.util.concurrent.TimeUnit

data class MoodleCourse(val id: String, val name: String)
data class MoodleSection(val number: Int, val title: String, val rawText: String)

object MoodleHttpClient {
    private val cookieStore = HashMap<String, MutableList<Cookie>>()

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val hostCookies = cookieStore.getOrPut(url.host) { mutableListOf() }
            for (c in cookies) {
                hostCookies.removeAll { it.name == c.name }
                hostCookies.add(c)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            return cookieStore[url.host]?.filter { it.expiresAt >= System.currentTimeMillis() } ?: emptyList()
        }
    }

    private val http = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                .header("Accept-Language", "ar,en;q=0.9")
                .build()
            chain.proceed(req)
        }
        .connectTimeout(45, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    var currentSesskey: String? = null
        private set

    private fun getDoc(url: String): Document {
        val req = Request.Builder().url(url).get().build()
        http.newCall(req).execute().use { res ->
            val html = res.body?.string() ?: throw IllegalStateException("Empty HTTP response from $url")
            return Jsoup.parse(html, res.request.url.toString())
        }
    }

    private fun extractSesskey(html: String): String? {
        val m = Regex(""""sesskey"\s*:\s*"([^"]+)"""").find(html)
        return m?.groupValues?.getOrNull(1)
    }

    fun login(baseUrl: String, username: String, password: String): List<MoodleCourse> {
        cookieStore.clear()
        currentSesskey = null
        val base = baseUrl.trimEnd('/')
        val loginPageUrl = "$base/moodle/login/index.php"
        val loginDoc = getDoc(loginPageUrl)
        val formEl = loginDoc.selectFirst("form#login, form.login-form")
        val actionUrl = formEl?.absUrl("action")?.takeIf { it.isNotBlank() } ?: loginPageUrl
        val loginToken = loginDoc.selectFirst("input[name=logintoken]")?.attr("value") ?: ""

        val form = FormBody.Builder()
            .add("anchor", "")
            .add("logintoken", loginToken)
            .add("username", username)
            .add("password", password)
            .build()

        val req = Request.Builder()
            .url(actionUrl)
            .header("Referer", loginPageUrl)
            .header("Origin", base)
            .post(form)
            .build()

        http.newCall(req).execute().use { res ->
            val body = res.body?.string() ?: ""
            val finalUrl = res.request.url.toString()
            if (finalUrl.contains("/login/index.php") && !body.contains("sesskey")) {
                val errDoc = Jsoup.parse(body)
                val alert = errDoc.selectFirst(".loginerrors, .alert-danger")?.text()?.trim()
                throw IllegalStateException(alert?.takeIf { it.isNotBlank() } ?: "فشل تسجيل الدخول (${res.code}) — تأكد من البيانات.")
            }
            currentSesskey = extractSesskey(body)
        }

        return getCourses(base)
    }

    fun getCourses(baseUrl: String): List<MoodleCourse> {
        val base = baseUrl.trimEnd('/')
        if (currentSesskey == null) {
            val myDoc = getDoc("$base/moodle/my/")
            currentSesskey = extractSesskey(myDoc.html())
        }

        val list = mutableListOf<MoodleCourse>()
        val seen = HashSet<String>()

        // 1. Primary: Moodle 4.x AJAX service used by "My courses" page
        val sess = currentSesskey
        if (!sess.isNullOrBlank()) {
            try {
                val payload = JSONArray().put(
                    JSONObject()
                        .put("index", 0)
                        .put("methodname", "core_course_get_enrolled_courses_by_timeline_classification")
                        .put("args", JSONObject()
                            .put("offset", 0)
                            .put("limit", 100)
                            .put("classification", "all")
                            .put("sort", "fullname")
                            .put("customfieldname", "")
                            .put("customfieldvalue", ""))
                )
                val req = Request.Builder()
                    .url("$base/moodle/lib/ajax/service.php?sesskey=$sess&info=core_course_get_enrolled_courses_by_timeline_classification")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { res ->
                    val raw = res.body?.string() ?: "[]"
                    val arr = JSONArray(raw)
                    if (arr.length() > 0) {
                        val item = arr.getJSONObject(0)
                        if (!item.optBoolean("error", false)) {
                            val courses = item.optJSONObject("data")?.optJSONArray("courses") ?: JSONArray()
                            for (i in 0 until courses.length()) {
                                val c = courses.getJSONObject(i)
                                val id = c.optInt("id", 0).toString()
                                val name = c.optString("fullname", "").trim()
                                if (id != "0" && name.isNotBlank() && seen.add(id)) {
                                    list.add(MoodleCourse(id, name))
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // 2. Fallback: parse static links from /moodle/my/ and /moodle/?redirect=0
        if (list.isEmpty()) {
            for (path in listOf("/moodle/my/", "/moodle/?redirect=0")) {
                val doc = getDoc("$base$path")
                for (a in doc.select("a[href*=/course/view.php?id=]")) {
                    val href = a.absUrl("href")
                    val id = Regex("""[?&]id=(\d+)""").find(href)?.groupValues?.getOrNull(1) ?: continue
                    val name = a.text().replace(Regex("\\s+"), " ").trim()
                    if (name.length > 2 && seen.add(id)) {
                        list.add(MoodleCourse(id, name))
                    }
                }
                if (list.isNotEmpty()) break
            }
        }
        return list
    }

    fun getSections(baseUrl: String, courseId: String): List<MoodleSection> {
        val base = baseUrl.trimEnd('/')
        val list = mutableListOf<MoodleSection>()

        // 1. Primary: Moodle 4.x course state AJAX API (fast, lightweight JSON)
        val sess = currentSesskey
        if (!sess.isNullOrBlank()) {
            try {
                val payload = JSONArray().put(
                    JSONObject()
                        .put("index", 0)
                        .put("methodname", "core_courseformat_get_state")
                        .put("args", JSONObject().put("courseid", courseId.toInt()))
                )
                val req = Request.Builder()
                    .url("$base/moodle/lib/ajax/service.php?sesskey=$sess&info=core_courseformat_get_state")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { res ->
                    val raw = res.body?.string() ?: "[]"
                    val arr = JSONArray(raw)
                    if (arr.length() > 0 && !arr.getJSONObject(0).optBoolean("error", false)) {
                        val stateStr = arr.getJSONObject(0).optString("data", "{}")
                        val state = JSONObject(stateStr)
                        val sections = state.optJSONArray("section") ?: JSONArray()
                        val cms = state.optJSONArray("cm") ?: JSONArray()
                        val cmNamesById = HashMap<String, String>()
                        for (j in 0 until cms.length()) {
                            val cm = cms.getJSONObject(j)
                            cmNamesById[cm.optString("id")] = cm.optString("name", "")
                        }
                        for (i in 0 until sections.length()) {
                            val s = sections.getJSONObject(i)
                            val num = s.optInt("number", -1)
                            if (num < 0) continue
                            val title = s.optString("title", "القسم $num").trim()
                            val cmList = s.optJSONArray("cmlist") ?: JSONArray()
                            val actNames = (0 until cmList.length()).mapNotNull { cmNamesById[cmList.optString(it)] }.joinToString(" ")
                            list.add(MoodleSection(num, title, "$title $actNames"))
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // 2. Fallback: parse course HTML page
        if (list.isEmpty()) {
            val doc = getDoc("$base/moodle/course/view.php?id=$courseId")
            if (currentSesskey == null) currentSesskey = extractSesskey(doc.html())
            for (sec in doc.select("li.section")) {
                val num = sec.attr("data-number").toIntOrNull()
                    ?: sec.id().removePrefix("section-").toIntOrNull()
                    ?: continue
                val titleEl = sec.selectFirst(".sectionname, h3[data-for=section_title], .course-section-header h3")
                val title = (titleEl?.text() ?: "القسم $num").replace(Regex("\\s+"), " ").trim()
                list.add(MoodleSection(num, title, sec.text()))
            }
        }
        return list
    }

    fun normalizeAr(s: String): String = s.replace(Regex("[أإآ]"), "ا").replace(Regex("\\s+"), " ").trim()

    private fun extractUploadRepoId(html: String): String {
        val m = Regex(""""(\d+)"\s*:\s*\{[^}]*"type"\s*:\s*"upload"""").find(html)
        return m?.groupValues?.getOrNull(1) ?: "4"
    }

    private fun uploadToDraft(baseUrl: String, sesskey: String, repoId: String, itemId: String, file: File, mimeType: String): String {
        val base = baseUrl.trimEnd('/')
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("repo_upload_file", file.name, file.asRequestBody(mimeType.toMediaType()))
            .addFormDataPart("sesskey", sesskey)
            .addFormDataPart("repo_id", repoId)
            .addFormDataPart("itemid", itemId)
            .addFormDataPart("author", "")
            .addFormDataPart("license", "unknown")
            .addFormDataPart("savepath", "/")
            .addFormDataPart("title", file.name)
            .build()

        val req = Request.Builder()
            .url("$base/moodle/repository/repository_ajax.php?action=upload")
            .post(body)
            .build()

        http.newCall(req).execute().use { res ->
            val raw = res.body?.string() ?: throw IllegalStateException("Empty upload response")
            val json = JSONObject(raw)
            if (json.has("error")) throw IllegalStateException("خطأ رفع الملف: ${json.optString("error")}")
            return json.optString("url", "")
        }
    }

    private fun collectFormDefaults(doc: Document): MutableMap<String, String> {
        val form = doc.selectFirst("form.mform") ?: throw IllegalStateException("تعذّر العثور على نموذج Moodle.")
        val fields = LinkedHashMap<String, String>()
        for (inp in form.select("input")) {
            val name = inp.attr("name")
            if (name.isBlank()) continue
            val type = inp.attr("type").lowercase()
            if (type == "submit" || type == "button" || type == "reset" || type == "file") continue
            if ((type == "checkbox" || type == "radio") && !inp.hasAttr("checked")) continue
            fields[name] = inp.attr("value")
        }
        for (sel in form.select("select")) {
            val name = sel.attr("name")
            if (name.isBlank()) continue
            val opt = sel.selectFirst("option[selected]") ?: sel.selectFirst("option")
            if (opt != null) fields[name] = opt.attr("value")
        }
        for (ta in form.select("textarea")) {
            val name = ta.attr("name")
            if (name.isNotBlank()) fields[name] = ta.text()
        }
        return fields
    }

    private fun submitModForm(baseUrl: String, fields: Map<String, String>) {
        val base = baseUrl.trimEnd('/')
        val builder = FormBody.Builder()
        for ((k, v) in fields) {
            builder.add(k, v)
        }
        builder.add("submitbutton2", "حفظ وعودة إلى المساق")
        val req = Request.Builder().url("$base/moodle/course/modedit.php").post(builder.build()).build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string() ?: ""
            if (!res.isSuccessful) throw IllegalStateException("فشل الحفظ في Moodle (${res.code})")
            val finalUrl = res.request.url.toString()
            if (finalUrl.contains("modedit.php")) {
                val errDoc = Jsoup.parse(body)
                val msg = errDoc.selectFirst(".invalid-feedback, .alert-danger, .error")?.text()?.trim()
                throw IllegalStateException(msg?.takeIf { it.isNotBlank() } ?: "لم يقبل Moodle حفظ النموذج — تحقق من الحقول.")
            }
        }
    }

    fun publishScorm(baseUrl: String, courseId: String, sectionNum: Int, title: String, scormZip: File) {
        val base = baseUrl.trimEnd('/')
        val doc = getDoc("$base/moodle/course/modedit.php?add=scorm&type=&course=$courseId&section=$sectionNum&return=0")
        val html = doc.html()
        val sesskey = extractSesskey(html) ?: currentSesskey ?: throw IllegalStateException("لا يوجد sesskey")
        val repoId = extractUploadRepoId(html)
        val fields = collectFormDefaults(doc)
        val itemId = fields["packagefile"] ?: throw IllegalStateException("لم يتم العثور على packagefile itemid")
        uploadToDraft(base, sesskey, repoId, itemId, scormZip, "application/zip")
        fields["name"] = title
        submitModForm(base, fields)
    }

    fun publishAssignment(baseUrl: String, courseId: String, sectionNum: Int, title: String, desc: String) {
        val base = baseUrl.trimEnd('/')
        val doc = getDoc("$base/moodle/course/modedit.php?add=assign&type=&course=$courseId&section=$sectionNum&return=0")
        val fields = collectFormDefaults(doc)
        fields["name"] = title
        fields["introeditor[text]"] = desc.split("\n").joinToString("") { "<p>${it.replace("<", "&lt;").replace(">", "&gt;")}</p>" }
        fields["introeditor[format]"] = "1"
        fields["assignsubmission_onlinetext_enabled"] = "1"
        submitModForm(base, fields)
    }

    fun publishForum(baseUrl: String, courseId: String, sectionNum: Int, title: String, prompt: String, posterFile: File?) {
        val base = baseUrl.trimEnd('/')
        val doc = getDoc("$base/moodle/course/modedit.php?add=forum&type=&course=$courseId&section=$sectionNum&return=0")
        val html = doc.html()
        val sesskey = extractSesskey(html) ?: currentSesskey ?: throw IllegalStateException("لا يوجد sesskey")
        val repoId = extractUploadRepoId(html)
        val fields = collectFormDefaults(doc)
        fields["name"] = title
        fields["type"] = "single"

        val imgHtml = if (posterFile != null && posterFile.exists()) {
            val itemId = fields["introeditor[itemid]"] ?: ""
            val draftUrl = if (itemId.isNotBlank()) uploadToDraft(base, sesskey, repoId, itemId, posterFile, "image/png") else ""
            if (draftUrl.isNotBlank()) {
                """<p><img class="img-fluid" src="$draftUrl" style="max-width:100%;height:auto;border-radius:12px;" alt="" /></p>"""
            } else ""
        } else ""

        val promptHtml = prompt.split("\n").joinToString("") { "<p>${it.replace("<", "&lt;").replace(">", "&gt;")}</p>" }
        fields["introeditor[text]"] = imgHtml + promptHtml
        fields["introeditor[format]"] = "1"
        submitModForm(base, fields)
    }
}
