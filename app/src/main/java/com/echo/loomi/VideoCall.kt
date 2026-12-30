package com.echo.loomi

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.track.VideoTrack
import livekit.org.webrtc.RendererCommon

/** Video button in the chat. */
fun startVideoCall(context: Context, receiverUid: String, receiverName: String, receiverImage: String) =
    startCall(context, receiverUid, receiverName, receiverImage, video = true)

/** The other person fills the box, you are the small picture. */
@Composable
fun VideoCallView() {
    val remote = CallController.remoteVideo.value
    val local = CallController.localVideo.value

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(380.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
    ) {
        if (remote != null) {
            VideoTile(remote, mirror = false, modifier = Modifier.fillMaxSize())
        } else {
            Text("Waiting for video...", color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
        if (local != null) {
            VideoTile(
                local,
                mirror = CallController.frontCamera.value,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(width = 90.dp, height = 130.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
        }
    }
}

@Composable
private fun VideoTile(track: VideoTrack, mirror: Boolean, modifier: Modifier) {
    key(track) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                TextureViewRenderer(context).also { view ->
                    CallController.initRenderer(view)
                    view.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    view.keepScreenOn = true
                    track.addRenderer(view)
                }
            },
            update = { it.setMirror(mirror) },
            onRelease = {
                // the track may already be closed when the call ends
                runCatching { track.removeRenderer(it) }
                runCatching { it.release() }
            }
        )
    }
}
