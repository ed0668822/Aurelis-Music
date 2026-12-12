// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

import com.music.aurelis.streamintelligence.api.AccessPolicy

/** Matches the existing dependency; does not initialize or modify global NewPipe. */
class NewPipeAdapter(
    backend: AuthorizedProviderBackend? = null,
    access: AccessPolicy = AccessPolicy.DENY_ALL,
) : AuthorizedProviderAdapter(ID, VERSION, backend, access) {
    companion object {
        const val ID = "newpipe"
        const val VERSION = "0.26.3"
    }
}
