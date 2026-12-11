package com.fullselfbrowsing.phone.record

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecordingTimelineTest {
    private val id = "6f1c2a34-5b6d-4e7f-8a9b-0c1d2e3f4a5b"
    private val timeline = RecordingTimeline(
        sessionId = id, startedAt = 1_765_400_000_000, width = 1080, height = 2400, density = 2.75f,
        frames = listOf(
            RecordedFrame(0, "0001.webp", null, 1080, 2400),
            RecordedFrame(1_250, slate = RecordingTimeline.SECRET),
        ),
        actions = listOf(
            RecordedAction(350, "click", "Tapped control", "com.android.settings", Box(40, 300, 1040, 420), 540, 360, true, true),
            RecordedAction(900, "press_key", "Interacted with the app", "com.android.settings"),
        ),
        truncated = true, status = "completed",
    )

    @Test fun aTimelineRoundTrips() {
        assertEquals(timeline, RecordingTimeline.parse(timeline.toJson()))
    }

    @Test fun theFileHoldsNoTypedTextAndNoNodeLabel() {
        val json = JSONObject(timeline.toJson())
        val keys = HashSet<String>()
        fun collect(value: Any?) {
            when (value) {
                is JSONObject -> value.keys().forEach { keys.add(it); collect(value.get(it)) }
                is org.json.JSONArray -> (0 until value.length()).forEach { collect(value.get(it)) }
            }
        }
        collect(json)
        assertEquals(
            setOf("v", "sessionId", "startedAt", "width", "height", "density", "truncated", "status", "frames", "actions",
                "at", "still", "w", "h", "slate", "tool", "summary", "package", "x", "y", "tapped", "bounds"),
            keys,
        )
    }

    @Test fun inputThatIsNotATimelineParsesToNull() {
        assertNull(RecordingTimeline.parse("not json"))
        assertNull(RecordingTimeline.parse("[]"))
        assertNull(RecordingTimeline.parse(JSONObject(timeline.toJson()).put("v", 2).toString()))
        assertNull(RecordingTimeline.parse(JSONObject(timeline.toJson()).apply { remove("frames") }.toString()))
        assertNull(RecordingTimeline.parse(JSONObject(timeline.toJson()).apply { remove("sessionId") }.toString()))
    }

    @Test fun aFrameThatCannotBeTrustedBecomesASlate() {
        val json = JSONObject(timeline.toJson())
        val frames = json.getJSONArray("frames")
        frames.getJSONObject(0).put("still", "../../shared_prefs/phone-appearance.xml")
        frames.getJSONObject(1).put("slate", "made up")
        val parsed = RecordingTimeline.parse(json.toString())!!
        assertEquals(listOf(null, null), parsed.frames.map { it.still })
        assertEquals(listOf("unavailable", "unavailable"), parsed.frames.map { it.slate })
    }

    @Test fun anUnmarkedActionCarriesNoPoint() {
        val action = JSONObject(timeline.toJson()).getJSONArray("actions").getJSONObject(1)
        assertFalse(action.has("x"))
        assertFalse(action.has("bounds"))
        assertFalse(RecordingTimeline.parse(timeline.toJson())!!.actions[1].marked)
    }
}
