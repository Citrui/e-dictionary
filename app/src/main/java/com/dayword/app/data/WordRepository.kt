package com.dayword.app.data

import androidx.room.withTransaction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.ExperimentalCoroutinesApi

class WordRepository(private val database: WordDatabase) {
    private val dao = database.wordDao()

    val wordbook = dao.observeWordbook()
    @OptIn(ExperimentalCoroutinesApi::class)
    val dueWords = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }.flatMapLatest(dao::observeDueWords)
    val reviewCount = dao.observeReviewCount()
    val checkIns = dao.observeCheckIns()

    suspend fun cached(word: String, language: NetworkLanguage = NetworkLanguage.ENGLISH): CachedWord? {
        val key = normalize(word)
        // Saved snapshots take priority so restored backups retain their original definitions.
        dao.savedSources(key).firstOrNull { it.sourceId == language.sourceId }?.let {
            return CachedWord(key, it.phonetic, it.meaning, it.example, "")
        }
        return when (language) {
            NetworkLanguage.ENGLISH -> dao.cachedNetwork(key)
            NetworkLanguage.CHINESE -> dao.cachedChineseNetwork(key)
        }
    }
    suspend fun suggest(prefix: String): List<String> = dao.suggestCached(normalize(prefix), normalize(prefix) + '\uffff')

    suspend fun cache(entry: DictionaryEntry): CachedWord {
        val cached = CachedWord(
            word = normalize(entry.word),
            phonetic = entry.pronunciation(),
            meaning = entry.definitions().joinToString("\n"),
            example = entry.examples().joinToString("\n"),
            audioUrl = entry.audioUrl()
        )
        return cacheNetwork(cached, NetworkLanguage.ENGLISH)
    }

    suspend fun cacheNetwork(entry: CachedWord, language: NetworkLanguage): CachedWord {
        val cached = entry.copy(word = normalize(entry.word))
        require(cached.meaning.isNotBlank())
        database.withTransaction {
            when (language) {
                NetworkLanguage.ENGLISH -> dao.cacheNetwork(NetworkWord(cached.word, cached.phonetic, cached.meaning, cached.example, cached.audioUrl))
                NetworkLanguage.CHINESE -> dao.cacheChineseNetwork(ChineseNetworkWord(cached.word, cached.phonetic, cached.meaning, cached.example, cached.audioUrl))
            }
            // Late responses augment an existing bookmark, but never recreate a deleted one.
            if (dao.isSaved(cached.word)) dao.saveSources(listOf(networkSource(cached, language)))
        }
        return cached
    }

    suspend fun save(cached: CachedWord, sources: List<SavedSource> = emptyList(), styles: List<SavedStyle> = emptyList()): String = database.withTransaction {
        val word = normalize(cached.word)
        dao.cacheWord(cached.copy(word = word))
        val now = System.currentTimeMillis()
        val dateKey = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
            .toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)
        dao.addWordDay(WordDay(word, dateKey, now))
        dao.initializeReview(ReviewState(word, nextReviewAt = now))
        dao.saveStyles(styles)
        dao.saveSources(sources.map { it.copy(word = word) })
        NetworkLanguage.entries.forEach { language ->
            this@WordRepository.cached(word, language)?.let { dao.saveSources(listOf(networkSource(it, language))) }
        }
        dateKey
    }

    /** Remove the chosen date, or every date, without leaving review tasks for deleted rows. */
    suspend fun delete(word: String, dateKey: String, allDates: Boolean = false): Int = database.withTransaction {
        val key = normalize(word)
        val removed = dao.deleteWordDays(key, dateKey, allDates)
        dao.deleteWordTasks(key, dateKey, allDates)
        if (!dao.isSaved(key)) {
            dao.deleteWordTasks(key, dateKey, true)
            dao.deleteSavedSources(key)
            dao.deleteSavedWord(key)
            dao.deleteReviewState(key)
            dao.deleteReviewLogs(key)
            dao.deleteUnusedStyles()
        }
        dao.resetEmptyArchiveCursor()
        removed
    }

    suspend fun todayPlan(): TodayPlan {
        val today = LocalDate.now(ZoneId.systemDefault())
        val studyDate = today.toString()

        database.withTransaction {
            if (dao.dailyPlan(studyDate) == null) createTodayPlan(today)
            // Reconcile completed work after app upgrades or an earlier completion event
            // that happened before the current check-in rule was installed.
            recordCheckIn(studyDate)
        }

        val plan = dao.dailyPlan(studyDate) ?: DailyPlanEntity(studyDate)
        val memorize = dao.memorizeTasks(studyDate)
        val recentAll = dao.dailyTasks(studyDate, TaskBucket.RECENT.id)
        val cycleAll = dao.dailyTasks(studyDate, TaskBucket.CYCLE.id)
        val combinedReview = (recentAll + cycleAll).distinctBy { it.word to it.sourceDate }.sortedBy { it.reviewOrder }
        return TodayPlan(
            studyDate = studyDate,
            memorize = memorize,
            recent = TaskGroup(
                bucket = TaskBucket.RECENT,
                round = plan.recentRound,
                tasks = combinedReview.filter { !it.known && it.lastMissedRound < plan.recentRound },
                unremembered = combinedReview.count { !it.known },
                total = combinedReview.size
            ),
            // Kept as an empty legacy field for stored-plan/API compatibility; all review
            // tasks use the shared RECENT bucket and shared round from schema version 5.
            cycle = TaskGroup(
                bucket = TaskBucket.CYCLE,
                round = plan.cycleRound,
                tasks = emptyList(),
                unremembered = 0,
                total = 0
            ),
            cycleStartDate = plan.cycleStartDate,
            cycleEndDate = plan.cycleEndDate
        )
    }

    private suspend fun createTodayPlan(today: LocalDate) {
        val studyDate = today.toString()
        val yesterday = today.minusDays(1).toString()
        val recentStart = today.minusDays(6).toString()
        val recentEnd = today.minusDays(2).toString()
        val archiveEnd = today.minusDays(7)
        val oldest = dao.oldestWordDate()?.let(::parseDate)

        val taskRows = mutableListOf<DailyTaskEntity>()
        taskRows += taskEntities(studyDate, TaskBucket.MEMORIZE, dao.wordsForDate(yesterday))
        taskRows += taskEntities(studyDate, TaskBucket.RECENT, dao.wordsForDateRange(recentStart, recentEnd))

        var cycleStart: LocalDate? = null
        var cycleEnd: LocalDate? = null
        if (oldest != null && !oldest.isAfter(archiveEnd)) {
            val newest = dao.newestWordDate()?.let(::parseDate)
            val savedCursor = dao.archiveCursor()?.nextDate?.let(::parseDate)
            val cursor = when {
                savedCursor == null || savedCursor.isBefore(oldest) -> oldest
                else -> savedCursor
            }
            val effectiveCursor = if (cursor.isAfter(archiveEnd) && newest != null && !newest.isAfter(archiveEnd)) {
                oldest
            } else cursor

            if (!effectiveCursor.isAfter(archiveEnd)) {
                val end = minOf(effectiveCursor.plusDays(4), archiveEnd)
                val fullWindowReady = !end.isBefore(effectiveCursor.plusDays(4))
                val allWordsAreArchived = newest != null && !newest.isAfter(archiveEnd)
                if (fullWindowReady || allWordsAreArchived) {
                    cycleStart = effectiveCursor
                    cycleEnd = end
                    taskRows += taskEntities(
                        studyDate,
                        TaskBucket.RECENT,
                        dao.wordsForDateRange(effectiveCursor.toString(), end.toString())
                    )

                    val nextCursor = if (newest != null && !newest.isAfter(end)) oldest else end.plusDays(1)
                    dao.saveArchiveCursor(ArchiveCursorEntity(nextDate = nextCursor.toString()))
                }
            }
        }

        dao.insertDailyPlan(
            DailyPlanEntity(
                studyDate = studyDate,
                cycleStartDate = cycleStart?.toString(),
                cycleEndDate = cycleEnd?.toString()
            )
        )
        if (taskRows.isNotEmpty()) {
            val shuffledReview = taskRows.filter { it.bucket == TaskBucket.RECENT.id }.shuffled()
                .mapIndexed { index, task -> task.copy(reviewOrder = index) }
            val orderByTask = shuffledReview.associateBy { Triple(it.studyDate, it.word, it.sourceDate) }
            dao.insertDailyTasks(taskRows.map { task -> orderByTask[Triple(task.studyDate, task.word, task.sourceDate)] ?: task })
        }
    }

    private fun taskEntities(studyDate: String, bucket: TaskBucket, words: List<WordDateRow>) =
        words.distinctBy { it.word to it.sourceDate }.map {
            DailyTaskEntity(
                studyDate = studyDate,
                bucket = bucket.id,
                word = normalize(it.word),
                sourceDate = it.sourceDate
            )
        }

    // A manual acknowledgement of this day's study list, independent of review grading.
    suspend fun completeMemorization(studyDate: String) = database.withTransaction {
        dao.completeMemorization(studyDate)
        recordCheckIn(studyDate)
    }

    private suspend fun recordCheckIn(studyDate: String) {
        // A task left open across midnight cannot retroactively earn a check-in.
        if (studyDate == LocalDate.now(ZoneId.systemDefault()).toString() && dao.eligibleForCheckIn(studyDate)) {
            dao.addCheckIn(CheckIn(studyDate, System.currentTimeMillis()))
        }
    }

    suspend fun markRemembered(studyDate: String, bucket: TaskBucket, task: DailyTaskRow) = database.withTransaction {
        dao.markTaskKnown(studyDate, bucket.id, task.word, task.sourceDate)
        dao.addReviewLog(ReviewLog(word = task.word, reviewedAt = System.currentTimeMillis(), grade = "KNOWN"))
        recordCheckIn(studyDate)
    }

    suspend fun markMissed(studyDate: String, bucket: TaskBucket, task: DailyTaskRow, round: Int) {
        dao.markTaskMissed(studyDate, bucket.id, task.word, task.sourceDate, round)
        dao.addReviewLog(ReviewLog(word = task.word, reviewedAt = System.currentTimeMillis(), grade = "MISSED"))
    }

    suspend fun advanceRound(studyDate: String, bucket: TaskBucket) {
        when (bucket) {
            TaskBucket.RECENT -> dao.nextRecentRound(studyDate)
            TaskBucket.CYCLE -> dao.nextCycleRound(studyDate)
            TaskBucket.MEMORIZE -> Unit
        }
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

    private fun networkSource(word: CachedWord, language: NetworkLanguage) = SavedSource(word.word, language.sourceId, language.title, "", word.meaning, word.phonetic, word.example)

    private fun parseDate(value: String): LocalDate = LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE)
    private fun normalize(word: String) = word.trim().lowercase(Locale.ROOT)
}

enum class Grade { AGAIN, HARD, GOOD, EASY }

enum class TaskBucket(val id: String, val title: String) {
    MEMORIZE("memorize", "昨日背诵"),
    RECENT("recent", "前五天复习"),
    CYCLE("cycle", "历史轮训")
}

data class TaskGroup(
    val bucket: TaskBucket,
    val round: Int,
    val tasks: List<DailyTaskRow>,
    val unremembered: Int,
    val total: Int
)

data class TodayPlan(
    val studyDate: String,
    val memorize: List<DailyTaskRow>,
    val recent: TaskGroup,
    val cycle: TaskGroup,
    val cycleStartDate: String?,
    val cycleEndDate: String?
) {
    val memorizationComplete: Boolean get() = memorize.isNotEmpty() && memorize.all { it.known }
}
