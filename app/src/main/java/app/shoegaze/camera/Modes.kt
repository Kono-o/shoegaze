package app.shoegaze.camera

/** What the shutter does. Only the ones this phone can manage are offered. */
enum class Mode(val label: String) {
    Night("Night"), Portrait("Portrait"), Photo("Photo"), Video("Video"), Slow("Slow motion"), Lapse("Time-lapse"), Pano("Panorama");
    val films get() = this == Video || this == Slow || this == Lapse
}

/** Width over height, held upright. */
enum class Shape(val label: String, val name_: String, private val fixed: Float?) {
    Classic("3:4", "Standard", 3f / 4), Feed("4:5", "Feed", 4f / 5), Square("1:1", "Square", 1f), Film("2:3", "35mm film", 2f / 3), Tall("9:16", "Story", 9f / 16), Half("1:2", "Half width", 0.5f), Full("Full", "Whole screen", null), Wide("24:65", "Panoramic film", 24f / 65);
    val aspect get() = fixed ?: screen
    companion object { /** This phone's own screen. */ var screen = 9f / 20 }
}

/** Short side of a video, in pixels. */
enum class VideoSize(val label: String, val short: Int) { Small("720p", 720), Full("1080p", 1080), Most("4K", 2160) }
