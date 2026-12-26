// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.navigation

import com.music.aurelis.ui.navigation.AppRoute

/** Single-route Replay v2 navigation contract and pure back-stack resolution. */
object ReplayNavigation {
    val ROUTE: AppRoute = AppRoute.Replay

    sealed interface BackResolution {
        data class CloseModal(val returnTo: ReplaySurface) : BackResolution
        data object CloseDashboard : BackResolution
        data object ExitRoute : BackResolution
    }

    fun resolveBack(
        surface: ReplaySurface,
        modal: ReplayModal,
        modalOriginSurface: ReplaySurface,
    ): BackResolution = when {
        modal != ReplayModal.NONE -> BackResolution.CloseModal(returnTo = modalOriginSurface)
        surface == ReplaySurface.DASHBOARD -> BackResolution.CloseDashboard
        else -> BackResolution.ExitRoute
    }
}
