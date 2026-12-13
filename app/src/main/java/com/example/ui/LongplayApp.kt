package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.CuratedCatalog
import com.example.player.YouTubeEmbedPlayer
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.NowPlayingScreen
import com.example.ui.components.QueueBottomSheet
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen

private enum class LongplayTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    SEARCH(R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search, "nav_search"),
    LIBRARY(R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_library"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

@Composable
fun LongplayApp(
    viewModel: LongplayViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var activeTab by rememberSaveable { mutableStateOf(LongplayTab.HOME) }
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.userNotice) {
        val message = state.userNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.dismissUserNotice()
    }

    // Persistent movable YouTube WebView: moves seamlessly between compact PiP and full Now Playing without reloading
    val movableYouTubePlayer = remember {
        movableContentOf { videoId: String, isPlaying: Boolean, volume: Float, slotModifier: Modifier ->
            YouTubeEmbedPlayer(
                videoId = videoId,
                isPlaying = isPlaying,
                volume = volume,
                controller = viewModel.youtubeController,
                modifier = slotModifier
            )
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useRail = maxWidth >= 680.dp

        val activeContent: @Composable (PaddingValues) -> Unit = { innerPadding ->
            val currentPlaylistId = openPlaylistId
            if (currentPlaylistId != null) {
                PlaylistDetailScreen(
                    playlistId = currentPlaylistId,
                    state = state,
                    onBack = { openPlaylistId = null },
                    onPlayTrackFromList = { list, idx, label, shuffle ->
                        viewModel.playFrom(list, idx, label, enableShuffle = shuffle)
                    },
                    onToggleLike = viewModel::toggleLikeTrack,
                    onPlayNext = viewModel::playNextInQueue,
                    onAddToQueue = viewModel::addToQueue,
                    bottomContentPadding = innerPadding
                )
            } else {
                when (activeTab) {
                    LongplayTab.HOME -> HomeScreen(
                        state = state,
                        onOpenPlaylist = { openPlaylistId = it },
                        onPlayPlaylist = { playlist ->
                            val list = CuratedCatalog.tracksForPlaylist(playlist)
                            viewModel.playFrom(list, 0, playlist.name)
                        },
                        onPlayTrackFromList = { list, idx, label ->
                            viewModel.playFrom(list, idx, label)
                        },
                        onRefreshTrending = { viewModel.loadTrending(forceRefresh = true) },
                        onToggleLike = viewModel::toggleLikeTrack,
                        onPlayNext = viewModel::playNextInQueue,
                        onAddToQueue = viewModel::addToQueue,
                        bottomContentPadding = innerPadding
                    )

                    LongplayTab.SEARCH -> SearchScreen(
                        state = state,
                        onQueryChange = viewModel::updateSearchQuery,
                        onClearSearch = viewModel::clearSearch,
                        onRetrySearch = viewModel::retrySearch,
                        onFilterChange = viewModel::setSearchFilter,
                        onPlayTrackFromList = { list, idx, label ->
                            viewModel.playFrom(list, idx, label)
                        },
                        onToggleLike = viewModel::toggleLikeTrack,
                        onPlayNext = viewModel::playNextInQueue,
                        onAddToQueue = viewModel::addToQueue,
                        bottomContentPadding = innerPadding
                    )

                    LongplayTab.LIBRARY -> LibraryScreen(
                        state = state,
                        onOpenPlaylist = { openPlaylistId = it },
                        onPlayPlaylist = { playlist ->
                            val list = CuratedCatalog.tracksForPlaylist(playlist)
                            viewModel.playFrom(list, 0, playlist.name)
                        },
                        onPlayLiked = {
                            viewModel.playFrom(state.likedTracks, 0, "Liked Songs")
                        },
                        bottomContentPadding = innerPadding
                    )

                    LongplayTab.SETTINGS -> SettingsScreen(
                        state = state,
                        onSaveYoutubeKey = viewModel::saveYoutubeApiKey,
                        onClearYoutubeCache = viewModel::clearYoutubeCache,
                        bottomContentPadding = innerPadding
                    )
                }
            }
        }

        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Icon(
                        imageVector = Icons.Rounded.Album,
                        contentDescription = stringResource(R.string.app_name),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    LongplayTab.entries.forEach { tab ->
                        val selected = openPlaylistId == null && activeTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                openPlaylistId = null
                                activeTab = tab
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes)
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag(tab.tag)
                        )
                    }
                }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                        ) {
                            if (state.isUsingYouTube && !state.isNowPlayingExpanded) {
                                CompactYouTubePiP(
                                    videoId = state.activeYouTubeVideoId!!,
                                    isPlaying = state.isPlaying,
                                    volume = state.effectiveVolume,
                                    movablePlayer = movableYouTubePlayer,
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .padding(end = 12.dp, bottom = 4.dp)
                                )
                            }
                            if (state.currentTrack != null) {
                                MiniPlayerBar(
                                    state = state,
                                    onExpand = { viewModel.setNowPlayingExpanded(true) },
                                    onTogglePlayPause = viewModel::togglePlayPause,
                                    onNext = viewModel::nextTrack
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        activeContent(padding)
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    ) {
                        if (state.isUsingYouTube && !state.isNowPlayingExpanded) {
                            CompactYouTubePiP(
                                videoId = state.activeYouTubeVideoId!!,
                                isPlaying = state.isPlaying,
                                volume = state.effectiveVolume,
                                movablePlayer = movableYouTubePlayer,
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .padding(end = 12.dp, bottom = 2.dp)
                            )
                        }
                        if (state.currentTrack != null) {
                            MiniPlayerBar(
                                state = state,
                                onExpand = { viewModel.setNowPlayingExpanded(true) },
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onNext = viewModel::nextTrack
                            )
                        }
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            windowInsets = WindowInsets.navigationBars,
                            tonalElevation = 0.dp
                        ) {
                            LongplayTab.entries.forEach { tab ->
                                val selected = if (tab == LongplayTab.LIBRARY) {
                                    openPlaylistId != null || activeTab == LongplayTab.LIBRARY
                                } else {
                                    openPlaylistId == null && activeTab == tab
                                }
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        openPlaylistId = null
                                        activeTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    activeContent(padding)
                }
            }
        }

        // Full-Screen Now Playing Overlay
        AnimatedVisibility(
            visible = state.isNowPlayingExpanded && state.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
        ) {
            NowPlayingScreen(
                state = state,
                onCollapse = { viewModel.setNowPlayingExpanded(false) },
                onTogglePlayPause = viewModel::togglePlayPause,
                onNext = viewModel::nextTrack,
                onPrevious = viewModel::previousTrack,
                onSeek = viewModel::seekTo,
                onToggleShuffle = viewModel::toggleShuffle,
                onCycleRepeat = viewModel::cycleRepeatMode,
                onToggleLike = viewModel::toggleLikeTrack,
                onVolumeChange = viewModel::setVolume,
                onToggleMute = viewModel::toggleMute,
                onOpenQueue = { viewModel.setQueueSheetOpen(true) },
                onRetry = viewModel::retryCurrentTrack,
                youtubeSlotContent = { slotModifier ->
                    val videoId = state.activeYouTubeVideoId
                    if (videoId != null) {
                        movableYouTubePlayer(
                            videoId,
                            state.isPlaying,
                            state.effectiveVolume,
                            slotModifier
                        )
                    }
                }
            )
        }

        // Up Next Queue Sheet
        if (state.isQueueSheetOpen) {
            QueueBottomSheet(
                state = state,
                onDismiss = { viewModel.setQueueSheetOpen(false) },
                onJumpToIndex = { idx ->
                    viewModel.jumpToQueueIndex(idx)
                    viewModel.setQueueSheetOpen(false)
                },
                onRemoveFromQueue = viewModel::removeFromQueue
            )
        }
    }
}

@Composable
private fun CompactYouTubePiP(
    videoId: String,
    isPlaying: Boolean,
    volume: Float,
    movablePlayer: @Composable (String, Boolean, Float, Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    movablePlayer(
        videoId,
        isPlaying,
        volume,
        modifier
            .width(160.dp)
            .height(90.dp)
            .shadow(10.dp, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
    )
}
