package uk.commute.railtracker.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import uk.commute.railtracker.work.WorkScheduler

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        WorkScheduler.enqueueImmediateRefresh(context, swapFirst = false)
    }
}

class SwapDirectionWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        WorkScheduler.enqueueImmediateRefresh(context, swapFirst = true)
    }
}
