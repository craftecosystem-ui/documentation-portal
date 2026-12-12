package com.fieldrepository.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptInsightBatcherTest {

    private fun view(id: String, state: String = "PROCESSING") = TranscriptInsightViewDto(mediaId = id, state = state)

    @Test
    fun cardsAskingTogetherShareOneRequest() = runBlocking {
        val calls = mutableListOf<List<String>>()
        val batcher = TranscriptInsightBatcher({ ids ->
            synchronized(calls) { calls += ids }
            ids.filter { it != "gone" }.associateWith { view(it) }
        })
        val answers = listOf("a", "b", "c", "gone", "a").map { id -> async { batcher.load(id) } }.awaitAll()
        assertEquals(listOf(listOf("a", "b", "c", "gone")), calls)
        assertEquals("a", answers[0]?.mediaId)
        assertEquals("c", answers[2]?.mediaId)
        assertNull(answers[3])
        assertEquals("a", answers[4]?.mediaId)
    }

    @Test
    fun moreThanFiftyIdsAreSplit() = runBlocking {
        val sizes = mutableListOf<Int>()
        val batcher = TranscriptInsightBatcher({ ids ->
            synchronized(sizes) { sizes += ids.size }
            emptyMap()
        })
        (1..120).map { id -> async { batcher.load("m$id") } }.awaitAll()
        assertEquals(listOf(50, 50, 20), sizes)
    }
}
