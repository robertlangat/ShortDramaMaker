package com.shortdramamaker.ai.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptValidationTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun script(speaker: String = "Amani", number: Int = 1) = Script(
        title = "T",
        characters = listOf(ScriptCharacter(name = "Amani")),
        scenes = listOf(
            ScriptScene(number = number, description = "d", durationS = 5.0,
                dialogue = listOf(DialogueLine(speaker, "Hello"))),
        ),
    )

    @Test fun validScriptHasNoErrors() = assertTrue(script().validate().isEmpty())

    @Test fun unknownSpeakerIsRejected() =
        assertTrue(script(speaker = "Ghost").validate().any { "unknown speaker" in it })

    @Test fun sceneNumbersMustBeSequential() =
        assertTrue(script(number = 3).validate().isNotEmpty())

    @Test fun parsesBackendJson() {
        val raw = """{"title":"X","summary":"s","hook":"h","genre":"romance","characters":
            [{"name":"A","description":"","personality":"","age_group":"adult","relationships":""}],
            "scenes":[{"number":1,"description":"d","location":"l","characters":["A"],
            "dialogue":[{"character":"A","line":"hi","emotion":"calm"}],"camera_angle":"close_up",
            "camera_movement":"static","lighting":"","emotions":"","actions":"","duration_s":7.5}],
            "plot_twists":[],"climax":"","ending":"","cliffhanger":null}"""
        val s = json.decodeFromString(Script.serializer(), raw)
        assertEquals(7.5, s.totalDuration, 0.001)
        assertEquals("close_up", s.scenes.first().cameraAngle)
    }
}
