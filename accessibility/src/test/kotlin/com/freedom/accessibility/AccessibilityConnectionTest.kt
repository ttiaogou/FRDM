package com.freedom.accessibility

import com.freedom.accessibility.api.*
import com.freedom.accessibility.service.AccessibilityConnection
import org.junit.Assert.*
import org.junit.Test

class AccessibilityConnectionTest {
    private val granted = AccessibilityAuthorization.GRANTED
    private val target = AccessibilityTarget("example.target")

    @Test fun authorizationBindingInitializationAndInterruptAreIndependent() {
        val state = AccessibilityConnection<Any>()
        val owner = Any()
        val before = state.snapshot().status(granted)
        assertEquals(granted, before.authorization)
        assertFalse(before.bound)
        assertFalse(before.initialized)
        assertEquals(ReadRejection.DISCONNECTED, before.rejection())
        assertTrue(state.attach(owner))
        val connecting = state.snapshot()
        assertTrue(connecting.status(granted).bound)
        assertFalse(connecting.initialized)
        assertEquals(ReadRejection.INITIALIZING, connecting.rejection(granted))
        assertEquals(ReadRejection.INITIALIZING, connecting.status(granted).rejection())
        assertTrue(state.configured(owner, connecting.connectionGeneration, connecting.configurationGeneration, 1))
        state.interrupt(owner)
        val interrupted = state.snapshot().status(AccessibilityAuthorization.NOT_GRANTED)
        assertTrue(interrupted.bound)
        assertTrue(interrupted.initialized)
        assertEquals(1L, interrupted.interruptCount)
        assertEquals(AccessibilityAuthorization.NOT_GRANTED, interrupted.authorization)
    }

    @Test fun duplicateConnectAndOldOwnerDetachCannotInvalidateNewConnection() {
        val state = AccessibilityConnection<Any>()
        val first = Any()
        val second = Any()
        assertTrue(state.attach(first))
        val firstGeneration = state.snapshot().connectionGeneration
        assertFalse(state.attach(first))
        assertEquals(firstGeneration, state.snapshot().connectionGeneration)
        assertTrue(state.attach(second))
        assertFalse(state.detach(first))
        assertSame(second, state.snapshot().owner)
        assertFalse(state.configured(first, firstGeneration, 0, 1))
        assertTrue(state.detach(second))
        assertNull(state.snapshot().owner)
    }

    @Test fun targetMustBeExplicitAndNonNullAndConfigurationMustBeApplied() {
        val state = AccessibilityConnection<Any>()
        val owner = Any()
        state.attach(owner)
        val start = state.snapshot()
        state.configured(owner, start.connectionGeneration, start.configurationGeneration, 1)
        assertEquals(ReadRejection.NOT_CONFIGURED, state.snapshot().rejection(granted))
        assertEquals(ReadRejection.NOT_CONFIGURED, state.snapshot().status(granted).rejection())
        assertFalse(state.snapshot().acceptsPackage(null))
        val pending = state.setTarget(target)
        assertEquals(ReadRejection.CONFIGURATION_PENDING, pending.rejection(granted))
        assertEquals(ReadRejection.CONFIGURATION_PENDING, pending.status(granted).rejection())
        assertFalse(pending.acceptsPackage(null))
        assertFalse(pending.acceptsPackage("other.target"))
        assertTrue(pending.acceptsPackage(target.packageName))
        assertTrue(state.configured(owner, pending.connectionGeneration, pending.configurationGeneration, 2))
        assertNull(state.snapshot().rejection(granted))
        assertEquals(ReadRejection.NOT_AUTHORIZED, state.snapshot().rejection(AccessibilityAuthorization.NOT_GRANTED))
        assertEquals(ReadRejection.AUTHORIZATION_UNKNOWN, state.snapshot().rejection(AccessibilityAuthorization.UNKNOWN))
        val ready = state.snapshot().status(granted)
        assertNull(ready.rejection())
        assertEquals(ReadRejection.NOT_AUTHORIZED, ready.copy(authorization = AccessibilityAuthorization.NOT_GRANTED).rejection())
        assertEquals(ReadRejection.AUTHORIZATION_UNKNOWN, ready.copy(authorization = AccessibilityAuthorization.UNKNOWN).rejection())
        assertEquals(ready, ready.copy(windowRevision = 5, windowTopologyRevision = 9).scope())
        assertNotEquals(ready.scope(), ready.copy(connectionGeneration = ready.connectionGeneration + 1).scope())
        assertNotEquals(ready.scope(), ready.copy(configurationGeneration = ready.configurationGeneration + 1).scope())
    }

    @Test fun configurationAndConnectionChangesInvalidateCapturedEvidence() {
        val state = AccessibilityConnection<Any>()
        val owner = Any()
        state.setTarget(target)
        state.attach(owner)
        val first = state.snapshot()
        state.configured(owner, first.connectionGeneration, first.configurationGeneration, 1)
        val capture = state.snapshot()
        assertTrue(state.isCurrent(capture, granted))
        assertFalse(state.isCurrent(capture, AccessibilityAuthorization.NOT_GRANTED))
        state.setTarget(null)
        assertFalse(state.isCurrent(capture, granted))
        val restored = state.setTarget(target)
        assertFalse(state.configured(owner, capture.connectionGeneration, capture.configurationGeneration, 2))
        state.configured(owner, restored.connectionGeneration, restored.configurationGeneration, 3)
        assertFalse(state.isCurrent(capture, granted))
        val latest = state.snapshot()
        state.detach(owner)
        assertFalse(state.isCurrent(latest, granted))
        assertEquals(target, state.snapshot().target)
        state.attach(owner)
        assertFalse(state.isCurrent(latest, granted))
        assertEquals(target, state.snapshot().target)
    }

    @Test fun invalidPackageNamesAreRejected() {
        for (name in listOf("", " ", "one", "a.1bad", " a.b", "a.b ", "a..b")) {
            assertTrue(name, runCatching { AccessibilityTarget(name) }.isFailure)
        }
    }

    @Test fun eventScopeRejectsForeignUnknownAndOldEventsExceptSanitizedWindowInvalidation() {
        val state = AccessibilityConnection<Any>()
        val owner = Any()
        state.attach(owner)
        val start = state.snapshot()
        state.configured(owner, start.connectionGeneration, start.configurationGeneration, 100)
        val rejected = AccessibilityConnection.EventScope.REJECTED
        assertEquals(rejected, state.snapshot().classifyEvent(4194304, null, 101))
        val pending = state.setTarget(target)
        state.configured(owner, pending.connectionGeneration, pending.configurationGeneration, 200)
        val scope = state.snapshot()
        assertEquals(AccessibilityConnection.EventScope.TARGET, scope.classifyEvent(2048, target.packageName, 201))
        assertEquals(rejected, scope.classifyEvent(2048, "foreign.app", 201))
        assertEquals(rejected, scope.classifyEvent(2048, null, 201))
        assertEquals(rejected, scope.classifyEvent(32, target.packageName, 199))
        assertEquals(rejected, scope.classifyEvent(1, target.packageName, 201))
        assertEquals(rejected, scope.classifyEvent(4194304, "foreign.app", 201))
        assertEquals(AccessibilityConnection.EventScope.INVALIDATION_ONLY, scope.classifyEvent(4194304, null, 201))
    }
}
