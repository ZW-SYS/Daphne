package moe.shizuku.manager.daphne

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.shizuku.manager.R
import moe.shizuku.manager.ui.component.SegmentedCard
import moe.shizuku.manager.ui.screen.ModulesScreen

/**
 * 模块: Shizuku-Next's ADB modules, and rootless Xposed (FPA, see daphne/fpa).
 */
@Composable
fun ModulesTab(bottomPadding: Dp, active: Boolean, onFullscreenChange: (Boolean) -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            val labels = listOf(R.string.daphne_modules_adb, R.string.daphne_modules_xposed, R.string.daphne_modules_magisk)
            labels.forEachIndexed { i, l ->
                SegmentedButton(selected = page == i, onClick = { page = i },
                    shape = SegmentedButtonDefaults.itemShape(i, labels.size)) { Text(stringResource(l)) }
            }
        }
        AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "modulesPage") { p ->
            when (p) {
                0 -> ModulesScreen(bottomPadding = bottomPadding, active = active, onFullscreenChange = onFullscreenChange)
                1 -> moe.shizuku.manager.daphne.fpa.XposedHome(bottomPadding = bottomPadding, active = active)
                else -> moe.shizuku.manager.daphne.root.LiveMagiskPage(bottomPadding)
            }
        }
    }
}
