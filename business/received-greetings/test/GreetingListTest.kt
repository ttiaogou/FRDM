package com.freedom.business.receivedgreetings

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeGeneration
import org.junit.Test

class GreetingListTest {
    private val window = ScreenBounds(0, 0, 720, 1600)
    private fun page(root: NodeSnapshot, partial: ReadRejection? = null) = PageSnapshot(
        1, RuntimeGeneration(1), 1, 1, WindowSnapshot(1, "com.immomo.momo", 1, window, true, true),
        1000, root, 1, partial
    )

    private fun fixture(name: String): NodeSnapshot {
        val lines = checkNotNull(javaClass.getResourceAsStream("/$name.tsv")).bufferedReader().use { it.readLines() }
        var i = 0
        fun parse(): NodeSnapshot {
            val fields = lines[i++].split('\t', limit = 6)
            val (depth, kind, id, bounds, flags) = fields
            val text = fields[5]
            val (l,t,r,b) = bounds.split(',').map(String::toInt)
            val children = mutableListOf<NodeSnapshot>()
            while (i < lines.size && lines[i].substringBefore('\t').toInt() > depth.toInt()) children += parse()
            return NodeSnapshot(kind, id.ifBlank { null }, text.ifBlank { null }, null,
                ScreenBounds(l,t,r,b), 'v' in flags, 'c' in flags, children, false,
                enabled = 'e' in flags, scrollable = 's' in flags,
                canScrollForward = 'f' in flags, canScrollBackward = 'b' in flags)
        }
        return parse().also { check(i == lines.size) }
    }

    @Test fun realListBindsSameRowAndDoesNotUseRecommendationCardsOrSummaryCount() {
        val list = checkNotNull(GreetingList.read(page(fixture("greeting-list"))))
        check(list.back != null && list.forward == true)
        check(list.rows.size == 4)
        val first = list.rows.first()
        check(first.age == 21 && first.facts.distanceKm == 2.99 && first.facts.activeMinutes == 1L)
        check(first.badge == Badge(Unread.UNREAD) && first.target != null)
        check(first.targetRegion == ScreenBounds(268, 841, 636, 879))
        check(list.rows[1].facts.distanceKm == 0.26 && list.rows[1].age != 1)
        check(list.rows.last().badge.status == Unread.UNKNOWN && list.rows.last().target == null)
        check(list.rows.count { it.rejection(GreetingSettings()) == null } == 3)
    }

    @Test fun historicalRowsAreReadAndActivityDoesNotUseGreetingClock() {
        val list = checkNotNull(GreetingList.read(page(fixture("greeting-history"))))
        check(list.rows.any { it.facts.activeMinutes == 60L })
        check(list.rows.any { it.facts.activeMinutes == 18L * 1440 })
        check(list.rows.filter { it.target != null }.all { it.badge.status == Unread.READ })
        check(list.rows.none { it.rejection(GreetingSettings()) == null })
        check(GreetingList.read(page(fixture("greeting-history"), ReadRejection.BUDGET_NODES)) == null)
    }

    @Test fun numericBadgeAndConflictingMarkersKeepSharedUnreadMeaning() {
        fun transform(node: NodeSnapshot, markerText: String, duplicate: Boolean): NodeSnapshot {
            val isMarker = node.viewId == "com.immomo.momo:id/hilist_tv_red"
            val children = node.children.map { transform(it, markerText, duplicate) }.flatMap {
                if (duplicate && it.viewId == "com.immomo.momo:id/hilist_tv_red") listOf(it, it) else listOf(it)
            }
            return NodeSnapshot(if (isMarker) "android.widget.TextView" else node.className,
                node.viewId, if (isMarker) markerText else node.text, node.contentDescription,
                node.bounds, node.visibleToUser, node.clickable, children, node.truncated,
                enabled = node.enabled, scrollable = node.scrollable, canScrollForward = node.canScrollForward,
                canScrollBackward = node.canScrollBackward)
        }
        val root = fixture("greeting-list")
        fun badge(value: String, duplicate: Boolean = false) =
            checkNotNull(GreetingList.read(page(transform(root, value, duplicate)))).rows.first().badge
        check(badge("3") == Badge(Unread.UNREAD, 3))
        check(badge("99+") == Badge(Unread.UNREAD))
        check(badge("0") == Badge(Unread.READ, 0))
        check(badge("3", true) == Badge(Unread.UNKNOWN))
    }

    @Test fun enabledConditionsAreInclusiveAndUnknownNeverBecomesZero() {
        val row = checkNotNull(GreetingList.read(page(fixture("greeting-list")))).rows.first()
        check(row.rejection(GreetingSettings(1, 3, 21, 21, 0)) == null)
        check(row.rejection(GreetingSettings(1, 2, 21, 21, 5)) == "DISTANCE_OUTSIDE")
        check(row.rejection(GreetingSettings(1, 3, 22, 0, 0)) == "AGE_BELOW")
        check(row.rejection(GreetingSettings(1, 3, 0, 20, 0)) == "AGE_ABOVE")
        val unknown = row.copy(age = null, facts = GreetingFacts(null, null))
        check(unknown.rejection(GreetingSettings()) == null)
        check(unknown.rejection(GreetingSettings(activeMinutes = 1)) == "ACTIVE_UNKNOWN")
        check(unknown.rejection(GreetingSettings(maxDistanceKm = 3)) == "DISTANCE_UNKNOWN")
        check(unknown.rejection(GreetingSettings(minAge = 18)) == "AGE_UNKNOWN")
        check(GreetingFacts.read("2.99km · 在线").activeMinutes == 0L)
        check(GreetingFacts.read("2.99km · 刚刚在线").activeMinutes == 0L)
        check(GreetingFacts.read("2.99km · 20小时前").activeMinutes == 1200L)
        check(GreetingFacts.read("2.99km · 18天前").activeMinutes == 25920L)
        check(GreetingFacts.read("08:34").distanceKm == null)
        check(GreetingFacts.read("999999999999999999999天前").activeMinutes == null)
    }
}
