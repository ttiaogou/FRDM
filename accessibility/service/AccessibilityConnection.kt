package com.freedom.accessibility.service

import com.freedom.accessibility.api.*

/** One process-scoped owner of platform connection and explicit target configuration. */
internal class AccessibilityConnection<S : Any> {
    data class Snapshot<S : Any>(
        val owner: S? = null,
        val initialized: Boolean = false,
        val interruptCount: Long = 0,
        val target: AccessibilityTarget? = null,
        val connectionGeneration: Long = 0,
        val configurationGeneration: Long = 0,
        val appliedGeneration: Long = -1,
        val appliedSince: Long = Long.MAX_VALUE
    ) {
        fun status(authorization: AccessibilityAuthorization) = AccessibilityStatus(
            authorization, owner != null, initialized, interruptCount, target,
            connectionGeneration, configurationGeneration, appliedGeneration == configurationGeneration
        )

        fun rejection(authorization: AccessibilityAuthorization): ReadRejection? = when {
            authorization == AccessibilityAuthorization.UNKNOWN -> ReadRejection.AUTHORIZATION_UNKNOWN
            authorization != AccessibilityAuthorization.GRANTED -> ReadRejection.NOT_AUTHORIZED
            owner == null -> ReadRejection.DISCONNECTED
            !initialized -> ReadRejection.INITIALIZING
            target == null -> ReadRejection.NOT_CONFIGURED
            appliedGeneration != configurationGeneration -> ReadRejection.CONFIGURATION_PENDING
            else -> null
        }

        fun acceptsPackage(packageName: String?): Boolean =
            target != null && packageName != null && packageName == target.packageName
    }

    @Volatile private var value = Snapshot<S>()
    fun snapshot(): Snapshot<S> = value

    @Synchronized fun attach(owner: S): Boolean {
        if (value.owner === owner) return false
        value = value.copy(owner = owner, initialized = false, interruptCount = 0,
            connectionGeneration = value.connectionGeneration + 1, appliedGeneration = -1,
            appliedSince = Long.MAX_VALUE)
        return true
    }

    @Synchronized fun configured(owner: S, connection: Long, configuration: Long, since: Long): Boolean {
        if (value.owner !== owner || value.connectionGeneration != connection ||
            value.configurationGeneration != configuration) return false
        value = value.copy(initialized = true, appliedGeneration = configuration, appliedSince = since)
        return true
    }

    @Synchronized fun setTarget(target: AccessibilityTarget?): Snapshot<S> {
        if (value.target != target) value = value.copy(target = target,
            configurationGeneration = value.configurationGeneration + 1, appliedGeneration = -1,
            appliedSince = Long.MAX_VALUE)
        return value
    }

    @Synchronized fun interrupt(owner: S) {
        if (value.owner === owner) value = value.copy(interruptCount = value.interruptCount + 1)
    }

    @Synchronized fun detach(owner: S): Boolean {
        if (value.owner !== owner) return false
        value = value.copy(owner = null, initialized = false,
            connectionGeneration = value.connectionGeneration + 1, appliedGeneration = -1,
            appliedSince = Long.MAX_VALUE)
        return true
    }

    fun isCurrent(snapshot: Snapshot<S>, authorization: AccessibilityAuthorization): Boolean {
        val now = value
        return now.rejection(authorization) == null && now.owner === snapshot.owner &&
            now.connectionGeneration == snapshot.connectionGeneration &&
            now.configurationGeneration == snapshot.configurationGeneration
    }
}
