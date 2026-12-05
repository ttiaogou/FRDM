package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import com.freedom.features.accountbrowse.ports.BrowseContentCount
import kotlin.math.ceil
import kotlin.math.ln1p
import kotlin.random.Random

/** Physical finger direction. The Momo image pager's mapping must be verified on device. */
enum class ImageSwipeDirection {
    RIGHT, // Previous image: current index decreases.
    LEFT   // Next image: current index increases.
}

/** Initial bounded plan only; not authorization to issue any gesture. */
data class ImageBrowsePlan(
    val startPosition: ImageSequencePosition,
    val direction: ImageSwipeDirection,
    val swipeCount: Int
) {
    val maxSwipes: Int
        get() = when (direction) {
            ImageSwipeDirection.RIGHT -> startPosition.current - 1
            ImageSwipeDirection.LEFT -> startPosition.total - startPosition.current
        }

    init {
        require(swipeCount in 1..maxSwipes)
    }

    /** Predicted destination, not evidence that a swipe actually succeeded. */
    val expectedEndIndex: Int
        get() = when (direction) {
            ImageSwipeDirection.RIGHT -> startPosition.current - swipeCount
            ImageSwipeDirection.LEFT -> startPosition.current + swipeCount
        }
}

enum class ImageReadingTier(
    val minimumMs: Long,
    val maximumMs: Long,
    val minimumFraction: Double,
    val maximumFraction: Double,
    val swipeLimit: Int
) {
    LOW(1_500, 3_000, .20, .40, 3),
    MEDIUM(2_000, 4_000, .40, .65, 5),
    HIGH(3_000, 5_000, .65, 1.00, 8),
    VERY_HIGH(4_000, 6_000, .80, 1.00, 8);

    companion object {
        fun from(total: Int?, likes: BrowseContentCount?, comments: BrowseContentCount?): ImageReadingTier {
            fun BrowseContentCount?.lowerBound(limit: Int): Double =
                ((this as? BrowseContentCount.Known)?.value ?: 0).coerceAtMost(limit).toDouble()

            val score = 2.0 * (total ?: 0).coerceIn(0, 30) +
                3 * ln1p(likes.lowerBound(100_000)) + 6 * ln1p(comments.lowerBound(10_000))
            return when {
                score < 25 -> LOW
                score < 45 -> MEDIUM
                score < 75 -> HIGH
                else -> VERY_HIGH
            }
        }
    }
}

/** Select once from a validated position; no Android, geometry, scheduling or execution. */
object ImageBrowsePlanningPolicy {
    fun plan(
        position: ImageSequencePosition,
        random: Random = Random.Default,
        tier: ImageReadingTier = ImageReadingTier.from(position.total, null, null)
    ): ImageBrowsePlan? {
        val right = position.current - 1
        val left = position.total - position.current
        if (right == 0 && left == 0) return null
        val direction = when {
            right > left -> ImageSwipeDirection.RIGHT
            left > right -> ImageSwipeDirection.LEFT
            random.nextBoolean() -> ImageSwipeDirection.RIGHT
            else -> ImageSwipeDirection.LEFT
        }
        val limit = if (direction == ImageSwipeDirection.RIGHT) right else left
        val fraction = random.nextDouble(tier.minimumFraction, tier.maximumFraction)
        val count = ceil(limit.toLong() * fraction).toLong()
            .coerceIn(1, minOf(limit, tier.swipeLimit).toLong())
        return ImageBrowsePlan(position, direction, count.toInt())
    }
}
