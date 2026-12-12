package com.tvphoto

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import com.tvphoto.ui.AppRoot
import com.tvphoto.ui.MainViewModel
import com.tvphoto.ui.theme.TvPhotoTheme

class MainActivity : ComponentActivity() {

    private val container get() = (application as TvPhotoApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // A photo viewer on a TV should never dim or sleep mid-slideshow.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // 窗口底色固定纯黑，不再跟着主题走。
        //
        // 这块颜色只在 Compose 画出第一帧之前、以及全屏浏览的边缘露出来。跟主题走的时候，
        // 浅色主题下它是 #F5F7FA —— 铺在黑照片旁边就是一圈发灰的边，电视上看着像"背景不是
        // 黑的、是照片的颜色透出来的"。黑是这一屏唯一说得通的底色：照片是主体，其余都是它
        // 的边。
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))

        setContent {
            // The activity's view model, which is the same instance AppRoot composes
            // with: the theme is a property of the whole tree, so it has to be read
            // above everything the settings screen can change it from.
            val viewModel: MainViewModel = viewModel()
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

            TvPhotoTheme(mode = themeMode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                    ) {
                        AppRoot(viewModel)
                    }
                }
            }
        }
    }
}
