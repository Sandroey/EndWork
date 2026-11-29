"""数据库迁移：新增 post_images 表，并把历史作品的单图补进去（幂等）

背景：
    发布流程原来只支持一张图，posts.image_url 单列就够了。要支持 1~9 张，
    需要一张从表存顺序；posts.image_url 继续保留第一张，旧读法（列表缩略图、
    地图点位）不用改。

用法：
    python database/migrate_post_images.py            # 应用
    python database/migrate_post_images.py --dry-run  # 只看会做什么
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

CREATE_TABLE = """
CREATE TABLE IF NOT EXISTS post_images (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    post_id       BIGINT       NOT NULL,
    url           VARCHAR(512) NOT NULL,
    thumbnail_url VARCHAR(512) DEFAULT '',
    sort_order    INT          NOT NULL DEFAULT 0 COMMENT '第几张，从 0 开始',
    PRIMARY KEY (id),
    KEY idx_post_sort (post_id, sort_order),
    CONSTRAINT fk_post_images_post FOREIGN KEY (post_id) REFERENCES posts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
"""

BACKFILL = """
INSERT INTO post_images (post_id, url, thumbnail_url, sort_order)
SELECT p.id, p.image_url, COALESCE(p.thumbnail_url, ''), 0
FROM posts p
WHERE p.image_url <> ''
  AND NOT EXISTS (SELECT 1 FROM post_images pi WHERE pi.post_id = p.id)
"""


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    try:
        conn = pymysql.connect(**CONN)
    except Exception as exc:  # noqa: BLE001
        print(f"连接数据库失败：{exc}")
        return 1

    cur = conn.cursor()

    for stmt in (CREATE_TABLE, BACKFILL):
        first_line = " ".join(stmt.split())[:70]
        print(("[dry-run] " if args.dry_run else "") + first_line + " ...")
        if args.dry_run:
            continue
        cur.execute(stmt)
        if stmt is BACKFILL:
            print(f"  补录 {cur.rowcount} 条历史作品图片")

    if not args.dry_run:
        conn.commit()
        cur.execute("SELECT COUNT(*) FROM post_images")
        total = cur.fetchone()[0]
        print(f"迁移完成，post_images 现有 {total} 行。")

    conn.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())