"""数据库迁移：posts 增加 review_note（幂等，可重复执行）

背景：
    审核状态流转需要能告诉作者"为什么没过"。status 字段 v3 就有了，
    但结论说明没有落点，作者只能看到一个 rejected。

用法：
    python database/migrate_review.py            # 应用
    python database/migrate_review.py --dry-run  # 只看会做什么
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
    todo: list[str] = []

    cols = columns(cur, "posts")
    if "review_note" not in cols:
        todo.append(
            "ALTER TABLE posts ADD COLUMN review_note VARCHAR(200) DEFAULT '' "
            "COMMENT '审核结论说明，作者可见' AFTER status"
        )

    if not todo:
        print("已是最新，无需迁移。")
        conn.close()
        return 0

    for stmt in todo:
        print(("[dry-run] " if args.dry_run else "") + stmt)
        if not args.dry_run:
            cur.execute(stmt)

    if not args.dry_run:
        # 历史数据：已通过的作品补一句说明，避免前端显示空白
        cur.execute(
            "UPDATE posts SET review_note = '历史数据（迁移前已发布）' "
            "WHERE status = 'approved' AND (review_note IS NULL OR review_note = '')"
        )
        conn.commit()
        print("迁移完成。")

    conn.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())