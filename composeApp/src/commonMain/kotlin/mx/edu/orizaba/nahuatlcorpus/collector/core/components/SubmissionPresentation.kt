package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.ui.graphics.Color
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

internal data class SubmissionPresentation(
    val title: StringResource,
    val message: StringResource,
    val label: StringResource,
    val icon: DrawableResource,
    val fill: Color,
    val ink: Color,
)

internal fun submissionPresentation(state: SubmissionState, problem: String? = null): SubmissionPresentation = when (state) {
    SubmissionState.SAVED -> SubmissionPresentation(
        Res.string.saved_phone, Res.string.saved_phone_hint, Res.string.saved_chip, Res.drawable.ms_save,
        TepetlColors.surfaceContainer, TepetlColors.primary,
    )
    SubmissionState.QUEUED -> SubmissionPresentation(
        Res.string.saved, Res.string.saved_hint, Res.string.queued, Res.drawable.ms_save,
        TepetlColors.tertiaryFixed, TepetlColors.onTertiaryFixedVariant,
    )
    SubmissionState.UPLOADING -> SubmissionPresentation(
        Res.string.sending_title, Res.string.sending_hint, Res.string.uploading, Res.drawable.ms_schedule,
        TepetlColors.surfaceContainer, TepetlColors.primary,
    )
    SubmissionState.SUBMITTED -> SubmissionPresentation(
        Res.string.sent_title, Res.string.sent_hint, Res.string.submitted, Res.drawable.ms_check_circle_fill,
        TepetlColors.secondaryContainer, TepetlColors.primary,
    )
    SubmissionState.NEEDS_ATTENTION -> if (problem == ErrorCode.DUPLICATE_EXPRESSION.name) SubmissionPresentation(
        Res.string.duplicate_title, Res.string.send_duplicate, Res.string.duplicate_chip, Res.drawable.ms_tips_and_updates,
        TepetlColors.errorContainer, TepetlColors.onErrorContainer,
    ) else SubmissionPresentation(
        Res.string.send_failed_title,
        when (problem) {
            "UPLOAD_PERIOD_ENDED" -> Res.string.grant_ended
            ErrorCode.UNKNOWN_VARIANT.name -> Res.string.retired_variant
            else -> Res.string.send_rejected
        },
        Res.string.upload_failed, Res.drawable.ms_tips_and_updates,
        TepetlColors.errorContainer, TepetlColors.onErrorContainer,
    )
}
