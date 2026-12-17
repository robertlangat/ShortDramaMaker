package com.shortdramamaker.ai.core.model

/** Client-side defaults; the server's /config response decides what is actually offered. */
object Catalog {
    val genres = listOf(
        "romance", "comedy", "action", "thriller", "horror", "family_drama", "african_village",
        "workplace_comedy", "relationship_drama", "crime_mystery", "inspirational", "religious",
        "fantasy", "science_fiction", "educational", "childrens",
    )
    val styles = listOf(
        "cinematic_realistic", "photorealistic_drama", "cartoon_3d", "cartoon_2d",
        "anime_inspired", "african_cartoon", "clay", "comic_book", "watercolour", "stop_motion",
        "fantasy_cinematic", "documentary", "romantic_cinematic", "comedy_animation",
        "black_and_white", "childrens_animation",
    )
    val durations = listOf(15, 20, 30, 45, 60, 120, 180, 300)
    val cameraShots = listOf(
        "close_up", "wide_shot", "medium_shot", "over_the_shoulder", "tracking_shot", "zoom_in",
        "zoom_out", "slow_motion", "aerial_shot", "cinematic_pan",
    )
    val aspectRatios = listOf("9:16", "16:9", "1:1", "4:5", "4:3")
    val resolutions = listOf("480p", "720p", "1080p", "2160p")
    val frameRates = listOf(24, 25, 30, 60)
    val transitions = listOf("none", "fade", "dissolve", "slide", "zoom", "wipe", "fadeblack")
    val filters = listOf("none", "warm", "cool", "noir", "vintage", "vivid", "cinematic")
    val languages = mapOf(
        "en" to "English", "sw" to "Kiswahili", "en-sw" to "English + Kiswahili", "fr" to "French",
        "es" to "Spanish", "ar" to "Arabic", "pt" to "Portuguese", "hi" to "Hindi", "de" to "German",
    )
    val rewriteOperations = listOf(
        "rewrite_dialogue" to "Rewrite dialogue", "change_ending" to "Change the ending",
        "add_humour" to "Add humour", "add_suspense" to "Add suspense",
        "translate" to "Translate", "shorten" to "Shorten", "expand" to "Expand",
    )
}

/** The ten creation entry points on the home screen. */
enum class CreateMode(val label: String, val description: String) {
    AI_DRAMA("Create AI Drama", "Step-by-step: idea → script → characters → video"),
    QUICK("Quick Generate", "One tap from idea to finished drama"),
    PHOTO("Photo to Drama", "Star your photos in a template scene"),
    TEXT_TO_VIDEO("Text to Video", "Describe a scene and generate it"),
    IMAGE_TO_VIDEO("Image to Video", "Animate a picture into a clip"),
    SCRIPT_TO_VIDEO("Script to Video", "Paste a script and produce it"),
    ANIMATION("AI Animation", "Cartoon and anime-inspired stories"),
    CONTINUE("Continue a Story", "Make the next episode of a drama"),
    AUDIO("Audio to Video", "Turn a recording into a lip-synced video"),
    EDITOR("AI Video Editor", "Trim, caption and polish a video"),
}
