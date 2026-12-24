package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import android.content.Intent
import com.example.ui.MainViewModel
import com.example.ui.screens.ClipBoostSheet
import com.example.ui.screens.ClipPlayerScreen
import com.example.ui.screens.ClipsScreen
import com.example.ui.screens.CreateScreen
import com.example.ui.screens.FirstRunScreen
import com.example.ui.screens.SelfTestScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.YouTubeSignInScreen
import com.example.ui.theme.ClipMintTheme

private object Routes {
    const val CREATE = "create"
    const val CLIPS = "clips"
    const val SETTINGS = "settings"
    const val SELF_TEST = "self_test"
    const val YOUTUBE_SIGN_IN = "youtube_sign_in"
    const val PLAYER = "player"
}

private data class BottomNavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val bottomTabs = listOf(
    BottomNavTab(
        route = Routes.CREATE,
        labelRes = R.string.nav_create,
        selectedIcon = Icons.Filled.AddCircle,
        unselectedIcon = Icons.Outlined.AddCircleOutline,
        testTag = "nav_create"
    ),
    BottomNavTab(
        route = Routes.CLIPS,
        labelRes = R.string.nav_clips,
        selectedIcon = Icons.Filled.VideoLibrary,
        unselectedIcon = Icons.Outlined.VideoLibrary,
        testTag = "nav_clips"
    ),
    BottomNavTab(
        route = Routes.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings"
    )
)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            viewModel.onSharedTextReceived(sharedText)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val selfTestReport by viewModel.selfTestReport.collectAsStateWithLifecycle()
            val selfTestRunning by viewModel.selfTestRunning.collectAsStateWithLifecycle()
            val keyTestResults by viewModel.keyTestResults.collectAsStateWithLifecycle()
            val ytDlpUpdating by viewModel.ytDlpUpdating.collectAsStateWithLifecycle()
            val ytDlpUpdateStatus by viewModel.ytDlpUpdateStatus.collectAsStateWithLifecycle()
            val whisperTestResult by viewModel.whisperTestResult.collectAsStateWithLifecycle()
            val sharedUrl by viewModel.sharedUrl.collectAsStateWithLifecycle()
            val channelVideos by viewModel.channelVideos.collectAsStateWithLifecycle()
            val channelLoading by viewModel.channelLoading.collectAsStateWithLifecycle()
            val channelError by viewModel.channelError.collectAsStateWithLifecycle()
            val cookiesImported by viewModel.cookiesImported.collectAsStateWithLifecycle()
            val pipelineState by viewModel.pipelineState.collectAsStateWithLifecycle()
            val parsedPrompt by viewModel.parsedPrompt.collectAsStateWithLifecycle()
            val rankingInProgress by viewModel.rankingInProgress.collectAsStateWithLifecycle()
            val rankingStatus by viewModel.rankingStatus.collectAsStateWithLifecycle()
            val sampleDownloading by viewModel.sampleDownloading.collectAsStateWithLifecycle()
            val renderingClipId by viewModel.renderingClipId.collectAsStateWithLifecycle()
            val renderMessage by viewModel.renderMessage.collectAsStateWithLifecycle()
            val batchZipInProgress by viewModel.batchZipInProgress.collectAsStateWithLifecycle()
            val batchZipMessage by viewModel.batchZipMessage.collectAsStateWithLifecycle()
            val lastBatchZipFile by viewModel.lastBatchZipFile.collectAsStateWithLifecycle()
            val lastBatchZipResult by viewModel.lastBatchZipResult.collectAsStateWithLifecycle()
            val activePlayerClipId by viewModel.activePlayerClipId.collectAsStateWithLifecycle()
            val activeClipEdits by viewModel.activeClipEdits.collectAsStateWithLifecycle()
            val activeClipWords by viewModel.activeClipWords.collectAsStateWithLifecycle()
            val bRollFetching by viewModel.bRollFetching.collectAsStateWithLifecycle()
            val bRollStatus by viewModel.bRollStatus.collectAsStateWithLifecycle()
            val activeBoostClip by viewModel.activeBoostClip.collectAsStateWithLifecycle()
            val activeBoostData by viewModel.activeBoostData.collectAsStateWithLifecycle()
            val boostGenerating by viewModel.boostGenerating.collectAsStateWithLifecycle()
            val boostStatus by viewModel.boostStatus.collectAsStateWithLifecycle()
            val runs by viewModel.runs.collectAsStateWithLifecycle()
            val clips by viewModel.clips.collectAsStateWithLifecycle()
            val channelProfiles by viewModel.channelProfiles.collectAsStateWithLifecycle()
            val unfinishedRun = runs.firstOrNull { it.status != "done" }

            LaunchedEffect(Unit) {
                viewModel.triggerFirstLaunchSelfTestIfNeeded()
            }

            ClipMintTheme(themeMode = settings.themeMode) {
                if (!settings.firstRunComplete) {
                    FirstRunScreen(
                        onComplete = { provider, primaryKey, groqKey ->
                            viewModel.completeFirstRun(provider, primaryKey, groqKey)
                        },
                        onSkip = { viewModel.skipFirstRun() }
                    )
                } else {
                    val navController = rememberNavController()
                    val backStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = backStackEntry?.destination?.route
                    val showBottomBar = currentRoute in bottomTabs.map { it.route }

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useRail = showBottomBar && maxWidth >= 600.dp

                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = when {
                                currentRoute == Routes.PLAYER -> WindowInsets(0, 0, 0, 0)
                                useRail -> WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End
                                )
                                showBottomBar -> WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                                )
                                else -> WindowInsets.safeDrawing
                            },
                            bottomBar = {
                                if (showBottomBar && !useRail) {
                                    Column {
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                        NavigationBar(
                                            containerColor = MaterialTheme.colorScheme.background,
                                            contentColor = MaterialTheme.colorScheme.onBackground,
                                            tonalElevation = 0.dp,
                                            windowInsets = WindowInsets.safeDrawing.only(
                                                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                                            )
                                        ) {
                                            bottomTabs.forEach { tab ->
                                                val selected = currentRoute == tab.route
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = {
                                                        navController.navigate(tab.route) {
                                                            popUpTo(navController.graph.findStartDestination().id) {
                                                                saveState = true
                                                            }
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                            contentDescription = stringResource(tab.labelRes)
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = stringResource(tab.labelRes),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        selectedIconColor = MaterialTheme.colorScheme.onBackground,
                                                        selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                                        indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                    ),
                                                    modifier = Modifier.testTag(tab.testTag)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .let {
                                        if (currentRoute == Routes.PLAYER) it
                                        else it
                                            .padding(innerPadding)
                                            .consumeWindowInsets(innerPadding)
                                            .imePadding()
                                    }
                            ) {
                                if (useRail) {
                                    NavigationRail(
                                        containerColor = MaterialTheme.colorScheme.background,
                                        contentColor = MaterialTheme.colorScheme.onBackground,
                                        windowInsets = WindowInsets.safeDrawing.only(
                                            WindowInsetsSides.Vertical + WindowInsetsSides.Start
                                        ),
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        bottomTabs.forEach { tab ->
                                            val selected = currentRoute == tab.route
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = {
                                                    navController.navigate(tab.route) {
                                                        popUpTo(navController.graph.findStartDestination().id) {
                                                            saveState = true
                                                        }
                                                        launchSingleTop = true
                                                        restoreState = true
                                                    }
                                                },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = stringResource(tab.labelRes)
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = stringResource(tab.labelRes),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                },
                                                colors = NavigationRailItemDefaults.colors(
                                                    selectedIconColor = MaterialTheme.colorScheme.onBackground,
                                                    selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                                    indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                ),
                                                modifier = Modifier.testTag(tab.testTag)
                                            )
                                        }
                                    }
                                    VerticalDivider(
                                        thickness = 1.dp,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    NavHost(
                                        navController = navController,
                                        startDestination = Routes.CREATE
                                    ) {
                                composable(Routes.CREATE) {
                                    CreateScreen(
                                        settings = settings,
                                        selfTestReport = selfTestReport,
                                        pipeline = pipelineState,
                                        unfinishedRun = unfinishedRun,
                                        sharedUrl = sharedUrl,
                                        channelVideos = channelVideos,
                                        channelLoading = channelLoading,
                                        channelError = channelError,
                                        cookiesImported = cookiesImported,
                                        onConsumeSharedUrl = viewModel::consumeSharedUrl,
                                        onFetchChannelVideos = viewModel::fetchChannelVideos,
                                        onClearChannelVideos = viewModel::clearChannelVideos,
                                        onImportCookies = viewModel::importCookies,
                                        onIsMeteredNetwork = viewModel::isMeteredNetwork,
                                        onStartRun = { src, isLocal, quality, lang, srtUri ->
                                            viewModel.startPhase2Run(src, isLocal, quality, lang, customSrtUri = srtUri)
                                        },
                                        onResumeRun = viewModel::resumeUnfinishedRun,
                                        onStopRun = viewModel::stopActiveRun,
                                        onClearPipelineCard = viewModel::clearPipelineCard,
                                        onSaveApiKey = viewModel::saveApiKey,
                                        onOpenYouTubeSignIn = { navController.navigate(Routes.YOUTUBE_SIGN_IN) },
                                        onOpenSelfTest = { navController.navigate(Routes.SELF_TEST) },
                                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                                        parsedPromptReply = parsedPrompt.reply,
                                        rankingInProgress = rankingInProgress,
                                        rankingStatus = rankingStatus,
                                        isRendering = renderingClipId != null,
                                        renderMessage = renderMessage,
                                        onParsePrompt = { text -> viewModel.parsePrompt(text) },
                                        onSavePrompt = viewModel::savePrompt,
                                        onRankTranscript = { prompt, kind ->
                                            viewModel.rankCurrentTranscript(prompt, kind) {
                                                // User can switch to Your Clips tab
                                            }
                                        },
                                        onOpenClipsTab = {
                                            navController.navigate(Routes.CLIPS) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        onGenerateShorts = { src, isLocal, quality, lang, prompt, kind, ratio, count, defaultLook, srtUri ->
                                            viewModel.generateShortsEndToEnd(
                                                sourceInput = src,
                                                isLocalUri = isLocal,
                                                quality = quality,
                                                language = lang,
                                                promptText = prompt,
                                                explicitKind = kind,
                                                aspectRatio = ratio,
                                                defaultClipCount = count,
                                                defaultEditOptions = defaultLook,
                                                customSrtUri = srtUri
                                            ) {
                                                // Stay on Create tab so live auto-render progress & summary remain visible here.
                                            }
                                        },
                                        onBurnCaptionsOnly = { src, isLocal, quality, lang, ratio, defaultLook, srtUri ->
                                            viewModel.burnCaptionsOnlyEndToEnd(
                                                sourceInput = src,
                                                isLocalUri = isLocal,
                                                quality = quality,
                                                language = lang,
                                                aspectRatio = ratio,
                                                defaultEditOptions = defaultLook,
                                                customSrtUri = srtUri
                                            )
                                        }
                                    )
                                }
                                composable(Routes.CLIPS) {
                                    ClipsScreen(
                                        clips = clips,
                                        runCount = runs.size,
                                        renderingClipId = renderingClipId,
                                        renderMessage = renderMessage,
                                        onRenderClip = { clip -> viewModel.renderClip(clip) },
                                        onPlayClip = { clip ->
                                            viewModel.selectClipForPlayer(clip.id)
                                            navController.navigate(Routes.PLAYER)
                                        },
                                        onBoostClip = { clip ->
                                            viewModel.openBoostForClip(clip)
                                        },
                                        onSaveToGallery = viewModel::saveClipToGallery,
                                        onDeleteClip = viewModel::deleteClip,
                                        onRenderAllPending = viewModel::renderPendingClips,
                                        batchZipInProgress = batchZipInProgress,
                                        batchZipMessage = batchZipMessage,
                                        lastBatchZipFile = lastBatchZipFile,
                                        lastBatchZipResult = lastBatchZipResult,
                                        onDownloadAllZip = { renderedClips ->
                                            viewModel.downloadAllClipsAsZip(renderedClips) { msg ->
                                                android.widget.Toast.makeText(
                                                    this@MainActivity,
                                                    msg,
                                                    android.widget.Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        },
                                        onSaveZipToUri = { zipFile, uri ->
                                            viewModel.saveZipToUri(zipFile, uri) { msg ->
                                                android.widget.Toast.makeText(
                                                    this@MainActivity,
                                                    msg,
                                                    android.widget.Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        },
                                        runs = runs,
                                        onDeleteRun = viewModel::deleteRun
                                    )
                                }
                                composable(Routes.PLAYER) {
                                    val clip = clips.firstOrNull { it.id == activePlayerClipId }
                                    if (clip != null) {
                                        ClipPlayerScreen(
                                            clip = clip,
                                            editOptions = activeClipEdits,
                                            clipWords = activeClipWords,
                                            isRendering = renderingClipId == clip.id,
                                            renderMessage = renderMessage,
                                            isFetchingBRoll = bRollFetching,
                                            bRollStatus = bRollStatus,
                                            hasStockKeys = settings.pexelsKey.isNotBlank() || settings.pixabayKey.isNotBlank(),
                                            onEditOptionsChange = { updated ->
                                                viewModel.updateActiveClipEdits(clip, updated)
                                            },
                                            onApplyFrameToRun = viewModel::applyFrameToRun,
                                            onFetchBRoll = { query ->
                                                viewModel.fetchBRollForActiveClip(clip, query)
                                            },
                                            onReRender = { c, opts ->
                                                viewModel.renderClip(
                                                    clip = c,
                                                    captionPreset = opts.captionPreset,
                                                    aspectRatio = opts.aspectRatio,
                                                    editOptionsOverride = opts
                                                )
                                            },
                                            onBoostClip = { c ->
                                                viewModel.openBoostForClip(c)
                                            },
                                            onSaveToGallery = viewModel::saveClipToGallery,
                                            onDelete = viewModel::deleteClip,
                                            onBack = { navController.popBackStack() }
                                        )
                                    } else {
                                        LaunchedEffect(Unit) {
                                            navController.popBackStack()
                                        }
                                        Box(
                                            modifier = Modifier.fillMaxSize().padding(24.dp),
                                            contentAlignment = androidx.compose.ui.Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    text = "Clip unavailable",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                androidx.compose.material3.TextButton(
                                                    onClick = { navController.popBackStack() }
                                                ) {
                                                    Text("Go back")
                                                }
                                            }
                                        }
                                    }
                                }
                                composable(Routes.SETTINGS) {
                                    SettingsScreen(
                                        settings = settings,
                                        selfTestReport = selfTestReport,
                                        keyTestResults = keyTestResults,
                                        ytDlpUpdating = ytDlpUpdating,
                                        ytDlpUpdateStatus = ytDlpUpdateStatus,
                                        onSetPrimaryProvider = viewModel::setPrimaryProvider,
                                        onSaveApiKey = viewModel::saveApiKey,
                                        onSaveSpareGeminiKeys = viewModel::saveSpareGeminiKeys,
                                        onSaveSpareGroqKeys = viewModel::saveSpareGroqKeys,
                                        onSavePexelsKey = viewModel::savePexelsKey,
                                        onSavePixabayKey = viewModel::savePixabayKey,
                                        onSaveModelId = viewModel::saveModelId,
                                        onSetTranscriptionEngine = viewModel::setTranscriptionEngine,
                                        onSetChunkConfig = viewModel::setChunkConfig,
                                        onSetVideoEncoder = viewModel::setVideoEncoder,
                                        onSetThemeMode = viewModel::setThemeMode,
                                        onSetLanguage = viewModel::setLanguage,
                                        onSetDailyApiCap = viewModel::setDailyApiCap,
                                        onTestKey = viewModel::testProviderKey,
                                        onOpenSelfTest = { navController.navigate(Routes.SELF_TEST) },
                                        onUpdateYtDlp = viewModel::updateYtDlpEngine,
                                        onClearSpace = viewModel::clearTemporarySpace,
                                        channelProfiles = channelProfiles,
                                        onAddProfile = viewModel::addChannelProfile,
                                        onSelectProfile = viewModel::selectChannelProfile,
                                        onDeleteProfile = viewModel::deleteChannelProfile
                                    )
                                }
                                composable(Routes.SELF_TEST) {
                                    SelfTestScreen(
                                        report = selfTestReport,
                                        isRunning = selfTestRunning,
                                        ytDlpUpdating = ytDlpUpdating,
                                        ytDlpUpdateStatus = ytDlpUpdateStatus,
                                        transcriptionEngine = settings.transcriptionEngine,
                                        hasGroqKey = settings.effectiveGroqKey().isNotBlank(),
                                        whisperTestResult = whisperTestResult,
                                        sampleDownloading = sampleDownloading,
                                        onDownloadTestVideo = viewModel::downloadTestVideo,
                                        onRunSelfTest = viewModel::runSelfTest,
                                        onUpdateYtDlp = viewModel::updateYtDlpEngine,
                                        onTestWhisper = viewModel::testGroqWhisper,
                                        onBack = { navController.popBackStack() }
                                    )
                                }
                                composable(Routes.YOUTUBE_SIGN_IN) {
                                    YouTubeSignInScreen(
                                        onSaveCookies = viewModel::saveYouTubeCookiesFromWebView,
                                        onBack = { navController.popBackStack() }
                                    )
                                }
                            }
                                }
                            }
                        }

                        activeBoostClip?.let { boostClip ->
                            ClipBoostSheet(
                                clip = boostClip,
                                boost = activeBoostData,
                                isGenerating = boostGenerating,
                                statusMessage = boostStatus,
                                onGenerate = { viewModel.generateBoostForClip(boostClip) },
                                onUpdateBoost = { updated ->
                                    viewModel.updateActiveBoostData(boostClip, updated)
                                },
                                onDismiss = { viewModel.closeBoostSheet() }
                            )
                        }
                    }
                }
            }
        }
    }
}
