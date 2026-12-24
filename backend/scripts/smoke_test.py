#!/usr/bin/env python3
"""
Standalone live smoke-test script for verifying your rotated Exness Demo API credentials
against the official Exness Host Discovery v1.0.0 & Trader API v1.0.2 endpoints.

Usage:
  export EXNESS_API_KEY="exnsk-..."
  export EXNESS_SECRET_HEX="<128 hex chars>"
  export EXNESS_ACCOUNT_ID="21000216242"
  python scripts/smoke_test.py

Optional (ONLY if you want to place and confirm a real micro order on your demo account):
  python scripts/smoke_test.py --place-demo-trade XAUUSDm --side buy --volume 0.01
"""

from __future__ import annotations

import argparse
import asyncio
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.config import load_settings
from app.exness_service import ExnessApiService


async def main() -> int:
    parser = argparse.ArgumentParser(description="Exness API live smoke test (reads env vars only).")
    parser.add_argument("--place-demo-trade", metavar="INSTRUMENT", default="", help="Optional symbol to test order.")
    parser.add_argument("--side", choices=["buy", "sell"], default="buy")
    parser.add_argument("--volume", type=float, default=0.01)
    args = parser.parse_args()

    settings = load_settings()
    service = ExnessApiService(settings)
    try:
        print("1) Running official Exness diagnostics...")
        diag = await service.run_diagnostics()
        for check in diag.checks:
            status = "PASS" if check["ok"] else "FAIL"
            print(f"   [{status}] {check['name']}: {check['detail']}")
        if not diag.ok:
            print(f"\nDiagnostics FAILED: {diag.message}")
            return 1

        print("\n2) Fetching live balance & open positions snapshot...")
        bal = await service.get_balance()
        print(
            f"   Balance={bal.balance} {bal.currency}  Equity={bal.equity}  "
            f"Margin={bal.used_margin}  OpenPositions={len(bal.open_positions)}"
        )

        if args.place_demo_trade:
            print(f"\n3) Placing test {args.side.upper()} {args.volume} on {args.place_demo_trade}...")
            res = await service.place_market_order(
                side=args.side,
                instrument=args.place_demo_trade,
                volume=args.volume,
                comment="SmokeTest",
            )
            print(f"   Result: ok={res.ok} status={res.status} op={res.operation_id} msg={res.message}")
            if not res.ok:
                return 2

        print("\nALL SMOKE TESTS PASSED.")
        return 0
    finally:
        await service.aclose()


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
