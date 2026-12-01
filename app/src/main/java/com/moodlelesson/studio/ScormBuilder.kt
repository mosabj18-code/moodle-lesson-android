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

    private fun renderHtml(lesson: GeneratedLesson): String {
        val sections = lesson.sections.take(3)
        val totalSlides = 2 + sections.size
        val stepNames = listOf("الخطوة 1 من $totalSlides: أهداف الدرس") +
            sections.mapIndexed { idx, s -> "الخطوة ${idx + 2} من $totalSlides: ${s.tabLabel.ifBlank { s.heading }}" } +
            listOf("الخطوة $totalSlides من $totalSlides: سؤال بسيط")

        val tabsHtml = buildString {
            append("""<button class="step-tab active" onclick="goToSlide(0)">1. الأهداف</button>""")
            sections.forEachIndexed { idx, s ->
                append("""<button class="step-tab" onclick="goToSlide(${idx + 1})">${idx + 2}. ${esc(s.tabLabel.ifBlank { "الشرح" })}</button>""")
            }
            append("""<button class="step-tab" onclick="goToSlide(${totalSlides - 1})">$totalSlides. سؤال بسيط</button>""")
        }

        val objHtml = lesson.objectives.joinToString("\n") { """<div class="card-box b-blue">✅ ${esc(it)}</div>""" }

        val secSlidesHtml = sections.mapIndexed { idx, sec ->
            val slideIdx = idx + 1
            val pts = sec.points.joinToString("\n") { """<div class="card-box b-amber">${esc(it)}</div>""" }
            val exs = sec.examples.joinToString("\n") { """<div class="example-box">${esc(it)}</div>""" }
            val nextLabel = if (slideIdx == totalSlides - 2) "التالي: سؤال بسيط ←" else "التالي ←"
            """
            <section class="slide">
              <h2>${esc(sec.heading)}</h2>
              ${if (sec.summary.isNotBlank()) """<div class="card-box b-green"><p>${esc(sec.summary)}</p></div>""" else ""}
              $pts
              ${if (exs.isNotBlank()) """<div class="examples-wrap"><strong>📌 أمثلة:</strong>$exs</div>""" else ""}
              <div class="nav-row">
                <button class="btn btn-secondary" onclick="goToSlide(${slideIdx - 1})">→ السابق</button>
                <button class="btn btn-primary" onclick="goToSlide(${slideIdx + 1})">$nextLabel</button>
              </div>
            </section>
            """.trimIndent()
        }.joinToString("\n")

        val optsHtml = lesson.quiz.options.mapIndexed { idx, opt ->
            val isCorrect = if (idx == lesson.quiz.correctIndex) "true" else "false"
            """<button class="quiz-option" onclick="checkAnswer(this, $isCorrect)">${esc(opt)}</button>"""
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
    .step-tab { flex:1 1 100px; min-height:44px; border:2px solid var(--border); background:var(--card); color:var(--muted); padding:8px 6px; border-radius:12px; font-weight:700; font-size:0.84rem; }
    .step-tab.active { background:var(--primary); color:#fff; border-color:var(--primary); }
    .slide { display:none; background:var(--card); border-radius:18px; padding:18px 16px; border:2px solid var(--border); }
    .slide.active { display:block; }
    h2 { color:#0369a1; margin-bottom:12px; }
    .card-box { border-radius:14px; padding:13px 14px; margin-bottom:10px; border:2px solid #e2e8f0; }
    .b-blue { background:var(--primary-light); border-color:#7dd3fc; }
    .b-green { background:var(--green-light); border-color:#86efac; }
    .b-amber { background:var(--amber-light); border-color:#fcd34d; }
    .example-box { background:#f8fafc; border:1px solid #cbd5e1; border-right:5px solid var(--primary); border-radius:10px; padding:10px 12px; margin-top:8px; font-weight:600; }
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
      <div class="progress-top"><span id="stepLabel">${esc(stepNames[0])}</span><span id="scormStatus">جاهز للتعلّم 🌟</span></div>
      <div class="progress-bar"><div class="progress-fill" id="progressFill"></div></div>
    </div>
    <div class="step-tabs">$tabsHtml</div>
    <section class="slide active">
      <h2>🎯 أهداف الدرس</h2>
      $objHtml
      <div class="nav-row"><button class="btn btn-secondary" disabled>السابق</button><button class="btn btn-primary" onclick="goToSlide(1)">ابدأ الشرح ←</button></div>
    </section>
    $secSlidesHtml
    <section class="slide">
      <h2>✅ سؤال بسيط للتحقق من الفهم</h2>
      <div class="card-box b-blue"><p style="font-weight:700;">${esc(lesson.quiz.question)}</p></div>
      $optsHtml
      <div id="quizFeedback" class="feedback"></div>
      <div class="nav-row"><button class="btn btn-secondary" onclick="goToSlide(${totalSlides - 2})">→ السابق</button><button class="btn btn-primary" id="finishBtn" onclick="completeLesson()" disabled>إنهاء وحفظ النتيجة ✓</button></div>
    </section>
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
    var stepNames = ${JSONArray(stepNames)};
    var totalSlides = $totalSlides;
    var answeredCorrectly = false;
    function goToSlide(i){
      document.querySelectorAll(".slide").forEach(function(s,idx){s.classList.toggle("active",idx===i);});
      document.querySelectorAll(".step-tab").forEach(function(t,idx){t.classList.toggle("active",idx===i);});
      document.getElementById("stepLabel").textContent = stepNames[i]||"";
      document.getElementById("progressFill").style.width = Math.round(((i+1)/totalSlides)*100)+"%";
      window.scrollTo({top:0,behavior:"smooth"});
    }
    function checkAnswer(btn, ok){
      document.querySelectorAll(".quiz-option").forEach(function(b){b.classList.remove("selected-correct","selected-wrong");});
      var fb = document.getElementById("quizFeedback"); fb.classList.add("show");
      if(ok){
        btn.classList.add("selected-correct"); fb.className="feedback show ok";
        fb.textContent = "🌟 أحسنت! " + ${JSONObject.quote(lesson.quiz.explanation)};
        answeredCorrectly = true; document.getElementById("finishBtn").disabled = false;
      } else {
        btn.classList.add("selected-wrong"); fb.className="feedback show err";
        fb.textContent = "💡 حاول مرة أخرى! راجع الشرح ثم اختر الإجابة الصحيحة.";
      }
    }
    function completeLesson(){
      if(scormInitialized && scormAPI){
        try {
          scormAPI.LMSSetValue("cmi.core.score.raw", answeredCorrectly?"100":"0");
          scormAPI.LMSSetValue("cmi.core.lesson_status","passed");
          scormAPI.LMSCommit(""); scormAPI.LMSFinish("");
        } catch(e){}
      }
      document.getElementById("scormStatus").textContent="تم الإنجاز (100%) ✓";
      document.getElementById("scormStatus").style.color="#16a34a";
      var fb=document.getElementById("quizFeedback"); fb.className="feedback show ok";
      fb.textContent="🎉 ممتاز! تم حفظ نتيجتك بنجاح.";
    }
  </script>
</body>
</html>"""
    }
}
