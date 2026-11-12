package com.example.mpfor200.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 跨 ComposeView 共享的导航状态。
 *
 * 为了拿到真实的液态玻璃折射，界面被拆成了两个 ComposeView：
 *   · contentView  屏幕内容（被原生玻璃采样）
 *   · overlayView  底部导航（画在原生玻璃之上，所以不会被"折射自己"）
 *
 * 两个 composition root 之间没有共同的 CompositionLocal，因此状态必须由一个
 * 普通对象持有。Activity 创建、两边共读共写。
 */
class AppNavState {

    /** 当前 Tab：0 首页 / 1 相机 / 2 我的 */
    var selectedTab by mutableIntStateOf(0)

    /** 首页悬浮面板打开时把底栏淡出 */
    var overlayOpen by mutableStateOf(false)

    /** 发布成功后自增，驱动首页刷新 */
    var refreshToken by mutableIntStateOf(0)

    /** 底部导航正在被拖动 */
    var navDragging by mutableStateOf(false)

    /**
     * 玻璃本体的挤压拉伸系数（1f = 原始）。
     *
     * 由导航手势实时写入，MainActivity 把它应用到原生 LiquidGlassView 的 scaleX/scaleY。
     * 用 View 的缩放属性而不是玻璃的折射参数：缩放不改变布局尺寸，
     * 因此不会触发库内部的实现重建（那正是运行时 setter 崩溃的原因）。
     */
    var glassScaleX by mutableFloatStateOf(1f)
    var glassScaleY by mutableFloatStateOf(1f)

    /** 由 Activity 注入：打开作品详情 */
    var onPostClick: (Int) -> Unit = {}

    fun select(tab: Int) {
        if (tab != selectedTab) selectedTab = tab
    }
}