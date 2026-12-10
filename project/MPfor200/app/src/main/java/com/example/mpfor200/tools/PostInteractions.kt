package com.example.mpfor200.tools

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 互动状态广播。
 *
 * 解决的问题：同一条作品会同时出现在列表卡片、详情页、看图页、我的收藏等多个位置。
 * 在详情页点了赞/发了评论，服务端已经写好库，但列表卡片显示的还是进入详情之前的旧数字，
 * 用户会以为「没保存」。以前只能靠退出重进列表才能刷新。
 *
 * 这里用一个进程内的 SharedFlow 把变更广播出去：
 *   · 谁改了数据，谁 publish 一条 delta（服务端返回的最新值）
 *   · 任何还活着的卡片 collect 后原地更新 UI，不重新拉接口
 *
 * 注意：这只是 UI 同步，不是数据源。真正的数据始终以服务端返回为准，
 * 所以 publish 的值一律用接口返回值，不做本地加减。
 */
object PostInteractions {

    data class Delta(
        val postId: Long,
        val liked: Boolean? = null,
        val likeCount: Int? = null,
        val favorited: Boolean? = null,
        val favoriteCount: Int? = null,
        val commentCount: Int? = null
    )

    private val _events = MutableSharedFlow<Delta>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<Delta> = _events.asSharedFlow()

    fun publish(delta: Delta) {
        _events.tryEmit(delta)
    }

    fun likeChanged(postId: Long, liked: Boolean, likeCount: Int) =
        publish(Delta(postId = postId, liked = liked, likeCount = likeCount))

    fun favoriteChanged(postId: Long, favorited: Boolean, favoriteCount: Int) =
        publish(Delta(postId = postId, favorited = favorited, favoriteCount = favoriteCount))

    fun commentAdded(postId: Long, commentCount: Int) =
        publish(Delta(postId = postId, commentCount = commentCount))
}