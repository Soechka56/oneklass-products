package ru.oneklass.products.feature.catalog.impl.presentation.product

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import ru.oneklass.products.core.designsystem.R as DsR
import ru.oneklass.products.core.designsystem.components.GroupTitle
import ru.oneklass.products.core.designsystem.components.Hint
import ru.oneklass.products.core.designsystem.components.Panel
import ru.oneklass.products.core.designsystem.theme.StoreType
import ru.oneklass.products.core.designsystem.theme.palette
import ru.oneklass.products.feature.catalog.impl.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProductNutritionPanel(section: NormalizedNutritionSection, modifier: Modifier = Modifier) {
    val compactGap = dimensionResource(DsR.dimen.ds_compact_gap)
    val minCellWidth = dimensionResource(R.dimen.product_nutrition_min_cell_width)
    val cellPadding = dimensionResource(R.dimen.product_nutrition_cell_padding)
    val lineWidth = dimensionResource(DsR.dimen.ds_line)

    Panel(modifier = modifier) {
        GroupTitle(text = stringResource(R.string.product_nutrition_title))
        section.basisLabel?.let { basis ->
            Hint(text = basis)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(compactGap),
            verticalArrangement = Arrangement.spacedBy(compactGap)
        ) {
            section.items.forEach { item ->
                val label = when (item.kind) {
                    NutritionKind.CALORIES -> stringResource(R.string.product_nutrition_calories)
                    NutritionKind.PROTEIN -> stringResource(R.string.product_nutrition_protein)
                    NutritionKind.FAT -> stringResource(R.string.product_nutrition_fat)
                    NutritionKind.CARBS -> stringResource(R.string.product_nutrition_carbs)
                }
                Surface(
                    modifier = Modifier.sizeIn(minWidth = minCellWidth),
                    shape = MaterialTheme.shapes.small,
                    color = palette.surfaceTint,
                    border = BorderStroke(lineWidth, palette.line)
                ) {
                    Column(
                        modifier = Modifier.padding(cellPadding),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_thin))
                    ) {
                        Text(
                            text = item.value,
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.ink,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = label,
                            style = StoreType.subtitle,
                            color = palette.muted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProductExpandableInfoPanel(
    title: String,
    initiallyExpanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val touchTarget = dimensionResource(DsR.dimen.ds_touch)
    val compactGap = dimensionResource(DsR.dimen.ds_compact_gap)
    val stateText = stringResource(
        if (expanded) R.string.product_section_expanded else R.string.product_section_collapsed
    )

    Panel(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = touchTarget)
                .clip(MaterialTheme.shapes.small)
                .semantics { stateDescription = stateText }
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = compactGap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = palette.muted
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(
                    start = compactGap,
                    end = compactGap,
                    bottom = compactGap
                ),
                verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_item_gap))
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun InfoFieldBlock(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(dimensionResource(DsR.dimen.ds_xs))) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted
        )
    }
}
