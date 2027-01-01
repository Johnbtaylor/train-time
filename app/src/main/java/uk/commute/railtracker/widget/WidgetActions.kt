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
        // redraw immediately so the widget header flips, then enqueue a plain refresh.
        val app = context.applicationContext as? RailTrackerApplication
        if (app != null) {
            app.container.preferencesRepository.toggleSwapDirection()
            runCatching { RailTrackerWidget().updateAll(context) }
        }
        WorkScheduler.enqueueImmediateRefresh(context)
    }
}
