"""数据库迁移脚本 v2 -> v3（幂等，可重复执行）

为什么不用 .sql：
    MySQL 8 不支持 `ADD COLUMN IF NOT EXISTS`（那是 MariaDB 的语法），
    纯 SQL 迁移无法做到幂等。这里通过 information_schema 先探测再变更。

用法：
    cd backend
    python ../database/migrate_v3.py            # 应用迁移
    python ../database/migrate_v3.py --dry-run  # 只看会做什么

会做的事：
    1. posts 增加 status / deleted_at（软删除 + 审核状态）
    2. posts 的 URL 字段加到 512 长
    3. posts 增加 (user_id, num) 唯一约束，冲突数据先用 id 兜底
    4. posts 增加 latitude / longitude 独立索引（视口查询要用）
    5. ai_process_records 增加 duration_ms
    6. 统计 content:// 脏数据，提示人工复核
"""
from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

import pymysql
from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / "backend" / ".env")

CONN = dict(
    host=os.getenv("DB_HOST", "localhost"),
    port=int(os.getenv("DB_PORT", "3306")),
    user=os.getenv("DB_USER", "root"),
    password=os.getenv("DB_PASSWORD", "123456"),
    database=os.getenv("DB_NAME", "mpfor200"),
    charset="utf8mb4",
)


def columns(cur, table: str) -> set[str]:
    cur.execute(
        "SELECT COLUMN_NAME FROM information_schema.COLUMNS "
        "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = %s",
        (table,),
    )
    return {row[0] for row in cur.fetchall()}


def indexes(cur, table: str) -> set[str]:
    cur.execute(
        "SELECT DISTINCT INDEX_NAME FROM information_schema.STATISTICS "
        "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = %s",
        (table,),
    )
    return {row[0] for row in cur.fetchall()}


def column_length(cur, table: str, column: str) -> int | None:
    cur.execute(
        "SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS "
        "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = %s AND COLUMN_NAME = %s",
        (table, column),
    )
    row = cur.fetchone()
    return int(row[0]) if row and row[0] is not None else None


class Migrator:
    def __init__(self, dry_run: bool) -> None:
        self.dry_run = dry_run
        self.applied: list[str] = []

    def run(self, cur, sql: str, note: str) -> None:
        print(f"  [{'DRY' if self.dry_run else 'OK '}] {note}")
        if not self.dry_run:
            cur.execute(sql)
        self.applied.append(note)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    conn = pymysql.connect(**CONN)
    cur = conn.cursor()
    m = Migrator(args.dry_run)

    print(f"连接到 {CONN['host']}:{CONN['port']}/{CONN['database']}")

    # ---------- posts ----------
    post_cols = columns(cur, "posts")
    if "status" not in post_cols:
        m.run(
            cur,
            "ALTER TABLE posts ADD COLUMN status VARCHAR(20) DEFAULT 'approved' "
            "COMMENT 'pending/approved/rejected' AFTER ai_enhanced",
            "posts.status",
        )
    if "deleted_at" not in post_cols:
        m.run(
            cur,
            "ALTER TABLE posts ADD COLUMN deleted_at DATETIME DEFAULT NULL "
            "COMMENT '软删除时间' AFTER status",
            "posts.deleted_at",
        )

    for col in ("image_url", "thumbnail_url", "processed_url"):
        length = column_length(cur, "posts", col)
        if length is None or length >= 512:
            continue
        null = "NOT NULL" if col == "image_url" else "DEFAULT ''"
        m.run(
            cur,
            f"ALTER TABLE posts MODIFY COLUMN {col} VARCHAR(512) {null}",
            f"posts.{col} -> VARCHAR(512)",
        )

    idx = indexes(cur, "posts")
    if "uk_user_num" not in idx:
        cur.execute(
            "UPDATE posts p JOIN ("
            "  SELECT user_id, num, MIN(id) AS keep_id FROM posts"
            "  GROUP BY user_id, num HAVING COUNT(*) > 1"
            ") d ON p.user_id = d.user_id AND p.num = d.num AND p.id <> d.keep_id "
            "SET p.num = p.id"
        )
        print(f"  [{'DRY' if args.dry_run else 'OK '}] 清理重复 (user_id, num)")
        m.run(
            cur,
            "ALTER TABLE posts ADD UNIQUE KEY uk_user_num (user_id, num)",
            "posts.uk_user_num",
        )

    if "idx_lat" not in idx:
        m.run(cur, "ALTER TABLE posts ADD INDEX idx_lat (latitude)", "posts.idx_lat")
    if "idx_lng" not in idx:
        m.run(cur, "ALTER TABLE posts ADD INDEX idx_lng (longitude)", "posts.idx_lng")
    if "idx_status_deleted" not in idx:
        m.run(
            cur,
            "ALTER TABLE posts ADD INDEX idx_status_deleted (status, deleted_at)",
            "posts.idx_status_deleted",
        )

    # ---------- ai_process_records ----------
    ai_cols = columns(cur, "ai_process_records")
    if "duration_ms" not in ai_cols:
        m.run(
            cur,
            "ALTER TABLE ai_process_records ADD COLUMN duration_ms INT DEFAULT 0 "
            "COMMENT '耗时（毫秒）' AFTER error_msg",
            "ai_process_records.duration_ms",
        )

    # ---------- 其他索引 ----------
    for table, name, ddl in [
        ("likes", "idx_like_post", "ALTER TABLE likes ADD INDEX idx_like_post (post_id)"),
        ("favorites", "idx_fav_post", "ALTER TABLE favorites ADD INDEX idx_fav_post (post_id)"),
        ("comments", "idx_comment_post", "ALTER TABLE comments ADD INDEX idx_comment_post (post_id)"),
        ("comments", "idx_comment_user", "ALTER TABLE comments ADD INDEX idx_comment_user (user_id)"),
        ("ai_process_records", "idx_ai_user", "ALTER TABLE ai_process_records ADD INDEX idx_ai_user (user_id)"),
        ("ai_process_records", "idx_ai_post", "ALTER TABLE ai_process_records ADD INDEX idx_ai_post (post_id)"),
        ("ai_process_records", "idx_ai_type", "ALTER TABLE ai_process_records ADD INDEX idx_ai_type (process_type)"),
    ]:
        if name not in indexes(cur, table):
            m.run(cur, ddl, f"{table}.{name}")

    # ---------- 脏数据体检 ----------
    cur.execute("SELECT COUNT(*) FROM posts WHERE image_url LIKE 'content://%%'")
    dirty = cur.fetchone()[0]
    if dirty:
        print(
            f"\n⚠️  发现 {dirty} 条 content:// 本地 URI 的图片记录，"
            "这些图在别人手机上必然显示不出来，请人工复核后重新上传："
        )
        cur.execute(
            "SELECT id, user_id, LEFT(image_url, 60) FROM posts "
            "WHERE image_url LIKE 'content://%%' LIMIT 20"
        )
        for row in cur.fetchall():
            print(f"     post_id={row[0]} user_id={row[1]} {row[2]}")

    if not args.dry_run:
        conn.commit()
    conn.close()

    print(f"\n完成，共 {len(m.applied)} 项变更{'（未执行）' if args.dry_run else ''}。")
    return 0


if __name__ == "__main__":
    sys.exit(main())