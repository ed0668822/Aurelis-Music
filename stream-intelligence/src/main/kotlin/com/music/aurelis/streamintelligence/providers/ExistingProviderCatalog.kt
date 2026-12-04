// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

import com.music.aurelis.streamintelligence.orchestration.ProviderRegistry

/** Explicitly inactive compatibility catalog; activation requires a trusted integration. */
object ExistingProviderCatalog {
    fun disabledRegistry(): ProviderRegistry = ProviderRegistry(
        listOf(
            ProviderRegistry.Registration(InnerTubeXAdapter(), priority = 0),
            ProviderRegistry.Registration(NewPipeAdapter(), priority = 1),
        )
    )
}
