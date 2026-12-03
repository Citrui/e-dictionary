package com.dayword.app.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.ExperimentalCoroutinesApi

class WordRepository(private val dao: WordDao) {
    val wordbook = dao.observeWordbook()
    @OptIn(ExperimentalCoroutinesApi::class)
    val dueWords = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }.flatMapLatest(dao::observeDueWords)
    val reviewCount = dao.observeReviewCount()

    suspend fun cached(word: String): CachedWord? = dao.cachedWord(normalize(word))

    suspend fun cache(entry: DictionaryEntry): CachedWord {
        val cached = CachedWord(
            word = normalize(entry.word),
            phonetic = entry.pronunciation(),
            meaning = entry.definitions().joinToString("\n"),
            example = entry.examples().joinToString("\n"),
            audioUrl = entry.audioUrl()
        )
        dao.cacheWord(cached)
        return cached
    }

    suspend fun save(entry: DictionaryEntry): String {
        val word = normalize(entry.word)
        cache(entry)
        val now = System.currentTimeMillis()
        val dateKey = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
            .toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)
        dao.addWordDay(WordDay(word, dateKey, now))
        dao.initializeReview(ReviewState(word, nextReviewAt = now))
        return dateKey
    }

    suspend fun grade(word: String, grade: Grade) {
        val now = System.currentTimeMillis()
        val delay = when (grade) {
            Grade.AGAIN -> 10 * 60 * 1000L
            Grade.HARD -> 24 * 60 * 60 * 1000L
            Grade.GOOD -> 3 * 24 * 60 * 60 * 1000L
            Grade.EASY -> 7 * 24 * 60 * 60 * 1000L
        }
        val interval = when (grade) {
            Grade.AGAIN -> 0
            Grade.HARD -> 1
            Grade.GOOD -> 3
            Grade.EASY -> 7
        }
        dao.updateReview(word, now + delay, interval, now)
        dao.addReviewLog(ReviewLog(word = word, reviewedAt = now, grade = grade.name))
    }

    private fun normalize(word: String) = word.trim().lowercase(Locale.ROOT)
}

enum class Grade { AGAIN, HARD, GOOD, EASY }
