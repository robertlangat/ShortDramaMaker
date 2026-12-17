package com.shortdramamaker.ai.feature.editor

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Non-destructive edit decision list. Original clips are never modified: the server
 * renders this description with FFmpeg into a new version. */
@Serializable
data class TimelineClip(
    val uid: String,
    @SerialName("scene_id") val sceneId: String? = null,
    @SerialName("asset_key") val assetKey: String? = null,
    @SerialName("trim_start") val trimStart: Double = 0.0,
    val duration: Double,
    val speed: Double = 1.0,
    val volume: Double = 1.0,
    @SerialName("dialogue_volume") val dialogueVolume: Double = 1.0,
    val rotate: Int = 0,
    val crop: Map<String, Int>? = null,
    val filter: String = "none",
    val brightness: Double = 0.0,
    val contrast: Double = 1.0,
    val saturation: Double = 1.0,
    @Transient val previewUrl: String? = null,
    @Transient val sourceDuration: Double = duration,
    @Transient val label: String = "",
)

@Serializable
data class TextOverlay(val start: Double, val end: Double, val text: String)

@Serializable
data class Timeline(
    val clips: List<TimelineClip> = emptyList(),
    @SerialName("text_overlays") val textOverlays: List<TextOverlay> = emptyList(),
    @SerialName("music_key") val musicKey: String? = null,
    @SerialName("logo_key") val logoKey: String? = null,
) {
    val totalDuration: Double get() = clips.sumOf { it.duration }

    fun split(index: Int, at: Double, newUid: String): Timeline {
        val c = clips.getOrNull(index) ?: return this
        if (at <= 0.2 || at >= c.duration - 0.2) return this
        val first = c.copy(duration = at)
        val second = c.copy(uid = newUid, trimStart = c.trimStart + at * c.speed, duration = c.duration - at)
        return copy(clips = clips.toMutableList().apply { set(index, first); add(index + 1, second) })
    }

    fun move(from: Int, to: Int): Timeline {
        if (from !in clips.indices || to !in clips.indices) return this
        return copy(clips = clips.toMutableList().apply { add(to, removeAt(from)) })
    }
}

/** Bounded undo/redo history of immutable timeline snapshots. */
class History<T>(initial: T, private val limit: Int = 50) {
    private val undo = ArrayDeque<T>()
    private val redo = ArrayDeque<T>()
    var current: T = initial
        private set

    fun push(next: T) {
        if (next == current) return
        undo.addLast(current)
        if (undo.size > limit) undo.removeFirst()
        redo.clear()
        current = next
    }

    fun undo(): T { if (undo.isNotEmpty()) { redo.addLast(current); current = undo.removeLast() }; return current }
    fun redo(): T { if (redo.isNotEmpty()) { undo.addLast(current); current = redo.removeLast() }; return current }
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
}
