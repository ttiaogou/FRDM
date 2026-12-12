package com.freedom.reading

import kotlin.math.ceil
import kotlin.math.ln1p
import kotlin.random.Random

/** Null means unknown; zero means an observed absence. */
data class ReadingContent(
    val bodyCharacters: Int? = null,
    val commentCharacters: Int? = null,
    val imageCount: Int? = null,
    val commentCount: Int? = null,
    val likeCount: Int? = null
) {
    init {
        require(listOf(bodyCharacters, commentCharacters, imageCount, commentCount, likeCount)
            .all { it == null || it >= 0 })
    }
}

enum class Richness(val minimumMs: Long, val maximumMs: Long, val swipes: IntRange) {
    SIMPLE(1_000, 3_000, 0..0),
    MODERATE(2_000, 5_000, 1..1),
    RICH(6_000, 10_000, 2..3),
    VERY_RICH(8_000, 12_000, 3..5)
}

data class ContentRichness(val score: Double, val tier: Richness, val readComments: Boolean)

data class TimedSwipe(val startOffsetMs: Long, val durationMs: Long)

data class ReadingPlan(val totalMs: Long, val swipes: List<TimedSwipe>)

enum class ListReadingAction { SWIPE, CLICK }
data class TimedListAction(val action: ListReadingAction, val timing: TimedSwipe)
data class ListReadingPlan(val totalMs: Long, val actions: List<TimedListAction>)

data class ImagePosition(val current: Int, val total: Int) {
    init {
        require(total > 0 && current in 1..total)
    }
}

enum class ImageDirection { LEFT, RIGHT }

data class ImageTurn(val direction: ImageDirection, val expectedIndex: Int, val timing: TimedSwipe)

data class ImageReadingPlan(val totalMs: Long, val targetImages: Int, val turns: List<ImageTurn>)

/** Pure calculation. Offsets are relative to one caller-owned monotonic reading start.
 * Durations must be supplied from the actual gesture execution budget, including any
 * required serial channel allowance. No plan authorizes a gesture or adds time at runtime. */
object ReadingPolicy {
    private const val MAX_LIST_WAIT_MS = 15_000L

    private fun contribution(value: Int?, saturation: Int, weight: Double): Double =
        if (value == null) 0.0 else weight * ln1p(value.coerceAtMost(saturation).toDouble()) / ln1p(saturation.toDouble())

    fun assess(content: ReadingContent): ContentRichness {
        val score = (contribution(content.bodyCharacters, 300, 30.0) +
            contribution(content.commentCharacters, 200, 25.0) +
            contribution(content.imageCount, 9, 20.0) +
            contribution(content.commentCount, 100, 20.0) +
            contribution(content.likeCount, 1_000, 5.0)).coerceIn(0.0, 100.0)
        val tier = when {
            score < 20 -> Richness.SIMPLE
            score < 40 -> Richness.MODERATE
            score < 65 -> Richness.RICH
            else -> Richness.VERY_RICH
        }
        val count = content.commentCount ?: 0
        val readComments = when (tier) {
            Richness.SIMPLE -> false
            Richness.MODERATE -> count >= 10
            Richness.RICH, Richness.VERY_RICH -> count > 0
        }
        return ContentRichness(score, tier, readComments)
    }

    fun verticalPlan(
        richness: ContentRichness,
        swipeDurationMs: Long,
        random: Random = Random.Default
    ): ReadingPlan {
        require(swipeDurationMs > 0)
        val tier = richness.tier
        val total = random.nextLong(tier.minimumMs, tier.maximumMs + 1)
        val requested = random.nextInt(tier.swipes.first, tier.swipes.last + 1)
        return ReadingPlan(total, schedule(total, requested, swipeDurationMs, random))
    }

    /** One richer result can replace only the unconsumed portion of the original
     * vertical plan. All returned offsets still use the original reading start. */
    fun extendVerticalPlan(
        richness: ContentRichness,
        originalTotalMs: Long,
        elapsedMs: Long,
        consumedSlots: Int,
        remainingSlots: Int,
        swipeDurationMs: Long,
        random: Random = Random.Default
    ): ReadingPlan {
        require(elapsedMs in 0 until originalTotalMs && consumedSlots >= 0 && remainingSlots >= 0)
        val candidate = verticalPlan(richness, swipeDurationMs, random)
        val total = maxOf(originalTotalMs, candidate.totalMs)
        val count = maxOf(remainingSlots, candidate.swipes.size - consumedSlots)
        val swipes = schedule(total - elapsedMs, count, swipeDurationMs, random)
            .map { it.copy(startOffsetMs = it.startOffsetMs + elapsedMs) }
        return ReadingPlan(total, swipes)
    }

    fun imagePlan(
        position: ImagePosition,
        swipeDurationMs: Long,
        random: Random = Random.Default
    ): ImageReadingPlan {
        require(swipeDurationMs > 0)
        val count = position.total
        val (minimumFraction, maximumFraction, minimumMs, maximumMs) = when (count) {
            1 -> ImageRange(1.0, 1.0, 2_000, 4_000)
            in 2..3 -> ImageRange(.60, 1.0, 2_000, 4_000)
            in 4..6 -> ImageRange(.50, .80, 2_000, 5_000)
            in 7..9 -> ImageRange(.40, .80, 3_000, 5_000)
            else -> ImageRange(.30, .60, 3_000, 6_000)
        }
        val fraction = if (minimumFraction == maximumFraction) minimumFraction
            else random.nextDouble(minimumFraction, maximumFraction)
        val desired = ceil(count * fraction).toInt().coerceIn(1, minOf(count, 8))
        val total = (1..desired).sumOf { random.nextLong(minimumMs, maximumMs + 1) }
        // Choose the side with more unread images. Stop at that boundary, never
        // reverse across already viewed pages to fill the planned count.
        val left = count - position.current
        val right = position.current - 1
        val direction = when {
            left > right -> ImageDirection.LEFT
            right > left -> ImageDirection.RIGHT
            random.nextBoolean() -> ImageDirection.LEFT
            else -> ImageDirection.RIGHT
        }
        val available = if (direction == ImageDirection.LEFT) left else right
        val step = if (direction == ImageDirection.LEFT) 1 else -1
        val steps = List(minOf(desired - 1, available)) { i ->
            direction to position.current + (i + 1) * step
        }
        val timings = schedule(total, steps.size, swipeDurationMs, random)
        val turns = timings.zip(steps) { timing, (dir, destination) -> ImageTurn(dir, destination, timing) }
        val actual = (listOf(position.current) + turns.map { it.expectedIndex }).distinct().size
        return ImageReadingPlan(total, actual, turns)
    }

    /** The caller supplies the finite list reading budget; no business-specific time rule here.
     * When both actions fit, prefer scrolling (70%) to opening a detail (30%).
     * Durations include the existing serial gesture allowance.
     */
    fun listPlan(
        totalMs: Long,
        swipeDurationMs: Long,
        clickDurationMs: Long,
        random: Random = Random.Default
    ): ListReadingPlan {
        require(totalMs > 0 && swipeDurationMs > 0 && clickDurationMs > 0)
        val total = totalMs
        val eligible = listOf(ListReadingAction.SWIPE to swipeDurationMs, ListReadingAction.CLICK to clickDurationMs)
            .filter { (_, duration) -> duration < total - 1 }
        if (eligible.isEmpty()) return ListReadingPlan(total, emptyList())
        val minimum = eligible.minOf { it.second }
        val capacity = ((total - 1) / (minimum + 1)).toInt()
        // Even if every action uses the shortest duration, the remaining
        // reading time must fit into at most requested + 1 bounded gaps.
        val minimumCount = if (total <= MAX_LIST_WAIT_MS) 1 else
            (1 + (total - MAX_LIST_WAIT_MS - 1) /
                (minimum + minOf(MAX_LIST_WAIT_MS, total - minimum))).toInt()
        val requested = random.nextInt(minimumCount.coerceAtMost(capacity), capacity + 1)
        val actions = mutableListOf<Pair<ListReadingAction, Long>>()
        var remaining = total - 1
        repeat(requested) {
            val available = eligible.filter { it.second < remaining }
            val next = when (available.size) {
                0 -> return@repeat
                1 -> available.single()
                else -> if (random.nextInt(100) < 70) available.first() else available.last()
            }
            actions += next
            remaining -= next.second + 1
        }
        // Allocate only feasible gaps, leaving enough time for all remaining
        // gaps (including the final reading interval). No rejection sampling,
        // retries, runtime timer, or adjustment of an already generated plan.
        var idle = total - actions.sumOf { it.second }
        require(idle <= MAX_LIST_WAIT_MS * (actions.size.toLong() + 1)) {
            "List budget cannot be covered by the available action durations"
        }
        var end = 0L
        val timings = actions.mapIndexed { index, (action, duration) ->
            val remainingGaps = (actions.size - index).toLong()
            val lower = maxOf(1L, idle - MAX_LIST_WAIT_MS * remainingGaps)
            val upper = minOf(MAX_LIST_WAIT_MS, idle - remainingGaps)
            val wait = random.nextLong(lower, upper + 1)
            idle -= wait
            val start = end + wait
            end = start + duration
            TimedListAction(action, TimedSwipe(start, duration))
        }
        return ListReadingPlan(total, timings)
    }

    private data class ImageRange(
        val minimumFraction: Double, val maximumFraction: Double,
        val minimumMs: Long, val maximumMs: Long
    )

    /** Uniform random ordered slack, reserved independently from serial swipe occupancy.
     * A positive millisecond gap keeps distinct scheduled actions apart. */
    private fun schedule(total: Long, requested: Int, duration: Long, random: Random): List<TimedSwipe> {
        if (requested == 0 || duration >= total) return emptyList()
        val slot = duration + 1
        val count = minOf(requested.toLong(), (total - 1) / slot).toInt()
        if (count == 0) return emptyList()
        return scheduleDurations(total, List(count) { duration }, random)
    }

    private fun scheduleDurations(total: Long, durations: List<Long>, random: Random): List<TimedSwipe> {
        val slack = total - durations.sumOf { it + 1 } - 1
        var reserved = 1L
        return List(durations.size) { random.nextLong(slack + 1) }.sorted().mapIndexed { i, offset ->
            val duration = durations[i]
            TimedSwipe(reserved + offset, duration).also { reserved += duration + 1 }
        }
    }
}
