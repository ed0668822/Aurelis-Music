// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

import com.music.aurelis.streamintelligence.api.AccessPolicy

/** Matches the existing dependency; deliberately no default extraction backend. */
class InnerTubeXAdapter(
    backend: AuthorizedProviderBackend? = null,
    access: AccessPolicy = AccessPolicy.DENY_ALL,
) : AuthorizedProviderAdapter(ID, VERSION, backend, access) {
    companion object {
        const val ID = "innertubex"
        const val VERSION = "0.7.0"
    }
}
