package com.example.mpfor200.tools

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.example.mpfor200.server.ApiClient

// ==================== 关注管理 ====================

object FollowManager {
    private val _followedUserIds = mutableStateListOf<Long>()
    val followedUserIds: List<Long> get() = _followedUserIds

    fun isFollowed(userId: Long): Boolean = _followedUserIds.contains(userId)

    suspend fun load() {
        if (UserManager.token.isEmpty()) return
        try {
            val list = ApiClient.api.getFollowing("Bearer ${UserManager.token}")
            _followedUserIds.clear()
            _followedUserIds.addAll(list.map { it.id })
        } catch (_: Exception) {}
    }

    suspend fun toggle(userId: Long): Boolean {
        return try {
            val res = ApiClient.api.toggleFollow("Bearer ${UserManager.token}", userId)
            if (res.followed) {
                if (!_followedUserIds.contains(userId)) _followedUserIds.add(userId)
            } else {
                _followedUserIds.remove(userId)
            }
            res.followed
        } catch (_: Exception) {
            isFollowed(userId)
        }
    }

    fun count(): Int = _followedUserIds.size

    fun clear() { _followedUserIds.clear() }
}

// ==================== 点赞管理 ====================

object LikeManager {
    private val _likedPosts = mutableStateMapOf<Long, Boolean>()
    private val _likeCounts = mutableStateMapOf<Long, Int>()

    fun init(postId: Long, defaultCount: Int, liked: Boolean) {
        _likedPosts[postId] = liked
        _likeCounts[postId] = defaultCount
    }

    fun isLiked(postId: Long): Boolean = _likedPosts[postId] ?: false
    fun getLikeCount(postId: Long): Int = _likeCounts[postId] ?: 0

    suspend fun toggle(postId: Long): Boolean {
        return try {
            val res = ApiClient.api.toggleLike("Bearer ${UserManager.token}", postId)
            _likedPosts[postId] = res.liked
            val current = _likeCounts[postId] ?: 0
            _likeCounts[postId] = if (res.liked) current + 1 else (current - 1).coerceAtLeast(0)
            res.liked
        } catch (_: Exception) {
            isLiked(postId)
        }
    }

    fun clear() {
        _likedPosts.clear()
        _likeCounts.clear()
    }
}

// ==================== 收藏管理 ====================

object FavoriteManager {
    private val _favoritePostIds = mutableStateListOf<Long>()
    val favoritePostIds: List<Long> get() = _favoritePostIds

    fun isFavorited(postId: Long): Boolean = _favoritePostIds.contains(postId)

    fun update(postId: Long, favorited: Boolean) {
        if (favorited) {
            if (!_favoritePostIds.contains(postId)) _favoritePostIds.add(postId)
        } else {
            _favoritePostIds.remove(postId)
        }
    }

    suspend fun load() {
        if (UserManager.token.isEmpty()) return
        try {
            val list = ApiClient.api.getFavorites("Bearer ${UserManager.token}")
            _favoritePostIds.clear()
            _favoritePostIds.addAll(list.map { it.id })
        } catch (_: Exception) {}
    }

    suspend fun toggle(postId: Long): Boolean {
        return try {
            val res = ApiClient.api.toggleFavorite("Bearer ${UserManager.token}", postId)
            update(postId, res.favorited)
            res.favorited
        } catch (_: Exception) {
            isFavorited(postId)
        }
    }

    fun count(): Int = _favoritePostIds.size

    fun clear() { _favoritePostIds.clear() }
}
