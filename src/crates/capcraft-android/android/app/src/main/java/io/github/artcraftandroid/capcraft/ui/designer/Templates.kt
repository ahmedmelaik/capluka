package io.github.artcraftandroid.capcraft.ui.designer

/*
 * Ready-made designs, drawn entirely from text, shapes and gradients (no pictures to ship), with
 * Arabic wording to replace. Some move, and export as videos.
 */

class Template(val key: String, val name: String, val w: Int, val h: Int, val build: (id: String) -> Design)

private fun txt(
    text: String,
    x: Float,
    y: Float,
    size: Float,
    font: String,
    color: Long,
    box: Float = 960f,
    bold: Boolean = false,
    motion: Motion = Motion(),
    shadow: Boolean = false,
    stroke: Pair<Long, Float>? = null,
    plate: Long? = null,
    lineSpacing: Float = 1f,
    rotation: Float = 0f,
) = TextLayer(
    id = newId(),
    t = Transform(x, y, 1f, rotation),
    motion = motion,
    text = text,
    fontId = font,
    bold = bold,
    size = size,
    color = color.toInt(),
    boxWidth = box,
    lineSpacing = lineSpacing,
    shadow = shadow,
    strokeColor = (stroke?.first ?: 0xFF000000).toInt(),
    strokeWidth = stroke?.second ?: 0f,
    bg = plate != null,
    bgColor = (plate ?: 0xFF000000).toInt(),
    bgPadding = 0.45f,
    bgRadius = 0.35f,
)

private fun shape(
    kind: ShapeKind,
    x: Float,
    y: Float,
    w: Float,
    h: Float = w,
    fill: Long? = null,
    stroke: Pair<Long, Float>? = null,
    rotation: Float = 0f,
    corner: Float = 0f,
    motion: Motion = Motion(),
    opacity: Float = 1f,
) = ShapeLayer(
    id = newId(),
    t = Transform(x, y, 1f, rotation),
    opacity = opacity,
    motion = motion,
    kind = kind,
    w = w,
    h = h,
    fill = (fill ?: 0xFFFFFFFF).toInt(),
    fillOn = fill != null,
    strokeColor = (stroke?.first ?: 0xFFFFFFFF).toInt(),
    strokeWidth = stroke?.second ?: 0f,
    corner = corner,
)

private fun gradient(a: Long, b: Long, angle: Float = 90f) = Background(color = a.toInt(), gradTo = b.toInt(), gradAngle = angle)

private fun pulse(speed: Float = 1f, start: Float = 0f) = Motion(loop = AnimLoop.Pulse, loopSpeed = speed, start = start)
private fun come(a: AnimIn, start: Float = 0f, dur: Float = 0.8f) = Motion(inType = a, inDur = dur, start = start)

val TEMPLATES: List<Template> = listOf(
    Template("ramadan", "رمضان كريم", 1080, 1920) { id ->
        Design(
            id, "رمضان كريم", 1080, 1920, gradient(0xFF0B1E4A, 0xFF3B1E5E), duration = 6f,
            layers = listOf(
                shape(ShapeKind.Star, 180f, 260f, 60f, fill = 0xFFF5C451, motion = Motion(loop = AnimLoop.Flicker, loopSpeed = 0.7f)),
                shape(ShapeKind.Star, 900f, 380f, 44f, fill = 0xFFF5C451, motion = Motion(loop = AnimLoop.Flicker, loopSpeed = 1.1f)),
                shape(ShapeKind.Star, 820f, 180f, 30f, fill = 0xFFFDE68A, motion = Motion(loop = AnimLoop.Flicker, loopSpeed = 0.9f)),
                shape(ShapeKind.Star, 260f, 1500f, 36f, fill = 0xFFFDE68A, motion = Motion(loop = AnimLoop.Flicker, loopSpeed = 1.3f)),
                txt("🌙", 540f, 640f, 340f, "system", 0xFFFFFFFF, motion = Motion(inType = AnimIn.ZoomFade, inDur = 1.2f, loop = AnimLoop.Float, loopSpeed = 0.6f)),
                txt("رمضان كريم", 540f, 1040f, 180f, "ruqaa", 0xFFF5C451, shadow = true, motion = come(AnimIn.Wipe, 0.6f, 1.2f)),
                txt("كل عام وأنتم بخير", 540f, 1250f, 66f, "tajawal", 0xFFFFFFFF, motion = come(AnimIn.Fade, 1.6f)),
                txt("اكتب اسمك هنا", 540f, 1680f, 46f, "tajawal", 0xFFFFFFFF, plate = 0x33FFFFFF, motion = come(AnimIn.SlideUp, 2.2f)),
            ),
        )
    },
    Template("eid", "عيد مبارك", 1080, 1080) { id ->
        Design(
            id, "عيد مبارك", 1080, 1080, gradient(0xFF0F766E, 0xFF064E3B, 135f), duration = 5f,
            layers = listOf(
                shape(ShapeKind.Circle, 540f, 540f, 880f, stroke = 0xFFF5C451 to 0.008f, motion = Motion(loop = AnimLoop.Spin, loopSpeed = 0.2f)),
                shape(ShapeKind.Star, 170f, 170f, 70f, fill = 0xFFF5C451, motion = pulse(0.8f)),
                shape(ShapeKind.Star, 910f, 910f, 70f, fill = 0xFFF5C451, motion = pulse(0.8f)),
                txt("عيد مبارك", 540f, 480f, 160f, "messiri", 0xFFFFFFFF, bold = true, shadow = true, motion = come(AnimIn.Pop, 0.2f)),
                txt("تقبّل الله منا ومنكم صالح الأعمال", 540f, 660f, 54f, "tajawal", 0xFFFDE68A, box = 900f, motion = come(AnimIn.Fade, 1f)),
                txt("من: اكتب اسمك", 540f, 820f, 42f, "tajawal", 0xFFFFFFFF, plate = 0x33000000, motion = come(AnimIn.SlideUp, 1.6f)),
            ),
        )
    },
    Template("wedding", "دعوة زفاف", 1080, 1350) { id ->
        Design(
            id, "دعوة زفاف", 1080, 1350, Background(color = 0xFFFBF6EE.toInt()),
            layers = listOf(
                shape(ShapeKind.Rect, 540f, 675f, 980f, 1250f, stroke = 0xFFC5A880 to 0.006f),
                shape(ShapeKind.Rect, 540f, 675f, 930f, 1200f, stroke = 0xFFC5A880 to 0.002f),
                txt("بسم الله الرحمن الرحيم", 540f, 190f, 48f, "amiri", 0xFF5B4636),
                txt("يتشرّف آل العريس وآل العروس\nبدعوتكم لحضور حفل زفاف", 540f, 360f, 50f, "amiri", 0xFF5B4636, lineSpacing = 1.2f),
                txt("محمد  ♥  سارة", 540f, 590f, 140f, "ruqaa", 0xFFB08D57),
                shape(ShapeKind.Diamond, 540f, 740f, 26f, fill = 0xFFC5A880),
                txt("وذلك بمشيئة الله تعالى", 540f, 830f, 44f, "amiri", 0xFF5B4636),
                txt("الخميس ١٥ رجب ١٤٤٨هـ", 540f, 940f, 54f, "amiri", 0xFF5B4636, bold = true),
                txt("الساعة الثامنة مساءً — قاعة الأندلس", 540f, 1040f, 42f, "amiri", 0xFF7A6552),
                txt("بحضوركم تكتمل فرحتنا", 540f, 1170f, 40f, "amiri", 0xFFB08D57),
            ),
        )
    },
    Template("sale", "عرض خاص", 1080, 1080) { id ->
        Design(
            id, "عرض خاص", 1080, 1080, gradient(0xFFEF4444, 0xFFF97316, 45f), duration = 5f,
            layers = listOf(
                shape(ShapeKind.Circle, 120f, 140f, 300f, fill = 0x22FFFFFF),
                shape(ShapeKind.Circle, 980f, 960f, 420f, fill = 0x22FFFFFF),
                txt("عرض خاص", 540f, 270f, 120f, "lalezar", 0xFFFFFFFF, motion = come(AnimIn.SlideDown, 0f)),
                txt("خصم ٥٠٪", 540f, 540f, 230f, "lalezar", 0xFFFDE047, stroke = 0xFF7F1D1D to 0.06f, rotation = -4f,
                    motion = Motion(inType = AnimIn.Pop, inDur = 0.7f, start = 0.4f, loop = AnimLoop.Pulse, loopSpeed = 0.8f)),
                txt("على جميع المنتجات", 540f, 780f, 58f, "tajawal", 0xFFFFFFFF, bold = true, motion = come(AnimIn.Fade, 1.1f)),
                txt("لفترة محدودة", 540f, 920f, 50f, "tajawal", 0xFFDC2626, bold = true, plate = 0xFFFFFFFF, motion = come(AnimIn.SlideUp, 1.5f)),
            ),
        )
    },
    Template("quote", "اقتباس", 1080, 1080) { id ->
        Design(
            id, "اقتباس", 1080, 1080, Background(color = 0xFF111827.toInt()), duration = 6f,
            layers = listOf(
                txt("❝", 540f, 250f, 240f, "amiri", 0xFF3B82F6, motion = come(AnimIn.Fade, 0f)),
                txt("النجاح ليس نهاية الطريق، والفشل ليس قاتلًا؛ إنما الشجاعة للاستمرار هي ما يهم.", 540f, 540f, 66f, "amiri", 0xFFFFFFFF,
                    box = 880f, lineSpacing = 1.25f, motion = Motion(inType = AnimIn.TypeWords, inDur = 3f, start = 0.4f)),
                shape(ShapeKind.Rect, 540f, 760f, 180f, 6f, fill = 0xFF3B82F6, motion = come(AnimIn.Wipe, 3.4f, 0.6f)),
                txt("— اكتب اسم القائل", 540f, 840f, 42f, "tajawal", 0xFF9CA3AF, motion = come(AnimIn.Fade, 3.6f)),
            ),
        )
    },
    Template("youtube", "صورة يوتيوب", 1280, 720) { id ->
        Design(
            id, "صورة يوتيوب", 1280, 720, gradient(0xFF1E3A8A, 0xFF0B1220, 0f),
            layers = listOf(
                shape(ShapeKind.Circle, 270f, 400f, 400f, fill = 0x33FFFFFF, stroke = 0xFFFFFFFF to 0.02f),
                txt("ضع صورتك\nهنا", 270f, 400f, 44f, "tajawal", 0xFFFFFFFF, box = 300f),
                txt("عنوان الفيديو هنا", 820f, 270f, 120f, "lalezar", 0xFFFACC15, box = 820f, stroke = 0xFF000000 to 0.08f, shadow = true),
                shape(ShapeKind.Rect, 860f, 540f, 520f, 120f, fill = 0xFFDC2626, rotation = -3f, corner = 0.2f),
                txt("شاهد الآن", 860f, 540f, 66f, "tajawal", 0xFFFFFFFF, bold = true, rotation = -3f),
            ),
        )
    },
    Template("event", "إعلان فعالية", 1080, 1920) { id ->
        Design(
            id, "إعلان فعالية", 1080, 1920, gradient(0xFF0EA5E9, 0xFF6366F1), duration = 7f,
            layers = listOf(
                shape(ShapeKind.Circle, 950f, 220f, 380f, fill = 0x22FFFFFF, motion = Motion(loop = AnimLoop.Float, loopSpeed = 0.5f)),
                shape(ShapeKind.Hexagon, 140f, 1650f, 260f, fill = 0x22FFFFFF, motion = Motion(loop = AnimLoop.Spin, loopSpeed = 0.15f)),
                txt("ورشة عمل", 540f, 380f, 50f, "tajawal", 0xFFFFFFFF, bold = true, plate = 0x40000000, motion = come(AnimIn.Fade, 0f)),
                txt("أساسيات التصميم\nبالعربي", 540f, 640f, 130f, "changa", 0xFFFFFFFF, bold = true, lineSpacing = 1.05f, motion = come(AnimIn.SlideUp, 0.4f, 0.9f)),
                txt("📅  السبت ٢٠ ديسمبر", 540f, 1000f, 58f, "tajawal", 0xFFFFFFFF, motion = come(AnimIn.SlideLeft, 1.2f)),
                txt("⏰  ٧:٠٠ مساءً", 540f, 1110f, 58f, "tajawal", 0xFFFFFFFF, motion = come(AnimIn.SlideLeft, 1.5f)),
                txt("📍  أونلاين عبر زووم", 540f, 1220f, 58f, "tajawal", 0xFFFFFFFF, motion = come(AnimIn.SlideLeft, 1.8f)),
                txt("سجّل الآن", 540f, 1560f, 70f, "tajawal", 0xFF4F46E5, bold = true, plate = 0xFFFFFFFF,
                    motion = Motion(inType = AnimIn.Pop, start = 2.3f, loop = AnimLoop.Pulse, loopSpeed = 0.9f)),
            ),
        )
    },
    Template("graduation", "مبروك التخرج", 1080, 1350) { id ->
        Design(
            id, "مبروك التخرج", 1080, 1350, gradient(0xFF1F2937, 0xFF111827), duration = 5f,
            layers = listOf(
                shape(ShapeKind.Circle, 160f, 200f, 26f, fill = 0xFFF43F5E, motion = Motion(loop = AnimLoop.Float)),
                shape(ShapeKind.Triangle, 900f, 260f, 34f, fill = 0xFF22C55E, rotation = 20f, motion = Motion(loop = AnimLoop.Swing)),
                shape(ShapeKind.Rect, 820f, 1120f, 30f, 30f, fill = 0xFF3B82F6, rotation = 30f, motion = Motion(loop = AnimLoop.Wiggle)),
                shape(ShapeKind.Star, 230f, 1080f, 40f, fill = 0xFFFACC15, motion = Motion(loop = AnimLoop.Pulse)),
                txt("🎓", 540f, 400f, 260f, "system", 0xFFFFFFFF, motion = Motion(inType = AnimIn.Bounce, inDur = 1.2f)),
                txt("مبروك التخرج", 540f, 700f, 140f, "messiri", 0xFFFACC15, bold = true, motion = come(AnimIn.ZoomFade, 0.8f)),
                txt("اكتب الاسم هنا", 540f, 880f, 70f, "tajawal", 0xFFFFFFFF, motion = come(AnimIn.Typewriter, 1.4f, 1.2f)),
                txt("دفعة ٢٠٢٦", 540f, 990f, 48f, "tajawal", 0xFF9CA3AF, motion = come(AnimIn.Fade, 2.4f)),
            ),
        )
    },
    Template("note", "منشور متحرك", 1080, 1350) { id ->
        Design(
            id, "منشور متحرك", 1080, 1350, Background(color = 0xFFFDE68A.toInt()), duration = 6f,
            layers = listOf(
                shape(ShapeKind.Rect, 540f, 675f, 900f, 900f, fill = 0xFFFFFBEB, corner = 0.08f, motion = come(AnimIn.Zoom, 0f, 0.6f)),
                txt("اكتب فكرتك هنا\nوشاركها بحركة جميلة", 540f, 640f, 84f, "tajawal", 0xFF1F2937, bold = true, box = 820f, lineSpacing = 1.2f,
                    motion = Motion(inType = AnimIn.Typewriter, inDur = 2.6f, start = 0.6f)),
                shape(ShapeKind.Heart, 540f, 960f, 90f, fill = 0xFFF43F5E, motion = Motion(inType = AnimIn.Pop, start = 3.4f, loop = AnimLoop.Pulse)),
            ),
        )
    },
)
