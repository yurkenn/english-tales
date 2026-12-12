package com.yurken.englishtales.ui

import org.junit.Assert.*
import org.junit.Test

class VoicePackTest {
    private val entry = """{"speaker":"narrator","text":"It’s me!","file":"one.m4a"}"""
    private fun parse(rows: String) = VoicePack.parse("""{"schemaVersion":1,"entries":[$rows]}""")
    private val pack = parse(entry)

    @Test fun exactTextAndActorAreTheEntireKey() {
        val actor = entry.replace("narrator", "ece").replace("one.m4a", "two.m4a")
        val both = parse("$entry,$actor")
        assertEquals(VoiceClip("one.m4a"), both[NARRATOR, "It’s me!"])
        assertEquals("two.m4a", both["ece", "It’s me!"]!!.file)
        assertNull(both["can", "It’s me!"])
        for (edit in listOf("It's me!", "It’s me", "it’s me!", "It’s me! ", "It’s  me!")) {
            assertNull(both[NARRATOR, edit])
        }
    }

    @Test fun gamesRequireEveryTextInTheirOwnDraw() {
        val all = listOf("It’s me!", "It’s me!")
        for (voice in listOf(null, false, true)) {
            assertEquals(voice, parse("").available(all, voice))
            assertEquals(true, pack.available(all, voice))
            assertEquals(voice, pack.available(all + "missing", voice))
            assertEquals(voice, pack.available(all, voice, "ece"))
        }
    }

    @Test fun malformedOrAmbiguousIndexIsRejected() {
        for (bad in listOf("{}", "[]", """{"schemaVersion":2,"entries":[]}""",
            """{"schemaVersion":1,"entries":[],"entries":[]}""", """{"schemaVersion":1,"entries":[]} true""",
            """{"schemaVersion":1,"entries":[],"other":0}""", """{"schemaVersion":1,"entries":[null]}""")) {
            assertThrows(IllegalArgumentException::class.java) { VoicePack.parse(bad) }
        }
        for (bad in listOf(entry.replace("It’s me!", " "), entry.replace("narrator", "a b"),
            entry.replace("one.m4a", "../one.m4a"), entry.replace("one.m4a", "one.ogg"),
            entry.replace("one.m4a", "one.wav"), entry.replace("\"It’s me!\"", "123"),
            entry.replace("}", ""","startMs":0,"endMs":100}"""),
            entry.replace("}", ""","file":"two.m4a"}"""), entry.replace("file", "other"),
            "$entry,${entry.replace("one", "two")}", "$entry,${entry.replace("me", "you")}")) {
            assertThrows(bad, IllegalArgumentException::class.java) { parse(bad) }
        }
    }

    @Test fun mixedRunsKeepAbsoluteHighlightsAndBatchAdjacentUtterances() {
        val texts = listOf("one", "two", "It’s me!", "It’s me!", "five", "six")
        val parts = pack.plan(texts)
        assertEquals(listOf(0, 2, 3, 4), parts.map { it.first })
        assertEquals(listOf(false, true, true, false), parts.map { it.clip != null })
        assertEquals(texts, parts.flatMap { it.texts })
        assertEquals(listOf(NarrationPart(0, texts, null)), VoicePack.EMPTY.plan(texts))
        assertEquals(VoicePack.EMPTY.plan(texts), pack.plan(texts, "ece"))
    }

    @Test fun consecutiveClipsFollowTheRequestedOrder() {
        val other = entry.replace("It’s me!", "Hello").replace("one.m4a", "two.m4a")
        val parts = parse("$entry,$other").plan(listOf("Hello", "It’s me!"))
        assertEquals(listOf("two.m4a", "one.m4a"), parts.map { it.clip?.file })
        assertEquals(listOf(0, 1), parts.map { it.first })
    }
}
