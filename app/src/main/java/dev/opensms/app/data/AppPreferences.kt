package dev.opensms.app.data

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED"),
}

enum class FontScalePreset(val label: String, val scale: Float) {
    SMALL("Small", 0.9f),
    MEDIUM("Medium", 1.0f),
    LARGE("Large", 1.15f),
}

enum class SwipeAction(val label: String) {
    ARCHIVE("Archive"),
    DELETE("Delete"),
    MARK_READ("Mark Read"),
    PIN("Pin"),
    NONE("Off"),
}

data class AppAppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val fontScale: FontScalePreset = FontScalePreset.MEDIUM,
    val swipeRightAction: SwipeAction = SwipeAction.ARCHIVE,
    val swipeLeftAction: SwipeAction = SwipeAction.DELETE,
    val showSmartDigest: Boolean = true,
)

data class ContactEntry(
    val name: String,
    val phoneNumber: String,
)

data class HygieneRunResult(
    val removedCount: Int,
    val systemDeletedRows: Int,
)
