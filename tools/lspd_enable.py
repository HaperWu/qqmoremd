#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
在本地直接改写 LSPosed 的 modules_config.db，把模块注册成「已启用」并加上作用域。

用法:
    python3 tools/lspd_enable.py <db文件> <模块包名> <模块APK路径> [作用域包名...]

说明:
    - 库表结构（LSPosed v2.x / 新版 LSPosed）：
        modules(module_pkg_name TEXT PRIMARY KEY, apk_path TEXT)
        modules_state(module_pkg_name TEXT, user_id INTEGER, enabled INTEGER, scope_request_blocked INTEGER)
        scope(module_pkg_name TEXT, app_pkg_name TEXT, user_id INTEGER)
    - 脚本是幂等的：重复执行只会覆盖同样的行。
    - 调用前请先把设备上的 db(+wal+shm) 一起拉下来（否则会丢 WAL 里的数据），
      执行完把 db 推回设备并删掉设备上的 -wal/-shm，然后重启手机让 LSPosed 重新加载。
"""

import os
import sqlite3
import sys


def main() -> int:
    if len(sys.argv) < 4:
        print(__doc__)
        return 2

    db_path = sys.argv[1]
    module_pkg = sys.argv[2]
    apk_path = sys.argv[3]
    scopes = sys.argv[4:] or ["com.tencent.mobileqq"]

    if not os.path.isfile(db_path):
        print("找不到数据库文件: %s" % db_path)
        return 1

    con = sqlite3.connect(db_path)
    cur = con.cursor()

    tables = {r[0] for r in cur.execute(
        "SELECT name FROM sqlite_master WHERE type='table'").fetchall()}
    for needed in ("modules", "modules_state", "scope"):
        if needed not in tables:
            print("LSPosed 数据库缺少表 %s，当前表: %s" % (needed, sorted(tables)))
            return 1

    # 1) modules
    cur.execute(
        "INSERT INTO modules(module_pkg_name, apk_path) VALUES(?, ?) "
        "ON CONFLICT(module_pkg_name) DO UPDATE SET apk_path=excluded.apk_path",
        (module_pkg, apk_path))
    print("modules: %s -> %s" % (module_pkg, apk_path))

    # 2) modules_state：启用，作用域请求不被拦截
    cur.execute(
        "DELETE FROM modules_state WHERE module_pkg_name=? AND user_id=0", (module_pkg,))
    cur.execute(
        "INSERT INTO modules_state(module_pkg_name, user_id, enabled, scope_request_blocked) "
        "VALUES(?, 0, 1, 0)", (module_pkg,))
    print("modules_state: %s enabled=1 scope_request_blocked=0" % module_pkg)

    # 3) scope
    for scope in scopes:
        cur.execute(
            "DELETE FROM scope WHERE module_pkg_name=? AND app_pkg_name=? AND user_id=0",
            (module_pkg, scope))
        cur.execute(
            "INSERT INTO scope(module_pkg_name, app_pkg_name, user_id) VALUES(?, ?, 0)",
            (module_pkg, scope))
        print("scope: %s -> %s" % (module_pkg, scope))

    # 先提交事务，再把 WAL 合并进主库并截断 WAL，推回设备时只需一个文件。
    # 注意：checkpoint 不能在未提交的事务里做，否则 sqlite 会报
    # "database table is locked"。
    con.commit()
    try:
        cur.execute("PRAGMA wal_checkpoint(TRUNCATE)")
        print("wal checkpoint: ok")
    except sqlite3.OperationalError as e:
        # 截断失败不影响数据正确性：主库已经提交了全部改动，
        # 推回设备时把 -wal/-shm 一起推上去即可。
        print("wal checkpoint skipped: %s" % e)
    con.commit()
    con.close()

    # 自检：重新打开确认三张表的状态
    check = sqlite3.connect(db_path)
    try:
        rows = check.execute(
            "SELECT module_pkg_name, apk_path FROM modules WHERE module_pkg_name=?",
            (module_pkg,)).fetchall()
        state = check.execute(
            "SELECT enabled, scope_request_blocked FROM modules_state "
            "WHERE module_pkg_name=? AND user_id=0", (module_pkg,)).fetchall()
        sc = check.execute(
            "SELECT app_pkg_name FROM scope WHERE module_pkg_name=? AND user_id=0",
            (module_pkg,)).fetchall()
        print("verify modules=%s state=%s scope=%s" % (rows, state, sc))
    finally:
        check.close()
    print("done")
    return 0


if __name__ == "__main__":
    sys.exit(main())
