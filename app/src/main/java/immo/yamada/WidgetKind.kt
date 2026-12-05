package immo.yamada

internal enum class WidgetKind(
    val type: Int,
    val key: String,
    val colorOsSize: Int,
    val label: Int,
    private val englishLabel: String,
    private val russianLabel: String,
) {
    PHOTO(0x4C4F434C, "photo", 10, R.string.photo, "Photo", "Фото"),
    TEXT(0x4C4F434D, "text", 5, R.string.custom_text, "Custom text", "Свой текст"),
    COLLAGE(0x4C4F434E, "collage", 5, R.string.collage, "Photo collage", "Фотоколлаж"),
    CALENDAR(0x4C4F434F, "calendar", 5, R.string.calendar, "Calendar", "Календарь"),
    APP_SHORTCUT(0x4C4F4350, "app_shortcut", 10, R.string.app_shortcut, "App shortcut", "Приложение"),
    EXTERNAL(0x4C4F4351, "external", 5, R.string.external_widget, "External", "Внешний"),
    EXTERNAL_SMALL(0x4C4F4352, "external_small", 10, R.string.external_widget_small, "External compact", "Внешний компактный");

    val url = "lockery://immo.yamada/$key"
    val wide get() = colorOsSize == 5
    val isExternal get() = this == EXTERNAL || this == EXTERNAL_SMALL

    fun systemLabel(language: String) = if (language == "ru") russianLabel else englishLabel
}
