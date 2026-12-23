package lk.singlish.keyboard

/** Colours of one theme. The background runs from [back] at the top to [back2] at the bottom. */
class Palette(
    val back: Int, val back2: Int, val key: Int, val special: Int, val pressed: Int,
    val ink: Int, val faint: Int, val accent: Int, val onAccent: Int,
    /** Colours that drift slowly behind the keys. */
    val moving: IntArray? = null,
) {
    companion object {
        /** Colours are written as AARRGGBB. */
        private fun of(vararg c: Long) = c.map { it.toInt() }.let { Palette(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8]) }

        val LIGHT = of(0xFFE9EDF1, 0xFFDDE3E9, 0xFFFFFFFF, 0xFFC5CDD6, 0xFFA9B5C2, 0xFF14181D, 0xFF56616D, 0xFF0B7A6B, 0xFFFFFFFF)
        val DARK = of(0xFF181B20, 0xFF121418, 0xFF333941, 0xFF23272D, 0xFF59626D, 0xFFF3F5F7, 0xFFAAB4C0, 0xFF4FD1B8, 0xFF04231D)
        val LAGOON = of(0xFF0C5C74, 0xFF083048, 0x33FFFFFF, 0x1AFFFFFF, 0x66FFFFFF, 0xFFFFFFFF, 0xFFC4E4EC, 0xFFFFC145, 0xFF33220A)
        val SUNSET = of(0xFF7A2E52, 0xFF33204F, 0x33FFFFFF, 0x1AFFFFFF, 0x66FFFFFF, 0xFFFFFFFF, 0xFFF0CFDA, 0xFFFF9A62, 0xFF3A1405)
        val PADDY = of(0xFFDDEBCB, 0xFFC2DDB4, 0xFFFBFFF5, 0xFFA5C795, 0xFF8AB37A, 0xFF16240F, 0xFF46603A, 0xFF2D6A34, 0xFFFFFFFF)
        val ROSE = of(0xFFFBE4E6, 0xFFF3CBD3, 0xFFFFFAFA, 0xFFE5A9B6, 0xFFD78FA0, 0xFF2E1219, 0xFF7A4552, 0xFFB3264E, 0xFFFFFFFF)
        val NIGHT = of(0xFF000000, 0xFF000000, 0xFF1C1E22, 0xFF101114, 0xFF464B54, 0xFFF3F5F7, 0xFF9AA4B0, 0xFFFFC145, 0xFF2B1D00)
        val FOREST = of(0xFF14402F, 0xFF0A2219, 0x2EFFFFFF, 0x17FFFFFF, 0x66FFFFFF, 0xFFFFFFFF, 0xFFB9DCCB, 0xFF9BE36D, 0xFF10260A)
        val SKY = of(0xFFDCEBFA, 0xFFC3DBF3, 0xFFFCFEFF, 0xFFA3C4E6, 0xFF86AFD9, 0xFF0D1E30, 0xFF3F5A76, 0xFF1B62B5, 0xFFFFFFFF)
        val SAND = of(0xFFF6EBD9, 0xFFEAD8BB, 0xFFFFFCF6, 0xFFD6BC92, 0xFFC4A678, 0xFF2A1F0F, 0xFF6C5637, 0xFFA8530F, 0xFFFFFFFF)

        // Dark enough everywhere for white letters.
        private fun moving(accent: Long, onAccent: Long, vararg c: Long) = Palette(
            c[0].toInt(), c[1].toInt(), 0x33FFFFFF, 0x1AFFFFFF, 0x66FFFFFF, 0xFFFFFFFF.toInt(), 0xFFE3E9F0.toInt(),
            accent.toInt(), onAccent.toInt(), IntArray(c.size) { c[it].toInt() },
        )
        val AURORA = moving(0xFF7CF5C4, 0xFF04281C, 0xFF0B2A4A, 0xFF0C6B63, 0xFF1F4E8C, 0xFF5B2A7A)
        val OCEAN = moving(0xFFFFD166, 0xFF33260A, 0xFF04304F, 0xFF0A6C8C, 0xFF0B4A78, 0xFF127C7A)
        val EMBER = moving(0xFFFFD08A, 0xFF3A1A05, 0xFF5A1732, 0xFFA8421F, 0xFF7A1F3D, 0xFF8A5A12)
    }
}

enum class Group(val title: Int) { AUTO(R.string.theme_auto_group), DARK(R.string.theme_dark_group), LIGHT(R.string.theme_light_group), MOVING(R.string.theme_moving_group) }

enum class Theme(val title: Int, val palette: Palette?, val group: Group) {
    PHONE(R.string.theme_phone, null, Group.AUTO),
    DARK(R.string.theme_dark, Palette.DARK, Group.DARK),
    NIGHT(R.string.theme_night, Palette.NIGHT, Group.DARK),
    LAGOON(R.string.theme_lagoon, Palette.LAGOON, Group.DARK),
    SUNSET(R.string.theme_sunset, Palette.SUNSET, Group.DARK),
    FOREST(R.string.theme_forest, Palette.FOREST, Group.DARK),
    LIGHT(R.string.theme_light, Palette.LIGHT, Group.LIGHT),
    PADDY(R.string.theme_paddy, Palette.PADDY, Group.LIGHT),
    ROSE(R.string.theme_rose, Palette.ROSE, Group.LIGHT),
    SKY(R.string.theme_sky, Palette.SKY, Group.LIGHT),
    SAND(R.string.theme_sand, Palette.SAND, Group.LIGHT),
    AURORA(R.string.theme_aurora, Palette.AURORA, Group.MOVING),
    OCEAN(R.string.theme_ocean, Palette.OCEAN, Group.MOVING),
    EMBER(R.string.theme_ember, Palette.EMBER, Group.MOVING),
}
