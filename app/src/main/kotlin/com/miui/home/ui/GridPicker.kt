package com.miui.home.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousCapsule
import com.miui.home.R
import com.miui.home.model.Grid
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun GridPicker(
    geometry: Geometry,
    original: Grid,
    selection: Grid,
    select: (Grid) -> Unit,
    finish: (Grid?) -> Unit,
) {
    BackHandler { finish(null) }
    val options = remember(geometry, original) { geometry.gridChoices(original) }
    val ink = LocalHomeInk.current
    Box(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 27.dp, vertical = 25.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Glass(Modifier.size(78.dp, 34.dp).pressScale { finish(null) },
                radius = 17.dp, shape = ContinuousCapsule, opacity = .16f, blur = 24.dp) {
                Text(stringResource(R.string.cancel), Modifier.align(Alignment.Center), fontSize = 15.sp, color = ink)
            }
            Box(Modifier.size(78.dp, 34.dp).pressScale { finish(selection) }
                .background(Color(0xFF087DFF), ContinuousCapsule), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.apply), color = Color.White, fontSize = 15.sp)
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp)
            .horizontalScroll(rememberScrollState()).selectableGroup()) {
            for (grid in options) {
                val checked = selection == grid
                val description = stringResource(R.string.grid_dimensions, grid.columns, grid.rows)
                val modifier = Modifier.size(88.dp, 53.5.dp).semantics { contentDescription = description }
                    .selectable(checked, role = Role.RadioButton, interactionSource = null, indication = null,
                        onClick = { select(grid) })
                    .border(2.5.dp, if (checked) ink else Color.Transparent, ContinuousCapsule)
                    .padding(6.5.dp)
                Glass(modifier, 20.dp, ContinuousCapsule, opacity = .2f, blur = 26.dp) {
                    Text(grid.toString().replace('x', '×'), Modifier.align(Alignment.Center).clearAndSetSemantics {}, color = ink, fontSize = 15.sp)
                }
            }
        }
    }
}
