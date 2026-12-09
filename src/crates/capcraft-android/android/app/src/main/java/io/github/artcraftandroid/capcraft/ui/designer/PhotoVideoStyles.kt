package io.github.artcraftandroid.capcraft.ui.designer

import android.graphics.Color

/** Where a print's caption sits. */
enum class PvCaptionPlace {
    /** Centred near the bottom of the photo. */
    Bottom,
    /** In a bottom corner, the side changing from scene to scene. */
    Corner,
}

/**
 * Everything that makes one photo video template look like itself. The renderer draws every
 * template the same way (a table of prints behind, the sharp prints, a camera that drifts and
 * moves on) and takes all its numbers and colours from here.
 */
class PvStyle(
    val key: String,
    val name: String,
    val blurb: String,
    /** The titles' and captions' font, until the user picks another. */
    val font: String,
    val captions: List<String>,
    // the sharp prints
    /** The paper around a photo, as a share of its box's short side; 0 for a borderless photo. */
    val border: Float,
    val paper: Int,
    /** Rounding of the print's corners, as a share of its short side. */
    val corner: Float,
    val shadowAlpha: Int,
    /** How much the prints lean (1 the base angles). */
    val lean: Float,
    /** The most prints a scene may hold. */
    val maxGroup: Int,
    /** A single print's box in a wide video, as shares of the width and height. */
    val singleW: Float,
    val singleH: Float,
    /** Two prints in a wide video: how far each sits from the centre, and each one's box width (shares of the width). */
    val pairOffset: Float,
    val pairW: Float,
    val pairH: Float,
    // the captions
    val captionPlace: PvCaptionPlace,
    val captionBold: Boolean,
    /** Text size as a share of the photo's width. */
    val captionSize: Float,
    val captionColor: Int,
    // the table behind
    val tableBase: Int,
    /** Cell width as a share of the frame's width (wide), rows (wide), row gap and print height as shares of the height. */
    val tableCell: Float,
    val tableRows: Int,
    val tableGap: Float,
    val tableSize: Float,
    val tableLean: Float,
    val tableBlur: Int,
    val tableBlurPasses: Int,
    /** Colour laid over the table, alpha included. */
    val tableVeil: Int,
    /** How far back the table is: 1 moves with the prints, less moves slower. */
    val tableDepth: Float,
    /** Big blurred prints passing close to the camera. */
    val near: Boolean,
    /** How much the camera rises and falls between scenes (1 a little). */
    val camRise: Float,
    /** A flash of light on every move (1), every other move (2), or never (0). */
    val flashEvery: Int,
    val flashWhite: Boolean,
    // the colour of the photos and the whole picture
    val saturation: Float,
    /** Per channel: scale R, G, B, then add R, G, B. */
    val tone: FloatArray,
    val vignette: Int,
    /** A warm colour overlaid on everything, alpha included (0 for none). */
    val warm: Int,
    // opening and close
    val introFrom: Int,
    val introTo: Int,
    val titleColor: Int,
    val subtitleColor: Int,
    val titleBold: Boolean,
    val endVeil: Int,
    val endTitleColor: Int,
) {
    fun caption(scene: Int) = captions[scene % captions.size]
}

object PvStyles {
    /** Framed prints on a table, handwritten captions, a warm light now and then. */
    val Memories = PvStyle(
        key = "memories",
        name = "ألبوم الذكريات",
        blurb = "إطارات ورقية وتعليقات بخط اليد وانتقالات ضوئية دافئة",
        font = "ruqaa",
        captions = listOf(
            "ذكريات جميلة", "للأبد", "لحظات لا تُنسى", "أصدقاء العمر", "أحلام كبيرة", "حب حقيقي",
            "حياة ملوّنة", "ابتسم دائمًا", "رحلة العمر", "معًا", "أيام لا تُنسى", "قلب واحد",
        ),
        border = 0.04f,
        paper = Color.rgb(0xEF, 0xE9, 0xDD),
        corner = 0.006f,
        shadowAlpha = 165,
        lean = 1f,
        maxGroup = 3,
        singleW = 0.62f,
        singleH = 0.76f,
        pairOffset = 0.185f,
        pairW = 0.34f,
        pairH = 0.74f,
        captionPlace = PvCaptionPlace.Bottom,
        captionBold = false,
        captionSize = 0.09f,
        captionColor = Color.rgb(255, 250, 242),
        tableBase = Color.rgb(0x2A, 0x25, 0x21),
        tableCell = 0.27f,
        tableRows = 3,
        tableGap = 0.36f,
        tableSize = 0.5f,
        tableLean = 26f,
        tableBlur = 3,
        tableBlurPasses = 3,
        tableVeil = Color.argb(105, 12, 8, 4),
        tableDepth = 0.6f,
        near = true,
        camRise = 1f,
        flashEvery = 2,
        flashWhite = false,
        saturation = 0.86f,
        tone = floatArrayOf(0.96f, 0.93f, 0.86f, 14f, 10f, 8f),
        vignette = 150,
        warm = Color.argb(26, 255, 170, 90),
        introFrom = Color.rgb(0x55, 0x50, 0x4A),
        introTo = Color.rgb(0x16, 0x14, 0x12),
        titleColor = Color.rgb(0xF4, 0xED, 0xE1),
        subtitleColor = Color.rgb(0xD8, 0xCF, 0xC2),
        titleBold = true,
        endVeil = Color.argb(205, 18, 15, 12),
        endTitleColor = Color.rgb(0xF4, 0xED, 0xE1),
    )

    /** Borderless photos, leaning and overlapping, bold captions in a corner, a white flash on every move. */
    val Cinematic = PvStyle(
        key = "cinematic",
        name = "لحظات سينمائية",
        blurb = "صور بلا إطار بميلان جريء، عناوين عريضة، وومضة بيضاء مع كل انتقال",
        font = "changa",
        captions = listOf(
            "ذكريات رائعة", "قصة حب", "بداية جديدة", "لحظات خالدة", "أجواء رائعة", "ألوان الحياة",
            "روح الشباب", "معًا دائمًا", "أيام مشرقة", "ابتسامة", "حلم جميل", "إلى الأبد",
        ),
        border = 0f,
        paper = Color.rgb(0xF2, 0xF2, 0xF2),
        corner = 0f,
        shadowAlpha = 210,
        lean = 1.7f,
        maxGroup = 2,
        singleW = 0.66f,
        singleH = 0.8f,
        pairOffset = 0.17f,
        pairW = 0.4f,
        pairH = 0.84f,
        captionPlace = PvCaptionPlace.Corner,
        captionBold = true,
        captionSize = 0.065f,
        captionColor = Color.WHITE,
        tableBase = Color.rgb(0x14, 0x17, 0x1C),
        tableCell = 0.34f,
        tableRows = 3,
        tableGap = 0.4f,
        tableSize = 0.62f,
        tableLean = 18f,
        tableBlur = 4,
        tableBlurPasses = 3,
        tableVeil = Color.argb(135, 6, 8, 12),
        tableDepth = 0.55f,
        near = true,
        camRise = 1.2f,
        flashEvery = 1,
        flashWhite = true,
        saturation = 0.95f,
        tone = floatArrayOf(1.03f, 0.98f, 0.92f, 2f, 0f, 4f),
        vignette = 185,
        warm = Color.argb(18, 255, 150, 70),
        introFrom = Color.rgb(0x2C, 0x33, 0x3D),
        introTo = Color.rgb(0x06, 0x08, 0x0B),
        titleColor = Color.rgb(0xF6, 0xEE, 0xDC),
        subtitleColor = Color.rgb(0xA8, 0xB0, 0xBC),
        titleBold = true,
        endVeil = Color.argb(215, 6, 8, 11),
        endTitleColor = Color.rgb(0xF6, 0xEE, 0xDC),
    )

    /** A whole wall of small framed photos, one print at a time in front, the camera sliding across. */
    val Wall = PvStyle(
        key = "wall",
        name = "جدار الصور",
        blurb = "جدار كامل من صورك، والكاميرا تتنقّل عليه من صورة لصورة",
        font = "tajawal",
        captions = listOf(
            "ذكريات للأبد", "لحظات لا تنتهي", "ذكريات حلوة", "أيام ذهبية", "لحظات ثمينة", "دائمًا في القلب",
            "ذكريات جميلة", "إلى الأبد", "أحلى الأيام", "ضحكات", "مغامرة", "بيتنا",
        ),
        border = 0.035f,
        paper = Color.rgb(0xF4, 0xF0, 0xE6),
        corner = 0.012f,
        shadowAlpha = 120,
        lean = 0.35f,
        maxGroup = 1,
        singleW = 0.54f,
        singleH = 0.62f,
        pairOffset = 0.19f,
        pairW = 0.34f,
        pairH = 0.7f,
        captionPlace = PvCaptionPlace.Corner,
        captionBold = false,
        captionSize = 0.06f,
        captionColor = Color.rgb(255, 253, 248),
        tableBase = Color.rgb(0xCF, 0xC6, 0xB8),
        tableCell = 0.17f,
        tableRows = 6,
        tableGap = 0.2f,
        tableSize = 0.24f,
        tableLean = 10f,
        tableBlur = 1,
        tableBlurPasses = 2,
        tableVeil = Color.argb(46, 250, 240, 225),
        tableDepth = 0.8f,
        near = false,
        camRise = 3.2f,
        flashEvery = 2,
        flashWhite = false,
        saturation = 0.9f,
        tone = floatArrayOf(0.97f, 0.96f, 0.9f, 12f, 10f, 10f),
        vignette = 70,
        warm = Color.argb(20, 255, 200, 140),
        introFrom = Color.rgb(0xF3, 0xEC, 0xE0),
        introTo = Color.rgb(0xC9, 0xBD, 0xAA),
        titleColor = Color.rgb(0x4A, 0x3B, 0x2C),
        subtitleColor = Color.rgb(0x7A, 0x68, 0x55),
        titleBold = true,
        endVeil = Color.argb(200, 246, 240, 230),
        endTitleColor = Color.rgb(0x4A, 0x3B, 0x2C),
    )

    val ALL = listOf(Memories, Cinematic, Wall)

    fun byKey(key: String) = ALL.firstOrNull { it.key == key } ?: Memories
}
