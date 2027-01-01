package uk.commute.railtracker.widget

import android.content.Context
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import uk.commute.railtracker.RailTrackerApplication
import uk.commute.railtracker.data.preferences.SwapResult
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
        // sync the auto-swap expiry refresh worker only when the write succeeds (N2, R2),
        // redraw immediately, then enqueue refresh.
        val app = context.applicationContext as? RailTrackerApplication
        if (app != null) {
            when (val swapResult = app.container.preferencesRepository.toggleSwapDirection()) {
                is SwapResult.Saved -> {
                    WorkScheduler.syncAutoSwapExpiryRefresh(context, swapResult.autoSwapUntil)
                    runCatching { RailTrackerWidget().updateAll(context) }
                    WorkScheduler.enqueueImmediateRefresh(context)
                }
                SwapResult.Failed -> {
                    Log.w(TAG, "Widget swap failed to persist; leaving existing expiry schedule intact")
                }
            }
        }
    }

    companion object {
        private const val TAG = "SwapDirectionWidgetAction"
    }
}
