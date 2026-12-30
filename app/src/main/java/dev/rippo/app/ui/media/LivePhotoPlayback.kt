package dev.rippo.app.ui.media

import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.media.WeiboMediaHeaders

/** 仅有可播放 liveVideoUrl 时显示实况角标（避免 type 标记但无视频地址时空壳实况）。 */
fun hasLivePhotoBadge(media: RippoMedia): Boolean =
    !media.liveVideoUrl.isNullOrBlank()

/** 默认是否自动播放：受 autoPlayLivePhoto 偏好控制且必须存在非空 liveVideoUrl。 */
fun defaultLivePhotoPlaying(media: RippoMedia, autoPlayLivePhoto: Boolean): Boolean =
    autoPlayLivePhoto && hasLivePhotoBadge(media)

/**
 * 计算某页当前是否应播放实况：
 * - 非当前 Pager 页一律不播（切页立即停掉相邻已组合页，避免双路声音/并发解码）；
 * - 播放出错后保持静态图兜底（failed=true 时不继续自动重播，显式点重试会清 failed）；
 * - 用户显式开关覆盖 autoPlayLivePhoto 默认值。
 */
internal fun isLivePhotoPlayingForPage(
    media: RippoMedia,
    isCurrentPage: Boolean,
    overridePlaying: Boolean?,
    failed: Boolean,
    autoPlayLivePhoto: Boolean,
): Boolean {
    if (!isCurrentPage || !hasLivePhotoBadge(media)) return false
    if (failed) return false
    return overridePlaying ?: defaultLivePhotoPlaying(media, autoPlayLivePhoto)
}

/** 底部实况按钮文案：失败时给出可重试提示，静态图始终保留在底层。 */
internal fun livePhotoBadgeLabel(isPlaying: Boolean, failed: Boolean): String = when {
    failed -> "实况重试"
    isPlaying -> "实况播放中"
    else -> "实况"
}

/** 纯状态转换：失败回调把 playing 置 false 并记 failed，静态图继续展示。 */
internal data class LivePhotoItemPlaybackState(
    val overridePlaying: Boolean? = null,
    val failed: Boolean = false,
)

internal fun reduceLivePhotoItemState(
    current: LivePhotoItemPlaybackState,
    action: LivePhotoPlaybackAction,
): LivePhotoItemPlaybackState = when (action) {
    is LivePhotoPlaybackAction.Toggle -> {
        val nextPlaying = action.currentlyPlaying.not()
        LivePhotoItemPlaybackState(overridePlaying = nextPlaying, failed = false)
    }
    LivePhotoPlaybackAction.PlaybackFailed ->
        LivePhotoItemPlaybackState(overridePlaying = false, failed = true)
}

internal sealed interface LivePhotoPlaybackAction {
    data class Toggle(val currentlyPlaying: Boolean) : LivePhotoPlaybackAction
    data object PlaybackFailed : LivePhotoPlaybackAction
}

/**
 * 实况图动态视频层：复用 Media3 ExoPlayer + ProgressiveMediaSource，
 * 请求头沿用 [mediaRequestPropertiesFor]（微博 CDN 带 Referer: https://weibo.com/ 与 UA，绝不含会话 Cookie），
 * CDN http 链先经 [WeiboMediaHeaders.upgradeToHttps] 升级。
 *
 * 仅在播放态被组合；切页、停止、关闭看图器离开组合时 DisposableEffect 立即释放播放器；
 * 页面不可见（ON_PAUSE / ON_STOP）时暂停，恢复可见（ON_START / ON_RESUME）后自动续播；
 * 底层静态 AsyncImage 不被移除，视频失败时移除本层即回退静态图。
 */
@Composable
internal fun LivePhotoVideoLayer(
    streamUrl: String,
    modifier: Modifier = Modifier,
    onPlaybackFailed: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnPlaybackFailed by rememberUpdatedState(onPlaybackFailed)
    val upgradedUrl = remember(streamUrl) { WeiboMediaHeaders.upgradeToHttps(streamUrl) }

    val exoPlayer = remember(context) {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            .build()
    }
    var lifecycleActive by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    LaunchedEffect(exoPlayer, upgradedUrl) {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(mediaRequestPropertiesFor(upgradedUrl))
            .setAllowCrossProtocolRedirects(true)
        val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(upgradedUrl))
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
        exoPlayer.seekTo(0L)
        exoPlayer.prepare()
    }

    LaunchedEffect(exoPlayer, lifecycleActive) {
        exoPlayer.playWhenReady = lifecycleActive
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            lifecycleActive = when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> false
                else -> lifecycleActive
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                exoPlayer.playWhenReady = false
                latestOnPlaybackFailed()
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.release()
        }
    }

    AndroidView(
        modifier = modifier.testTag("image_viewer_live_video"),
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(Color.TRANSPARENT)
                player = exoPlayer
            }
        },
        update = { view ->
            if (view.player !== exoPlayer) view.player = exoPlayer
        },
        onRelease = { view ->
            view.player = null
        },
    )
}
