package com.devsstream.pos.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared building blocks of the screens. */

val PageMargin = 20.dp

enum class Tone { NEUTRAL, PRIMARY, SUCCESS, WARNING, ERROR }

@Composable
private fun Tone.colors(): Pair<Color, Color> = when (this) {
    Tone.NEUTRAL -> MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurfaceVariant
    Tone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
    Tone.SUCCESS -> PosColors.successContainer to PosColors.onSuccessContainer
    Tone.WARNING -> PosColors.warningContainer to PosColors.onWarningContainer
    Tone.ERROR -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
}

/** Scrolls full-width sections on the white page. */
@Composable
fun SectionPage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    content = content,
)

@Composable
fun Section(
    modifier: Modifier = Modifier,
    spacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
        .padding(horizontal = PageMargin, vertical = 24.dp),
    verticalArrangement = Arrangement.spacedBy(spacing),
    content = content,
)

@Composable
fun Eyebrow(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) = Text(
    text.uppercase(), color = color,
    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.55.sp),
)

@Composable
fun SectionHeader(eyebrow: String, title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Eyebrow(eyebrow)
            Text(title, style = MaterialTheme.typography.headlineMedium)
        }
        if (action != null) {
            Text(
                action,
                Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/** The white top of a tab: a large title, something on the right, and controls under it. */
@Composable
fun PageHeader(
    title: String,
    eyebrow: String? = null,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) = Column(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
        .padding(start = PageMargin, end = PageMargin, top = 24.dp, bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) Eyebrow(eyebrow)
            Text(title, style = MaterialTheme.typography.headlineLarge)
        }
        trailing()
    }
    content()
}

/** The indigo band that carries the one thing that matters most on a screen. */
@Composable
fun Hero(
    eyebrow: String,
    title: String,
    meta: String,
    actions: (@Composable RowScope.() -> Unit)? = null,
) = Column(
    Modifier.fillMaxWidth().background(PosColors.hero).padding(horizontal = PageMargin, vertical = 24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Eyebrow(eyebrow, PosColors.onHeroVariant)
        Text(title, color = PosColors.onHero, style = MaterialTheme.typography.displayLarge)
        Text(meta, color = PosColors.onHeroVariant, style = MaterialTheme.typography.bodyMedium)
    }
    if (actions != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
}

@Composable
fun HeroButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Button(
    onClick, modifier.heightIn(min = 48.dp),
    shape = MaterialTheme.shapes.medium,
    colors = ButtonDefaults.buttonColors(containerColor = PosColors.onHero, contentColor = PosColors.hero),
) { Text(text, style = MaterialTheme.typography.labelMedium) }

@Composable
fun Segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(CircleShape)
        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(4.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    labels.forEachIndexed { index, label ->
        val on = index == selected
        Box(
            Modifier.weight(1f).clip(CircleShape)
                .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                .selectable(on, role = Role.Tab) { onSelect(index) }
                .heightIn(min = 44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
fun StatusChip(label: String, tone: Tone) {
    val (background, foreground) = tone.colors()
    Text(
        label, Modifier.clip(CircleShape).background(background).padding(horizontal = 10.dp, vertical = 4.dp),
        color = foreground, style = MaterialTheme.typography.labelSmall,
    )
}

@Composable
fun IconTile(@DrawableRes icon: Int, tone: Tone, size: Dp = 44.dp) {
    val (background, foreground) = tone.colors()
    Box(
        Modifier.size(size).clip(MaterialTheme.shapes.medium).background(background),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(20.dp), tint = foreground) }
}

/** Tile, title and meta on the left; a chip or an amount on the right. */
@Composable
fun ListRow(
    @DrawableRes icon: Int,
    tone: Tone,
    title: String,
    meta: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) = Row(
    modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    IconTile(icon, tone)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (meta.isNotEmpty()) Meta(meta)
    }
    trailing()
}

@Composable
fun Meta(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
)

@Composable
fun RowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

/** A selectable card (size, option, business day): filled indigo when it is on. */
@Composable
fun ChoiceCard(selected: Boolean, onClick: () -> Unit, title: String, meta: String? = null) = Surface(
    selected = selected,
    onClick = onClick,
    shape = MaterialTheme.shapes.medium,
    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium)
        if (meta != null) Text(meta, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) = Button(
    onClick, modifier.heightIn(min = 48.dp), enabled, shape = MaterialTheme.shapes.medium,
) { Text(text, style = MaterialTheme.typography.labelLarge) }

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = OutlinedButton(
    onClick, modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) { Text(text, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center) }

/** A text field with its button on the same line. */
@Composable
fun FieldWithButton(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    action: String,
    onAction: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = true,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedTextField(
        value, onValueChange, Modifier.weight(1f),
        label = { Text(label) }, singleLine = true, keyboardOptions = keyboard,
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
    )
    // The outlined field keeps 8dp above its box for the label.
    val button = Modifier.padding(top = 8.dp).heightIn(min = 56.dp)
    if (primary) PrimaryButton(action, onAction, button, enabled) else SecondaryButton(action, onAction, button)
}

/** Stays at the bottom of the screen: what is about to happen, and the button that does it. */
@Composable
fun ActionBar(caption: String, value: String, action: String, enabled: Boolean = true, onAction: () -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        RowDivider()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Meta(caption)
                if (value.isNotEmpty()) Text(value, style = MaterialTheme.typography.headlineMedium)
            }
            PrimaryButton(action, onAction, enabled = enabled)
        }
    }
}

@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, message: String) = Column(
    Modifier.fillMaxWidth().padding(vertical = 40.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    IconTile(icon, Tone.PRIMARY, 64.dp)
    Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Text(
        message, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
    )
}

/** An error the cashier has to act on. */
@Composable
fun Notice(text: String, tone: Tone = Tone.ERROR) {
    val (background, foreground) = tone.colors()
    Text(
        text,
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(background).padding(12.dp),
        color = foreground, style = MaterialTheme.typography.bodyMedium,
    )
}
