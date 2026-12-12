// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.orchestration

import com.music.aurelis.streamintelligence.api.AudioProvider
import kotlinx.coroutines.sync.Mutex

/** Immutable registration snapshot; deterministic order, no provider discovery or activation. */
class ProviderRegistry(registrations: List<Registration>) {
    data class Registration(
        val provider: AudioProvider,
        val priority: Int,
        val enabled: Boolean = false,
    )

    internal class Entry(registration: Registration) {
        val provider = registration.provider
        val id = provider.id
        val serviceId = provider.serviceId
        val version = provider.version
        val priority = registration.priority
        val enabled = registration.enabled
        val lifecycleLock = Mutex()
        // Guarded by lifecycleLock; a new registry requires explicit recovery.
        var quarantined = false
    }

    private val entries = registrations.map(::Entry).also { entries ->
        require(entries.all { it.id.matches(Regex("[a-zA-Z0-9._-]{1,64}")) &&
            it.serviceId.isNotBlank() && it.version.isNotBlank() })
        require(entries.map { it.id }.distinct().size == entries.size) { "Duplicate provider ID" }
    }.sortedWith(compareBy<Entry> { it.priority }.thenBy { it.id })

    internal fun eligible(serviceId: String): List<Entry> =
        entries.filter { it.enabled && it.serviceId == serviceId }

    fun registeredIds(): List<String> = entries.map { it.id }
}
