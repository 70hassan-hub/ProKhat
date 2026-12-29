package com.prokhat.ui

import android.content.res.AssetManager
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser

/** What a mark is, with where it goes and how it is written. */
enum class HarakaShape(
    val labelEn: String, val labelAr: String, val zone: String, val qalamRatio: Float,
    val placeAr: String, val placeEn: String, val write: Pair<String, String>? = null
) {
    FATHA("Fatha & Kasra", "فتحة وكسرة", "Above or below (علوي أو سفلي)", 0.40f,
        "فوق الحرف فتحةً، وتحته كسرةً، بالميلان نفسه.",
        "Above the letter it is a fatha, below it a kasra. Keep one slant for both.",
        "ابدأ من الأعلى يميناً بكامل عرض القلم واسحب بانسياب نحو الأسفل يساراً." to
            "Start upper-right with full nib width; pull diagonally down-left with a crisp tapered tail."),
    TANWEEN("Tanween", "تنوين", "Above or below (علوي أو سفلي)", 0.38f,
        "فوق الحرف الأخير، وتنوين الكسر أسفله.",
        "Above the last letter, or below it for tanween kasr.",
        "حافظ على مسافة ثابتة بين الشرطتين." to "Keep the two strokes parallel and evenly spaced."),
    DAMMA("Damma", "ضمة", "Upper Band (علوي)", 0.40f,
        "تُوضع في النطاق العلوي على هيئة واو صغيرة.",
        "Sits in the Upper Band like a miniature Waw.",
        "ارسم الرأس بسنّ القلم، ثم انزل بانحناء رشيق نحو اليسار بذيل مدبب." to
            "Form the compact head with the nib corner, then sweep smoothly down-left."),
    SUKUN("Sukun", "سكون", "Upper Band (علوي)", 0.38f,
        "يُوضع فوق الحرف الساكن.", "Centered above a letter without a vowel.",
        "ارسمه بخفة بسنّ القلم حتى لا يثقل بصرياً كالنقطة." to
            "Draw lightly with the nib corner so it stays airy and distinct from a nuqta dot."),
    SHADDA("Shadda", "شدة", "Upper Band (علوي)", 0.38f,
        "فوق الحرف المشدد؛ الفتحة والضمة فوقها والكسرة أسفلها مباشرة.",
        "Above the doubled letter. Fatha and Damma sit above it, while Kasra tucks directly beneath it.",
        "سنون متناسقة من اليمين إلى اليسار." to "Crisp rhythmic teeth moving right-to-left."),
    MADDA("Madda", "مدة", "Upper Band (علوي)", 0.38f,
        "تمتد أفقياً فوق الألف أو حرف المد.", "Runs across above an Alif or a lengthened letter.",
        "ابدأ بخفة يميناً ثم انساب نحو اليسار." to "Enter lightly on the right, then flow to the left."),
    ALIF("Dagger Alif", "ألف خنجرية", "Upper Band (علوي)", 0.36f,
        "ألف صغيرة قائمة تُوضع فوق الحرف في مثل (هٰذا، الرحمٰن).",
        "Upright miniature Alif above the letter, for a long a.",
        "اسحب عمودياً للأسفل مع ترفيع خفيف في النهاية السفلية." to "Pull cleanly downward to a tapered foot."),
    HAMZA("Hamza", "همزة", "Upper / Lower Band", 0.42f,
        "فوق الألف أو أسفلها أو على السطر.", "Above or below an Alif, or on the baseline.",
        "ارسم رأس العين من اليمين لليسار، ثم ارجع بزاوية حادة واسحب القاعدة يساراً." to
            "Form the head of an Ayn right-to-left, pivot back, then sweep left along the base."),
    SMALL_V("Small V", "علامة الإهمال", "Above or below (علوي أو سفلي)", 0.33f,
        "علامة على الحرف المهمل (غير المنقوط) ولملء الفراغ.",
        "Marks a letter that has no dots, and fills open space."),
    LETTERS("Small letters", "حروف صغيرة", "Above or below (علوي أو سفلي)", 0.33f,
        "حرف صغير يُكتب مع الحرف المهمل نفسه لتمييزه عن المنقوط.",
        "A miniature of the undotted letter it goes with, to tell it from a dotted one."),
    STOPS("Words & stops", "كلمات وعلامات وقف", "Above the line (فوق السطر)", 0.33f,
        "علامات الوقف والقراءة، فوق السطر.", "Signs for stopping and reading, above the line."),
    DOTS("Dots", "نقاط", "On the letter (على الحرف)", 0.50f,
        "نقاط الحروف، أو لموازنة الفراغ.", "The dots of letters, or to balance a space."),
    ORNAMENTS("Ornaments", "حليات", "Balanced Void (تزييني)", 0.33f,
        "لموازنة الفراغات دون أن تلتبس بالحركات.",
        "Balances open space without being taken for a vowel."),
    OTHER("Other", "أخرى", "Any (حسب الحاجة)", 0.33f,
        "ضعها حيث يحتاجها التكوين.", "Place it where the composition needs it.");
}

enum class HarakaScript(val labelEn: String, val labelAr: String) {
    THULUTH("Thuluth", "ثلث"), NASKH("Naskh", "نسخ"), OTHER("Other", "أخرى")
}

/** One mark: [d] is its outline as an SVG path about its middle, its longer side [UNIT] long. */
class Haraka(val shape: HarakaShape, val script: HarakaScript, number: Int, private val d: String) {
    val id = "${shape.name}-${script.name}-$number".lowercase()
    val nameEn = "${shape.labelEn} · ${script.labelEn} $number"
    val nameAr = "${shape.labelAr} · ${script.labelAr} $number"

    /** The outline, its longer side 1. */
    val outline: Path by lazy {
        PathParser().parsePathString(d).toPath().apply {
            transform(Matrix().apply { scale(1f / UNIT, 1f / UNIT) })
        }
    }

    fun svg(): String {
        val half = UNIT / 2 + 50
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="${-half} ${-half} ${2 * half} ${2 * half}">""" +
            """<title>$nameEn</title><path fill="#191D35" d="$d"/></svg>"""
    }

    companion object { const val UNIT = 2000 }
}

/** The marks in harakat.txt, a line each (shape, script, outline), by shape, then script. */
internal fun harakatCatalog(assets: AssetManager): List<Haraka> {
    val numbers = mutableMapOf<Pair<HarakaShape, HarakaScript>, Int>()
    return assets.open("harakat.txt").bufferedReader().useLines { lines ->
        lines.map { line ->
            val (shape, script, d) = line.split('\t')
            val kind = HarakaShape.valueOf(shape) to HarakaScript.valueOf(script)
            Haraka(kind.first, kind.second, numbers.merge(kind, 1, Int::plus)!!, d)
        }.toList()
    }.sortedWith(compareBy({ it.shape }, { it.script }))
}
