package org.cleantv.launcher

/** All display settings are local. Validate persisted values after an APK update or restore. */
internal class HomeSettings(read: (String, Int) -> Int) {
    // Keep saved legacy IDs. An untouched installation starts in CatTV beige.
    private val customLegacy = read("swatch", -1) >= 0 || read("scene", -1) >= 0
    val mode = read("mode", if (customLegacy) 0 else 3).coerceIn(0, 3)
    val swatchKey = if (mode == 3) "beigeSwatch" else "swatch"
    val sceneKey = if (mode == 3) "beigeScene" else "scene"
    val swatch = read(swatchKey, if (mode == 3) 6 else 0).coerceIn(0, 9)
    val columns = read("columns", 5).coerceIn(3, 7)
    val height = read("height", 1).coerceIn(0, 2)
    val spacing = read("spacing", 1).coerceIn(0, 2)
    val corner = read("corner", 1).coerceIn(0, 2)
    val labels = read("labels", 0).coerceIn(0, 3)
    val clock = read("clock", 0).coerceIn(0, 3)
    val date = read("date", 0).coerceIn(0, 2)
    val hero = read("hero", 0).coerceIn(0, 2)
    val scene = read(sceneKey, if (mode == 3) 5 else 0).coerceIn(0, 5)
    val startup = read("startup", 0).coerceIn(0, 2)

    val tileHeight get() = listOf(70, 87, 116)[height]
    val radius get() = listOf(4, 11, 21)[corner]
    val gutter get() = listOf(2, 5, 9)[spacing]
    val clockSize get() = if (hero == 1) 42 else if (clock == 1) 56 else 77
    val hasClock get() = hero != 2 && clock != 3
    val hasDate get() = hero != 2 && date != 2

    // Keep room for at least one full row, including a large tile and the optional welcome bar.
    fun bannerHeight(singleRow: Boolean, invitation: Boolean): Int = when {
        hero == 2 -> 0
        hero == 1 -> 99
        invitation -> if (singleRow) 183 else 151
        singleRow -> 223
        else -> 161
    }
}

internal fun showInvite(seen: Int, installed: Int, saved: Boolean?): Boolean =
    saved ?: (seen != installed)
