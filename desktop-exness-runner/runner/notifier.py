"""Local desktop notifications with safe console fallback."""

from __future__ import annotations

import logging

from .safety import scrub_text

logger = logging.getLogger("exness_runner.notifier")


def notify_desktop(title: str, message: str) -> None:
    safe_title = scrub_text(title)[:80]
    safe_message = scrub_text(message)[:240]
    try:
        from plyer import notification  # type: ignore

        notification.notify(
            title=safe_title,
            message=safe_message,
            app_name="Side Candle Demo Runner",
            timeout=6,
        )
    except Exception:
        # Non-blocking fallback when plyer/OS notification daemon is unavailable.
        logger.info("[NOTIFY] %s — %s", safe_title, safe_message)
