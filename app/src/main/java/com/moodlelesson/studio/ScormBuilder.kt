package com.moodlelesson.studio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ScormBuilder {
    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    fun buildZipPreviewHtml(lesson: GeneratedLesson, outDir: File): String = renderHtml(lesson)

    fun buildZip(lesson: GeneratedLesson, outDir: File): File {
        outDir.mkdirs()
        val html = renderHtml(lesson)
        val manifest = renderManifest(lesson.scormTitle.ifBlank { lesson.lessonTitle })
        val zipFile = File(outDir, "scorm_package.zip")

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("index.html"))
            zos.write(html.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("imsmanifest.xml"))
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return zipFile
    }

    private fun renderManifest(title: String): String = """<?xml version="1.0" encoding="UTF-8"?>
<manifest identifier="Moodle_Lesson_Android_SCORM" version="1.0"
          xmlns="http://www.imsproject.org/xsd/imscp_rootv1p1p2"
          xmlns:adlcp="http://www.adlnet.org/xsd/adlcp_rootv1p2"
          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
          xsi:schemaLocation="http://www.imsproject.org/xsd/imscp_rootv1p1p2 imscp_rootv1p1p2.xsd
                              http://www.adlnet.org/xsd/adlcp_rootv1p2 adlcp_rootv1p2.xsd">
  <metadata><schema>ADL SCORM</schema><schemaversion>1.2</schemaversion></metadata>
  <organizations default="ORG-01">
    <organization identifier="ORG-01">
      <title>${esc(title)}</title>
      <item identifier="ITEM-01" identifierref="RES-01" isvisible="true"><title>${esc(title)}</title></item>
    </organization>
  </organizations>
  <resources>
    <resource identifier="RES-01" type="webcontent" adlcp:scormtype="sco" href="index.html"><file href="index.html"/></resource>
  </resources>
</manifest>"""

    private fun renderQuestionBlock(q: LessonQuestion, qIdx: Int): String {
        val opts = q.options.mapIndexed { idx, opt ->
            val ok = if (idx == q.correctIndex) "true" else "false"
            """<button class="quiz-option" onclick="checkQ(this, $qIdx, $ok, ${JSONObject.quote(q.explanation).replace("\"", "&quot;")})">${esc(opt)}</button>"""
        }.joinToString("\n")
        return """
        <div class="q-block" id="qblock-$qIdx">
          <div class="card-box b-blue"><p style="font-weight:700;">${esc(q.question)}</p></div>
          $opts
          <div id="qfb-$qIdx" class="feedback"></div>
        </div>
        """.trimIndent()
    }

    private fun renderHtml(lesson: GeneratedLesson): String {
        val stepTitles = mutableListOf("الأهداف")
        val slides = mutableListOf<String>()

        // 1. Objectives
        val objHtml = lesson.objectives.joinToString("\n") { """<div class="card-box b-blue">✅ ${esc(it)}</div>""" }
        slides.add("""<h2>🎯 أهداف الدرس</h2>$objHtml""")

        // 2. Lesson as in card (if present)
        if (lesson.lessonContentParagraphs.isNotEmpty()) {
            stepTitles.add("الدرس")
            val bodyHtml = lesson.lessonContentParagraphs.joinToString("\n") { """<div class="card-box b-green"><p>${esc(it)}</p></div>""" }
            slides.add("""<h2>📖 ${esc(lesson.lessonContentTitle.ifBlank { "نص الدرس" })}</h2>$bodyHtml""")
        }

        // 3. Exercises explanation (if present)
        if (lesson.exercisesGuide.isNotEmpty()) {
            stepTitles.add("شرح التدريبات")
            val exHtml = lesson.exercisesGuide.joinToString("\n") { ex ->
                """<div class="card-box b-amber">
                  <div style="font-weight:800;margin-bottom:4px;">✏️ ${esc(ex.title)}</div>
                  <p>${esc(ex.explanation)}</p>
                  ${if (ex.solvedExample.isNotBlank()) """<div class="example-box">💡 مثال توضيحي: ${esc(ex.solvedExample)}</div>""" else ""}
                </div>"""
            }
            slides.add("""<h2>🧩 شرح وتوضيح التدريبات</h2>$exHtml""")
        }

        // 4. Practice question (1 question similar to exercise)
        stepTitles.add("تأكيد الفهم")
        slides.add("""<h2>✅ سؤال لتأكيد الفهم</h2>${renderQuestionBlock(lesson.practiceQuestion, 0)}""")

        // 5. Comprehensive questions
        val compQs = lesson.comprehensiveQuestions.ifEmpty { listOf(lesson.practiceQuestion) }
        stepTitles.add("أسئلة شاملة")
        val compHtml = compQs.mapIndexed { idx, q -> renderQuestionBlock(q, idx + 1) }.joinToString("\n<hr style='margin:14px 0;border:none;border-top:1px solid #e2e8f0;'/>\n")
        slides.add("""<h2>🏆 أسئلة شاملة</h2>$compHtml""")

        val totalSlides = slides.size
        val stepLabels = stepTitles.mapIndexed { i, t -> "الخطوة ${i + 1} من $totalSlides: $t" }
        val tabsHtml = stepTitles.mapIndexed { i, t ->
            """<button class="step-tab ${if (i == 0) "active" else ""}" onclick="goToSlide($i)">${i + 1}. ${esc(t)}</button>"""
        }.joinToString("\n")

        val slidesHtml = slides.mapIndexed { i, content ->
            val prevBtn = if (i == 0) """<button class="btn btn-secondary" disabled>السابق</button>"""
            else """<button class="btn btn-secondary" onclick="goToSlide(${i - 1})">→ السابق</button>"""

            val nextBtn = if (i == totalSlides - 1) """<button class="btn btn-primary" id="finishBtn" onclick="completeLesson()">إنهاء وحفظ النتيجة ✓</button>"""
            else """<button class="btn btn-primary" onclick="goToSlide(${i + 1})">التالي ←</button>"""

            """<section class="slide ${if (i == 0) "active" else ""}">$content<div class="nav-row">$prevBtn$nextBtn</div></section>"""
        }.joinToString("\n")

        return """<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0" />
  <title>${esc(lesson.scormTitle)}</title>
  <style>
    :root { --bg:#f0f9ff; --card:#fff; --primary:#0284c7; --primary-light:#e0f2fe; --green:#16a34a; --green-light:#dcfce7; --amber-light:#fef3c7; --danger:#dc2626; --danger-light:#fee2e2; --text:#1e293b; --muted:#475569; --border:#bae6fd; }
    * { box-sizing:border-box; margin:0; padding:0; }
    html, body { overflow-x:hidden; width:100%; }
    body { font-family:"Segoe UI",Tahoma,Arial,sans-serif; background:var(--bg); color:var(--text); line-height:1.75; padding:12px 10px 32px; font-size:17px; }
    .container { width:100%; max-width:740px; margin:0 auto; }
    .header-card { background:linear-gradient(135deg,#0284c7,#16a34a); color:#fff; border-radius:18px; padding:18px 16px; margin-bottom:12px; text-align:center; }
    .badge-row { display:flex; justify-content:center; flex-wrap:wrap; gap:6px; margin-bottom:8px; }
    .badge { background:rgba(255,255,255,0.22); padding:3px 10px; border-radius:999px; font-size:0.82rem; font-weight:700; }
    .progress-wrap { background:var(--card); border-radius:14px; padding:10px 14px; border:2px solid var(--border); margin-bottom:12px; }
    .progress-top { display:flex; justify-content:space-between; font-size:0.88rem; font-weight:700; color:#0369a1; margin-bottom:6px; }
    .progress-bar { height:10px; background:#e2e8f0; border-radius:999px; overflow:hidden; }
    .progress-fill { height:100%; width:${100 / totalSlides}%; background:linear-gradient(90deg,#0284c7,#16a34a); border-radius:999px; transition:width 0.3s ease; }
    .step-tabs { display:flex; flex-wrap:wrap; gap:6px; margin-bottom:12px; }
    .step-tab { flex:1 1 95px; min-height:44px; border:2px solid var(--border); background:var(--card); color:var(--muted); padding:8px 6px; border-radius:12px; font-weight:700; font-size:0.82rem; }
    .step-tab.active { background:var(--primary); color:#fff; border-color:var(--primary); }
    .slide { display:none; background:var(--card); border-radius:18px; padding:18px 16px; border:2px solid var(--border); }
    .slide.active { display:block; }
    h2 { color:#0369a1; margin-bottom:12px; }
    .card-box { border-radius:14px; padding:13px 14px; margin-bottom:10px; border:2px solid #e2e8f0; }
    .b-blue { background:var(--primary-light); border-color:#7dd3fc; }
    .b-green { background:var(--green-light); border-color:#86efac; }
    .b-amber { background:var(--amber-light); border-color:#fcd34d; }
    .example-box { background:#fff; border:1px solid #cbd5e1; border-right:5px solid var(--primary); border-radius:10px; padding:10px 12px; margin-top:8px; font-weight:600; }
    .quiz-option { display:flex; align-items:center; width:100%; min-height:50px; background:#f8fafc; border:2px solid #cbd5e1; border-radius:14px; padding:12px 16px; margin-bottom:10px; font-size:1.05rem; font-weight:700; text-align:right; }
    .quiz-option.selected-correct { background:var(--green-light); border-color:var(--green); color:#166534; }
    .quiz-option.selected-wrong { background:var(--danger-light); border-color:var(--danger); color:#991b1b; }
    .feedback { display:none; border-radius:14px; padding:12px 14px; margin-top:10px; font-weight:700; }
    .feedback.show { display:block; }
    .feedback.ok { background:var(--green-light); border:2px solid #86efac; color:#166534; }
    .feedback.err { background:var(--danger-light); border:2px solid #fca5a5; color:#991b1b; }
    .nav-row { display:flex; gap:10px; margin-top:18px; padding-top:14px; border-top:2px solid #f1f5f9; }
    .btn { flex:1; min-height:48px; border:none; border-radius:12px; padding:10px 14px; font-size:0.98rem; font-weight:700; }
    .btn-primary { background:var(--primary); color:#fff; }
    .btn-secondary { background:#e2e8f0; color:#334155; }
    .btn:disabled { opacity:0.45; }
  </style>
</head>
<body>
  <div class="container">
    <div class="header-card">
      <div class="badge-row">
        ${if (lesson.grade.isNotBlank()) """<span class="badge">${esc(lesson.grade)}</span>""" else ""}
        ${if (lesson.subject.isNotBlank()) """<span class="badge">${esc(lesson.subject)}</span>""" else ""}
        ${if (lesson.week.isNotBlank()) """<span class="badge">${esc(lesson.week)}</span>""" else ""}
      </div>
      <h1>${esc(lesson.scormTitle)}</h1>
      <p>${esc(lesson.subtitle)}</p>
    </div>
    <div class="progress-wrap">
      <div class="progress-top"><span id="stepLabel">${esc(stepLabels[0])}</span><span id="scormStatus">جاهز للتعلّم 🌟</span></div>
      <div class="progress-bar"><div class="progress-fill" id="progressFill"></div></div>
    </div>
    <div class="step-tabs">$tabsHtml</div>
    $slidesHtml
  </div>
  <script>
    var scormAPI = null, scormInitialized = false;
    function findAPI(w){ var t=0; while(!w.API && w.parent && w.parent!=w){ if(++t>10) return null; w=w.parent; } return w.API||null; }
    window.addEventListener("load", function(){
      try {
        scormAPI = findAPI(window) || (window.opener ? findAPI(window.opener) : null);
        if (scormAPI && scormAPI.LMSInitialize("") === "true") {
          scormInitialized = true;
          scormAPI.LMSSetValue("cmi.core.lesson_status","incomplete");
          scormAPI.LMSSetValue("cmi.core.score.min","0");
          scormAPI.LMSSetValue("cmi.core.score.max","100");
          scormAPI.LMSCommit("");
        }
      } catch(e){}
    });
    var stepNames = ${JSONArray(stepLabels)};
    var totalSlides = $totalSlides;
    var qScores = {};
    function goToSlide(i){
      document.querySelectorAll(".slide").forEach(function(s,idx){s.classList.toggle("active",idx===i);});
      document.querySelectorAll(".step-tab").forEach(function(t,idx){t.classList.toggle("active",idx===i);});
      document.getElementById("stepLabel").textContent = stepNames[i]||"";
      document.getElementById("progressFill").style.width = Math.round(((i+1)/totalSlides)*100)+"%";
      window.scrollTo({top:0,behavior:"smooth"});
    }
    function checkQ(btn, qIdx, ok, exp){
      var blk = document.getElementById("qblock-"+qIdx);
      blk.querySelectorAll(".quiz-option").forEach(function(b){b.classList.remove("selected-correct","selected-wrong");});
      var fb = document.getElementById("qfb-"+qIdx); fb.classList.add("show");
      if(ok){
        btn.classList.add("selected-correct"); fb.className="feedback show ok";
        fb.textContent = "🌟 أحسنت! " + (exp || "إجابة صحيحة!");
        qScores[qIdx] = 1;
      } else {
        btn.classList.add("selected-wrong"); fb.className="feedback show err";
        fb.textContent = "💡 حاول مرة أخرى! راجع الشرح ثم اختر الإجابة الصحيحة.";
        qScores[qIdx] = 0;
      }
    }
    function completeLesson(){
      var totalQ = document.querySelectorAll(".q-block").length || 1;
      var right = Object.values(qScores).reduce(function(a,b){return a+b;}, 0);
      var pct = Math.round((right / totalQ) * 100);
      if(scormInitialized && scormAPI){
        try {
          scormAPI.LMSSetValue("cmi.core.score.raw", String(pct));
          scormAPI.LMSSetValue("cmi.core.lesson_status", pct >= 50 ? "passed" : "completed");
          scormAPI.LMSCommit(""); scormAPI.LMSFinish("");
        } catch(e){}
      }
      document.getElementById("scormStatus").textContent="تم الإنجاز ("+pct+"%) ✓";
      document.getElementById("scormStatus").style.color="#16a34a";
    }
  </script>
</body>
</html>"""
    }
}
