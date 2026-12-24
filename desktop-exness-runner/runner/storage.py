"""SQLite persistence for signal deduplication, daily caps, open symbols, and immutable audit history."""

from __future__ import annotations

import csv
import io
import os
import sqlite3
import threading
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional, Set

from .safety import scrub_text


def _now_timestamps() -> tuple[str, str, str]:
    now_utc = datetime.now(timezone.utc)
    now_local = now_utc.astimezone()
    return now_utc.strftime("%Y-%m-%d"), now_utc.isoformat(), now_local.strftime("%Y-%m-%d %H:%M:%S %Z")


class AuditStore:
    def __init__(self, db_path: str = "data/runner_audit.db") -> None:
        self.db_path = db_path
        self._lock = threading.RLock()
        if db_path != ":memory:":
            parent = os.path.dirname(os.path.abspath(db_path))
            os.makedirs(parent, exist_ok=True)
        self._conn = sqlite3.connect(db_path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        self._init_schema()

    def _init_schema(self) -> None:
        with self._lock:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS trade_audit (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    signal_id TEXT UNIQUE NOT NULL,
                    strategy_name TEXT NOT NULL,
                    symbol TEXT NOT NULL,
                    side TEXT NOT NULL,
                    lot_size REAL NOT NULL,
                    sl_price REAL,
                    tp_price REAL,
                    status TEXT NOT NULL,
                    gate TEXT NOT NULL,
                    reason TEXT NOT NULL,
                    broker_order_id TEXT DEFAULT '',
                    account_mode TEXT NOT NULL,
                    trade_day_utc TEXT NOT NULL,
                    timestamp_utc TEXT NOT NULL,
                    timestamp_local TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS daily_metrics (
                    trade_day_utc TEXT PRIMARY KEY,
                    executed_trades INTEGER NOT NULL DEFAULT 0,
                    realized_loss_usd REAL NOT NULL DEFAULT 0.0
                );

                CREATE TABLE IF NOT EXISTS open_symbols (
                    symbol TEXT PRIMARY KEY,
                    signal_id TEXT NOT NULL,
                    updated_at_utc TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS event_logs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    level TEXT NOT NULL,
                    event TEXT NOT NULL,
                    detail TEXT NOT NULL,
                    timestamp_utc TEXT NOT NULL,
                    timestamp_local TEXT NOT NULL
                );
                """
            )
            self._conn.commit()

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    def log_event(self, level: str, event: str, detail: str) -> None:
        _, ts_utc, ts_local = _now_timestamps()
        with self._lock:
            self._conn.execute(
                "INSERT INTO event_logs (level, event, detail, timestamp_utc, timestamp_local) VALUES (?, ?, ?, ?, ?)",
                (level.upper()[:16], scrub_text(event)[:80], scrub_text(detail)[:600], ts_utc, ts_local),
            )
            self._conn.commit()

    def list_events(self, limit: int = 100) -> List[Dict[str, Any]]:
        with self._lock:
            cur = self._conn.execute(
                "SELECT id, level, event, detail, timestamp_utc, timestamp_local "
                "FROM event_logs ORDER BY id DESC LIMIT ?",
                (max(1, min(500, limit)),),
            )
            return [dict(row) for row in cur.fetchall()]

    def has_signal(self, signal_id: str) -> bool:
        with self._lock:
            cur = self._conn.execute("SELECT 1 FROM trade_audit WHERE signal_id = ? LIMIT 1", (signal_id,))
            return cur.fetchone() is not None

    def processed_signal_ids(self) -> Set[str]:
        with self._lock:
            cur = self._conn.execute("SELECT signal_id FROM trade_audit")
            return {str(row["signal_id"]) for row in cur.fetchall()}

    def record_trade_outcome(
        self,
        *,
        signal_id: str,
        strategy_name: str,
        symbol: str,
        side: str,
        lot_size: float,
        status: str,
        gate: str,
        reason: str,
        account_mode: str,
        sl_price: Optional[float] = None,
        tp_price: Optional[float] = None,
        broker_order_id: str = "",
    ) -> bool:
        """Insert immutable signal audit row; returns False if duplicate signal_id already stored."""
        day_utc, ts_utc, ts_local = _now_timestamps()
        norm_sym = symbol.strip().upper()
        norm_status = status.strip().upper()
        with self._lock:
            try:
                self._conn.execute(
                    """
                    INSERT INTO trade_audit (
                        signal_id, strategy_name, symbol, side, lot_size,
                        sl_price, tp_price, status, gate, reason,
                        broker_order_id, account_mode, trade_day_utc,
                        timestamp_utc, timestamp_local
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        signal_id,
                        scrub_text(strategy_name)[:80],
                        norm_sym,
                        side.strip().upper(),
                        float(lot_size),
                        sl_price,
                        tp_price,
                        norm_status,
                        gate.strip().upper(),
                        scrub_text(reason)[:400],
                        scrub_text(broker_order_id)[:120],
                        account_mode.strip().upper(),
                        day_utc,
                        ts_utc,
                        ts_local,
                    ),
                )
                if norm_status in {"EXECUTED", "UNCERTAIN"}:
                    self._conn.execute(
                        """
                        INSERT INTO daily_metrics (trade_day_utc, executed_trades, realized_loss_usd)
                        VALUES (?, 1, 0.0)
                        ON CONFLICT(trade_day_utc)
                        DO UPDATE SET executed_trades = executed_trades + 1
                        """,
                        (day_utc,),
                    )
                if norm_status == "EXECUTED":
                    self._conn.execute(
                        """
                        INSERT INTO open_symbols (symbol, signal_id, updated_at_utc)
                        VALUES (?, ?, ?)
                        ON CONFLICT(symbol)
                        DO UPDATE SET signal_id = excluded.signal_id, updated_at_utc = excluded.updated_at_utc
                        """,
                        (norm_sym, signal_id, ts_utc),
                    )
                self._conn.commit()
                return True
            except sqlite3.IntegrityError:
                return False

    def get_daily_metrics(self, trade_day_utc: Optional[str] = None) -> Dict[str, Any]:
        day = trade_day_utc or _now_timestamps()[0]
        with self._lock:
            cur = self._conn.execute(
                "SELECT trade_day_utc, executed_trades, realized_loss_usd FROM daily_metrics WHERE trade_day_utc = ?",
                (day,),
            )
            row = cur.fetchone()
            if row is None:
                return {"trade_day_utc": day, "executed_trades": 0, "realized_loss_usd": 0.0}
            return {
                "trade_day_utc": row["trade_day_utc"],
                "executed_trades": int(row["executed_trades"]),
                "realized_loss_usd": float(row["realized_loss_usd"]),
            }

    def add_realized_loss(self, loss_usd: float, trade_day_utc: Optional[str] = None) -> None:
        if loss_usd <= 0:
            return
        day = trade_day_utc or _now_timestamps()[0]
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO daily_metrics (trade_day_utc, executed_trades, realized_loss_usd)
                VALUES (?, 0, ?)
                ON CONFLICT(trade_day_utc)
                DO UPDATE SET realized_loss_usd = realized_loss_usd + excluded.realized_loss_usd
                """,
                (day, float(loss_usd)),
            )
            self._conn.commit()

    def get_open_symbols(self) -> Set[str]:
        with self._lock:
            cur = self._conn.execute("SELECT symbol FROM open_symbols")
            return {str(row["symbol"]).upper() for row in cur.fetchall()}

    def sync_open_symbols(self, symbols: Set[str]) -> None:
        """Replace tracked open symbols from verified terminal DOM snapshot."""
        _, ts_utc, _ = _now_timestamps()
        with self._lock:
            self._conn.execute("DELETE FROM open_symbols")
            for sym in sorted({s.strip().upper() for s in symbols if s.strip()}):
                self._conn.execute(
                    "INSERT INTO open_symbols (symbol, signal_id, updated_at_utc) VALUES (?, 'DOM_SYNC', ?)",
                    (sym, ts_utc),
                )
            self._conn.commit()

    def list_history(
        self,
        *,
        search: str = "",
        status_filter: str = "",
        limit: int = 200,
    ) -> List[Dict[str, Any]]:
        clauses: List[str] = []
        params: List[Any] = []
        if search.strip():
            like = f"%{search.strip()}%"
            clauses.append("(symbol LIKE ? OR strategy_name LIKE ? OR signal_id LIKE ? OR reason LIKE ?)")
            params.extend([like, like, like, like])
        if status_filter.strip() and status_filter.strip().upper() != "ALL":
            clauses.append("status = ?")
            params.append(status_filter.strip().upper())
        where_sql = ("WHERE " + " AND ".join(clauses)) if clauses else ""
        sql = f"SELECT * FROM trade_audit {where_sql} ORDER BY id DESC LIMIT ?"
        params.append(max(1, min(1000, limit)))
        with self._lock:
            cur = self._conn.execute(sql, tuple(params))
            return [dict(row) for row in cur.fetchall()]

    def export_csv(self) -> str:
        rows = self.list_history(limit=1000)
        buf = io.StringIO()
        fieldnames = [
            "id",
            "signal_id",
            "strategy_name",
            "symbol",
            "side",
            "lot_size",
            "sl_price",
            "tp_price",
            "status",
            "gate",
            "reason",
            "broker_order_id",
            "account_mode",
            "trade_day_utc",
            "timestamp_utc",
            "timestamp_local",
        ]
        writer = csv.DictWriter(buf, fieldnames=fieldnames)
        writer.writeheader()
        for r in rows:
            writer.writerow({k: r.get(k, "") for k in fieldnames})
        return buf.getvalue()
