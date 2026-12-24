# Trade with Exness (Demo) — Local Desktop Companion

Runs locally on your PC and receives live `BUY`/`SELL` signals directly from the **Side Candle** Android app over your local Wi-Fi (HTTP + WebSocket with a pairing token). No Firebase service account JSON or Exness API keys are needed.

## 1. Install Dependencies

```bash
cd desktop-exness-runner
python3 -m venv .venv
source .venv/bin/activate        # Windows PowerShell: .venv\Scripts\Activate.ps1
pip install -r requirements.txt
playwright install chromium
```

## 2. Capture Real Exness Demo Selectors (`playwright codegen`)

No DOM selectors are guessed in `selectors.config.json`. Capture real selectors from your own Demo web terminal:

```bash
playwright codegen https://www.exness.com
```

Sign in manually to your **Demo** account and copy the verified locators into `selectors.config.json`:
- `demo_badge` / `real_badge`
- `symbol_search` / `symbol_result_template` (use `{symbol}`)
- `buy_button` / `sell_button`
- `lot_input`, `sl_input`, `tp_input`, `confirm_button`
- `open_positions_rows`, `open_position_symbol_attr_or_selector`, `confirmation_toast`

## 3. Start the Local Desktop Runner

```bash
uvicorn runner.server:app --host 0.0.0.0 --port 8787
```

Open **http://127.0.0.1:8787** on your PC:
1. Click **Sign In to Exness**, log in manually (including 2FA/OTP/CAPTCHA), and select your **DEMO** account.
2. Click **I Have Signed In — Verify Demo**. The browser minimizes **only** after Demo mode is confirmed.
3. Copy the **PC Runner URL** and **Pairing Token** shown in the desktop UI into Side Candle Android's **Exness Demo** screen and tap **Test Connection**.
4. Click **Start Auto Trading** on your PC.

> To restrict access strictly to the same PC only, run with `--host 127.0.0.1`.

## 4. Run Automated Safety Tests

```bash
python3 -m unittest tests/test_runner_safety.py -v
```
