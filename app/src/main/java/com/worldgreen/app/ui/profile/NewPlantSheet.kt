package com.worldgreen.app.ui.profile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.ui.components.DemoFlag
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.Motion
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** « Signaler une nouvelle plante » — parcours en 5 étapes, DÉMO (rien n'est envoyé). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewPlantSheet(onDismiss: () -> Unit, onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val created = rememberSaveable { System.currentTimeMillis() }
    val code = remember(created) {
        "WG-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date(created)) + "-" +
            String.format(Locale.ROOT, "%04d", (created / 7 % 10_000))
    }
    val titles = listOf(R.string.np_s1, R.string.np_s2, R.string.np_s3, R.string.np_s4, R.string.np_s5)
    val bodies = listOf(R.string.np_b1, R.string.np_b2, R.string.np_b3, R.string.np_b4, R.string.np_b5)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.new_plant_button), style = MaterialTheme.typography.titleLarge)
            DemoFlag(stringResource(R.string.demo), Modifier.padding(vertical = 8.dp))
            // Barre d'étapes
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(5) { i ->
                    val col by animateColorAsState(
                        if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                        tween(300), label = "step",
                    )
                    Box(Modifier.weight(1f).height(4.dp).background(col, RoundedCornerShape(2.dp)))
                }
            }
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(300, easing = Motion.EmphasizedDecelerate)) { it / 6 * dir } + fadeIn()) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 6 * dir } + fadeOut(tween(120)))
                },
                label = "np",
            ) { s ->
                Column(Modifier.fillMaxWidth()) {
                    Muted(stringResource(R.string.np_step_of, s + 1, 5), small = true)
                    Text(stringResource(titles[s]), fontSize = 17.sp, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                    Text(stringResource(bodies[s]), style = MaterialTheme.typography.bodyMedium)
                    if (s == 2) {
                        Text(code, fontFamily = FontFamily.Monospace, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                        Muted(
                            stringResource(R.string.np_filed_on, DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(created))),
                            Modifier.padding(top = 6.dp), small = true,
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { if (step == 0) onDismiss() else step-- }) {
                    Text(stringResource(if (step == 0) R.string.cancel else R.string.previous))
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { if (step < 4) step++ else onDone() }) {
                    if (step == 4) { Icon(WgIcons.Check, null); Spacer(Modifier.width(8.dp)) }
                    Text(stringResource(if (step < 4) R.string.next else R.string.np_finish))
                }
            }
        }
    }
}
