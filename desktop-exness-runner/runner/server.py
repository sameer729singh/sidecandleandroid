"""Local HTTP + WebSocket controller for Trade with Exness (Demo).

Run on your PC (accessible to your phone on the same Wi-Fi with pairing token):
    uvicorn runner.server:app --host 0.0.0.0 --port 8787
"""

from __future__ import annotations

import asyncio
import json
import secrets
import socket
from pathlib import Path
from typing import Any, Dict, Optional

from fastapi import FastAPI, Header, HTTPException, Query, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import HTMLResponse, PlainTextResponse
from pydantic import BaseModel, Field

from .browser import ExnessBrowserController
from .safety import RunnerConfig, SelectorConfig, SignalInput, scrub_dict, verify_pairing_token
from .signal_listener import SignalCoordinator
from .storage import AuditStore

ROOT_DIR = Path(__file__).resolve().parent.parent
CONFIG_PATH = ROOT_DIR / "config.json"
SELECTORS_PATH = ROOT_DIR / "selectors.config.json"
UI_HTML_PATH = Path(__file__).resolve().parent / "ui" / "index.html"


def _load_json(path: Path, default: Dict[str, Any]) -> Dict[str, Any]:
    if not path.exists():
        return dict(default)
    with path.open("r", encoding="utf-8") as fh:
        return json.load(fh)


def _save_json(path: Path, data: Dict[str, Any]) -> None:
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def _detect_lan_ip() -> str:
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.settimeout(0.5)
        sock.connect(("8.8.8.8", 80))
        ip = sock.getsockname()[0]
        sock.close()
        return ip
    except Exception:
        return "127.0.0.1"


def _is_loopback_client(request: Request) -> bool:
    host = request.client.host if request.client else ""
    return host in {"127.0.0.1", "::1", "localhost"}


raw_cfg = _load_json(CONFIG_PATH, {})
if not str(raw_cfg.get("pairing_token", "")).strip():
    raw_cfg["pairing_token"] = secrets.token_urlsafe(9).replace("_", "").replace("-", "")[:12]
    _save_json(CONFIG_PATH, raw_cfg)

runner_cfg = RunnerConfig.from_dict(raw_cfg)
selector_cfg = SelectorConfig.from_dict(_load_json(SELECTORS_PATH, {"selectors": {}}))
audit_store = AuditStore(str(ROOT_DIR / runner_cfg.sqlite_path))
browser_ctrl = ExnessBrowserController(runner_cfg, selector_cfg)
coordinator = SignalCoordinator(
    runner_config=runner_cfg,
    selector_config=selector_cfg,
    store=audit_store,
    browser=browser_ctrl,
)
coordinator.set_banner("info", "Ready. Open http://127.0.0.1:8787 on this PC to sign in and pair your phone.")

app = FastAPI(title="Trade with Exness (Demo) — Local Desktop Companion", docs_url=None, redoc_url=None)


class IncomingSignalPayload(BaseModel):
    signalId: str = Field(..., min_length=4, max_length=128)
    strategyName: str = Field(default="SideCandleBot", min_length=1, max_length=80)
    symbol: str = Field(..., min_length=2, max_length=24)
    side: str = Field(..., min_length=3, max_length=4)
    candleTimestampMs: int = Field(default=0, ge=0)
    lotSize: float = Field(default=0.01, gt=0.0, le=100.0)
    stopLossPoints: Optional[float] = Field(default=0.0, ge=0.0)
    takeProfitPoints: Optional[float] = Field(default=0.0, ge=0.0)
    stopLossPrice: Optional[float] = Field(default=None, ge=0.0)
    takeProfitPrice: Optional[float] = Field(default=None, ge=0.0)
    source: str = Field(default="SIDE_CANDLE_ANDROID", max_length=64)
    createdAtEpochMs: int = Field(default=0, ge=0)


class SettingsUpdatePayload(BaseModel):
    exness_login_url: str | None = None
    host: str | None = None
    default_lot_size: float | None = None
    min_lot_size: float | None = None
    max_lot_size: float | None = None
    max_trades_per_day: int | None = None
    max_loss_per_day_usd: float | None = None
    allowed_symbols: list[str] | None = None
    one_open_position_per_symbol: bool | None = None
    confirmation_timeout_seconds: int | None = None


def _require_local_or_token(request: Request, x_pairing_token: Optional[str]) -> None:
    if _is_loopback_client(request):
        return
    if not verify_pairing_token(coordinator.runner_config.pairing_token, x_pairing_token or ""):
        raise HTTPException(status_code=401, detail="Invalid or missing pairing token.")


@app.get("/", response_class=HTMLResponse)
def serve_ui() -> HTMLResponse:
    if not UI_HTML_PATH.exists():
        raise HTTPException(status_code=404, detail="UI file missing.")
    return HTMLResponse(UI_HTML_PATH.read_text(encoding="utf-8"))


@app.get("/api/health")
def get_health(x_pairing_token: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    authorized = verify_pairing_token(coordinator.runner_config.pairing_token, x_pairing_token or "")
    st = coordinator.get_status()
    return {
        "ok": True,
        "authorized": authorized,
        "account_mode": st["account_mode"],
        "auto_trading": st["auto_trading"],
        "browser_open": st["browser_open"],
        "browser_minimized": st["browser_minimized"],
        "bridge_mode": "Direct Local HTTP/WebSocket",
    }


@app.get("/api/pairing-info")
def get_pairing_info(request: Request) -> Dict[str, Any]:
    # Only expose the pairing token to the desktop browser running on the PC itself.
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="Pairing token is only visible on the local PC browser.")
    ip = _detect_lan_ip()
    port = coordinator.runner_config.port
    return {
        "lan_url": f"http://{ip}:{port}",
        "localhost_url": f"http://127.0.0.1:{port}",
        "pairing_token": coordinator.runner_config.pairing_token,
    }


@app.post("/api/pairing-info/regenerate")
def regenerate_pairing_token(request: Request) -> Dict[str, Any]:
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="Only allowed from local PC browser.")
    new_token = secrets.token_urlsafe(9).replace("_", "").replace("-", "")[:12]
    data = coordinator.runner_config.to_safe_dict()
    data["pairing_token"] = new_token
    new_cfg = RunnerConfig.from_dict(data)
    _save_json(CONFIG_PATH, new_cfg.to_safe_dict())
    coordinator.update_configs(new_cfg, coordinator.selector_config)
    ip = _detect_lan_ip()
    return {
        "lan_url": f"http://{ip}:{new_cfg.port}",
        "localhost_url": f"http://127.0.0.1:{new_cfg.port}",
        "pairing_token": new_token,
    }


@app.post("/api/signals")
def receive_signal(
    payload: IncomingSignalPayload,
    x_pairing_token: Optional[str] = Header(default=None),
) -> Dict[str, Any]:
    # Direct signal injection always requires a valid pairing token.
    if not verify_pairing_token(coordinator.runner_config.pairing_token, x_pairing_token or ""):
        raise HTTPException(status_code=401, detail="Invalid or missing pairing token.")

    norm_side = payload.side.strip().upper()
    if norm_side not in {"BUY", "SELL"}:
        raise HTTPException(status_code=400, detail="Signal side must be BUY or SELL.")

    sig = SignalInput(
        signal_id=payload.signalId.strip(),
        strategy_name=payload.strategyName.strip(),
        symbol=payload.symbol.strip().upper(),
        side=norm_side,
        candle_timestamp_ms=payload.candleTimestampMs,
        lot_size=payload.lotSize,
        stop_loss_price=payload.stopLossPrice,
        take_profit_price=payload.takeProfitPrice,
        source=payload.source,
    )
    enqueued = coordinator.enqueue_signal(sig)
    if enqueued:
        return {"ok": True, "queued": True, "signalId": sig.signal_id, "message": "Queued on PC runner."}
    return {
        "ok": True,
        "queued": False,
        "signalId": sig.signal_id,
        "message": "Received & logged (Auto trading is currently OFF on PC).",
    }


@app.get("/api/status")
def get_status(request: Request, x_pairing_token: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    _require_local_or_token(request, x_pairing_token)
    status = scrub_dict(coordinator.get_status())
    status["bridge_mode"] = "Direct Local HTTP/WebSocket"
    status["lan_url"] = f"http://{_detect_lan_ip()}:{coordinator.runner_config.port}"
    return status


@app.websocket("/ws/status")
async def ws_status(websocket: WebSocket, token: str = Query(default="")) -> None:
    client_host = websocket.client.host if websocket.client else ""
    is_local = client_host in {"127.0.0.1", "::1", "localhost"}
    if not is_local and not verify_pairing_token(coordinator.runner_config.pairing_token, token):
        await websocket.close(code=4401)
        return
    await websocket.accept()
    try:
        while True:
            status = scrub_dict(coordinator.get_status())
            status["bridge_mode"] = "Direct Local HTTP/WebSocket"
            status["lan_url"] = f"http://{_detect_lan_ip()}:{coordinator.runner_config.port}"
            await websocket.send_json(status)
            await asyncio.sleep(2.0)
    except WebSocketDisconnect:
        return
    except Exception:
        return


@app.post("/api/sign-in")
def sign_in_exness(request: Request) -> Dict[str, Any]:
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="Control actions are only allowed on the local PC browser.")
    ok, msg = browser_ctrl.launch_visible_login()
    coordinator.set_banner("info" if ok else "error", msg)
    return {"ok": ok, "message": msg, "status": scrub_dict(coordinator.get_status())}


@app.post("/api/verify-demo")
def verify_demo(request: Request) -> Dict[str, Any]:
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="Control actions are only allowed on the local PC browser.")
    res = browser_ctrl.verify_demo_account(minimize_on_success=True)
    if res.ok:
        coordinator.set_banner("success", res.message)
    else:
        coordinator.stop_auto_trading(res.message)
        coordinator.set_banner("error", res.message)
    return {
        "ok": res.ok,
        "account_mode": res.account_mode,
        "minimized": res.minimized,
        "message": res.message,
        "status": scrub_dict(coordinator.get_status()),
    }


@app.post("/api/restore-browser")
def restore_browser(request: Request) -> Dict[str, Any]:
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="Control actions are only allowed on the local PC browser.")
    ok = browser_ctrl.restore_window()
    return {"ok": ok, "status": scrub_dict(coordinator.get_status())}


@app.post("/api/start-auto")
def start_auto(request: Request) -> Dict[str, Any]:
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="Control actions are only allowed on the local PC browser.")
    ok, msg = coordinator.start_auto_trading()
    return {"ok": ok, "message": msg, "status": scrub_dict(coordinator.get_status())}


@app.post("/api/stop-auto")
def stop_auto(request: Request, x_pairing_token: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    # Allow stopping from either the PC browser OR the paired Android phone!
    _require_local_or_token(request, x_pairing_token)
    cancelled = coordinator.stop_auto_trading("STOP AUTO TRADING pressed by user.")
    return {"ok": True, "cancelled": cancelled, "status": scrub_dict(coordinator.get_status())}


@app.post("/api/settings")
def save_settings(request: Request, payload: SettingsUpdatePayload) -> Dict[str, Any]:
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="Settings can only be edited on the local PC browser.")
    current = coordinator.runner_config.to_safe_dict()
    updates = {k: v for k, v in payload.model_dump().items() if v is not None}
    current.update(updates)
    new_cfg = RunnerConfig.from_dict(current)
    if new_cfg.min_lot_size > new_cfg.max_lot_size:
        raise HTTPException(status_code=400, detail="min_lot_size cannot exceed max_lot_size.")
    _save_json(CONFIG_PATH, new_cfg.to_safe_dict())
    fresh_selectors = SelectorConfig.from_dict(_load_json(SELECTORS_PATH, {"selectors": {}}))
    coordinator.update_configs(new_cfg, fresh_selectors)
    return {"ok": True, "status": scrub_dict(coordinator.get_status())}


@app.get("/api/history")
def get_history(
    request: Request,
    search: str = Query(default=""),
    status: str = Query(default="ALL"),
    limit: int = Query(default=200, ge=1, le=1000),
    x_pairing_token: Optional[str] = Header(default=None),
) -> Dict[str, Any]:
    _require_local_or_token(request, x_pairing_token)
    return {"items": audit_store.list_history(search=search, status_filter=status, limit=limit)}


@app.get("/api/events")
def get_events(
    request: Request,
    limit: int = Query(default=80, ge=1, le=500),
    x_pairing_token: Optional[str] = Header(default=None),
) -> Dict[str, Any]:
    _require_local_or_token(request, x_pairing_token)
    return {"items": audit_store.list_events(limit=limit)}


@app.get("/api/history/export.csv")
def export_history_csv(request: Request) -> PlainTextResponse:
    if not _is_loopback_client(request):
        raise HTTPException(status_code=403, detail="CSV export is only available from the local PC browser.")
    csv_text = audit_store.export_csv()
    return PlainTextResponse(
        content=csv_text,
        media_type="text/csv",
        headers={"Content-Disposition": 'attachment; filename="exness_demo_trade_history.csv"'},
    )


@app.on_event("shutdown")
def on_shutdown() -> None:
    coordinator.shutdown()
