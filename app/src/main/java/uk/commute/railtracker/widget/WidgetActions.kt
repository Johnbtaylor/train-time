package uk.commute.railtracker.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.work.WorkScheduler

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        WorkScheduler.enqueueImmediateRefresh(context)
    }
}

class SwapDirectionWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        // Perform the non-idempotent toggle once outside WorkManager retries (H1),
        // sync the auto-swap expiry refresh worker (N2), redraw immediately, then enqueue refresh.
        val app = context.applicationContext as? RailTrackerApplication
        if (app != null) {
            val newAutoSwapUntil = app.container.preferencesRepository.toggleSwapDirection()
            WorkScheduler.syncAutoSwapExpiryRefresh(context, newAutoSwapUntil)
            runCatching { RailTrackerWidget().updateAll(context) }
        }
        WorkScheduler.enqueueImmediateRefresh(context)
    }
}
