package com.example.ui.components

import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.BrowserTab
import com.example.viewmodel.BrowserViewModel

/**
 * Hosts the real Android System WebView for the active tab, preserving live state
 * across tab switches by attaching/detaching pooled WebView instances into a FrameLayout.
 */
@Composable
fun WebViewContainer(
    tab: BrowserTab,
    viewModel: BrowserViewModel,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { context ->
            FrameLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { container ->
            val targetWv: WebView? = viewModel.getOrCreateWebView(container.context, tab)
            if (targetWv != null) {
                val currentChild = if (container.childCount > 0) container.getChildAt(0) else null
                if (currentChild !== targetWv) {
                    container.removeAllViews()
                    (targetWv.parent as? ViewGroup)?.removeView(targetWv)
                    container.addView(
                        targetWv,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }
            }
        },
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                viewModel.updateWebViewOffsetInRoot(pos.x, pos.y)
            }
    )
}
