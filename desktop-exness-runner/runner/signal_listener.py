"""Signal queue orchestrator and optional Firestore bot_signals bridge listener."""

from __future__ import annotations

import logging
import os
import queue
import threading
import time
from typing import Any, Callable, Dict, Optional

from .browser import ExnessBrowserController, OrderExecutionResult
from .notifier import notify_desktop
from .safety import (
    RunnerConfig,
    SelectorConfig,
    SignalInput,
    evaluate_pre_order_gates,
    scrub_text,
)
from .storage import AuditStore

logger = logging.getLogger("exness_runner.signals")


class SignalCoordinator:
    """Thread-safe coordinator connecting queued BUY/SELL signals to safety gates and Playwright."""

    def __init__(
        self,
        *,
        runner_config: RunnerConfig,
        selector_config: SelectorConfig,
        store: AuditStore,
        browser: ExnessBrowserController,
        order_executor: Optional[Callable[[SignalInput, float], OrderExecutionResult]] = None,
    ) -> None:
        self.runner_config = runner_config
        self.selector_config = selector_config
        self.store = store
        self.browser = browser
        self._order_executor = order_executor or browser.execute_demo_order

        self._state_lock = threading.RLock()
        self._auto_trading = False
        self._stop_event = threading.Event()
        self._last_banner = "Idle. Click 'Sign In to Exness' to begin."
        self._last_banner_level = "info"
        self._firestore_status = "Not connected"
        self._firestore_watch = None
        self._firestore_db = None

        self._queue: "queue.Queue[SignalInput]" = queue.Queue()
        self._worker_thread = threading.Thread(target=self._worker_loop, daemon=True, name="signal-worker")
        self._worker_thread.start()

    @property
    def auto_trading(self) -> bool:
        with self._state_lock:
            return self._auto_trading and not self._stop_event.is_set()

    def get_status(self) -> Dict[str, Any]:
        with self._state_lock:
            daily = self.store.get_daily_metrics()
            return {
                "auto_trading": self._auto_trading and not self._stop_event.is_set(),
                "stop_requested": self._stop_event.is_set(),
                "account_mode": self.browser.account_mode,
                "browser_open": self.browser.is_browser_open,
                "browser_minimized": self.browser.is_minimized,
                "queued_signals": self._queue.qsize(),
                "daily_trades": daily["executed_trades"],
                "max_trades_per_day": self.runner_config.max_trades_per_day,
                "daily_loss_usd": daily["realized_loss_usd"],
                "max_loss_per_day_usd": self.runner_config.max_loss_per_day_usd,
                "open_symbols": sorted(self.store.get_open_symbols()),
                "banner_message": self._last_banner,
                "banner_level": self._last_banner_level,
                "firestore_status": self._firestore_status,
                "missing_verify_selectors": self.selector_config.missing_for_verify(),
                "missing_trade_selectors": self.selector_config.missing_for_trade(),
                "config": self.runner_config.to_safe_dict(),
            }

    def set_banner(self, level: str, message: str) -> None:
        safe = scrub_text(message)
        with self._state_lock:
            self._last_banner_level = level
            self._last_banner = safe
        self.store.log_event(level.upper(), "STATUS", safe)

    def update_configs(self, runner_config: RunnerConfig, selector_config: SelectorConfig) -> None:
        with self._state_lock:
            self.runner_config = runner_config
            self.selector_config = selector_config
            self.browser.update_configs(runner_config, selector_config)
        self.set_banner("info", "Configuration saved. All safety limits updated.")

    def start_auto_trading(self) -> tuple[bool, str]:
        with self._state_lock:
            if self.browser.account_mode != "DEMO":
                msg = (
                    f"Cannot start auto trading: account mode is '{self.browser.account_mode}'. "
                    "Verify your DEMO account first."
                )
                self.set_banner("error", msg)
                return False, msg

            missing = self.selector_config.missing_for_verify() + self.selector_config.missing_for_trade()
            if missing:
                msg = f"Cannot start auto trading: configure selectors first ({', '.join(missing)})."
                self.set_banner("error", msg)
                return False, msg

            self._stop_event.clear()
            self._auto_trading = True
            msg = "Auto trading ENABLED on verified DEMO account."
            self.set_banner("success", msg)
            notify_desktop("Exness Demo Auto Trading ON", msg)
            return True, msg

    def stop_auto_trading(self, reason: str = "STOP AUTO TRADING pressed by user.") -> int:
        """Non-destructive emergency stop: halts new/queued signals; leaves open trades untouched."""
        with self._state_lock:
            self._stop_event.set()
            self._auto_trading = False
        cancelled = self._drain_queue_cancelled(reason)
        msg = f"{reason} Cancelled {cancelled} queued signal(s). Open trades were NOT closed."
        self.set_banner("warning", msg)
        notify_desktop("Auto Trading Stopped", msg)
        return cancelled

    def enqueue_signal(self, signal: SignalInput) -> bool:
        if self._stop_event.is_set() or not self.auto_trading:
            self.store.record_trade_outcome(
                signal_id=signal.signal_id,
                strategy_name=signal.strategy_name,
                symbol=signal.symbol,
                side=signal.side,
                lot_size=signal.lot_size,
                status="SKIPPED",
                gate="STOP_GATE",
                reason="Auto trading is OFF — signal skipped.",
                account_mode=self.browser.account_mode,
                sl_price=signal.stop_loss_price,
                tp_price=signal.take_profit_price,
            )
            self._update_firestore_status(signal.signal_id, "SKIPPED", "Auto trading is OFF")
            return False
        self._queue.put(signal)
        return True

    def process_signal_now(self, signal: SignalInput) -> Dict[str, Any]:
        """Run all 6 fail-closed gates and execute a single signal synchronously."""
        with self._state_lock:
            auto_on = self._auto_trading
            stop_flag = self._stop_event.is_set()
            cfg = self.runner_config
            sels = self.selector_config

        daily = self.store.get_daily_metrics()
        dom_open = self.browser.read_open_symbols()
        if dom_open is not None:
            self.store.sync_open_symbols(dom_open)
            open_symbols = dom_open
        else:
            open_symbols = self.store.get_open_symbols()

        decision = evaluate_pre_order_gates(
            auto_trading_enabled=auto_on,
            stop_requested=stop_flag,
            session_alive=self.browser.is_browser_open,
            account_mode=self.browser.account_mode,
            captcha_or_modal_visible=self.browser.check_captcha_or_modal(),
            selector_config=sels,
            runner_config=cfg,
            signal=signal,
            already_processed_signal_ids=self.store.processed_signal_ids(),
            open_symbols=open_symbols,
            daily_trade_count=daily["executed_trades"],
            daily_realized_loss_usd=daily["realized_loss_usd"],
        )

        if not decision.allowed:
            status = "CANCELLED" if decision.gate == "STOP_GATE" and stop_flag else "REJECTED"
            self.store.record_trade_outcome(
                signal_id=signal.signal_id,
                strategy_name=signal.strategy_name,
                symbol=signal.symbol,
                side=signal.side,
                lot_size=signal.lot_size,
                status=status,
                gate=decision.gate,
                reason=decision.reason,
                account_mode=self.browser.account_mode,
                sl_price=signal.stop_loss_price,
                tp_price=signal.take_profit_price,
            )
            self._update_firestore_status(signal.signal_id, status, decision.reason)
            if decision.gate in {"DEMO_GATE", "MODAL_GATE", "SESSION_GATE", "DAILY_LOSS_GATE"}:
                self.stop_auto_trading(f"Auto-paused by {decision.gate}: {decision.reason}")
                self.browser.restore_window()
            return {"status": status, "gate": decision.gate, "reason": decision.reason}

        # Double-check STOP right before touching the browser ticket
        if self._stop_event.is_set() or not self.auto_trading:
            reason = "Cancelled just before execution due to STOP signal."
            self.store.record_trade_outcome(
                signal_id=signal.signal_id,
                strategy_name=signal.strategy_name,
                symbol=signal.symbol,
                side=signal.side,
                lot_size=decision.resolved_lot_size,
                status="CANCELLED",
                gate="STOP_GATE",
                reason=reason,
                account_mode=self.browser.account_mode,
                sl_price=signal.stop_loss_price,
                tp_price=signal.take_profit_price,
            )
            self._update_firestore_status(signal.signal_id, "CANCELLED", reason)
            return {"status": "CANCELLED", "gate": "STOP_GATE", "reason": reason}

        result = self._order_executor(signal, decision.resolved_lot_size)
        if result.open_symbols_after is not None:
            self.store.sync_open_symbols(result.open_symbols_after)

        self.store.record_trade_outcome(
            signal_id=signal.signal_id,
            strategy_name=signal.strategy_name,
            symbol=signal.symbol,
            side=signal.side,
            lot_size=decision.resolved_lot_size,
            status=result.status,
            gate="EXECUTION",
            reason=result.reason,
            account_mode=self.browser.account_mode,
            sl_price=signal.stop_loss_price,
            tp_price=signal.take_profit_price,
            broker_order_id=result.broker_order_id,
        )
        self._update_firestore_status(signal.signal_id, result.status, result.reason, result.broker_order_id)

        if result.status == "UNCERTAIN":
            # Critical fail-closed rule: never retry; pause auto trading and surface browser
            self.stop_auto_trading(f"UNCERTAIN order on {signal.symbol}: {result.reason}")
            self.browser.restore_window()
        elif result.status == "EXECUTED":
            msg = f"DEMO {signal.side} {decision.resolved_lot_size:.2f} {signal.symbol} confirmed."
            self.set_banner("success", msg)
            notify_desktop("Exness Demo Trade Executed", msg)
        else:
            self.set_banner("error", f"Order rejected: {result.reason}")

        return {"status": result.status, "gate": "EXECUTION", "reason": result.reason}

    def start_firestore_listener(self) -> tuple[bool, str]:
        uid = self.runner_config.firestore_user_uid.strip()
        if not uid:
            msg = "Set your Firebase User UID in Settings to connect the Android → PC signal bridge."
            self._firestore_status = msg
            return False, msg

        cred_path = os.environ.get("GOOGLE_APPLICATION_CREDENTIALS", "").strip()
        if not cred_path:
            msg = (
                "GOOGLE_APPLICATION_CREDENTIALS is not set. Point it to your local Firebase service account JSON "
                "outside Git to enable live Firestore signal streaming."
            )
            self._firestore_status = msg
            return False, msg

        try:
            import firebase_admin  # type: ignore
            from firebase_admin import firestore as fb_firestore  # type: ignore

            if not firebase_admin._apps:
                firebase_admin.initialize_app()

            db_id = self.runner_config.firestore_database_id.strip() or "(default)"
            self._firestore_db = fb_firestore.client(database_id=db_id)
            col_ref = (
                self._firestore_db.collection("users")
                .document(uid)
                .collection("bot_signals")
                .where("status", "==", "PENDING")
            )

            def on_snapshot(col_snapshot, changes, read_time) -> None:
                for change in changes:
                    if change.type.name != "ADDED":
                        continue
                    data = change.document.to_dict() or {}
                    sig_id = str(data.get("signalId") or change.document.id)
                    if self.store.has_signal(sig_id):
                        continue
                    sig = SignalInput(
                        signal_id=sig_id,
                        strategy_name=str(data.get("strategyName", "SideCandleBot")),
                        symbol=str(data.get("symbol", "")),
                        side=str(data.get("side", "")),
                        candle_timestamp_ms=int(data.get("candleTimestampMs", 0)),
                        lot_size=float(data.get("suggestedLotSize", self.runner_config.default_lot_size)),
                        stop_loss_price=float(data["stopLossPrice"]) if data.get("stopLossPrice") else None,
                        take_profit_price=float(data["takeProfitPrice"]) if data.get("takeProfitPrice") else None,
                        source=str(data.get("source", "SIDE_CANDLE_ANDROID")),
                    )
                    self.enqueue_signal(sig)

            if self._firestore_watch is not None:
                self._firestore_watch.unsubscribe()
            self._firestore_watch = col_ref.on_snapshot(on_snapshot)
            self._firestore_status = f"Listening on /users/{uid[:8]}.../bot_signals"
            self.set_banner("info", self._firestore_status)
            return True, self._firestore_status
        except Exception as exc:
            msg = f"Firestore listener error: {scrub_text(str(exc))}"
            self._firestore_status = msg
            return False, msg

    def _update_firestore_status(
        self, signal_id: str, status: str, reason: str, broker_order_id: str = ""
    ) -> None:
        if self._firestore_db is None or not self.runner_config.firestore_user_uid.strip():
            return
        try:
            from firebase_admin import firestore as fb_firestore  # type: ignore

            doc_ref = (
                self._firestore_db.collection("users")
                .document(self.runner_config.firestore_user_uid.strip())
                .collection("bot_signals")
                .document(signal_id)
            )
            payload: Dict[str, Any] = {
                "status": status.upper(),
                "statusReason": scrub_text(reason)[:280],
                "updatedAt": fb_firestore.SERVER_TIMESTAMP,
            }
            if broker_order_id:
                payload["brokerOrderId"] = scrub_text(broker_order_id)[:120]
            doc_ref.update(payload)
        except Exception as exc:
            logger.warning("Failed updating Firestore signal status: %s", scrub_text(str(exc)))

    def _drain_queue_cancelled(self, reason: str) -> int:
        count = 0
        while True:
            try:
                sig = self._queue.get_nowait()
                self.store.record_trade_outcome(
                    signal_id=sig.signal_id,
                    strategy_name=sig.strategy_name,
                    symbol=sig.symbol,
                    side=sig.side,
                    lot_size=sig.lot_size,
                    status="CANCELLED",
                    gate="STOP_GATE",
                    reason=reason,
                    account_mode=self.browser.account_mode,
                    sl_price=sig.stop_loss_price,
                    tp_price=sig.take_profit_price,
                )
                self._update_firestore_status(sig.signal_id, "CANCELLED", reason)
                count += 1
            except queue.Empty:
                break
        return count

    def _worker_loop(self) -> None:
        while True:
            try:
                sig = self._queue.get(timeout=0.5)
            except queue.Empty:
                continue
            try:
                self.process_signal_now(sig)
            except Exception as exc:
                self.store.log_event("ERROR", "WORKER", scrub_text(str(exc)))
            time.sleep(0.05)

    def shutdown(self) -> None:
        try:
            if self._firestore_watch is not None:
                self._firestore_watch.unsubscribe()
        except Exception:
            pass
        self.browser.close()
        self.store.close()
