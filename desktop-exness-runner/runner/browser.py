"""Playwright Chromium controller for manual Exness login and fail-closed Demo-only execution.

STRICT PRIVACY GUARANTEE:
- Never reads, captures, intercepts, saves, autofills, or logs passwords, OTPs,
  cookies, session tokens, or Authorization headers.
- Never performs coordinate clicks, fuzzy text guesses, or silent order retries.
- Minimizes the window ONLY after strict DEMO account verification passes.
"""

from __future__ import annotations

import logging
import threading
import time
from dataclasses import dataclass
from typing import Optional, Set

from .safety import RunnerConfig, SelectorConfig, SignalInput, scrub_text

logger = logging.getLogger("exness_runner.browser")


@dataclass
class VerificationResult:
    ok: bool
    account_mode: str  # "DEMO", "REAL", "UNKNOWN"
    message: str
    minimized: bool = False
    captcha_or_modal: bool = False
    logged_out: bool = False


@dataclass
class OrderExecutionResult:
    status: str  # "EXECUTED", "REJECTED", "UNCERTAIN"
    reason: str
    broker_order_id: str = ""
    open_symbols_after: Optional[Set[str]] = None


class ExnessBrowserController:
    """Thread-safe wrapper around a single visible Chromium session via Playwright."""

    def __init__(self, runner_config: RunnerConfig, selector_config: SelectorConfig) -> None:
        self._runner_config = runner_config
        self._selector_config = selector_config
        self._lock = threading.RLock()
        self._playwright = None
        self._browser = None
        self._context = None
        self._page = None
        self._cdp = None
        self._account_mode: str = "UNKNOWN"
        self._minimized: bool = False
        self._last_error: str = ""
        self._window_id: Optional[int] = None

    def update_configs(self, runner_config: RunnerConfig, selector_config: SelectorConfig) -> None:
        with self._lock:
            self._runner_config = runner_config
            self._selector_config = selector_config

    @property
    def account_mode(self) -> str:
        with self._lock:
            return self._account_mode

    @property
    def is_minimized(self) -> bool:
        with self._lock:
            return self._minimized

    @property
    def is_browser_open(self) -> bool:
        with self._lock:
            return self._page is not None and not self._page.is_closed()

    @property
    def last_error(self) -> str:
        with self._lock:
            return self._last_error

    def launch_visible_login(self, target_url: Optional[str] = None) -> tuple[bool, str]:
        """Launch a headed (visible) Chromium window at the official Exness login URL."""
        url = (target_url or self._runner_config.exness_login_url or "https://www.exness.com").strip()
        if not (url.startswith("https://") or url.startswith("file://")):
            return False, "Only HTTPS official URLs (or local file:// test fixtures) are allowed."

        with self._lock:
            try:
                from playwright.sync_api import sync_playwright  # type: ignore
            except ImportError:
                msg = (
                    "Playwright is not installed on this machine yet. "
                    "Run: pip install -r requirements.txt && playwright install chromium"
                )
                self._last_error = msg
                return False, msg

            try:
                if self._page is not None and not self._page.is_closed():
                    self._restore_window_locked()
                    self._page.goto(url, wait_until="domcontentloaded", timeout=30_000)
                    return True, "Brought existing Chromium window forward. Please sign in manually."

                self._playwright = sync_playwright().start()
                self._browser = self._playwright.chromium.launch(
                    headless=False,
                    args=["--start-maximized"],
                )
                self._context = self._browser.new_context(viewport=None)
                self._page = self._context.new_page()
                # Strictly attach NO request/response header/cookie loggers.
                self._cdp = self._context.new_cdp_session(self._page)
                try:
                    win_info = self._cdp.send("Browser.getWindowForTarget")
                    self._window_id = win_info.get("windowId")
                except Exception:
                    self._window_id = None

                self._page.goto(url, wait_until="domcontentloaded", timeout=30_000)
                self._account_mode = "UNKNOWN"
                self._minimized = False
                self._last_error = ""
                return True, (
                    "Visible Chromium window opened. Sign in manually (including 2FA/OTP/CAPTCHA), "
                    "select your DEMO account, then click 'I Have Signed In — Verify Demo'."
                )
            except Exception as exc:
                self._last_error = scrub_text(str(exc))
                return False, f"Could not launch Chromium: {self._last_error}"

    def verify_demo_account(self, *, minimize_on_success: bool = True) -> VerificationResult:
        """Strictly verify DEMO badge presence and REAL badge absence before minimizing."""
        with self._lock:
            if self._page is None or self._page.is_closed():
                self._account_mode = "UNKNOWN"
                return VerificationResult(
                    ok=False,
                    account_mode="UNKNOWN",
                    message="Browser window is not open. Click 'Sign In to Exness' first.",
                )

            missing = self._selector_config.missing_for_verify()
            if missing:
                self._account_mode = "UNKNOWN"
                self._restore_window_locked()
                msg = (
                    f"Missing required selectors in selectors.config.json: {', '.join(missing)}. "
                    "Run 'playwright codegen https://www.exness.com' and paste verified selectors first."
                )
                self._last_error = msg
                return VerificationResult(ok=False, account_mode="UNKNOWN", message=msg)

            try:
                page = self._page
                logged_out_sel = self._selector_config.get("logged_out_marker")
                if logged_out_sel and self._is_visible(page, logged_out_sel):
                    self._account_mode = "UNKNOWN"
                    self._restore_window_locked()
                    msg = "Browser appears logged out. Please sign in manually first."
                    self._last_error = msg
                    return VerificationResult(ok=False, account_mode="UNKNOWN", message=msg, logged_out=True)

                modal_sel = self._selector_config.get("captcha_or_modal")
                if modal_sel and self._is_visible(page, modal_sel):
                    self._account_mode = "UNKNOWN"
                    self._restore_window_locked()
                    msg = "CAPTCHA or blocking modal detected. Resolve it manually before verifying Demo mode."
                    self._last_error = msg
                    return VerificationResult(ok=False, account_mode="UNKNOWN", message=msg, captcha_or_modal=True)

                # Fail-closed check: REAL badge ALWAYS blocks auto trading immediately.
                real_sel = self._selector_config.get("real_badge")
                real_text_expected = self._selector_config.get("real_badge_expected_text") or "REAL"
                if self._is_visible(page, real_sel):
                    real_text = (page.locator(real_sel).first.inner_text(timeout=2000) or "").strip()
                    if real_text_expected.upper() in real_text.upper() or real_text != "":
                        self._account_mode = "REAL"
                        self._restore_window_locked()
                        msg = (
                            "SAFETY BLOCK: REAL account detected! Switch to your DEMO account "
                            "inside the browser. Auto trading stays OFF."
                        )
                        self._last_error = msg
                        return VerificationResult(ok=False, account_mode="REAL", message=msg)

                # Strict positive DEMO confirmation required.
                demo_sel = self._selector_config.get("demo_badge")
                demo_text_expected = self._selector_config.get("demo_badge_expected_text") or "DEMO"
                if not self._is_visible(page, demo_sel):
                    self._account_mode = "UNKNOWN"
                    self._restore_window_locked()
                    msg = (
                        "Could not confirm DEMO account badge on screen. "
                        "Verify you opened the Demo web terminal and that demo_badge matches."
                    )
                    self._last_error = msg
                    return VerificationResult(ok=False, account_mode="UNKNOWN", message=msg)

                demo_text = (page.locator(demo_sel).first.inner_text(timeout=2000) or "").strip()
                if demo_text_expected.upper() not in demo_text.upper():
                    self._account_mode = "UNKNOWN"
                    self._restore_window_locked()
                    msg = (
                        f"Demo badge text did not match expected '{demo_text_expected}'. "
                        "Keeping auto trading OFF for safety."
                    )
                    self._last_error = msg
                    return VerificationResult(ok=False, account_mode="UNKNOWN", message=msg)

                self._account_mode = "DEMO"
                self._last_error = ""
                minimized = False
                if minimize_on_success:
                    minimized = self._minimize_window_locked()
                return VerificationResult(
                    ok=True,
                    account_mode="DEMO",
                    message="DEMO account verified cleanly." + (" Browser minimized." if minimized else ""),
                    minimized=minimized,
                )
            except Exception as exc:
                self._account_mode = "UNKNOWN"
                self._restore_window_locked()
                msg = f"Verification error (fail-closed): {scrub_text(str(exc))}"
                self._last_error = msg
                return VerificationResult(ok=False, account_mode="UNKNOWN", message=msg)

    def read_open_symbols(self) -> Optional[Set[str]]:
        """Read currently open position symbols from verified DOM rows."""
        with self._lock:
            if self._page is None or self._page.is_closed():
                return None
            rows_sel = self._selector_config.get("open_positions_rows")
            if not rows_sel:
                return None
            sym_sel = self._selector_config.get("open_position_symbol_attr_or_selector")
            try:
                rows = self._page.locator(rows_sel)
                count = rows.count()
                symbols: Set[str] = set()
                for idx in range(count):
                    row = rows.nth(idx)
                    if sym_sel:
                        if sym_sel.startswith("data-"):
                            val = row.get_attribute(sym_sel) or ""
                        else:
                            val = row.locator(sym_sel).first.inner_text(timeout=1500)
                    else:
                        val = row.inner_text(timeout=1500)
                    token = (val or "").strip().upper().split()[0] if val else ""
                    if token:
                        symbols.add(token)
                return symbols
            except Exception as exc:
                logger.warning("Failed reading open positions: %s", scrub_text(str(exc)))
                return None

    def check_captcha_or_modal(self) -> bool:
        with self._lock:
            if self._page is None or self._page.is_closed():
                return False
            modal_sel = self._selector_config.get("captcha_or_modal")
            return bool(modal_sel) and self._is_visible(self._page, modal_sel)

    def execute_demo_order(self, signal: SignalInput, resolved_lot_size: float) -> OrderExecutionResult:
        """Execute a single order strictly on a verified DEMO terminal with zero blind clicks/retries."""
        with self._lock:
            verify = self.verify_demo_account(minimize_on_success=False)
            if not verify.ok or verify.account_mode != "DEMO":
                return OrderExecutionResult(status="REJECTED", reason=verify.message)

            missing_trade = self._selector_config.missing_for_trade()
            if missing_trade:
                self._restore_window_locked()
                return OrderExecutionResult(
                    status="REJECTED",
                    reason=f"Missing trade selectors in selectors.config.json: {', '.join(missing_trade)}.",
                )

            page = self._page
            assert page is not None
            before_symbols = self.read_open_symbols() or set()
            before_count = page.locator(self._selector_config.get("open_positions_rows")).count()

            try:
                # 1. Select exact symbol
                search_sel = self._selector_config.get("symbol_search")
                search_box = page.locator(search_sel).first
                search_box.wait_for(state="visible", timeout=5000)
                search_box.fill(signal.symbol.strip().upper())

                result_tmpl = self._selector_config.get("symbol_result_template")
                if result_tmpl:
                    target_sel = result_tmpl.replace("{symbol}", signal.symbol.strip().upper())
                    page.locator(target_sel).first.click(timeout=5000)

                # 2. Choose BUY or SELL side
                side_sel = (
                    self._selector_config.get("buy_button")
                    if signal.side.upper() == "BUY"
                    else self._selector_config.get("sell_button")
                )
                page.locator(side_sel).first.click(timeout=5000)

                # 3. Fill lot size
                lot_sel = self._selector_config.get("lot_input")
                page.locator(lot_sel).first.fill(f"{resolved_lot_size:.2f}", timeout=5000)

                # 4. Fill optional SL / TP only when selectors and positive prices exist
                sl_sel = self._selector_config.get("sl_input")
                if sl_sel and signal.stop_loss_price and signal.stop_loss_price > 0:
                    page.locator(sl_sel).first.fill(f"{signal.stop_loss_price}", timeout=5000)

                tp_sel = self._selector_config.get("tp_input")
                if tp_sel and signal.take_profit_price and signal.take_profit_price > 0:
                    page.locator(tp_sel).first.fill(f"{signal.take_profit_price}", timeout=5000)

                # 5. Click confirm (exact selector only — single attempt, NO blind retry!)
                confirm_sel = self._selector_config.get("confirm_button")
                page.locator(confirm_sel).first.click(timeout=5000)

            except Exception as exc:
                self._restore_window_locked()
                return OrderExecutionResult(
                    status="REJECTED",
                    reason=f"Order ticket interaction failed before confirmation: {scrub_text(str(exc))}",
                    open_symbols_after=before_symbols,
                )

            # 6. Wait for explicit confirmation toast OR new open-position row
            toast_sel = self._selector_config.get("confirmation_toast")
            rows_sel = self._selector_config.get("open_positions_rows")
            deadline = time.monotonic() + float(self._runner_config.confirmation_timeout_seconds)
            while time.monotonic() < deadline:
                try:
                    if toast_sel and self._is_visible(page, toast_sel):
                        toast_text = scrub_text(page.locator(toast_sel).first.inner_text(timeout=1500))
                        after_symbols = self.read_open_symbols() or (before_symbols | {signal.symbol.upper()})
                        return OrderExecutionResult(
                            status="EXECUTED",
                            reason=f"Confirmed on DEMO terminal: {toast_text or 'Order toast visible'}",
                            broker_order_id=f"DEMO_{signal.signal_id[-10:]}",
                            open_symbols_after=after_symbols,
                        )
                    after_count = page.locator(rows_sel).count()
                    if after_count > before_count:
                        after_symbols = self.read_open_symbols() or (before_symbols | {signal.symbol.upper()})
                        return OrderExecutionResult(
                            status="EXECUTED",
                            reason=f"Confirmed via new open position row ({before_count} -> {after_count}).",
                            broker_order_id=f"DEMO_{signal.signal_id[-10:]}",
                            open_symbols_after=after_symbols,
                        )
                except Exception:
                    pass
                time.sleep(0.25)

            # CRITICAL: Never retry an unconfirmed click — mark UNCERTAIN & restore window!
            self._restore_window_locked()
            return OrderExecutionResult(
                status="UNCERTAIN",
                reason=(
                    "Order click sent, but no confirmation toast or new open position appeared "
                    f"within {self._runner_config.confirmation_timeout_seconds}s. "
                    "Not retrying — check your Exness Demo terminal manually."
                ),
                open_symbols_after=self.read_open_symbols() or before_symbols,
            )

    def restore_window(self) -> bool:
        with self._lock:
            return self._restore_window_locked()

    def close(self) -> None:
        with self._lock:
            try:
                if self._context is not None:
                    self._context.close()
                if self._browser is not None:
                    self._browser.close()
                if self._playwright is not None:
                    self._playwright.stop()
            except Exception:
                pass
            finally:
                self._cdp = None
                self._page = None
                self._context = None
                self._browser = None
                self._playwright = None
                self._minimized = False
                self._account_mode = "UNKNOWN"

    def _minimize_window_locked(self) -> bool:
        if self._cdp is None or self._window_id is None:
            return False
        try:
            self._cdp.send(
                "Browser.setWindowBounds",
                {"windowId": self._window_id, "bounds": {"windowState": "minimized"}},
            )
            self._minimized = True
            return True
        except Exception as exc:
            logger.info("CDP minimize unavailable: %s", scrub_text(str(exc)))
            return False

    def _restore_window_locked(self) -> bool:
        if self._cdp is None or self._window_id is None:
            self._minimized = False
            return False
        try:
            self._cdp.send(
                "Browser.setWindowBounds",
                {"windowId": self._window_id, "bounds": {"windowState": "normal"}},
            )
            if self._page is not None and not self._page.is_closed():
                self._page.bring_to_front()
            self._minimized = False
            return True
        except Exception:
            self._minimized = False
            return False

    @staticmethod
    def _is_visible(page, selector: str) -> bool:
        try:
            loc = page.locator(selector).first
            return loc.count() > 0 and loc.is_visible()
        except Exception:
            return False
