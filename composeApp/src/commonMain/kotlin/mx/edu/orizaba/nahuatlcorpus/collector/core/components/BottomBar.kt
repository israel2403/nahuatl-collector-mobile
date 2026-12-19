package mx.edu.orizaba.nahuatlcorpus.collector.core.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mx.edu.orizaba.nahuatlcorpus.collector.core.theme.TepetlColors
import mx.edu.orizaba.nahuatlcorpus.collector.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

internal interface NavigationTab {
    val title: StringResource
    val icon: DrawableResource
}

internal enum class MainTab(override val title: StringResource, override val icon: DrawableResource) : NavigationTab {
    HOME(Res.string.tab_home, Res.drawable.nav_home),
    RECORDS(Res.string.tab_records, Res.drawable.nav_records),
    SYNC(Res.string.tab_sync, Res.drawable.nav_sync),
    PROFILE(Res.string.tab_profile, Res.drawable.nav_profile),
}

/** [pending]: contributions not yet on the server, shown as a badge on the Sync tab. */
@Composable
internal fun BottomBar(selected: MainTab, onSelect: (MainTab) -> Unit, pending: Int = 0) =
    BottomBar(MainTab.entries, selected, onSelect, badge = { if (it == MainTab.SYNC) pending else 0 })

@Composable
internal fun <T : NavigationTab> BottomBar(
    tabs: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    badge: (T) -> Int = { 0 },
) {
    val white = TepetlColors.surfaceContainerLowest
    val activeBackground = TepetlColors.secondaryContainer.copy(alpha = .4f).compositeOver(white)
    Column(Modifier.fillMaxWidth().background(white)) {
        HorizontalDivider(thickness = Dp.Hairline, color = TepetlColors.outlineVariant)
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(6.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (tab in tabs) {
                val active = selected == tab
                val ink = if (active) TepetlColors.primaryContainer else TepetlColors.onSurfaceVariant
                val count = badge(tab)
                val pendingText = if (count > 0) pluralStringResource(Res.plurals.pending_to_send, count, count) else null
                Column(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
                        .then(if (active) Modifier.background(activeBackground) else Modifier)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                        .semantics { pendingText?.let { stateDescription = it } }
                        .padding(horizontal = 2.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    BadgedBox(badge = { if (count > 0) Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
                        SymbolIcon(tab.icon, tint = ink)
                    }
                    val size = if (tabs.size > 4) 10.sp else MaterialTheme.typography.bodySmall.fontSize
                    // One line: with five tabs or large system text, shrink rather than split a word.
                    BasicText(
                        stringResource(tab.title),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = ink, textAlign = TextAlign.Center, fontSize = size,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        ),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = size, stepSize = 0.5.sp),
                    )
                }
            }
        }
    }
}
