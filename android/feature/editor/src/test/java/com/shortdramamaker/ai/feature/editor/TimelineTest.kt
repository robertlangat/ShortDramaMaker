package com.shortdramamaker.ai.feature.editor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val t = Timeline(listOf(TimelineClip("a", sceneId = "s1", duration = 6.0), TimelineClip("b", sceneId = "s2", duration = 4.0)))

    @Test fun splitKeepsTotalDurationAndOffsetsTrim() {
        val s = t.split(0, 2.5, "a2")
        assertEquals(3, s.clips.size)
        assertEquals(10.0, s.totalDuration, 1e-9)
        assertEquals(2.5, s.clips[1].trimStart, 1e-9)
    }

    @Test fun splitAtEdgesIsIgnored() = assertEquals(t, t.split(0, 0.1, "x"))

    @Test fun undoRedo() {
        val h = History(t)
        h.push(t.move(0, 1))
        assertEquals("b", h.current.clips.first().uid)
        assertEquals("a", h.undo().clips.first().uid)
        assertTrue(h.canRedo)
        assertEquals("b", h.redo().clips.first().uid)
        assertFalse(h.canRedo)
    }

    @Test fun serializesWithBackendFieldNames() {
        val json = Json.encodeToJsonElement(Timeline.serializer(), t.split(0, 2.0, "z")).jsonObject
        val first = json["clips"]!!.jsonArray[1].jsonObject
        assertEquals("s1", first["scene_id"]!!.jsonPrimitive.content)
        assertEquals("2.0", first["trim_start"]!!.jsonPrimitive.content)
        assertFalse(first.containsKey("previewUrl"))
    }
}
