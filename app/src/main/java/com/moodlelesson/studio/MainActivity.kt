package com.moodlelesson.studio

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

class MainActivity : AppCompatActivity() {

    private lateinit var studioPanel: ScrollView
    private lateinit var moodlePanel: LinearLayout
    private lateinit var apiKeyInput: EditText
    private lateinit var moodleUrlInput: EditText
    private lateinit var studioStatusText: TextView
    private lateinit var previewContainer: LinearLayout
    private lateinit var detectedMetaText: TextView
    private lateinit var posterPreviewImage: ImageView
    private lateinit var scormTitleInput: EditText
    private lateinit var assignTitleInput: EditText
    private lateinit var assignDescInput: EditText
    private lateinit var forumTitleInput: EditText
    private lateinit var forumPromptInput: EditText
    private lateinit var checkScorm: CheckBox
    private lateinit var checkAssign: CheckBox
    private lateinit var checkForum: CheckBox

    private lateinit var courseSpinner: Spinner
    private lateinit var weekNameInput: EditText
    private lateinit var publishLogText: TextView
    private lateinit var webView: WebView

    private var selectedPdfBytes: ByteArray? = null
    private var scormZipFile: File? = null
    private var scormHtmlFile: File? = null
    private var posterFile: File? = null
    private var pendingUploadFile: File? = null
    private val coursesList = mutableListOf<Pair<String, String>>() // name to url
    private var pageLoadedCallback: (() -> Unit)? = null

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
        setupWebView()
        setupClicks()
    }

    private fun bindViews() {
        studioPanel = findViewById(R.id.studioPanel)
        moodlePanel = findViewById(R.id.moodlePanel)
        apiKeyInput = findViewById(R.id.apiKeyInput)
        moodleUrlInput = findViewById(R.id.moodleUrlInput)
        studioStatusText = findViewById(R.id.studioStatusText)
        previewContainer = findViewById(R.id.previewContainer)
        detectedMetaText = findViewById(R.id.detectedMetaText)
        posterPreviewImage = findViewById(R.id.posterPreviewImage)
        scormTitleInput = findViewById(R.id.scormTitleInput)
        assignTitleInput = findViewById(R.id.assignTitleInput)
        assignDescInput = findViewById(R.id.assignDescInput)
        forumTitleInput = findViewById(R.id.forumTitleInput)
        forumPromptInput = findViewById(R.id.forumPromptInput)
        checkScorm = findViewById(R.id.checkScorm)
        checkAssign = findViewById(R.id.checkAssign)
        checkForum = findViewById(R.id.checkForum)
        courseSpinner = findViewById(R.id.courseSpinner)
        weekNameInput = findViewById(R.id.weekNameInput)
        publishLogText = findViewById(R.id.publishLogText)
        webView = findViewById(R.id.moodleWebView)
    }

    private fun loadPrefs() {
        val prefs = getSharedPreferences("moodle_studio", MODE_PRIVATE)
        apiKeyInput.setText(prefs.getString("apiKey", ""))
        moodleUrlInput.setText(prefs.getString("moodleUrl", "https://moodle.unrwa.org"))
    }

    private fun savePrefs() {
        getSharedPreferences("moodle_studio", MODE_PRIVATE).edit()
            .putString("apiKey", apiKeyInput.text.toString().trim())
            .putString("moodleUrl", moodleUrlInput.text.toString().trim())
            .apply()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = true

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pageLoadedCallback?.invoke()
                pageLoadedCallback = null
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                val file = pendingUploadFile
                if (file != null && file.exists()) {
                    pendingUploadFile = null
                    filePathCallback?.onReceiveValue(arrayOf(Uri.fromFile(file)))
                    return true
                }
                filePathCallback?.onReceiveValue(null)
                return false
            }
        }
    }

    private fun setupClicks() {
        findViewById<Button>(R.id.tabStudioBtn).setOnClickListener {
            studioPanel.visibility = View.VISIBLE
            moodlePanel.visibility = View.GONE
        }
        findViewById<Button>(R.id.tabMoodleBtn).setOnClickListener { switchToMoodleTab() }
        findViewById<Button>(R.id.goToMoodleBtn).setOnClickListener { switchToMoodleTab() }
        findViewById<Button>(R.id.pickPdfBtn).setOnClickListener { pdfPicker.launch("application/pdf") }

        findViewById<Button>(R.id.generateBtn).setOnClickListener { generateLesson() }
        findViewById<Button>(R.id.previewScormBtn).setOnClickListener {
            val htmlFile = scormHtmlFile
            if (htmlFile != null && htmlFile.exists()) {
                studioPanel.visibility = View.GONE
                moodlePanel.visibility = View.VISIBLE
                webView.loadDataWithBaseURL("file://${htmlFile.parent}/", htmlFile.readText(Charsets.UTF_8), "text/html", "UTF-8", null)
            }
        }
        findViewById<Button>(R.id.loadMoodleBtn).setOnClickListener {
            val base = moodleUrlInput.text.toString().trim().trimEnd('/')
            webView.loadUrl("$base/moodle/login/index.php")
        }
        findViewById<Button>(R.id.fetchCoursesBtn).setOnClickListener {
            lifecycleScope.launch { fetchCourses() }
        }
        findViewById<Button>(R.id.fetchSectionsBtn).setOnClickListener {
            lifecycleScope.launch { fetchSections() }
        }
        findViewById<Button>(R.id.publishNowBtn).setOnClickListener {
            lifecycleScope.launch { publishSelected() }
        }
    }

    private fun switchToMoodleTab() {
        studioPanel.visibility = View.GONE
        moodlePanel.visibility = View.VISIBLE
        if (webView.url == null) {
            val base = moodleUrlInput.text.toString().trim().trimEnd('/')
            webView.loadUrl(base)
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

        studioStatusText.text = "⏳ جاري تحليل الـ PDF وتوليد السكورم والواجب والمنتدى والبوستر..."
        lifecycleScope.launch {
            try {
                val jobDir = File(filesDir, "lesson_${System.currentTimeMillis()}")
                val lesson = withContext(Dispatchers.IO) {
                    GeminiClient.generateLessonFromPdf(apiKey, pdf)
                }
                val zip = withContext(Dispatchers.IO) {
                    ScormBuilder.buildZip(lesson, jobDir)
                }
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
                detectedMetaText.text = "المادة: ${lesson.subject} | الصف: ${lesson.grade} | الأسبوع: ${lesson.week} (SCORM: ${zip.length() / 1024} KB)"
                if (lesson.week.isNotBlank()) weekNameInput.setText(lesson.week)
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
                    "✅ تم توليد جميع المواد بنجاح! راجعها بالأسفل ثم انتقل للنشر."
                } else {
                    "✅ تم توليد الدرس (تعذّر البوستر: $posterErr)"
                }
            } catch (e: Exception) {
                studioStatusText.text = "❌ خطأ: ${e.message}"
            }
        }
    }

    private suspend fun evalJs(script: String): String = suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(script) { result ->
            if (cont.isActive) cont.resume(result ?: "null")
        }
    }

    private suspend fun loadUrlAndWait(url: String) = suspendCancellableCoroutine { cont ->
        pageLoadedCallback = { if (cont.isActive) cont.resume(Unit) }
        webView.loadUrl(url)
    }

    private suspend fun waitUntil(timeoutMs: Long = 20000, checkJs: () -> String): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val res = evalJs(checkJs())
            if (res == "true") return true
            delay(450)
        }
        return false
    }

    private suspend fun fetchCourses() {
        publishLogText.text = "⏳ جاري جلب المساقات من Moodle..."
        val base = moodleUrlInput.text.toString().trim().trimEnd('/')
        loadUrlAndWait("$base/moodle/my/courses.php")
        delay(1200)
        val raw = evalJs("""
            (function(){
              var links = Array.from(document.querySelectorAll('a[href*="/course/view.php?id="]'));
              var seen = {}, out = [];
              links.forEach(function(a){
                var name = (a.innerText||"").replace(/\s+/g," ").trim();
                if(name.length > 3 && !seen[a.href]){ seen[a.href]=1; out.push({name:name, url:a.href}); }
              });
              return JSON.stringify(out);
            })()
        """.trimIndent())

        val unquoted = JSONObject("{\"v\":$raw}").optString("v", "[]")
        val arr = JSONArray(unquoted)
        coursesList.clear()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            coursesList.add(o.getString("name") to o.getString("url"))
        }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, coursesList.map { it.first })
        courseSpinner.adapter = adapter
        publishLogText.text = if (coursesList.isEmpty()) "⚠️ لم يتم العثور على مساقات — تأكد أنك مسجل الدخول." else "✅ تم جلب ${coursesList.size} مساقاً."
    }

    private suspend fun fetchSections() {
        val idx = courseSpinner.selectedItemPosition
        if (idx !in coursesList.indices) {
            publishLogText.text = "⚠️ اختر مساقاً أولاً."
            return
        }
        publishLogText.text = "⏳ جاري فتح المساق وجلب الأسابيع..."
        loadUrlAndWait(coursesList[idx].second)
        delay(1000)
        val raw = evalJs("""
            (function(){
              return JSON.stringify(Array.from(document.querySelectorAll("li.section")).map(function(s){
                var h = s.querySelector('.sectionname, h3[data-for="section_title"], .course-section-header h3');
                return h ? (h.innerText||"").replace(/\s+/g," ").trim() : "";
              }).filter(Boolean));
            })()
        """.trimIndent())
        val arr = JSONArray(JSONObject("{\"v\":$raw}").optString("v", "[]"))
        val names = (0 until arr.length()).map { arr.getString(it) }
        publishLogText.text = "📅 الأسابيع المتاحة: ${names.joinToString(" | ")}"
    }

    private suspend fun publishSelected() {
        val idx = courseSpinner.selectedItemPosition
        if (idx !in coursesList.indices) {
            publishLogText.text = "⚠️ اضغط (جلب المساقات) واختر المساق أولاً."
            return
        }
        val courseUrl = coursesList[idx].second
        val weekRaw = weekNameInput.text.toString().trim()

        publishLogText.text = "⏳ جاري فتح المساق وتفعيل وضع التحرير..."
        loadUrlAndWait(courseUrl)
        delay(800)

        // Enable edit mode if needed
        val isEditing = evalJs("""document.body.classList.contains('editing')""") == "true"
        if (!isEditing) {
            evalJs("""(function(){ var el = document.querySelector('.editmode-switch-form label, input[name="setmode"]'); if(el) el.click(); })()""")
            waitUntil(15000) { """document.body.classList.contains('editing')""" }
            delay(800)
        }

        if (checkScorm.isChecked && scormZipFile != null) {
            publishLogText.text = "1/3 جاري رفع حزمة السكورم..."
            if (openActivityChooser(weekRaw, "SCORM|سكورم", scormTitleInput.text.toString())) {
                val titleQ = JSONObject.quote(scormTitleInput.text.toString())
                evalJs("""document.getElementById('id_name').value = $titleQ;""")
                uploadViaFileManager(scormZipFile!!)
                evalJs("""document.getElementById('id_submitbutton2').click();""")
                waitReturnToCourse(courseUrl)
            }
        }

        if (checkAssign.isChecked) {
            publishLogText.text = "2/3 جاري إنشاء الواجب..."
            if (openActivityChooser(weekRaw, "واجب|Assignment", assignTitleInput.text.toString())) {
                val titleQ = JSONObject.quote(assignTitleInput.text.toString())
                val descQ = JSONObject.quote(assignDescInput.text.toString())
                waitUntil(15000) { """(function(){ var f=document.querySelector('iframe#id_introeditor_ifr, iframe.tox-edit-area__iframe'); return !!(f && f.contentDocument && f.contentDocument.body); })()""" }
                evalJs("""
                    (function(){
                      document.getElementById('id_name').value = $titleQ;
                      var cb = document.getElementById('id_assignsubmission_onlinetext_enabled');
                      if(cb && !cb.checked) cb.click();
                      var pHtml = $descQ.split('\n').map(function(l){return '<p>'+l+'</p>';}).join('');
                      var ifr = document.querySelector('iframe#id_introeditor_ifr, iframe.tox-edit-area__iframe');
                      if(ifr && ifr.contentDocument && ifr.contentDocument.body){
                        ifr.contentDocument.body.innerHTML = pHtml;
                        ifr.contentDocument.body.dispatchEvent(new Event('input', {bubbles:true}));
                      }
                      var ta = document.getElementById('id_introeditor');
                      if(ta) ta.value = pHtml;
                    })()
                """.trimIndent())
                delay(700)
                evalJs("""document.getElementById('id_submitbutton2').click();""")
                waitReturnToCourse(courseUrl)
            }
        }

        if (checkForum.isChecked) {
            publishLogText.text = "3/3 جاري إنشاء المنتدى وإرفاق البوستر..."
            if (openActivityChooser(weekRaw, "منتدى|Forum", forumTitleInput.text.toString())) {
                val titleQ = JSONObject.quote(forumTitleInput.text.toString())
                val promptQ = JSONObject.quote(forumPromptInput.text.toString())
                waitUntil(15000) { """(function(){ var f=document.querySelector('iframe#id_introeditor_ifr, iframe.tox-edit-area__iframe'); return !!(f && f.contentDocument && f.contentDocument.body); })()""" }
                evalJs("""
                    (function(){
                      document.getElementById('id_name').value = $titleQ;
                      var t = document.getElementById('id_type');
                      if(t) t.value = 'single';
                      var ifr = document.querySelector('iframe#id_introeditor_ifr, iframe.tox-edit-area__iframe');
                      if(ifr && ifr.contentDocument && ifr.contentDocument.body){
                        ifr.contentDocument.body.innerHTML = '';
                        ifr.contentDocument.body.dispatchEvent(new Event('input', {bubbles:true}));
                      }
                    })()
                """.trimIndent())

                val pFile = posterFile
                if (pFile != null && pFile.exists()) {
                    evalJs("""(function(){ var b = document.querySelector('button[aria-label*="صورة"], button[title*="صورة"], button[aria-label*="Image"]'); if(b) b.click(); })()""")
                    if (waitUntil(12000) { """!!document.querySelector('button.openimagebrowser')""" }) {
                        evalJs("""document.querySelector('button.openimagebrowser').click();""")
                        delay(900)
                        uploadInFilePicker(pFile, "image/png")
                        if (waitUntil(25000) { """!!document.querySelector('button.tiny_image_urlentrysubmit')""" }) {
                            evalJs("""
                                (function(){
                                  var cb = document.querySelector('input.tiny_image_presentation, #_tiny_image_presentation');
                                  if(cb && !cb.checked) cb.click();
                                  var btn = document.querySelector('button.tiny_image_urlentrysubmit');
                                  if(btn) btn.click();
                                })()
                            """.trimIndent())
                            delay(1200)
                        }
                    }
                }

                evalJs("""
                    (function(){
                      var ifr = document.querySelector('iframe#id_introeditor_ifr, iframe.tox-edit-area__iframe');
                      if(ifr && ifr.contentDocument && ifr.contentDocument.body){
                        var pHtml = $promptQ.split('\n').map(function(l){return '<p>'+l+'</p>';}).join('');
                        ifr.contentDocument.body.innerHTML += pHtml;
                        ifr.contentDocument.body.dispatchEvent(new Event('input', {bubbles:true}));
                        var ta = document.getElementById('id_introeditor');
                        if(ta) ta.value = ifr.contentDocument.body.innerHTML;
                      }
                    })()
                """.trimIndent())
                delay(700)
                evalJs("""document.getElementById('id_submitbutton2').click();""")
                waitReturnToCourse(courseUrl)
            }
        }

        publishLogText.text = "✅ اكتمل النشر بنجاح في Moodle!"
    }

    private suspend fun openActivityChooser(weekRaw: String, typeRegex: String, duplicateCheckTitle: String): Boolean {
        val weekQ = JSONObject.quote(weekRaw)
        val dupQ = JSONObject.quote(duplicateCheckTitle)

        // Step 1: Expand section first if collapsed
        val expandedState = evalJs("""
            (function(){
              var norm = function(s){ return (s||"").replace(/[أإآ]/g,"ا").replace(/\s+/g," ").trim(); };
              var target = norm($weekQ).match(/(الاسبوع\s+(?:\S+\s+عشر|\S+))/);
              var w = target ? target[1] : norm($weekQ);
              var sec = Array.from(document.querySelectorAll('li.section')).find(function(s){ return norm(s.innerText).includes(w); });
              if(!sec) return "NO_SEC";
              var tog = sec.querySelector('a[data-for="sectiontoggler"]');
              if(tog && tog.getAttribute('aria-expanded')==='false'){ tog.click(); return "EXPANDED"; }
              return "OPEN";
            })()
        """.trimIndent())
        if (expandedState.contains("NO_SEC")) {
            publishLogText.text = "⚠️ لم يتم العثور على القسم ($weekRaw) في المقرر."
            return false
        }
        if (expandedState.contains("EXPANDED")) delay(900)

        // Step 2: Check duplicate and click Add an activity button
        val clickRes = evalJs("""
            (function(){
              var norm = function(s){ return (s||"").replace(/[أإآ]/g,"ا").replace(/\s+/g," ").trim(); };
              var target = norm($weekQ).match(/(الاسبوع\s+(?:\S+\s+عشر|\S+))/);
              var w = target ? target[1] : norm($weekQ);
              var sec = Array.from(document.querySelectorAll('li.section')).find(function(s){ return norm(s.innerText).includes(w); });
              if(!sec) return "NO_SEC";
              if(norm(sec.innerText).includes(norm($dupQ))) return "DUP";
              var btn = sec.querySelector('.divider.always-visible button.section-modchooser-link[data-action="open-chooser"]');
              if(btn){ btn.scrollIntoView(); btn.click(); return "OK"; }
              return "NO_BTN";
            })()
        """.trimIndent())
        if (clickRes.contains("DUP")) {
            publishLogText.text = "⏭️ تم تجاوز ($duplicateCheckTitle) — موجود مسبقاً."
            return false
        }
        if (!clickRes.contains("OK")) {
            publishLogText.text = "⚠️ لم يظهر زر (أضف نشاطاً) داخل القسم."
            return false
        }
        val regQ = JSONObject.quote(typeRegex)
        if (!waitUntil(15000) { """!!Array.from(document.querySelectorAll('.modchooser .optionname, .modchooser a.d-flex')).find(function(e){return new RegExp($regQ,'i').test(e.innerText);})""" }) {
            return false
        }
        evalJs("""Array.from(document.querySelectorAll('.modchooser .optionname, .modchooser a.d-flex')).find(function(e){return new RegExp($regQ,'i').test(e.innerText);}).click();""")
        waitUntil(15000) { """!!document.getElementById('id_name')""" }
        delay(800)
        return true
    }

    private suspend fun uploadViaFileManager(file: File) {
        waitUntil(20000) { """!!document.querySelector('#id_packagefile_fieldset .filemanager.fm-loaded .fp-btn-add a')""" }
        evalJs("""document.querySelector('#id_packagefile_fieldset .filemanager.fm-loaded .fp-btn-add a').click();""")
        delay(800)
        uploadInFilePicker(file, "application/zip")
        waitUntil(35000) { """!!document.querySelector('#id_packagefile_fieldset .fp-content .fp-file')""" }
    }

    private suspend fun uploadInFilePicker(file: File, mimeType: String) {
        evalJs("""
            (function(){
              var tab = Array.from(document.querySelectorAll('.fp-repo-area a')).find(function(a){return /رفع الملف|رفع ملف|Upload a file/i.test(a.innerText);});
              if(tab) tab.click();
            })()
        """.trimIndent())
        waitUntil(12000) { """!!document.querySelector('.fp-upload-form input[type="file"]')""" }
        delay(300)

        val b64 = android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP)
        val b64Q = JSONObject.quote(b64)
        val nameQ = JSONObject.quote(file.name)
        val mimeQ = JSONObject.quote(mimeType)

        evalJs("""
            (function(){
              var inp = document.querySelector('.fp-upload-form input[type="file"]');
              if(!inp) return false;
              var bin = atob($b64Q);
              var arr = new Uint8Array(bin.length);
              for(var i=0;i<bin.length;i++) arr[i]=bin.charCodeAt(i);
              var f = new File([arr], $nameQ, {type: $mimeQ});
              var dt = new DataTransfer();
              dt.items.add(f);
              inp.files = dt.files;
              inp.dispatchEvent(new Event('change', {bubbles:true}));
              return true;
            })()
        """.trimIndent())
        delay(600)
        evalJs("""(function(){ var b = document.querySelector('.fp-upload-btn'); if(b) b.click(); })()""")
        delay(1500)
    }

    private suspend fun waitReturnToCourse(courseUrl: String) {
        delay(1500)
        val cur = evalJs("window.location.href")
        if (cur.contains("modregrade.php")) {
            evalJs("""(function(){ var b = Array.from(document.querySelectorAll('button,a,input')).find(function(e){return /استمر|Continue/i.test(e.innerText||e.value||"");}); if(b) b.click(); })()""")
            delay(1500)
        }
        val after = evalJs("window.location.href")
        if (!after.contains("/course/view.php")) {
            loadUrlAndWait(courseUrl)
        }
    }
}
