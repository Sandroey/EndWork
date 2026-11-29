-- ============================================================
-- 留白 (MPfor200) — 基于数字图像智能处理与智能 Agent 的摄影社区
-- MySQL 数据库结构 v3
-- 字符集: utf8mb4 | 存储引擎: InnoDB
--
-- ⚠️ 本文件是数据库结构的唯一真相。
--    修改任何字段都必须同步 backend/app/models.py，
--    否则 ORM 查询会出现 Unknown column 500。
-- ============================================================

CREATE DATABASE IF NOT EXISTS mpfor200
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE mpfor200;

-- ------------------------------------------------------------
-- 1. 用户表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    account_id    VARCHAR(20)  NOT NULL COMMENT '对外展示账号，如 BW10001',
    username      VARCHAR(50)  NOT NULL,
    email         VARCHAR(100) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    phone         VARCHAR(20)  DEFAULT '',
    bio           VARCHAR(200) DEFAULT '',
    location      VARCHAR(100) DEFAULT '',
    avatar_url    VARCHAR(255) DEFAULT '',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_account_id (account_id),
    UNIQUE KEY uk_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- 2. 作品表
--    image_url 必须是 /api/upload 返回的服务端地址（不是 content://）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS posts (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL,
    num           INT          NOT NULL DEFAULT 1 COMMENT '该用户的第几件作品',

    -- 图片
    image_url     VARCHAR(512) NOT NULL COMMENT '原图地址（服务端 URL）',
    thumbnail_url VARCHAR(512) DEFAULT '' COMMENT '缩略图地址',
    processed_url VARCHAR(512) DEFAULT '' COMMENT 'Agent 处理后的成品图地址',

    -- 定位
    location_name VARCHAR(100) DEFAULT '' COMMENT '拍摄地点名',
    latitude      DOUBLE       DEFAULT NULL,
    longitude     DOUBLE       DEFAULT NULL,

    -- 文本
    description   TEXT         COMMENT '作品描述/文案',
    ai_caption    VARCHAR(500) DEFAULT '' COMMENT 'AI 生成的文案',

    -- 拍摄参数
    aperture      VARCHAR(20)  DEFAULT '',
    shutter_speed VARCHAR(20)  DEFAULT '',
    iso           INT          DEFAULT 100,
    focal_length  VARCHAR(20)  DEFAULT '',
    ev_value      VARCHAR(10)  DEFAULT '' COMMENT '曝光补偿，如 +0.7',
    taken_at      DATETIME     DEFAULT NULL COMMENT '拍摄时间',
    pixel_width   INT          DEFAULT 0,
    pixel_height  INT          DEFAULT 0,

    -- GPS
    gps_altitude  DOUBLE       DEFAULT NULL,
    gps_accuracy  FLOAT        DEFAULT NULL,

    -- 风格 / 渲染参数
    style         VARCHAR(50)  DEFAULT '' COMMENT '滤镜风格',
    grad_r        INT          DEFAULT 58,
    grad_g        INT          DEFAULT 58,
    grad_b        INT          DEFAULT 58,
    sun_x         FLOAT        DEFAULT 0.5,
    sun_y         FLOAT        DEFAULT 0.3,

    -- 统计 / 状态
    view_count    INT UNSIGNED DEFAULT 0,
    ai_enhanced   TINYINT(1)   DEFAULT 0 COMMENT '是否经 AI/Agent 增强',
    status        VARCHAR(20)  DEFAULT 'approved' COMMENT 'pending/approved/rejected',
    review_note   VARCHAR(200) DEFAULT '' COMMENT '审核结论说明，作者可见',
    deleted_at    DATETIME     DEFAULT NULL COMMENT '软删除时间，NULL 表示未删除',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (id),
    UNIQUE KEY uk_user_num (user_id, num),
    KEY idx_user_created (user_id, created_at),
    KEY idx_created_at (created_at),
    -- 视口查询用：latitude 范围 + longitude 范围，必须拆成两个索引，
    -- 复合索引 (latitude, longitude) 对经度范围无效。
    KEY idx_lat (latitude),
    KEY idx_lng (longitude),
    KEY idx_status_deleted (status, deleted_at),
    CONSTRAINT fk_posts_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- 2.1 作品图片表（一条作品 1~9 张，按 sort_order 排序）
--     posts.image_url 仍保留第一张，旧读法（列表/地图/缩略图）不用改
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_images (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    post_id       BIGINT       NOT NULL,
    url           VARCHAR(512) NOT NULL,
    thumbnail_url VARCHAR(512) DEFAULT '',
    sort_order    INT          NOT NULL DEFAULT 0 COMMENT '第几张，从 0 开始',
    PRIMARY KEY (id),
    KEY idx_post_sort (post_id, sort_order),
    CONSTRAINT fk_post_images_post FOREIGN KEY (post_id) REFERENCES posts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- 3. 点赞表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS likes (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    user_id    BIGINT   NOT NULL,
    post_id    BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_like_user_post (user_id, post_id),
    KEY idx_like_post (post_id),
    CONSTRAINT fk_likes_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_likes_post FOREIGN KEY (post_id) REFERENCES posts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- 4. 收藏表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS favorites (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    user_id    BIGINT   NOT NULL,
    post_id    BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_fav_user_post (user_id, post_id),
    KEY idx_fav_post (post_id),
    CONSTRAINT fk_fav_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_fav_post FOREIGN KEY (post_id) REFERENCES posts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- 5. 评论表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS comments (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    user_id    BIGINT   NOT NULL,
    post_id    BIGINT   NOT NULL,
    content    TEXT     NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_comment_post (post_id),
    KEY idx_comment_user (user_id),
    CONSTRAINT fk_comments_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_comments_post FOREIGN KEY (post_id) REFERENCES posts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- 6. 关注表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS follows (
    id           BIGINT   NOT NULL AUTO_INCREMENT,
    follower_id  BIGINT   NOT NULL,
    following_id BIGINT   NOT NULL,
    created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_follow_pair (follower_id, following_id),
    KEY idx_following_id (following_id),
    CONSTRAINT fk_follows_follower FOREIGN KEY (follower_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_follows_following FOREIGN KEY (following_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- 7. AI / Agent 处理记录表
--    每一次智能处理（分析、增强、超分、文案、连线）都落一条，
--    是"可追溯的智能处理流水线"与论文实验数据的数据来源。
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ai_process_records (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL,
    post_id       BIGINT       DEFAULT NULL COMMENT '关联作品，可为空',
    process_type  VARCHAR(50)  NOT NULL COMMENT 'analyze/enhance/upscale/caption/style/plan/chat',
    params        JSON         COMMENT '处理参数',
    input_url     VARCHAR(512) DEFAULT '',
    output_url    VARCHAR(512) DEFAULT '',
    result_text   TEXT         COMMENT '文本结果（如生成的文案）',
    api_provider  VARCHAR(30)  DEFAULT 'local' COMMENT 'local / dashscope / zhipu / other',
    status        VARCHAR(20)  DEFAULT 'pending' COMMENT 'pending/success/failed',
    error_msg     VARCHAR(500) DEFAULT '',
    duration_ms   INT          DEFAULT 0 COMMENT '耗时（毫秒），用于性能对比表',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_ai_user (user_id),
    KEY idx_ai_post (post_id),
    KEY idx_ai_type (process_type),
    CONSTRAINT fk_ai_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_ai_post FOREIGN KEY (post_id) REFERENCES posts(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;