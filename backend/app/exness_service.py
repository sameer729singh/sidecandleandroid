"""Async Exness Host Discovery v1.0.0 & Trader API v1.0.2 service layer."""

from __future__ import annotations

import asyncio
import json
import logging
import re
import time
from decimal import Decimal, ROUND_HALF_UP
from typing import Any
from urllib.parse import urlparse

import httpx

from app.config import Settings
from app.errors import ExnessUpstreamError, describe_exness_error
from app.models import (
    AccountInfoDto,
    BalanceResponse,
    ConnectionStatusResponse,
    DealDto,
    DiagnosticsResponse,
    OrderDto,
    OrderExecutionResponse,
    PositionDto,
    QuoteDto,
)
from app.security import (
    generate_idempotency_key,
    is_valid_account_id,
    is_valid_idempotency_key,
    scrub_secrets,
    sign_exness_request,
    validate_remote_https_url,
    validate_secret_key_hex128,
)

logger = logging.getLogger("sidecandle.exness")


def _decimal_str(value: Any) -> str:
    try:
        d = Decimal(str(value).strip())
        return format(d.normalize(), "f")
    except Exception:
        return str(value).strip()


def _normalize_base_symbol(symbol: str) -> str:
    return re.sub(r"[MCZ]$", "", symbol.strip().upper())


def _resolve_instrument(requested: str, available: list[str]) -> str:
    clean = requested.strip()
    if not available:
        return clean
    for sym in available:
        if sym.lower() == clean.lower():
            return sym
    req_base = _normalize_base_symbol(clean)
    for sym in available:
        if _normalize_base_symbol(sym) == req_base:
            return sym
    return clean


def _extract_host(url: str) -> str:
    if not url:
        return ""
    parsed = urlparse(url)
    return parsed.hostname or url


class ExnessApiService:
    """Thread-safe async Exness API service keeping credentials strictly server-side."""

    def __init__(self, settings: Settings, http_client: httpx.AsyncClient | None = None) -> None:
        self.settings = settings
        self._external_client = http_client is not None
        self._client = http_client or httpx.AsyncClient(
            timeout=httpx.Timeout(settings.http_timeout_seconds),
            verify=True,
            follow_redirects=False,
        )
        self._cached_access_point: str = ""
        self._cached_gateway_host: str = ""
        self._cached_ap_at: float = 0.0
        self._cached_instruments: list[str] = []
        self._last_verified_at_ms: int = 0
        self._last_latency_ms: int = 0
        self._last_error_code: str = ""
        self._last_message: str = "Not connected yet."
        self._last_account_info: AccountInfoDto | None = None
        self._last_balance: BalanceResponse | None = None
        self._verified_connected: bool = False
        self._idempotency_results: dict[str, OrderExecutionResponse] = {}
        self._lock = asyncio.Lock()

    async def aclose(self) -> None:
        if not self._external_client:
            await self._client.aclose()

    def _check_config_and_keys(self) -> tuple[bool, bool, bool, str]:
        config_present = self.settings.is_exness_configured
        acct_valid = is_valid_account_id(self.settings.exness_account_id) if self.settings.exness_account_id else False
        if not config_present:
            return (
                False,
                acct_valid,
                False,
                "Server missing EXNESS_API_KEY, EXNESS_SECRET_HEX, or EXNESS_ACCOUNT_ID environment variables.",
            )
        if not acct_valid:
            return False, False, False, "EXNESS_ACCOUNT_ID must be 1–20 decimal digits."
        key_ok, key_msg = validate_secret_key_hex128(self.settings.exness_secret_hex)
        if not key_ok:
            return True, True, False, key_msg
        return True, True, True, "Configuration and Ed25519 key pair validated."

    def _is_ap_cache_valid(self) -> bool:
        if not self._cached_access_point:
            return False
        age = time.monotonic() - self._cached_ap_at
        return 0 <= age < self.settings.access_point_ttl_seconds

    def _parse_error(self, response: httpx.Response) -> ExnessUpstreamError:
        retry_after = 0
        ra_raw = response.headers.get("Retry-After", "").strip()
        if ra_raw.isdigit():
            retry_after = int(ra_raw)

        code = 0
        name = ""
        desc = ""
        try:
            body = response.json()
            if isinstance(body, dict):
                code = int(body.get("code") or 0)
                name = str(body.get("error_message") or body.get("error") or "")
                desc = str(body.get("description") or body.get("message") or "")
        except Exception:
            desc = scrub_secrets((response.text or "")[:200])

        return ExnessUpstreamError(
            http_status=response.status_code,
            error_code=code,
            error_name=name,
            description=scrub_secrets(desc),
            retry_after_seconds=retry_after,
        )

    async def _signed_request(
        self,
        base_url: str,
        method: str,
        path_and_query: str,
        body_bytes: bytes = b"",
        idempotency_key: str = "",
    ) -> dict[str, Any] | list[Any]:
        safe_base = validate_remote_https_url(base_url)
        signed = sign_exness_request(
            api_key=self.settings.exness_api_key,
            secret_hex=self.settings.exness_secret_hex,
            method=method,
            path_and_query=path_and_query,
            body_bytes=body_bytes,
            idempotency_key=idempotency_key,
        )
        headers = dict(signed.headers)
        headers["Accept"] = "application/json"
        if body_bytes:
            headers["Content-Type"] = "application/json"

        url = f"{safe_base}{path_and_query}"
        response = await self._client.request(
            method=method.upper(),
            url=url,
            content=body_bytes if body_bytes else None,
            headers=headers,
        )
        if response.status_code >= 400:
            raise self._parse_error(response)
        if not response.content:
            return {}
        return response.json()

    async def discover_access_point(self, force: bool = False) -> tuple[str, str]:
        if not force and self._is_ap_cache_valid():
            return self._cached_access_point, self._cached_gateway_host

        acct_id = self.settings.exness_account_id
        path_and_query = f"/v1/trading/access-point?account_id={acct_id}"

        candidates: list[str] = []
        for raw_host in (self.settings.exness_primary_gateway, self.settings.exness_fallback_gateway):
            if not raw_host.strip():
                continue
            normalized = validate_remote_https_url(raw_host)
            if normalized not in candidates:
                candidates.append(normalized)

        last_err: Exception | None = None
        for base_url in candidates:
            host_name = _extract_host(base_url)
            try:
                data = await self._signed_request(base_url, "GET", path_and_query)
                if not isinstance(data, dict) or not data.get("access_point"):
                    raise ExnessUpstreamError(
                        http_status=502,
                        error_name="INVALID_DISCOVERY_RESPONSE",
                        description="Exness Host Discovery response omitted access_point.",
                    )
                ap_url = validate_remote_https_url(str(data["access_point"]))
                self._cached_access_point = ap_url
                self._cached_gateway_host = host_name
                self._cached_ap_at = time.monotonic()
                return ap_url, host_name
            except ExnessUpstreamError as err:
                last_err = err
                # Fail over only for 5xx/429 upstream errors; stop immediately on auth/param rejection
                if err.http_status not in (429, 500, 502, 503, 504):
                    raise
            except (httpx.RequestError, ValueError) as exc:
                last_err = exc
                logger.warning("Host discovery failed on %s: %s", host_name, type(exc).__name__)
                continue

        if last_err is not None:
            raise last_err
        raise RuntimeError("No valid Exness Gateway hosts configured.")

    async def _fetch_account_info(self, ap_url: str) -> AccountInfoDto:
        acct_id = self.settings.exness_account_id
        data = await self._signed_request(ap_url, "GET", f"/v1/configuration/accounts/{acct_id}/account")
        if not isinstance(data, dict):
            raise ExnessUpstreamError(502, error_name="INVALID_ACCOUNT_RESPONSE")
        settings = data.get("settings") if isinstance(data.get("settings"), dict) else {}
        trade_mode = str(settings.get("trade_mode") or "unknown")
        account_status = str(settings.get("account_status") or "unknown")
        can_trade = trade_mode.lower() == "enabled" and account_status.lower() not in ("disabled", "close_only")
        return AccountInfoDto(
            account_id=str(data.get("account_id") or acct_id),
            account_name=str(data.get("account_name") or ""),
            create_date=str(data.get("create_date") or ""),
            currency=str(settings.get("currency") or ""),
            leverage=str(settings.get("leverage") or ""),
            margin_call_level=str(settings.get("margin_call_level") or ""),
            stopout_level=str(settings.get("stopout_level") or ""),
            trade_mode=trade_mode,
            account_status=account_status,
            execution_mode=str(settings.get("execution_mode") or "unknown"),
            can_trade=can_trade,
        )

    async def _fetch_snapshot(self, ap_url: str, account_info: AccountInfoDto | None) -> BalanceResponse:
        acct_id = self.settings.exness_account_id
        data = await self._signed_request(ap_url, "GET", f"/v1/trading/accounts/{acct_id}/snapshot")
        if not isinstance(data, dict):
            raise ExnessUpstreamError(502, error_name="INVALID_SNAPSHOT_RESPONSE")

        state = data.get("account_state") if isinstance(data.get("account_state"), dict) else {}
        bal_str = str(state.get("balance") or "0.00")
        eq_str = str(state.get("equity") or "0.00")
        margin_str = str(state.get("used_margin") or "0.00")
        free_margin_raw = state.get("free_margin")
        try:
            pnl = (Decimal(eq_str) - Decimal(bal_str)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
            pnl_str = str(pnl)
        except Exception:
            pnl_str = "0.00"
        if free_margin_raw is not None and str(free_margin_raw).strip() != "":
            free_margin_str = str(free_margin_raw)
        else:
            try:
                fm = (Decimal(eq_str) - Decimal(margin_str)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
                free_margin_str = str(fm)
            except Exception:
                free_margin_str = "0.00"

        raw_positions = data.get("positions") if isinstance(data.get("positions"), list) else []
        positions = [
            PositionDto(
                position_id=str(p.get("position_id") or ""),
                instrument=str(p.get("instrument") or ""),
                direction=str(p.get("direction") or p.get("side") or ""),
                volume=str(p.get("volume") or ""),
                initial_volume=str(p.get("initial_volume") or p.get("volume") or ""),
                open_price=str(p.get("open_price") or ""),
                current_price=str(p.get("current_price") or ""),
                stop_loss_price=str(p.get("stop_loss_price") or ""),
                take_profit_price=str(p.get("take_profit_price") or ""),
                profit=str(p.get("profit") or p.get("unrealized_pnl") or "0.00"),
                state=str(p.get("state") or "open"),
                create_time=str(p.get("create_time") or ""),
                comment=str(p.get("comment") or ""),
            )
            for p in raw_positions
            if isinstance(p, dict)
        ]

        raw_orders = data.get("orders") if isinstance(data.get("orders"), list) else []
        orders = [
            OrderDto(
                order_id=str(o.get("order_id") or ""),
                instrument=str(o.get("instrument") or ""),
                order_type=str(o.get("order_type") or ""),
                side=str(o.get("side") or o.get("direction") or ""),
                volume=str(o.get("volume") or ""),
                price=str(o.get("price") or ""),
                state=str(o.get("state") or ""),
                create_time=str(o.get("create_time") or ""),
            )
            for o in raw_orders
            if isinstance(o, dict)
        ]

        return BalanceResponse(
            connected=True,
            account_id=acct_id,
            currency=account_info.currency if account_info else "",
            leverage=account_info.leverage if account_info else "",
            balance=bal_str,
            equity=eq_str,
            used_margin=margin_str,
            free_margin=free_margin_str,
            unrealized_pnl=pnl_str,
            open_positions=positions,
            active_orders=orders,
            synced_at_ms=int(time.time() * 1000),
        )

    async def _fetch_instruments(self, ap_url: str) -> list[str]:
        acct_id = self.settings.exness_account_id
        data = await self._signed_request(ap_url, "GET", f"/v1/configuration/accounts/{acct_id}/instruments")
        items: list[Any]
        if isinstance(data, list):
            items = data
        elif isinstance(data, dict):
            raw = data.get("instruments") or data.get("items") or []
            items = raw if isinstance(raw, list) else []
        else:
            items = []

        out: list[str] = []
        for elem in items:
            if isinstance(elem, str) and elem.strip():
                out.append(elem.strip())
            elif isinstance(elem, dict):
                name = str(elem.get("instrument") or elem.get("name") or "").strip()
                if name:
                    out.append(name)
        return out

    async def connect(self, force_rediscover: bool = True) -> ConnectionStatusResponse:
        async with self._lock:
            start = time.monotonic()
            cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
            if not (cfg_ok and acct_ok and key_ok):
                self._verified_connected = False
                self._last_error_code = "BACKEND_NOT_CONFIGURED"
                self._last_message = cfg_msg
                return ConnectionStatusResponse(
                    connected=False,
                    configured=cfg_ok,
                    exness_authenticated=False,
                    account_id=self.settings.exness_account_id,
                    masked_api_key=self.settings.masked_api_key(),
                    error_code="BACKEND_NOT_CONFIGURED",
                    message=cfg_msg,
                )

            try:
                ap_url, gw_host = await self.discover_access_point(force=force_rediscover)
                info = await self._fetch_account_info(ap_url)
                balance = await self._fetch_snapshot(ap_url, info)
                try:
                    instruments = await self._fetch_instruments(ap_url)
                    if instruments:
                        self._cached_instruments = instruments
                except Exception:
                    instruments = self._cached_instruments

                latency_ms = int((time.monotonic() - start) * 1000)
                self._verified_connected = True
                self._last_account_info = info
                self._last_balance = balance
                self._last_latency_ms = latency_ms
                self._last_verified_at_ms = int(time.time() * 1000)
                self._last_error_code = ""
                self._last_message = (
                    f"Verified with Exness via {gw_host} · {info.account_status} / {info.trade_mode} ({latency_ms}ms)."
                )
                return ConnectionStatusResponse(
                    connected=True,
                    configured=True,
                    exness_authenticated=True,
                    account_id=info.account_id,
                    masked_api_key=self.settings.masked_api_key(),
                    gateway_host=gw_host,
                    access_point_host=_extract_host(ap_url),
                    account_info=info,
                    balance=balance,
                    instruments_count=len(instruments),
                    available_instruments=instruments[:100],
                    latency_ms=latency_ms,
                    last_verified_at_ms=self._last_verified_at_ms,
                    message=self._last_message,
                )
            except ExnessUpstreamError as err:
                self._verified_connected = False
                self._last_error_code = err.error_name or f"HTTP_{err.http_status}"
                self._last_message = err.user_message
                latency_ms = int((time.monotonic() - start) * 1000)
                return ConnectionStatusResponse(
                    connected=False,
                    configured=True,
                    exness_authenticated=False,
                    account_id=self.settings.exness_account_id,
                    masked_api_key=self.settings.masked_api_key(),
                    gateway_host=self._cached_gateway_host,
                    access_point_host=_extract_host(self._cached_access_point),
                    latency_ms=latency_ms,
                    error_code=self._last_error_code,
                    message=err.user_message,
                )
            except Exception as exc:
                self._verified_connected = False
                self._last_error_code = "CONNECTION_ERROR"
                msg = scrub_secrets(f"Failed to reach Exness API: {type(exc).__name__}")
                self._last_message = msg
                return ConnectionStatusResponse(
                    connected=False,
                    configured=True,
                    exness_authenticated=False,
                    account_id=self.settings.exness_account_id,
                    masked_api_key=self.settings.masked_api_key(),
                    error_code="CONNECTION_ERROR",
                    message=msg,
                )

    async def get_status(self) -> ConnectionStatusResponse:
        # Always verify truthfully if never verified yet or cached AP expired
        if not self._verified_connected or not self._is_ap_cache_valid():
            return await self.connect(force_rediscover=False)
        return ConnectionStatusResponse(
            connected=self._verified_connected,
            configured=self.settings.is_exness_configured,
            exness_authenticated=self._verified_connected,
            account_id=self.settings.exness_account_id,
            masked_api_key=self.settings.masked_api_key(),
            gateway_host=self._cached_gateway_host,
            access_point_host=_extract_host(self._cached_access_point),
            account_info=self._last_account_info,
            balance=self._last_balance,
            instruments_count=len(self._cached_instruments),
            available_instruments=self._cached_instruments[:100],
            latency_ms=self._last_latency_ms,
            last_verified_at_ms=self._last_verified_at_ms,
            error_code=self._last_error_code,
            message=self._last_message,
        )

    async def get_balance(self) -> BalanceResponse:
        cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
        if not (cfg_ok and acct_ok and key_ok):
            raise ExnessUpstreamError(503, error_name="BACKEND_NOT_CONFIGURED", description=cfg_msg)
        ap_url, _ = await self.discover_access_point(force=False)
        info = self._last_account_info or await self._fetch_account_info(ap_url)
        balance = await self._fetch_snapshot(ap_url, info)
        self._last_account_info = info
        self._last_balance = balance
        self._verified_connected = True
        self._last_verified_at_ms = balance.synced_at_ms
        return balance

    async def _poll_operation(self, ap_url: str, operation_id: str) -> tuple[str, str, str]:
        """Polls GET /operations/{operation_id} until terminal status or poll budget exhausted."""
        acct_id = self.settings.exness_account_id
        for attempt in range(self.settings.operation_poll_attempts):
            if attempt > 0:
                await asyncio.sleep(self.settings.operation_poll_delay_seconds)
            try:
                data = await self._signed_request(
                    ap_url,
                    "GET",
                    f"/v1/trading/accounts/{acct_id}/operations/{operation_id}",
                )
            except ExnessUpstreamError:
                continue
            if not isinstance(data, dict):
                continue
            st = str(data.get("status") or "pending").lower()
            if st in ("confirmed", "rejected", "failed"):
                err_code = str(data.get("error_code") or "")
                err_msg = str(data.get("error_message") or "")
                return st, err_code, err_msg
        return "pending", "", ""

    async def place_market_order(
        self,
        side: str,
        instrument: str,
        volume: float,
        stop_loss_price: float | None = None,
        take_profit_price: float | None = None,
        comment: str = "SideCandle",
        idempotency_key: str | None = None,
    ) -> OrderExecutionResponse:
        cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
        if not (cfg_ok and acct_ok and key_ok):
            raise ExnessUpstreamError(503, error_name="BACKEND_NOT_CONFIGURED", description=cfg_msg)

        clean_side = side.strip().lower()
        if clean_side not in ("buy", "sell"):
            raise ValueError("side must be 'buy' or 'sell'.")

        key = (idempotency_key or "").strip()
        if key:
            if not is_valid_idempotency_key(key):
                raise ValueError("idempotency_key must match [A-Za-z0-9._~-]{5,128}.")
            if key in self._idempotency_results:
                return self._idempotency_results[key]
        else:
            key = generate_idempotency_key("ord")

        ap_url, _ = await self.discover_access_point(force=False)
        resolved_inst = _resolve_instrument(instrument, self._cached_instruments)
        vol_str = _decimal_str(volume)

        payload: dict[str, Any] = {
            "instrument": resolved_inst,
            "side": clean_side,
            "volume": vol_str,
        }
        if stop_loss_price is not None:
            payload["stop_loss_price"] = _decimal_str(stop_loss_price)
        if take_profit_price is not None:
            payload["take_profit_price"] = _decimal_str(take_profit_price)
        if comment:
            payload["comment"] = comment[:31]

        body_bytes = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        acct_id = self.settings.exness_account_id
        ack = await self._signed_request(
            ap_url,
            "POST",
            f"/v1/trading/accounts/{acct_id}/positions",
            body_bytes=body_bytes,
            idempotency_key=key,
        )
        op_id = str(ack.get("operation_id") or "") if isinstance(ack, dict) else ""

        final_status = "pending"
        err_code = ""
        err_msg = ""
        if op_id:
            final_status, err_code, err_msg = await self._poll_operation(ap_url, op_id)

        updated_balance: BalanceResponse | None = None
        try:
            updated_balance = await self._fetch_snapshot(ap_url, self._last_account_info)
            self._last_balance = updated_balance
        except Exception:
            pass

        ack_pos_id = str(ack.get("position_id") or ack.get("order_id") or "") if isinstance(ack, dict) else ""
        if not ack_pos_id and updated_balance and updated_balance.open_positions:
            # Best-effort match to newest matching position if Exness omitted position_id in ack
            matched = [p for p in updated_balance.open_positions if p.instrument.upper() == resolved_inst.upper() and p.direction.lower() == clean_side]
            if len(matched) == 1:
                ack_pos_id = matched[0].position_id

        if final_status == "confirmed":
            resp = OrderExecutionResponse(
                ok=True,
                status="confirmed",
                operation_id=op_id,
                position_id=ack_pos_id,
                idempotency_key=key,
                instrument=resolved_inst,
                side=clean_side.upper(),
                volume=vol_str,
                message=f"{clean_side.upper()} {vol_str} {resolved_inst} confirmed by Exness.",
                balance=updated_balance,
            )
        elif final_status in ("rejected", "failed"):
            code_num = int(err_code) if err_code.isdigit() else 0
            friendly = describe_exness_error(200, code=code_num, error_name=err_msg or err_code)
            resp = OrderExecutionResponse(
                ok=False,
                status=final_status,
                operation_id=op_id,
                position_id=ack_pos_id,
                idempotency_key=key,
                instrument=resolved_inst,
                side=clean_side.upper(),
                volume=vol_str,
                error_code=err_code or err_msg,
                message=friendly,
                balance=updated_balance,
            )
        else:
            resp = OrderExecutionResponse(
                ok=True,
                status="pending",
                operation_id=op_id,
                position_id=ack_pos_id,
                idempotency_key=key,
                instrument=resolved_inst,
                side=clean_side.upper(),
                volume=vol_str,
                message=f"{clean_side.upper()} {vol_str} {resolved_inst} accepted (HTTP 202, op {op_id}).",
                balance=updated_balance,
            )

        self._remember_idempotency(key, resp)
        return resp

    async def close_position(
        self,
        position_id: str,
        volume: float | None = None,
        idempotency_key: str | None = None,
    ) -> OrderExecutionResponse:
        cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
        if not (cfg_ok and acct_ok and key_ok):
            raise ExnessUpstreamError(503, error_name="BACKEND_NOT_CONFIGURED", description=cfg_msg)

        clean_pid = position_id.strip()
        if not is_valid_account_id(clean_pid):
            raise ValueError("position_id must be a valid numeric identifier.")

        key = (idempotency_key or "").strip()
        if key:
            if not is_valid_idempotency_key(key):
                raise ValueError("idempotency_key must match [A-Za-z0-9._~-]{5,128}.")
            if key in self._idempotency_results:
                return self._idempotency_results[key]
        else:
            key = generate_idempotency_key("cls")

        ap_url, _ = await self.discover_access_point(force=False)
        acct_id = self.settings.exness_account_id
        query = f"?volume={_decimal_str(volume)}" if volume is not None else ""
        ack = await self._signed_request(
            ap_url,
            "DELETE",
            f"/v1/trading/accounts/{acct_id}/positions/{clean_pid}{query}",
            idempotency_key=key,
        )
        op_id = str(ack.get("operation_id") or "") if isinstance(ack, dict) else ""

        final_status = "pending"
        err_code = ""
        err_msg = ""
        if op_id:
            final_status, err_code, err_msg = await self._poll_operation(ap_url, op_id)

        updated_balance: BalanceResponse | None = None
        try:
            updated_balance = await self._fetch_snapshot(ap_url, self._last_account_info)
            self._last_balance = updated_balance
        except Exception:
            pass

        vol_out = _decimal_str(volume) if volume is not None else ""
        if final_status == "confirmed":
            resp = OrderExecutionResponse(
                ok=True,
                status="confirmed",
                operation_id=op_id,
                idempotency_key=key,
                side="CLOSE",
                volume=vol_out,
                message=f"Position #{clean_pid} closed and confirmed by Exness.",
                balance=updated_balance,
            )
        elif final_status in ("rejected", "failed"):
            code_num = int(err_code) if err_code.isdigit() else 0
            friendly = describe_exness_error(200, code=code_num, error_name=err_msg or err_code)
            resp = OrderExecutionResponse(
                ok=False,
                status=final_status,
                operation_id=op_id,
                idempotency_key=key,
                side="CLOSE",
                volume=vol_out,
                error_code=err_code or err_msg,
                message=friendly,
                balance=updated_balance,
            )
        else:
            resp = OrderExecutionResponse(
                ok=True,
                status="pending",
                operation_id=op_id,
                idempotency_key=key,
                side="CLOSE",
                volume=vol_out,
                message=f"Close request for #{clean_pid} accepted (HTTP 202, op {op_id}).",
                balance=updated_balance,
            )

        self._remember_idempotency(key, resp)
        return resp

    async def modify_position_sl_tp(
        self,
        position_id: str,
        stop_loss_price: float | None = None,
        take_profit_price: float | None = None,
        idempotency_key: str | None = None,
    ) -> OrderExecutionResponse:
        cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
        if not (cfg_ok and acct_ok and key_ok):
            raise ExnessUpstreamError(503, error_name="BACKEND_NOT_CONFIGURED", description=cfg_msg)

        clean_pid = position_id.strip()
        if not is_valid_account_id(clean_pid):
            raise ValueError("position_id must be a valid numeric identifier.")
        if stop_loss_price is None and take_profit_price is None:
            raise ValueError("Provide stop_loss_price and/or take_profit_price.")

        key = (idempotency_key or "").strip()
        if key:
            if not is_valid_idempotency_key(key):
                raise ValueError("idempotency_key must match [A-Za-z0-9._~-]{5,128}.")
            if key in self._idempotency_results:
                return self._idempotency_results[key]
        else:
            key = generate_idempotency_key("mod")

        payload: dict[str, Any] = {}
        if stop_loss_price is not None:
            payload["stop_loss_price"] = _decimal_str(stop_loss_price) if stop_loss_price > 0 else "0"
        if take_profit_price is not None:
            payload["take_profit_price"] = _decimal_str(take_profit_price) if take_profit_price > 0 else "0"

        ap_url, _ = await self.discover_access_point(force=False)
        acct_id = self.settings.exness_account_id
        body_bytes = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        ack = await self._signed_request(
            ap_url,
            "PATCH",
            f"/v1/trading/accounts/{acct_id}/positions/{clean_pid}",
            body_bytes=body_bytes,
            idempotency_key=key,
        )
        op_id = str(ack.get("operation_id") or "") if isinstance(ack, dict) else ""

        final_status = "pending"
        err_code = ""
        err_msg = ""
        if op_id:
            final_status, err_code, err_msg = await self._poll_operation(ap_url, op_id)

        updated_balance: BalanceResponse | None = None
        try:
            updated_balance = await self._fetch_snapshot(ap_url, self._last_account_info)
            self._last_balance = updated_balance
        except Exception:
            pass

        if final_status == "confirmed":
            resp = OrderExecutionResponse(
                ok=True,
                status="confirmed",
                operation_id=op_id,
                position_id=clean_pid,
                idempotency_key=key,
                side="MODIFY",
                message=f"SL/TP updated for position #{clean_pid}.",
                balance=updated_balance,
            )
        elif final_status in ("rejected", "failed"):
            code_num = int(err_code) if err_code.isdigit() else 0
            friendly = describe_exness_error(200, code=code_num, error_name=err_msg or err_code)
            resp = OrderExecutionResponse(
                ok=False,
                status=final_status,
                operation_id=op_id,
                position_id=clean_pid,
                idempotency_key=key,
                side="MODIFY",
                error_code=err_code or err_msg,
                message=friendly,
                balance=updated_balance,
            )
        else:
            resp = OrderExecutionResponse(
                ok=True,
                status="pending",
                operation_id=op_id,
                position_id=clean_pid,
                idempotency_key=key,
                side="MODIFY",
                message=f"Modify SL/TP for #{clean_pid} accepted (op {op_id}).",
                balance=updated_balance,
            )
        self._remember_idempotency(key, resp)
        return resp

    async def get_quotes(self, instruments: list[str]) -> list[QuoteDto]:
        cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
        if not (cfg_ok and acct_ok and key_ok):
            raise ExnessUpstreamError(503, error_name="BACKEND_NOT_CONFIGURED", description=cfg_msg)

        cleaned = [
            _resolve_instrument(sym, self._cached_instruments)
            for sym in instruments
            if sym and sym.strip()
        ]
        if not cleaned:
            return []
        unique_syms = list(dict.fromkeys(cleaned))[:25]
        joined = ",".join(unique_syms)
        ap_url, _ = await self.discover_access_point(force=False)
        acct_id = self.settings.exness_account_id

        data: dict[str, Any] | list[Any]
        try:
            data = await self._signed_request(
                ap_url,
                "GET",
                f"/v1/market-data/accounts/{acct_id}/quotes?instruments={joined}",
            )
        except ExnessUpstreamError as err:
            if err.http_status != 404:
                raise
            data = await self._signed_request(
                ap_url,
                "GET",
                f"/v1/trading/accounts/{acct_id}/quotes?instruments={joined}",
            )

        raw_items: list[Any]
        if isinstance(data, list):
            raw_items = data
        elif isinstance(data, dict):
            raw = data.get("quotes") or data.get("items") or []
            raw_items = raw if isinstance(raw, list) else []
        else:
            raw_items = []

        now_ms = int(time.time() * 1000)
        quotes: list[QuoteDto] = []
        for item in raw_items:
            if not isinstance(item, dict):
                continue
            inst = str(item.get("instrument") or item.get("symbol") or "").strip()
            bid_str = str(item.get("bid") or "").strip()
            ask_str = str(item.get("ask") or "").strip()
            if not inst or not bid_str or not ask_str:
                continue
            spread_pts = str(item.get("spread_points") or item.get("spread") or "")
            if not spread_pts:
                try:
                    diff = Decimal(ask_str) - Decimal(bid_str)
                    point = Decimal("0.01") if ("XAU" in inst.upper() or "JPY" in inst.upper()) else Decimal("0.00001")
                    if "BTC" in inst.upper() or "ETH" in inst.upper():
                        point = Decimal("0.1")
                    spread_pts = str((diff / point).quantize(Decimal("0.1"), rounding=ROUND_HALF_UP))
                except Exception:
                    spread_pts = "0"
            ts_val = item.get("timestamp_ms") or item.get("time") or now_ms
            try:
                ts_ms = int(ts_val)
            except Exception:
                ts_ms = now_ms
            quotes.append(
                QuoteDto(
                    instrument=inst,
                    bid=bid_str,
                    ask=ask_str,
                    spread_points=spread_pts,
                    timestamp_ms=ts_ms,
                )
            )
        return quotes

    async def get_deals(self, limit: int = 50) -> list[DealDto]:
        cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
        if not (cfg_ok and acct_ok and key_ok):
            raise ExnessUpstreamError(503, error_name="BACKEND_NOT_CONFIGURED", description=cfg_msg)
        clamped = max(1, min(limit, 200))
        ap_url, _ = await self.discover_access_point(force=False)
        acct_id = self.settings.exness_account_id
        data = await self._signed_request(ap_url, "GET", f"/v1/history/accounts/{acct_id}/deals?limit={clamped}")
        raw_items = data.get("items") if isinstance(data, dict) and isinstance(data.get("items"), list) else []
        return [
            DealDto(
                deal_id=str(item.get("deal_id") or item.get("id") or ""),
                order_id=str(item.get("order_id") or ""),
                position_id=str(item.get("position_id") or ""),
                instrument=str(item.get("instrument") or ""),
                side=str(item.get("side") or item.get("direction") or ""),
                volume=str(item.get("volume") or ""),
                price=str(item.get("price") or ""),
                profit=str(item.get("profit") or "0.00"),
                time=str(item.get("time") or item.get("create_time") or ""),
                comment=str(item.get("comment") or ""),
            )
            for item in raw_items
            if isinstance(item, dict)
        ]

    async def run_diagnostics(self) -> DiagnosticsResponse:
        start = time.monotonic()
        checks: list[dict[str, object]] = []
        cfg_ok, acct_ok, key_ok, cfg_msg = self._check_config_and_keys()
        checks.append({"name": "env_config", "ok": cfg_ok, "detail": "Env vars present" if cfg_ok else cfg_msg})
        checks.append({"name": "account_id", "ok": acct_ok, "detail": "Valid digits" if acct_ok else "Invalid/missing account ID"})
        checks.append({"name": "ed25519_keypair", "ok": key_ok, "detail": "Seed matches public half" if key_ok else cfg_msg})

        if not (cfg_ok and acct_ok and key_ok):
            return DiagnosticsResponse(
                ok=False,
                config_present=cfg_ok,
                account_id_valid=acct_ok,
                key_pair_valid=key_ok,
                host_discovery_ok=False,
                exness_auth_ok=False,
                can_trade=False,
                last_error_code="BACKEND_NOT_CONFIGURED",
                checks=checks,
                message=cfg_msg,
            )

        host_ok = False
        auth_ok = False
        gw_host = ""
        ap_url = ""
        info: AccountInfoDto | None = None
        err_code = ""
        msg = ""

        try:
            ap_url, gw_host = await self.discover_access_point(force=True)
            host_ok = True
            checks.append({"name": "host_discovery", "ok": True, "detail": f"{gw_host} -> {_extract_host(ap_url)}"})
        except ExnessUpstreamError as err:
            err_code = err.error_name or f"HTTP_{err.http_status}"
            msg = err.user_message
            checks.append({"name": "host_discovery", "ok": False, "detail": msg})
        except Exception as exc:
            err_code = "HOST_DISCOVERY_ERROR"
            msg = scrub_secrets(f"Host discovery failed: {type(exc).__name__}")
            checks.append({"name": "host_discovery", "ok": False, "detail": msg})

        if host_ok:
            try:
                info = await self._fetch_account_info(ap_url)
                auth_ok = True
                checks.append({
                    "name": "exness_auth",
                    "ok": True,
                    "detail": f"Account #{info.account_id} · {info.account_status} / {info.trade_mode}",
                })
                msg = f"All checks passed via {gw_host}."
            except ExnessUpstreamError as err:
                err_code = err.error_name or f"HTTP_{err.http_status}"
                msg = err.user_message
                checks.append({"name": "exness_auth", "ok": False, "detail": msg})
            except Exception as exc:
                err_code = "AUTH_CHECK_ERROR"
                msg = scrub_secrets(f"Account verification failed: {type(exc).__name__}")
                checks.append({"name": "exness_auth", "ok": False, "detail": msg})

        latency_ms = int((time.monotonic() - start) * 1000)
        return DiagnosticsResponse(
            ok=host_ok and auth_ok,
            config_present=cfg_ok,
            account_id_valid=acct_ok,
            key_pair_valid=key_ok,
            host_discovery_ok=host_ok,
            exness_auth_ok=auth_ok,
            can_trade=bool(info and info.can_trade),
            gateway_host=gw_host,
            access_point_host=_extract_host(ap_url),
            account_status=info.account_status if info else "",
            trade_mode=info.trade_mode if info else "",
            execution_mode=info.execution_mode if info else "",
            instruments_count=len(self._cached_instruments),
            latency_ms=latency_ms,
            last_error_code=err_code,
            checks=checks,
            message=msg,
        )

    def _remember_idempotency(self, key: str, resp: OrderExecutionResponse) -> None:
        if len(self._idempotency_results) > 500:
            oldest = next(iter(self._idempotency_results))
            self._idempotency_results.pop(oldest, None)
        self._idempotency_results[key] = resp
