"""Automated safety, audit, secret-scrubbing, and optional Playwright mock-HTML tests."""

from __future__ import annotations

import importlib.util
import sys
import unittest
from pathlib import Path
from typing import Optional, Set

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from runner.browser import ExnessBrowserController, OrderExecutionResult  # noqa: E402
from runner.safety import (  # noqa: E402
    RunnerConfig,
    SelectorConfig,
    SignalInput,
    evaluate_pre_order_gates,
    scrub_dict,
    scrub_text,
    verify_pairing_token,
)
from runner.signal_listener import SignalCoordinator  # noqa: E402
from runner.storage import AuditStore  # noqa: E402


def _complete_selectors() -> SelectorConfig:
    return SelectorConfig.from_dict(
        {
            "selectors": {
                "demo_badge": "#demo-badge",
                "demo_badge_expected_text": "DEMO",
                "real_badge": "#real-badge",
                "real_badge_expected_text": "REAL",
                "symbol_search": "#symbol-search",
                "symbol_result_template": '[data-symbol-option="{symbol}"]',
                "buy_button": "#btn-buy",
                "sell_button": "#btn-sell",
                "lot_input": "#lot-input",
                "sl_input": "#sl-input",
                "tp_input": "#tp-input",
                "confirm_button": "#confirm-btn",
                "open_positions_rows": ".open-pos-row",
                "open_position_symbol_attr_or_selector": "data-symbol",
                "confirmation_toast": "#toast",
                "captcha_or_modal": "#modal-overlay",
                "logged_out_marker": "",
            }
        }
    )


def _sample_signal(
    signal_id: str = "sig_001",
    symbol: str = "XAUUSD",
    side: str = "BUY",
    lot_size: float = 0.01,
    sl: Optional[float] = None,
    tp: Optional[float] = None,
    ref: Optional[float] = None,
) -> SignalInput:
    return SignalInput(
        signal_id=signal_id,
        strategy_name="HeikinAshiScalper",
        symbol=symbol,
        side=side,
        candle_timestamp_ms=1_700_000_000_000,
        lot_size=lot_size,
        stop_loss_price=sl,
        take_profit_price=tp,
        reference_price=ref,
    )


class _FakeBrowser:
    def __init__(self, mode: str = "DEMO", alive: bool = True, captcha: bool = False) -> None:
        self._mode = mode
        self._alive = alive
        self._captcha = captcha
        self.restored_count = 0
        self._open: Set[str] = set()

    @property
    def account_mode(self) -> str:
        return self._mode

    @property
    def is_browser_open(self) -> bool:
        return self._alive

    @property
    def is_minimized(self) -> bool:
        return self._mode == "DEMO"

    def update_configs(self, runner_config, selector_config) -> None:
        pass

    def read_open_symbols(self) -> Optional[Set[str]]:
        return set(self._open)

    def check_captcha_or_modal(self) -> bool:
        return self._captcha

    def restore_window(self) -> bool:
        self.restored_count += 1
        return True

    def execute_demo_order(self, signal: SignalInput, resolved_lot_size: float) -> OrderExecutionResult:
        self._open.add(signal.symbol.upper())
        return OrderExecutionResult(
            status="EXECUTED",
            reason="Fake confirmed",
            broker_order_id="DEMO_FAKE_1",
            open_symbols_after=set(self._open),
        )

    def close(self) -> None:
        self._alive = False


class SafetyGatesTest(unittest.TestCase):
    def setUp(self) -> None:
        self.cfg = RunnerConfig(
            default_lot_size=0.01,
            min_lot_size=0.01,
            max_lot_size=0.50,
            max_trades_per_day=2,
            max_loss_per_day_usd=50.0,
            allowed_symbols=["XAUUSD", "EURUSD"],
            one_open_position_per_symbol=True,
        )
        self.sels = _complete_selectors()

    def test_rejects_real_and_unknown_accounts(self) -> None:
        for mode in ("REAL", "UNKNOWN", ""):
            dec = evaluate_pre_order_gates(
                auto_trading_enabled=True,
                stop_requested=False,
                session_alive=True,
                account_mode=mode,
                captcha_or_modal_visible=False,
                selector_config=self.sels,
                runner_config=self.cfg,
                signal=_sample_signal(),
                already_processed_signal_ids=set(),
                open_symbols=set(),
                daily_trade_count=0,
                daily_realized_loss_usd=0.0,
            )
            self.assertFalse(dec.allowed, f"Mode {mode} must be blocked")
            self.assertEqual(dec.gate, "DEMO_GATE")

    def test_rejects_missing_selectors(self) -> None:
        blank_sels = SelectorConfig.from_dict({"selectors": {}})
        dec = evaluate_pre_order_gates(
            auto_trading_enabled=True,
            stop_requested=False,
            session_alive=True,
            account_mode="DEMO",
            captcha_or_modal_visible=False,
            selector_config=blank_sels,
            runner_config=self.cfg,
            signal=_sample_signal(),
            already_processed_signal_ids=set(),
            open_symbols=set(),
            daily_trade_count=0,
            daily_realized_loss_usd=0.0,
        )
        self.assertFalse(dec.allowed)
        self.assertEqual(dec.gate, "SELECTOR_GATE")

    def test_rejects_duplicate_open_symbol_and_daily_caps(self) -> None:
        dup = evaluate_pre_order_gates(
            auto_trading_enabled=True,
            stop_requested=False,
            session_alive=True,
            account_mode="DEMO",
            captcha_or_modal_visible=False,
            selector_config=self.sels,
            runner_config=self.cfg,
            signal=_sample_signal(signal_id="sig_dup"),
            already_processed_signal_ids={"sig_dup"},
            open_symbols=set(),
            daily_trade_count=0,
            daily_realized_loss_usd=0.0,
        )
        self.assertFalse(dup.allowed)
        self.assertEqual(dup.gate, "DEDUP_GATE")

        open_dup = evaluate_pre_order_gates(
            auto_trading_enabled=True,
            stop_requested=False,
            session_alive=True,
            account_mode="DEMO",
            captcha_or_modal_visible=False,
            selector_config=self.sels,
            runner_config=self.cfg,
            signal=_sample_signal(signal_id="sig_new"),
            already_processed_signal_ids=set(),
            open_symbols={"XAUUSD"},
            daily_trade_count=0,
            daily_realized_loss_usd=0.0,
        )
        self.assertFalse(open_dup.allowed)
        self.assertEqual(open_dup.gate, "OPEN_POS_GATE")

        max_trades = evaluate_pre_order_gates(
            auto_trading_enabled=True,
            stop_requested=False,
            session_alive=True,
            account_mode="DEMO",
            captcha_or_modal_visible=False,
            selector_config=self.sels,
            runner_config=self.cfg,
            signal=_sample_signal(signal_id="sig_cap"),
            already_processed_signal_ids=set(),
            open_symbols=set(),
            daily_trade_count=2,
            daily_realized_loss_usd=0.0,
        )
        self.assertFalse(max_trades.allowed)
        self.assertEqual(max_trades.gate, "DAILY_TRADES_GATE")

        max_loss = evaluate_pre_order_gates(
            auto_trading_enabled=True,
            stop_requested=False,
            session_alive=True,
            account_mode="DEMO",
            captcha_or_modal_visible=False,
            selector_config=self.sels,
            runner_config=self.cfg,
            signal=_sample_signal(signal_id="sig_loss"),
            already_processed_signal_ids=set(),
            open_symbols=set(),
            daily_trade_count=0,
            daily_realized_loss_usd=50.0,
        )
        self.assertFalse(max_loss.allowed)
        self.assertEqual(max_loss.gate, "DAILY_LOSS_GATE")

    def test_validates_lot_bounds_and_sl_tp_direction(self) -> None:
        bad_lot = evaluate_pre_order_gates(
            auto_trading_enabled=True,
            stop_requested=False,
            session_alive=True,
            account_mode="DEMO",
            captcha_or_modal_visible=False,
            selector_config=self.sels,
            runner_config=self.cfg,
            signal=_sample_signal(lot_size=2.0),
            already_processed_signal_ids=set(),
            open_symbols=set(),
            daily_trade_count=0,
            daily_realized_loss_usd=0.0,
        )
        self.assertFalse(bad_lot.allowed)
        self.assertEqual(bad_lot.gate, "LOT_GATE")

        bad_sl = evaluate_pre_order_gates(
            auto_trading_enabled=True,
            stop_requested=False,
            session_alive=True,
            account_mode="DEMO",
            captcha_or_modal_visible=False,
            selector_config=self.sels,
            runner_config=self.cfg,
            signal=_sample_signal(side="BUY", sl=2700.0, ref=2650.0),
            already_processed_signal_ids=set(),
            open_symbols=set(),
            daily_trade_count=0,
            daily_realized_loss_usd=0.0,
        )
        self.assertFalse(bad_sl.allowed)
        self.assertEqual(bad_sl.gate, "SLTP_GATE")

    def test_secret_scrubber_strips_credentials(self) -> None:
        raw_log = "password=super_secret_pw otp=123456 Bearer abcdef123456 exnsk-fake0000cookie"
        cleaned = scrub_text(raw_log)
        self.assertNotIn("super_secret_pw", cleaned)
        self.assertNotIn("123456", cleaned)
        self.assertNotIn("abcdef123456", cleaned)
        self.assertNotIn("exnsk-fake0000cookie", cleaned)

        cleaned_dict = scrub_dict(
            {
                "symbol": "XAUUSD",
                "password": "pw",
                "otp": "999999",
                "cookie": "sid=xyz",
                "authorization": "Bearer token123",
            }
        )
        self.assertEqual(cleaned_dict["symbol"], "XAUUSD")
        self.assertEqual(cleaned_dict["password"], "[REDACTED]")
        self.assertEqual(cleaned_dict["otp"], "[REDACTED]")
        self.assertEqual(cleaned_dict["cookie"], "[REDACTED]")
        self.assertEqual(cleaned_dict["authorization"], "[REDACTED]")

    def test_pairing_token_verification_and_redaction(self) -> None:
        self.assertTrue(verify_pairing_token("AbC123xyz999", "AbC123xyz999"))
        self.assertTrue(verify_pairing_token("AbC123xyz999", " AbC123xyz999 "))
        self.assertFalse(verify_pairing_token("AbC123xyz999", "wrong"))
        self.assertFalse(verify_pairing_token("", "anything"))
        self.assertFalse(verify_pairing_token("AbC123xyz999", ""))
        scrubbed = scrub_dict({"pairing_token": "AbC123xyz999", "host": "0.0.0.0"})
        self.assertEqual(scrubbed["pairing_token"], "[REDACTED]")
        self.assertEqual(scrubbed["host"], "0.0.0.0")


class CoordinatorAndStorageTest(unittest.TestCase):
    def setUp(self) -> None:
        self.cfg = RunnerConfig(
            default_lot_size=0.01,
            min_lot_size=0.01,
            max_lot_size=0.50,
            max_trades_per_day=5,
            max_loss_per_day_usd=100.0,
            allowed_symbols=["XAUUSD", "EURUSD"],
        )
        self.sels = _complete_selectors()
        self.store = AuditStore(":memory:")

    def tearDown(self) -> None:
        self.store.close()

    def test_uncertain_order_pauses_auto_trading_without_retry(self) -> None:
        fake_browser = _FakeBrowser(mode="DEMO")
        calls = {"count": 0}

        def uncertain_exec(sig: SignalInput, lot: float) -> OrderExecutionResult:
            calls["count"] += 1
            return OrderExecutionResult(status="UNCERTAIN", reason="Toast timeout")

        coord = SignalCoordinator(
            runner_config=self.cfg,
            selector_config=self.sels,
            store=self.store,
            browser=fake_browser,  # type: ignore[arg-type]
            order_executor=uncertain_exec,
        )
        ok, _ = coord.start_auto_trading()
        self.assertTrue(ok)
        res = coord.process_signal_now(_sample_signal(signal_id="sig_unc"))
        self.assertEqual(res["status"], "UNCERTAIN")
        self.assertEqual(calls["count"], 1, "Must NEVER retry an unconfirmed order")
        self.assertFalse(coord.auto_trading, "Must auto-pause after UNCERTAIN order")
        self.assertGreaterEqual(fake_browser.restored_count, 1)

    def test_stop_auto_trading_cancels_queued_signals_without_closing_open_symbols(self) -> None:
        fake_browser = _FakeBrowser(mode="DEMO")
        fake_browser._open.add("EURUSD")
        self.store.sync_open_symbols({"EURUSD"})

        coord = SignalCoordinator(
            runner_config=self.cfg,
            selector_config=self.sels,
            store=self.store,
            browser=fake_browser,  # type: ignore[arg-type]
        )
        coord.start_auto_trading()
        cancelled = coord.stop_auto_trading("User hit STOP")
        self.assertEqual(cancelled, 0)
        self.assertFalse(coord.auto_trading)
        self.assertIn("EURUSD", self.store.get_open_symbols(), "STOP must NOT close open trades")

        # Subsequent signal must be skipped safely
        enqueued = coord.enqueue_signal(_sample_signal(signal_id="sig_after_stop"))
        self.assertFalse(enqueued)
        history = self.store.list_history()
        self.assertEqual(history[0]["status"], "SKIPPED")

        csv_data = self.store.export_csv()
        self.assertIn("sig_after_stop", csv_data)
        self.assertIn("SKIPPED", csv_data)


@unittest.skipUnless(importlib.util.find_spec("playwright") is not None, "Playwright not installed in this container")
class PlaywrightMockTerminalTest(unittest.TestCase):
    def test_demo_verified_real_blocked_and_missing_toast_uncertain(self) -> None:
        fixture_url = (ROOT / "tests" / "mock_terminal.html").resolve().as_uri()
        cfg = RunnerConfig(
            exness_login_url=fixture_url,
            confirmation_timeout_seconds=1,
            allowed_symbols=["XAUUSD", "EURUSD"],
        )
        sels = _complete_selectors()
        ctrl = ExnessBrowserController(cfg, sels)
        try:
            ok, _ = ctrl.launch_visible_login(fixture_url)
            self.assertTrue(ok)
            res = ctrl.verify_demo_account(minimize_on_success=False)
            self.assertTrue(res.ok)
            self.assertEqual(res.account_mode, "DEMO")

            # Execute confirmed mock order
            order = ctrl.execute_demo_order(_sample_signal(signal_id="sig_pw_1"), 0.01)
            self.assertEqual(order.status, "EXECUTED")

            # Switch mock terminal to REAL -> strictly blocked
            ctrl._page.evaluate("setMode('REAL')")  # type: ignore[union-attr]
            real_res = ctrl.verify_demo_account(minimize_on_success=False)
            self.assertFalse(real_res.ok)
            self.assertEqual(real_res.account_mode, "REAL")

            # Back to DEMO with confirmation suppressed -> UNCERTAIN
            ctrl._page.evaluate("setMode('DEMO'); window.__suppressConfirm = true;")  # type: ignore[union-attr]
            unc = ctrl.execute_demo_order(_sample_signal(signal_id="sig_pw_2", symbol="EURUSD"), 0.01)
            self.assertEqual(unc.status, "UNCERTAIN")
        finally:
            ctrl.close()


if __name__ == "__main__":
    unittest.main()
