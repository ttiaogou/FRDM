@file:Suppress("NOTHING_TO_INLINE")

package com.freedom.core.accessibility.query

import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityNodeField
import com.freedom.core.accessibility.api.ScreenRect

/** A platform-neutral, snapshot-only selector. All populated fields are AND conditions. */
data class NodeSelector(
    val viewId: String? = null,
    val className: String? = null,
    val textEquals: String? = null,
    val textContains: String? = null,
    val textStartsWith: String? = null,
    val textEndsWith: String? = null,
    val textRegex: String? = null,
    val contentDescriptionEquals: String? = null,
    val contentDescriptionContains: String? = null,
    val visible: Boolean? = null,
    val enabled: Boolean? = null,
    val clickable: Boolean? = null,
    val longClickable: Boolean? = null,
    val scrollable: Boolean? = null,
    val editable: Boolean? = null,
    val checkable: Boolean? = null,
    val checked: Boolean? = null,
    val selected: Boolean? = null,
    val focused: Boolean? = null,
    val focusable: Boolean? = null,
    val contextClickable: Boolean? = null,
    val boundsIntersects: ScreenRect? = null,
    val minDepth: Int? = null,
    val maxDepth: Int? = null,
    val childCount: Int? = null,
    val anyOf: List<NodeSelector> = emptyList(),
    val noneOf: List<NodeSelector> = emptyList(),
    // Appended to preserve the positional constructor order used by older call sites.
    val dismissable: Boolean? = null,
    val accessibilityFocused: Boolean? = null,
    val multiLine: Boolean? = null,
    val contentInvalid: Boolean? = null,
    val importantForAccessibility: Boolean? = null,
    val screenReaderFocusable: Boolean? = null,
    val heading: Boolean? = null,
    val showingHintText: Boolean? = null,
) {
    init {
        require(minDepth == null || minDepth >= 0) { "minDepth cannot be negative" }
        require(maxDepth == null || maxDepth >= 0) { "maxDepth cannot be negative" }
        require(minDepth == null || maxDepth == null || minDepth <= maxDepth) {
            "minDepth cannot exceed maxDepth"
        }
        require(textRegex == null || runCatching { Regex(textRegex.orEmpty()) }.isSuccess) {
            "textRegex is not a valid regular expression"
        }
    }

    internal val compiledTextRegex: Regex? = textRegex?.let(::Regex)

    fun matches(node: AccessibilityNodeSnapshot): Boolean =
        matchesViewId(node) && matchesClassName(node) && matchesTextEquals(node) &&
            matchesTextContains(node) && matchesTextStartsWith(node) && matchesTextEndsWith(node) &&
            matchesTextRegex(node) && matchesContentDescriptionEquals(node) &&
            matchesContentDescriptionContains(node) && matchesVisible(node) && matchesEnabled(node) &&
            matchesClickable(node) && matchesLongClickable(node) && matchesScrollable(node) &&
            matchesEditable(node) && matchesCheckable(node) && matchesChecked(node) &&
            matchesSelected(node) && matchesFocused(node) && matchesFocusable(node) &&
            matchesContextClickable(node) && matchesDismissable(node) &&
            matchesAccessibilityFocused(node) && matchesMultiLine(node) && matchesContentInvalid(node) &&
            matchesImportantForAccessibility(node) && matchesScreenReaderFocusable(node) &&
            matchesHeading(node) && matchesShowingHintText(node) && matchesBoundsIntersects(node) &&
            matchesMinDepth(node) && matchesMaxDepth(node) && matchesChildCount(node) &&
            matchesAnyOf(node) && matchesNoneOf(node)

    fun describe(): String = buildList {
        viewId?.let { add("viewId=$it") }
        className?.let { add("className=$it") }
        textEquals?.let { add("text==$it") }
        textContains?.let { add("text~=$it") }
        textStartsWith?.let { add("text^=$it") }
        textEndsWith?.let { add("text$=$it") }
        textRegex?.let { add("text~/$it/") }
        contentDescriptionEquals?.let { add("description==$it") }
        contentDescriptionContains?.let { add("description~=$it") }
        visible?.let { add("visible=$it") }
        enabled?.let { add("enabled=$it") }
        clickable?.let { add("clickable=$it") }
        longClickable?.let { add("longClickable=$it") }
        scrollable?.let { add("scrollable=$it") }
        editable?.let { add("editable=$it") }
        checkable?.let { add("checkable=$it") }
        checked?.let { add("checked=$it") }
        selected?.let { add("selected=$it") }
        focused?.let { add("focused=$it") }
        focusable?.let { add("focusable=$it") }
        contextClickable?.let { add("contextClickable=$it") }
        dismissable?.let { add("dismissable=$it") }
        accessibilityFocused?.let { add("accessibilityFocused=$it") }
        multiLine?.let { add("multiLine=$it") }
        contentInvalid?.let { add("contentInvalid=$it") }
        importantForAccessibility?.let { add("importantForAccessibility=$it") }
        screenReaderFocusable?.let { add("screenReaderFocusable=$it") }
        heading?.let { add("heading=$it") }
        showingHintText?.let { add("showingHintText=$it") }
        boundsIntersects?.let { add("boundsIntersects=${it.left},${it.top},${it.right},${it.bottom}") }
        minDepth?.let { add("minDepth=$it") }
        maxDepth?.let { add("maxDepth=$it") }
        childCount?.let { add("childCount=$it") }
        if (anyOf.isNotEmpty()) add("anyOf=[${anyOf.joinToString(" OR ") { it.describe() }}]")
        if (noneOf.isNotEmpty()) add("noneOf=[${noneOf.joinToString(" AND NOT ") { it.describe() }}]")
    }.joinToString(" AND ").ifBlank { "*" }
}

internal fun ScreenRect.intersects(other: ScreenRect): Boolean =
    left < other.right && right > other.left && top < other.bottom && bottom > other.top

private inline fun NodeSelector.matchesViewId(node: AccessibilityNodeSnapshot) =
    viewId == null || node.hasCapturedField(AccessibilityNodeField.VIEW_ID) && node.viewId == viewId
private inline fun NodeSelector.matchesClassName(node: AccessibilityNodeSnapshot) =
    className == null || node.hasCapturedField(AccessibilityNodeField.CLASS_NAME) && node.className == className
private inline fun NodeSelector.matchesTextEquals(node: AccessibilityNodeSnapshot) =
    textEquals == null || node.hasCapturedField(AccessibilityNodeField.TEXT) && node.text != null && node.text == textEquals
private inline fun NodeSelector.matchesTextContains(node: AccessibilityNodeSnapshot) =
    textContains == null || node.hasCapturedField(AccessibilityNodeField.TEXT) && node.text?.contains(textContains.orEmpty()) == true
private inline fun NodeSelector.matchesTextStartsWith(node: AccessibilityNodeSnapshot) =
    textStartsWith == null || node.hasCapturedField(AccessibilityNodeField.TEXT) && node.text?.startsWith(textStartsWith.orEmpty()) == true
private inline fun NodeSelector.matchesTextEndsWith(node: AccessibilityNodeSnapshot) =
    textEndsWith == null || node.hasCapturedField(AccessibilityNodeField.TEXT) && node.text?.endsWith(textEndsWith.orEmpty()) == true
private inline fun NodeSelector.matchesTextRegex(node: AccessibilityNodeSnapshot) =
    compiledTextRegex == null || node.hasCapturedField(AccessibilityNodeField.TEXT) &&
        node.text?.let { compiledTextRegex?.containsMatchIn(it) == true } == true
private inline fun NodeSelector.matchesContentDescriptionEquals(node: AccessibilityNodeSnapshot) =
    contentDescriptionEquals == null || node.hasCapturedField(AccessibilityNodeField.CONTENT_DESCRIPTION) &&
        node.contentDescription != null && node.contentDescription == contentDescriptionEquals
private inline fun NodeSelector.matchesContentDescriptionContains(node: AccessibilityNodeSnapshot) =
    contentDescriptionContains == null || node.hasCapturedField(AccessibilityNodeField.CONTENT_DESCRIPTION) &&
        node.contentDescription?.contains(contentDescriptionContains.orEmpty()) == true
private inline fun NodeSelector.matchesVisible(node: AccessibilityNodeSnapshot) =
    visible == null || node.hasCapturedField(AccessibilityNodeField.VISIBLE) && node.visible == visible
private inline fun NodeSelector.matchesEnabled(node: AccessibilityNodeSnapshot) =
    enabled == null || node.hasCapturedField(AccessibilityNodeField.ENABLED) && node.enabled == enabled
private inline fun NodeSelector.matchesClickable(node: AccessibilityNodeSnapshot) =
    clickable == null || node.hasCapturedField(AccessibilityNodeField.CLICKABLE) && node.clickable == clickable
private inline fun NodeSelector.matchesLongClickable(node: AccessibilityNodeSnapshot) =
    longClickable == null || node.hasCapturedField(AccessibilityNodeField.LONG_CLICKABLE) && node.longClickable == longClickable
private inline fun NodeSelector.matchesScrollable(node: AccessibilityNodeSnapshot) =
    scrollable == null || node.hasCapturedField(AccessibilityNodeField.SCROLLABLE) && node.scrollable == scrollable
private inline fun NodeSelector.matchesEditable(node: AccessibilityNodeSnapshot) =
    editable == null || node.hasCapturedField(AccessibilityNodeField.EDITABLE) && node.editable == editable
private inline fun NodeSelector.matchesCheckable(node: AccessibilityNodeSnapshot) =
    checkable == null || node.hasCapturedField(AccessibilityNodeField.CHECKABLE) && node.checkable == checkable
private inline fun NodeSelector.matchesChecked(node: AccessibilityNodeSnapshot) =
    checked == null || node.hasCapturedField(AccessibilityNodeField.CHECKED) && node.checked == checked
private inline fun NodeSelector.matchesSelected(node: AccessibilityNodeSnapshot) =
    selected == null || node.hasCapturedField(AccessibilityNodeField.SELECTED) && node.selected == selected
private inline fun NodeSelector.matchesFocused(node: AccessibilityNodeSnapshot) =
    focused == null || node.hasCapturedField(AccessibilityNodeField.FOCUSED) && node.focused == focused
private inline fun NodeSelector.matchesFocusable(node: AccessibilityNodeSnapshot) =
    focusable == null || node.hasCapturedField(AccessibilityNodeField.FOCUSABLE) && node.focusable == focusable
private inline fun NodeSelector.matchesContextClickable(node: AccessibilityNodeSnapshot) =
    contextClickable == null || node.hasCapturedField(AccessibilityNodeField.CONTEXT_CLICKABLE) && node.contextClickable == contextClickable
private inline fun NodeSelector.matchesDismissable(node: AccessibilityNodeSnapshot) =
    dismissable == null || node.hasCapturedField(AccessibilityNodeField.DISMISSABLE) && node.dismissable == dismissable
private inline fun NodeSelector.matchesAccessibilityFocused(node: AccessibilityNodeSnapshot) =
    accessibilityFocused == null || node.hasCapturedField(AccessibilityNodeField.ACCESSIBILITY_FOCUSED) && node.accessibilityFocused == accessibilityFocused
private inline fun NodeSelector.matchesMultiLine(node: AccessibilityNodeSnapshot) =
    multiLine == null || node.hasCapturedField(AccessibilityNodeField.MULTI_LINE) && node.multiLine == multiLine
private inline fun NodeSelector.matchesContentInvalid(node: AccessibilityNodeSnapshot) =
    contentInvalid == null || node.hasCapturedField(AccessibilityNodeField.CONTENT_INVALID) && node.contentInvalid == contentInvalid
private inline fun NodeSelector.matchesImportantForAccessibility(node: AccessibilityNodeSnapshot) =
    importantForAccessibility == null || node.hasCapturedField(AccessibilityNodeField.IMPORTANT_FOR_ACCESSIBILITY) &&
        node.importantForAccessibility == importantForAccessibility
private inline fun NodeSelector.matchesScreenReaderFocusable(node: AccessibilityNodeSnapshot) =
    screenReaderFocusable == null || node.hasCapturedField(AccessibilityNodeField.SCREEN_READER_FOCUSABLE) &&
        node.screenReaderFocusable == screenReaderFocusable
private inline fun NodeSelector.matchesHeading(node: AccessibilityNodeSnapshot) =
    heading == null || node.hasCapturedField(AccessibilityNodeField.HEADING) && node.heading == heading
private inline fun NodeSelector.matchesShowingHintText(node: AccessibilityNodeSnapshot) =
    showingHintText == null || node.hasCapturedField(AccessibilityNodeField.SHOWING_HINT_TEXT) && node.showingHintText == showingHintText
private inline fun NodeSelector.matchesBoundsIntersects(node: AccessibilityNodeSnapshot) =
    boundsIntersects == null || node.hasCapturedField(AccessibilityNodeField.BOUNDS) && node.bounds.intersects(boundsIntersects)
private inline fun NodeSelector.matchesMinDepth(node: AccessibilityNodeSnapshot) =
    minDepth == null || node.path.childIndices.size >= minDepth
private inline fun NodeSelector.matchesMaxDepth(node: AccessibilityNodeSnapshot) =
    maxDepth == null || node.path.childIndices.size <= maxDepth
private inline fun NodeSelector.matchesChildCount(node: AccessibilityNodeSnapshot) =
    childCount == null || node.hasCapturedField(AccessibilityNodeField.CHILD_COUNT) && node.childCount == childCount
private inline fun NodeSelector.matchesAnyOf(node: AccessibilityNodeSnapshot) =
    anyOf.isEmpty() || anyOf.any { it.matches(node) }
private inline fun NodeSelector.matchesNoneOf(node: AccessibilityNodeSnapshot) =
    noneOf.none { it.matches(node) }

internal data class SelectorCriterion(
    val description: String,
    val matches: (AccessibilityNodeSnapshot) -> Boolean
)

internal fun NodeSelector.criteria(): List<SelectorCriterion> = buildList {
    fun addIf(label: String, present: Boolean, test: (AccessibilityNodeSnapshot) -> Boolean) {
        if (present) add(SelectorCriterion(label, test))
    }
    addIf("viewId=$viewId", viewId != null) { matchesViewId(it) }
    addIf("className=$className", className != null) { matchesClassName(it) }
    addIf("text==$textEquals", textEquals != null) { matchesTextEquals(it) }
    addIf("text~=$textContains", textContains != null) { matchesTextContains(it) }
    addIf("text^=$textStartsWith", textStartsWith != null) { matchesTextStartsWith(it) }
    addIf("text$=$textEndsWith", textEndsWith != null) { matchesTextEndsWith(it) }
    addIf("text~/$textRegex/", textRegex != null) { matchesTextRegex(it) }
    addIf("description==$contentDescriptionEquals", contentDescriptionEquals != null) { matchesContentDescriptionEquals(it) }
    addIf("description~=$contentDescriptionContains", contentDescriptionContains != null) { matchesContentDescriptionContains(it) }
    addIf("visible=$visible", visible != null) { matchesVisible(it) }
    addIf("enabled=$enabled", enabled != null) { matchesEnabled(it) }
    addIf("clickable=$clickable", clickable != null) { matchesClickable(it) }
    addIf("longClickable=$longClickable", longClickable != null) { matchesLongClickable(it) }
    addIf("scrollable=$scrollable", scrollable != null) { matchesScrollable(it) }
    addIf("editable=$editable", editable != null) { matchesEditable(it) }
    addIf("checkable=$checkable", checkable != null) { matchesCheckable(it) }
    addIf("checked=$checked", checked != null) { matchesChecked(it) }
    addIf("selected=$selected", selected != null) { matchesSelected(it) }
    addIf("focused=$focused", focused != null) { matchesFocused(it) }
    addIf("focusable=$focusable", focusable != null) { matchesFocusable(it) }
    addIf("contextClickable=$contextClickable", contextClickable != null) { matchesContextClickable(it) }
    addIf("dismissable=$dismissable", dismissable != null) { matchesDismissable(it) }
    addIf("accessibilityFocused=$accessibilityFocused", accessibilityFocused != null) { matchesAccessibilityFocused(it) }
    addIf("multiLine=$multiLine", multiLine != null) { matchesMultiLine(it) }
    addIf("contentInvalid=$contentInvalid", contentInvalid != null) { matchesContentInvalid(it) }
    addIf("importantForAccessibility=$importantForAccessibility", importantForAccessibility != null) { matchesImportantForAccessibility(it) }
    addIf("screenReaderFocusable=$screenReaderFocusable", screenReaderFocusable != null) { matchesScreenReaderFocusable(it) }
    addIf("heading=$heading", heading != null) { matchesHeading(it) }
    addIf("showingHintText=$showingHintText", showingHintText != null) { matchesShowingHintText(it) }
    addIf("boundsIntersects=$boundsIntersects", boundsIntersects != null) { matchesBoundsIntersects(it) }
    addIf("minDepth=$minDepth", minDepth != null) { matchesMinDepth(it) }
    addIf("maxDepth=$maxDepth", maxDepth != null) { matchesMaxDepth(it) }
    addIf("childCount=$childCount", childCount != null) { matchesChildCount(it) }
    addIf("anyOf", anyOf.isNotEmpty()) { matchesAnyOf(it) }
    addIf("noneOf", noneOf.isNotEmpty()) { matchesNoneOf(it) }
}

/** True only when the source field was actually read rather than supplied by an exception fallback. */
internal fun AccessibilityNodeSnapshot.hasCapturedField(field: AccessibilityNodeField): Boolean =
    field !in captureEvidence.failedFields &&
        field !in captureEvidence.unsupportedFields &&
        field !in captureEvidence.notCapturedFields
