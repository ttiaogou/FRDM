package com.freedom.reading

import org.junit.Test
import kotlin.random.Random

class ReadingPolicyTest {
    @Test fun richnessBoundariesAndSaturation() {
        check(ReadingPolicy.assess(ReadingContent()).tier == Richness.SIMPLE)
        check(ReadingPolicy.assess(ReadingContent(0, 0, 0, 0, 0)).score == 0.0)
        check(ReadingPolicy.assess(ReadingContent(imageCount = 9)).tier == Richness.MODERATE)
        check(ReadingPolicy.assess(ReadingContent(imageCount = 9, commentCount = 100)).tier == Richness.RICH)
        check(ReadingPolicy.assess(ReadingContent(commentCharacters = 200, imageCount = 9, commentCount = 100)).tier == Richness.VERY_RICH)
        check(ReadingPolicy.assess(ReadingContent(300, imageCount = 9)).tier == Richness.RICH)
        check(ReadingPolicy.assess(ReadingContent(300, 200, 9)).tier == Richness.VERY_RICH)
        val huge = ReadingContent(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        check(ReadingPolicy.assess(huge).score == 100.0)
        check(runCatching { ReadingContent(bodyCharacters = -1) }.isFailure)
        check(ReadingContent().bodyCharacters == null)
    }

    @Test fun commentDecisionUsesSameScore() {
        check(!ReadingPolicy.assess(ReadingContent(commentCount = 1)).readComments)
        check(!ReadingPolicy.assess(ReadingContent(bodyCharacters = 300, commentCount = 9)).readComments)
        check(ReadingPolicy.assess(ReadingContent(imageCount = 9, commentCount = 10)).readComments)
        check(ReadingPolicy.assess(ReadingContent(300, 200, commentCount = 1)).readComments)
        check(!ReadingPolicy.assess(ReadingContent(300, 200, 9)).readComments)
        check(!ReadingPolicy.assess(ReadingContent(300, 200, 9, 0)).readComments)
    }

    @Test fun verticalBudgetAndRandomTiming() {
        for (tier in Richness.entries) {
            val richness = ContentRichness(0.0, tier, false)
            val samples = (0..999).map { seed -> ReadingPolicy.verticalPlan(richness, 300, Random(seed)) }
            for (plan in samples) {
                check(plan.totalMs in tier.minimumMs..tier.maximumMs)
                check(plan.swipes.size in tier.swipes)
                checkSchedule(plan.totalMs, plan.swipes)
            }
            check(samples.map { it.totalMs }.distinct().size > 1)
            if (tier != Richness.SIMPLE) check(samples.map { it.swipes.first().startOffsetMs }.distinct().size > 1)
            check(ReadingPolicy.verticalPlan(richness, Long.MAX_VALUE, Random(1)).swipes.isEmpty())
        }
        val rich = ReadingPolicy.assess(ReadingContent(300, 200, 9))
        check(ReadingPolicy.verticalPlan(rich, 300, Random(9)) == ReadingPolicy.verticalPlan(rich, 300, Random(9)))
    }

    @Test fun richerReadingPlanRetainsOriginalClockAndNeverReplaysConsumedSlots() {
        val richer = ContentRichness(80.0, Richness.VERY_RICH, true)
        for (seed in 0..199) {
            val plan = ReadingPolicy.extendVerticalPlan(richer, 10_000L, 3_000L,
                consumedSlots = 1, remainingSlots = 2, swipeDurationMs = 1_800L, random = Random(seed))
            check(plan.totalMs in 10_000L..12_000L)
            check(plan.swipes.size in 2..4)
            check(plan.swipes.all { it.startOffsetMs > 3_000L })
            checkSchedule(plan.totalMs, plan.swipes)
            check(plan.swipes.size + 1 <= 5)
        }
        val almostDone = ReadingPolicy.extendVerticalPlan(richer, 10_000L, 9_999L,
            consumedSlots = 3, remainingSlots = 0, swipeDurationMs = 1_800L, random = Random(7))
        check(almostDone.totalMs >= 10_000L)
        check(almostDone.swipes.all { it.startOffsetMs > 9_999L })
        checkSchedule(almostDone.totalMs, almostDone.swipes)
    }

    @Test fun imageBoundsAndUniqueReadingCount() {
        for (total in listOf(1, 2, 3, 4, 6, 7, 9, 10, 100, Int.MAX_VALUE)) {
            for (current in listOf(1, (total / 2).coerceAtLeast(1), total)) {
                for (seed in 0..99) {
                    val plan = ReadingPolicy.imagePlan(ImagePosition(current, total), 300, Random(seed))
                    check(plan.targetImages in 1..minOf(8, total))
                    var previous = current
                    val visited = mutableSetOf(previous)
                    for (turn in plan.turns) {
                        check(turn.expectedIndex in 1..total)
                        check(turn.expectedIndex == previous + if (turn.direction == ImageDirection.LEFT) 1 else -1)
                        previous = turn.expectedIndex
                        check(visited.add(previous))
                    }
                    check(plan.turns.map { it.direction }.distinct().size <= 1)
                    if (total - current > current - 1) check(plan.turns.all { it.direction == ImageDirection.LEFT })
                    if (total - current < current - 1) check(plan.turns.all { it.direction == ImageDirection.RIGHT })
                    check(visited.size == plan.targetImages)
                    check(plan.targetImages <= 1 + maxOf(total - current, current - 1))
                    checkSchedule(plan.totalMs, plan.turns.map { it.timing })
                    if (total == 1) check(plan.turns.isEmpty() && plan.totalMs in 2_000..4_000)
                }
            }
        }
        val left = ReadingPolicy.imagePlan(ImagePosition(2, 7), 300, Random(4))
        check(left.turns.isNotEmpty() && left.turns.all { it.direction == ImageDirection.LEFT })
        val last = ReadingPolicy.imagePlan(ImagePosition(9, 9), 300, Random(4))
        check(last.turns.isNotEmpty() && last.turns.all { it.direction == ImageDirection.RIGHT })
        val middle = (0..99).map { ReadingPolicy.imagePlan(ImagePosition(4, 7), 300, Random(it)) }
        check(middle.mapNotNull { it.turns.firstOrNull()?.direction }.toSet() == ImageDirection.entries.toSet())
        check(middle.all { it.targetImages <= 4 })
        val limited = ReadingPolicy.imagePlan(ImagePosition(2, 9), Long.MAX_VALUE, Random(4))
        check(limited.targetImages == 1 && limited.turns.isEmpty())
        check(runCatching { ImagePosition(0, 1) }.isFailure)
    }

    @Test fun listActionPlanUsesCallerBudgetAndRemainsFinite() {
        val budgets = listOf(10762L, 15545L, 22876L, 28421L, 41296L, 46841L, 120000L, 300000L)
        for (budget in budgets) {
            val samples = (0..49).map { ReadingPolicy.listPlan(budget, 1800, 1000, Random(it)) }
            for (plan in samples) {
                check(plan.totalMs == budget)
                check(plan.actions.isNotEmpty())
                checkSchedule(plan.totalMs, plan.actions.map { it.timing })
                check(plan.actions.all { it.timing.durationMs == if (it.action == ListReadingAction.SWIPE) 1800L else 1000L })
            }
            check(samples.flatMap { it.actions }.map { it.action }.toSet() == ListReadingAction.entries.toSet())
        }
        check(runCatching { ReadingPolicy.listPlan(0, 1800, 1000) }.isFailure)
        check(ReadingPolicy.listPlan(10762L, Long.MAX_VALUE, Long.MAX_VALUE).actions.isEmpty())
        check(ReadingPolicy.listPlan(22876L, 1800, 1000, Random(7)) ==
            ReadingPolicy.listPlan(22876L, 1800, 1000, Random(7)))
    }

    @Test fun listActionWeightsApplyWhenBothFitWithoutForcedAlternation() {
        val samples = (0..1999).map { ReadingPolicy.listPlan(15000L, 1800L, 1000L, Random(it)) }
        val swipeShare = samples.count { it.actions.first().action == ListReadingAction.SWIPE }.toDouble() / samples.size
        check(swipeShare in 0.66..0.74)
        check(samples.any { plan -> plan.actions.size > 1 && plan.actions.all { it.action == ListReadingAction.SWIPE } })
        check(samples.any { plan -> plan.actions.size > 1 && plan.actions.all { it.action == ListReadingAction.CLICK } })
        val clickOnly = ReadingPolicy.listPlan(1500L, 1800L, 1000L, Random(1))
        check(clickOnly.actions.single().action == ListReadingAction.CLICK)
        val swipeOnly = ReadingPolicy.listPlan(1500L, 1000L, 1800L, Random(1))
        check(swipeOnly.actions.single().action == ListReadingAction.SWIPE)
        check(ReadingPolicy.listPlan(1001L, 1800L, 1000L, Random(1)).actions.isEmpty())
    }

    @Test fun listPlanBoundsEveryReadingGapAtFifteenSeconds() {
        // Include exact threshold edges, personal-list budgets, and the full
        // dynamic-home budget range. The first and trailing gaps also count.
        val budgets = listOf(1002L, 10762L, 15000L, 15001L, 15545L, 22876L,
            28421L, 31000L, 31001L, 41296L, 46841L, 120000L, 200000L, 300000L)
        for (budget in budgets) {
            val samples = (0..499).map { ReadingPolicy.listPlan(budget, 1800L, 1000L, Random(it)) }
            for (plan in samples) {
                check(plan.totalMs == budget)
                check(plan.actions.isNotEmpty())
                checkSchedule(budget, plan.actions.map { it.timing })
                var end = 0L
                for (action in plan.actions) {
                    check(action.timing.startOffsetMs - end in 1L..15000L)
                    check(action.timing.durationMs == if (action.action == ListReadingAction.SWIPE) 1800L else 1000L)
                    end = action.timing.startOffsetMs + action.timing.durationMs
                }
                check(budget - end in 1L..15000L)
            }
            if (budget > 1002L) check(samples.map { it.actions.first().timing.startOffsetMs }.distinct().size > 1)
        }
        // A short budget that cannot fit a legal action remains empty, not
        // an instruction to force a gesture or extend the caller's time.
        check(ReadingPolicy.listPlan(1001L, 1800L, 1000L, Random(1)).actions.isEmpty())
    }

    private fun checkSchedule(total: Long, swipes: List<TimedSwipe>) {
        var previousEnd = 0L
        for (swipe in swipes) {
            check(swipe.startOffsetMs > previousEnd)
            previousEnd = swipe.startOffsetMs + swipe.durationMs
            check(previousEnd < total)
        }
    }
}
