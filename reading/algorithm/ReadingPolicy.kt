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

data class ReadingPlan(val totalMs: Long, val swipeCount: Int)

data class ImagePosition(val current: Int, val total: Int) {
    init {
        require(total > 0 && current in 1..total)
    }
}

enum class ImageDirection { LEFT, RIGHT }


data class ImageReadingPlan(val totalMs: Long, val targetImages: Int, val direction: ImageDirection)

/** Pure reading budget and action count calculation; the caller consumes actual action time. */
object ReadingPolicy {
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
        random: Random = Random.Default
    ): ReadingPlan {
        val tier = richness.tier
        val total = random.nextLong(tier.minimumMs, tier.maximumMs + 1)
        val requested = random.nextInt(tier.swipes.first, tier.swipes.last + 1)
        return ReadingPlan(total, requested)
    }

    /** One richer result can replace only the unconsumed portion of the original reading plan. */
    fun extendVerticalPlan(
        richness: ContentRichness,
        originalTotalMs: Long,
        elapsedMs: Long,
        consumedSlots: Int,
        remainingSlots: Int,
        random: Random = Random.Default
    ): ReadingPlan {
        require(elapsedMs in 0 until originalTotalMs && consumedSlots >= 0 && remainingSlots >= 0)
        val candidate = verticalPlan(richness, random)
        val total = maxOf(originalTotalMs, candidate.totalMs)
        val count = maxOf(remainingSlots, candidate.swipeCount - consumedSlots)
        return ReadingPlan(total, count)
    }

    fun imagePlan(
        imageCount: Int?,
        position: ImagePosition?,
        random: Random = Random.Default
    ): ImageReadingPlan? {
        val count = position?.total ?: imageCount?.takeIf { it > 0 } ?: return null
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
        // Choose the side with more unread images. Stop at that boundary, never
        // reverse across already viewed pages to fill the planned count.
        val left = position?.let { it.total - it.current }
        val right = position?.let { it.current - 1 }
        val direction = when {
            left == null || right == null -> ImageDirection.LEFT
            left > right -> ImageDirection.LEFT
            right > left -> ImageDirection.RIGHT
            random.nextBoolean() -> ImageDirection.LEFT
            else -> ImageDirection.RIGHT
        }
        val available = if (direction == ImageDirection.LEFT) left else right
        val actual = if (available == null) desired else minOf(desired, available + 1)
        val total = (1..actual).sumOf { random.nextLong(minimumMs, maximumMs + 1) }
        return ImageReadingPlan(total, actual, direction)
    }

    private data class ImageRange(
        val minimumFraction: Double, val maximumFraction: Double,
        val minimumMs: Long, val maximumMs: Long
    )
}
