package com.kmworks.kmreader.ui.components

import android.content.Context
import androidx.annotation.StringRes
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.BatchOperationOutcome
import com.kmworks.kmreader.core.komf.KomfJobState

/** Partial-failure summary shown by every selection surface, including the first diagnostic like iOS. */
fun BatchOperationOutcome.failureMessage(context: Context): String? {
    if (failed.isEmpty()) return null
    val summary = context.getString(
        R.string.selection_batch_failure,
        failed.size,
        totalCount,
    )
    // Overlap rejection deliberately has no item exception, but the retained failures still need a visible summary.
    val diagnostic = firstError?.message?.trim()?.takeIf { it.isNotEmpty() }
    return if (diagnostic == null) summary else "$summary\n$diagnostic"
}

/** iOS batch notification contract: partial failure reports the error; full success reports the count. */
fun BatchOperationOutcome.completionMessage(
    context: Context,
    @StringRes successMessageRes: Int,
): String? = failureMessage(context) ?: succeeded.size
    .takeIf { it > 0 }
    ?.let { context.getString(successMessageRes, it) }

/** Terminal job notifications for batch-submitted komf work (Running is intentionally silent). */
fun KomfJobState.notificationMessage(context: Context): String? = when (this) {
    KomfJobState.Running -> null
    KomfJobState.Completed -> context.getString(R.string.komf_event_job_completed)
    is KomfJobState.Failed -> message?.takeIf { it.isNotBlank() }?.let {
        context.getString(R.string.komf_event_job_failed_with_reason, it)
    } ?: context.getString(R.string.komf_event_job_failed)
    KomfJobState.TimedOut -> context.getString(R.string.komf_event_job_tracking_stopped)
}
