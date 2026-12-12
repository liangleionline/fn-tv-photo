package com.tvphoto.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import com.tvphoto.R
import com.tvphoto.data.SessionState
import com.tvphoto.data.displayHost
import com.tvphoto.domain.PhotoStats
import com.tvphoto.ui.HomeSection
import com.tvphoto.ui.MainViewModel
import com.tvphoto.ui.PositionKeys
import com.tvphoto.ui.UpdateState
import com.tvphoto.ui.components.FocusableSurface

@Composable
fun HomeScreen(viewModel: MainViewModel) {
    val section by viewModel.section.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val update by viewModel.update.collectAsStateWithLifecycle()
    val server = (sessionState as? SessionState.SignedIn)?.session?.baseUrl.orEmpty()

    // The one thing the rail has to say about a screen the user is not looking at: there is
    // a newer build to install, and it is behind 设置. Asked for at start-up by the view
    // model, so the dot is there for somebody who never opens that page.
    val settingsBadge = update is UpdateState.Available

    // 返回键：从任何一个内容页回到最上一级菜单的第一个选项，而不是一步退到"再按一次退出"。
    //
    // 这一层之上还有两处更里层的返回（设置页从右侧内容退回左侧分类、全屏浏览退出放大），
    // 它们各自装在自己那一层，所以按一次退一级；退到"我的照片"之后，再按才是 AppRoot 的
    // 那一套（先提示、再退出）。
    var focusFirstRail by remember { mutableIntStateOf(0) }
    BackHandler(enabled = section != HomeSection.Timeline) {
        viewModel.selectSection(HomeSection.Timeline)
        focusFirstRail++
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        NavRail(
            current = section,
            onSelect = viewModel::selectSection,
            server = server,
            stats = stats,
            onSignOut = viewModel::signOut,
            badgeOnSettings = settingsBadge,
            // Claim focus only when this section's list has no remembered position.
            // Otherwise returning from a photo grid would yank focus back to the
            // rail instead of landing where the user left off.
            shouldClaimFocus = viewModel.savedIndex(PositionKeys.forSection(section)) < 0,
            focusFirstSignal = focusFirstRail,
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            when (section) {
                HomeSection.Timeline -> TimelineSection(viewModel)
                HomeSection.Albums -> AlbumsSection(viewModel)
                HomeSection.Shared -> SharedAlbumsSection(viewModel)
                HomeSection.People -> PeopleSection(viewModel)
                HomeSection.Folders -> FoldersSection(viewModel)
                HomeSection.Settings -> SettingsSection(viewModel)
            }
        }
    }
}

@Composable
private fun NavRail(
    current: HomeSection,
    onSelect: (HomeSection) -> Unit,
    server: String,
    stats: PhotoStats?,
    onSignOut: () -> Unit,
    badgeOnSettings: Boolean,
    shouldClaimFocus: Boolean,
    /** 每加一，就把光标放到菜单的第一个选项上（返回键退到这里时用）。 */
    focusFirstSignal: Int,
) {
    val selectedFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(current, shouldClaimFocus) {
        if (shouldClaimFocus) runCatching { selectedFocus.requestFocus() }
    }

    LaunchedEffect(focusFirstSignal) {
        if (focusFirstSignal > 0) runCatching { firstFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .width(250.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )

        Spacer(Modifier.height(16.dp))

        val items = listOf(
            HomeSection.Timeline to stringResource(R.string.nav_timeline),
            HomeSection.Albums to stringResource(R.string.nav_albums),
            HomeSection.Shared to stringResource(R.string.nav_shared),
            HomeSection.People to stringResource(R.string.nav_people),
            HomeSection.Folders to stringResource(R.string.nav_folders),
            HomeSection.Settings to stringResource(R.string.nav_settings),
        )

        // 菜单自己滚，底下的账号信息不跟着走。
        //
        // 小屏电视上六项加上页脚是放不下的：以前那是一个固定高度的 Column，最后两项被
        // 裁在屏幕外面 —— "设置只有一半"。让菜单占住中间那块可伸缩的高度、并能滚动，
        // 再让拿到焦点的那一项把自己带进视野，就是"按到下边它自己往上滚一下"。
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            itemsIndexed(items) { index, (target, label) ->
                val bring = remember { BringIntoViewRequester() }
                NavItem(
                    label = label,
                    selected = target == current,
                    badge = target == HomeSection.Settings && badgeOnSettings,
                    onClick = { onSelect(target) },
                    modifier = Modifier
                        .then(
                            if (target == current) Modifier.focusRequester(selectedFocus) else Modifier,
                        )
                        .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                        .bringIntoViewRequester(bring)
                        .onFocusChanged {
                            if (it.isFocused) scope.launch { bring.bringIntoView() }
                        },
                )
            }
        }

        if (stats != null) {
            Text(
                text = stringResource(R.string.stat_summary, stats.photoCount, stats.videoCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        if (server.isNotBlank()) {
            Text(
                text = displayHost(server),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        Spacer(Modifier.height(8.dp))

        FocusableSurface(
            onClick = onSignOut,
            shape = RoundedCornerShape(10.dp),
            containerColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.logout),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun NavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: Boolean = false,
) {
    FocusableSurface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        containerColor = if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(20.dp)
                    .background(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Transparent
                        },
                        shape = RoundedCornerShape(2.dp),
                    ),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                // The label takes the room and the dot is pushed to the far end of the
                // button, so the two sit at the row's two edges rather than the dot
                // crowding the word it belongs to.
                modifier = Modifier.weight(1f),
            )
            if (badge) UpdateDot()
        }
    }
}

/**
 * The red dot on the 设置 entry: a newer build exists.
 *
 * A dot rather than the version number, and on the rail rather than only on the row that
 * does the checking, for the same reason the update row exists at all: on a television
 * there is no notification and no badge on a launcher icon, so a release nobody is told
 * about is a release nobody installs. It carries no text on purpose — it is read from
 * across a room, where one dot is legible and "1.4.12" is not.
 *
 * Six density-independent pixels, and it started at ten: at this size the dot still reads
 * from the sofa, and a mark that is not a target does not deserve a target's footprint
 * inside a button whose whole surface is the target. Its position is the row's, not this
 * composable's — see [NavItem], which gives the label the room and this the far edge.
 */
@Composable
private fun UpdateDot() {
    Box(
        modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(UpdateDotColor),
    )
}

/** Red rather than the theme's error colour: an available update is good news, not a fault. */
private val UpdateDotColor = Color(0xFFE5484D)
