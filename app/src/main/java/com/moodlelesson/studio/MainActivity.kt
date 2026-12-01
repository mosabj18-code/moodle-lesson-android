package com.moodlelesson.studio

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var apiKeyInput: EditText
    private lateinit var moodleUrlInput: EditText
    private lateinit var gradeInput: EditText
    private lateinit var subjectInput: EditText
    private lateinit var weekInput: EditText
    private lateinit var customPromptInput: EditText
    private lateinit var studioStatusText: TextView
    private lateinit var previewContainer: LinearLayout
    private lateinit var detectedMetaText: TextView
    private lateinit var posterPreviewImage: ImageView
    private lateinit var posterPromptInput: EditText
    private lateinit var scormTitleInput: EditText
    private lateinit var assignTitleInput: EditText
    private lateinit var assignDescInput: EditText
    private lateinit var forumTitleInput: EditText
    private lateinit var forumPromptInput: EditText
    private lateinit var checkScorm: CheckBox
    private lateinit var checkAssign: CheckBox
    private lateinit var checkForum: CheckBox

    private lateinit var moodleUserInput: EditText
    private lateinit var moodlePassInput: EditText
    private lateinit var courseSpinner: Spinner
    private lateinit var sectionSpinner: Spinner
    private lateinit var publishLogText: TextView

    private lateinit var scormOverlay: LinearLayout
    private lateinit var previewWebView: WebView

    private var selectedPdfBytes: ByteArray? = null
    private var scormZipFile: File? = null
    private var scormHtmlFile: File? = null
    private var posterFile: File? = null
    private var detectedWeekHint: String = ""

    private var coursesList: List<MoodleCourse> = emptyList()
    private var sectionsList: List<MoodleSection> = emptyList()

    private val pdfPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        selectedPdfBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
        studioStatusText.text = "✓ تم اختيار ملف PDF (${(selectedPdfBytes?.size ?: 0) / 1024} KB). اضغط (توليد الدرس)."
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        loadPrefs()
        previewWebView.settings.javaScriptEnabled = true
        setupClicks()
    }

    private fun bindViews() {
        apiKeyInput = findViewById(R.id.apiKeyInput)
        moodleUrlInput = findViewById(R.id.moodleUrlInput)
        gradeInput = findViewById(R.id.gradeInput)
        subjectInput = findViewById(R.id.subjectInput)
        weekInput = findViewById(R.id.weekInput)
        customPromptInput = findViewById(R.id.customPromptInput)
        studioStatusText = findViewById(R.id.studioStatusText)
        previewContainer = findViewById(R.id.previewContainer)
        detectedMetaText = findViewById(R.id.detectedMetaText)
        posterPreviewImage = findViewById(R.id.posterPreviewImage)
        posterPromptInput = findViewById(R.id.posterPromptInput)
        scormTitleInput = findViewById(R.id.scormTitleInput)
        assignTitleInput = findViewById(R.id.assignTitleInput)
        assignDescInput = findViewById(R.id.assignDescInput)
        forumTitleInput = findViewById(R.id.forumTitleInput)
        forumPromptInput = findViewById(R.id.forumPromptInput)
        checkScorm = findViewById(R.id.checkScorm)
        checkAssign = findViewById(R.id.checkAssign)
        checkForum = findViewById(R.id.checkForum)
        moodleUserInput = findViewById(R.id.moodleUserInput)
        moodlePassInput = findViewById(R.id.moodlePassInput)
        courseSpinner = findViewById(R.id.courseSpinner)
        sectionSpinner = findViewById(R.id.sectionSpinner)
        publishLogText = findViewById(R.id.publishLogText)
        scormOverlay = findViewById(R.id.scormOverlay)
        previewWebView = findViewById(R.id.previewWebView)
    }

    private fun loadPrefs() {
        val prefs = getSharedPreferences("moodle_studio", MODE_PRIVATE)
        apiKeyInput.setText(prefs.getString("apiKey", ""))
        moodleUrlInput.setText(prefs.getString("moodleUrl", "https://moodle.unrwa.org"))
        moodleUserInput.setText(prefs.getString("moodleUser", ""))
        moodlePassInput.setText(prefs.getString("moodlePass", ""))
    }

    private fun savePrefs() {
        getSharedPreferences("moodle_studio", MODE_PRIVATE).edit()
            .putString("apiKey", apiKeyInput.text.toString().trim())
            .putString("moodleUrl", moodleUrlInput.text.toString().trim())
            .putString("moodleUser", moodleUserInput.text.toString().trim())
            .putString("moodlePass", moodlePassInput.text.toString())
            .apply()
    }

    private fun setupClicks() {
        findViewById<Button>(R.id.pickPdfBtn).setOnClickListener { pdfPicker.launch("application/pdf") }
        findViewById<Button>(R.id.generateBtn).setOnClickListener { generateLesson() }
        findViewById<Button>(R.id.regenerateScormBtn).setOnClickListener { generateLesson() }
        findViewById<Button>(R.id.regeneratePosterBtn).setOnClickListener { regeneratePosterOnly() }

        findViewById<Button>(R.id.previewScormBtn).setOnClickListener {
            val f = scormHtmlFile
            if (f != null && f.exists()) {
                previewWebView.loadDataWithBaseURL("file://${f.parent}/", f.readText(Charsets.UTF_8), "text/html", "UTF-8", null)
                scormOverlay.visibility = View.VISIBLE
            }
        }
        findViewById<Button>(R.id.closePreviewBtn).setOnClickListener {
            scormOverlay.visibility = View.GONE
        }

        findViewById<Button>(R.id.loginFetchBtn).setOnClickListener { loginAndFetchCourses() }
        findViewById<Button>(R.id.publishNowBtn).setOnClickListener { publishInBackground() }

        courseSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position in coursesList.indices) {
                    loadSectionsForCourse(coursesList[position])
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun generateLesson() {
        savePrefs()
        val apiKey = apiKeyInput.text.toString().trim()
        val pdf = selectedPdfBytes
        if (apiKey.isEmpty()) {
            studioStatusText.text = "⚠️ أدخل مفتاح Gemini API أولاً."
            return
        }
        if (pdf == null) {
            studioStatusText.text = "⚠️ اختر ملف PDF أولاً."
            return
        }

        studioStatusText.text = "⏳ جاري تحليل الـ PDF وبناء السكورم وفق القواعد المحددة..."
        val gHint = gradeInput.text.toString().trim()
        val sHint = subjectInput.text.toString().trim()
        val wHint = weekInput.text.toString().trim()
        val cPrompt = customPromptInput.text.toString().trim()

        lifecycleScope.launch {
            try {
                val jobDir = File(filesDir, "lesson_${System.currentTimeMillis()}")
                val lesson = withContext(Dispatchers.IO) {
                    GeminiClient.generateLessonFromPdf(apiKey, pdf, gHint, sHint, wHint, cPrompt)
                }
                val zip = withContext(Dispatchers.IO) { ScormBuilder.buildZip(lesson, jobDir) }
                val htmlOut = File(jobDir, "scorm_preview.html").apply {
                    writeText(ScormBuilder.buildZipPreviewHtml(lesson, jobDir), Charsets.UTF_8)
                }

                var pFile: File? = null
                var posterErr: String? = null
                try {
                    pFile = withContext(Dispatchers.IO) {
                        GeminiClient.generatePosterImage(apiKey, lesson.posterPrompt, File(jobDir, "poster.png"))
                    }
                } catch (e: Exception) {
                    posterErr = e.message
                }

                scormZipFile = zip
                scormHtmlFile = htmlOut
                posterFile = pFile
                detectedWeekHint = lesson.week

                detectedMetaText.text = "المادة: ${lesson.subject} | الصف: ${lesson.grade} | الأسبوع: ${lesson.week} (SCORM: ${zip.length() / 1024} KB)"
                posterPromptInput.setText(lesson.posterPrompt)
                scormTitleInput.setText(lesson.scormTitle)
                assignTitleInput.setText(lesson.assignmentTitle)
                assignDescInput.setText(lesson.assignmentDescription)
                forumTitleInput.setText(lesson.forumTitle)
                forumPromptInput.setText(lesson.forumPrompt)

                if (pFile != null && pFile.exists()) {
                    posterPreviewImage.setImageBitmap(BitmapFactory.decodeFile(pFile.absolutePath))
                    posterPreviewImage.visibility = View.VISIBLE
                } else {
                    posterPreviewImage.visibility = View.GONE
                }
                previewContainer.visibility = View.VISIBLE
                studioStatusText.text = if (posterErr == null) {
                    "✅ تم توليد جميع المواد بنجاح!"
                } else {
                    "✅ تم توليد الدرس (تعذّر البوستر: $posterErr)"
                }
            } catch (e: Exception) {
                studioStatusText.text = "❌ خطأ: ${e.message}"
            }
        }
    }

    private fun regeneratePosterOnly() {
        val apiKey = apiKeyInput.text.toString().trim()
        val pPrompt = posterPromptInput.text.toString().trim()
        if (apiKey.isEmpty() || pPrompt.isEmpty()) return
        studioStatusText.text = "🎨 جاري إعادة توليد البوستر..."
        lifecycleScope.launch {
            try {
                val out = File(filesDir, "poster_${System.currentTimeMillis()}.png")
                val pFile = withContext(Dispatchers.IO) { GeminiClient.generatePosterImage(apiKey, pPrompt, out) }
                posterFile = pFile
                posterPreviewImage.setImageBitmap(BitmapFactory.decodeFile(pFile.absolutePath))
                posterPreviewImage.visibility = View.VISIBLE
                studioStatusText.text = "✅ تم تحديث البوستر بنجاح!"
            } catch (e: Exception) {
                studioStatusText.text = "❌ تعذّر توليد البوستر: ${e.message}"
            }
        }
    }

    private fun loginAndFetchCourses() {
        savePrefs()
        val baseUrl = moodleUrlInput.text.toString().trim()
        val user = moodleUserInput.text.toString().trim()
        val pass = moodlePassInput.text.toString()
        if (user.isEmpty() || pass.isEmpty()) {
            publishLogText.text = "⚠️ أدخل اسم المستخدم وكلمة المرور لـ Moodle."
            return
        }

        publishLogText.text = "⏳ جاري تسجيل الدخول وجلب المساقات..."
        lifecycleScope.launch {
            try {
                val courses = withContext(Dispatchers.IO) { MoodleHttpClient.login(baseUrl, user, pass) }
                coursesList = courses
                courseSpinner.adapter = ArrayAdapter(
                    this@MainActivity,
                    android.R.layout.simple_spinner_dropdown_item,
                    courses.map { it.name }
                )
                publishLogText.text = "✅ تم تسجيل الدخول وجلب ${courses.size} مساقاً."
            } catch (e: Exception) {
                publishLogText.text = "❌ ${e.message}"
            }
        }
    }

    private fun loadSectionsForCourse(course: MoodleCourse) {
        val baseUrl = moodleUrlInput.text.toString().trim()
        publishLogText.text = "⏳ جاري جلب أسابيع (${course.name})..."
        lifecycleScope.launch {
            try {
                val secs = withContext(Dispatchers.IO) { MoodleHttpClient.getSections(baseUrl, course.id) }
                sectionsList = secs
                sectionSpinner.adapter = ArrayAdapter(
                    this@MainActivity,
                    android.R.layout.simple_spinner_dropdown_item,
                    secs.map { it.title }
                )
                val targetNorm = MoodleHttpClient.normalizeAr(detectedWeekHint)
                if (targetNorm.isNotBlank()) {
                    val idx = secs.indexOfFirst { MoodleHttpClient.normalizeAr(it.title).contains(targetNorm) }
                    if (idx >= 0) sectionSpinner.setSelection(idx)
                }
                publishLogText.text = "✅ جاهز للنشر في (${course.name}) — تم جلب ${secs.size} أسبوعاً."
            } catch (e: Exception) {
                publishLogText.text = "❌ خطأ في جلب الأسابيع: ${e.message}"
            }
        }
    }

    private fun publishInBackground() {
        val cIdx = courseSpinner.selectedItemPosition
        val sIdx = sectionSpinner.selectedItemPosition
        if (cIdx !in coursesList.indices || sIdx !in sectionsList.indices) {
            publishLogText.text = "⚠️ سجّل الدخول واختر المساق والأسبوع أولاً."
            return
        }

        val baseUrl = moodleUrlInput.text.toString().trim()
        val course = coursesList[cIdx]
        val section = sectionsList[sIdx]
        val secNorm = MoodleHttpClient.normalizeAr(section.rawText)

        lifecycleScope.launch {
            val log = StringBuilder()
            fun stepLog(msg: String) {
                log.appendLine(msg)
                publishLogText.text = log.toString().trim()
            }

            try {
                if (checkScorm.isChecked) {
                    val zip = scormZipFile ?: throw IllegalStateException("قم بتوليد الدرس أولاً.")
                    val title = scormTitleInput.text.toString().trim()
                    if (secNorm.contains(MoodleHttpClient.normalizeAr(title))) {
                        stepLog("⏭️ تم تجاوز السكورم (موجود مسبقاً)")
                    } else {
                        stepLog("⏳ 1/3 جاري رفع السكورم في الخلفية...")
                        withContext(Dispatchers.IO) {
                            MoodleHttpClient.publishScorm(baseUrl, course.id, section.number, title, zip)
                        }
                        stepLog("✅ تم رفع السكورم بنجاح!")
                    }
                }

                if (checkAssign.isChecked) {
                    val title = assignTitleInput.text.toString().trim()
                    val desc = assignDescInput.text.toString().trim()
                    if (secNorm.contains(MoodleHttpClient.normalizeAr(title))) {
                        stepLog("⏭️ تم تجاوز الواجب (موجود مسبقاً)")
                    } else {
                        stepLog("⏳ 2/3 جاري إنشاء الواجب...")
                        withContext(Dispatchers.IO) {
                            MoodleHttpClient.publishAssignment(baseUrl, course.id, section.number, title, desc)
                        }
                        stepLog("✅ تم إنشاء الواجب بنجاح!")
                    }
                }

                if (checkForum.isChecked) {
                    val title = forumTitleInput.text.toString().trim()
                    val prompt = forumPromptInput.text.toString().trim()
                    if (secNorm.contains(MoodleHttpClient.normalizeAr(title))) {
                        stepLog("⏭️ تم تجاوز المنتدى (موجود مسبقاً)")
                    } else {
                        stepLog("⏳ 3/3 جاري إنشاء المنتدى مع البوستر...")
                        withContext(Dispatchers.IO) {
                            MoodleHttpClient.publishForum(baseUrl, course.id, section.number, title, prompt, posterFile)
                        }
                        stepLog("✅ تم إنشاء المنتدى والبوستر بنجاح!")
                    }
                }

                stepLog("🎉 اكتمل النشر في (${course.name} - ${section.title})!")
            } catch (e: Exception) {
                stepLog("❌ خطأ: ${e.message}")
            }
        }
    }
}
