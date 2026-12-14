<!-- Assisted by: Claude Opus 5.5 via Claude Code -->

# PSP endpoints (`tools/fake_psp.py serve`)

Listens on `http://localhost:9090` by default (`--port`). JSON endpoints return errors as `{"error": "<message>"}`; the pay pages return HTML.

```
export PSP_WEBHOOK_SECRET=...   # same value the backend uses
python3 tools/fake_psp.py serve [--host 127.0.0.1] [--port 9090] [--public-url http://localhost:9090]
python3 tools/fake_psp.py serve --proper-pay [--process-seconds-min 2 --process-seconds-max 6]
python3 tools/fake_psp.py send TXN-xxxx APPROVED [--repeat 3]
```

## Using it from the backend

| Backend variable | Value |
|---|---|
| `PSP_STUB_ENABLED` | `false` (default `true` uses the in-process stub, whose pay links do not open) |
| `PSP_BASE_URL` | PSP address, default `http://localhost:9090` |
| `PSP_WEBHOOK_SECRET` | Same value on both sides |

### Docker Compose
The `enrique-psp` service in `compose.yaml` starts only with the `enrique` profile. Set both in `.env`:
```
COMPOSE_PROFILES=enrique
PSP_STUB_ENABLED=false
```
- Listens on `0.0.0.0:9090` in the container, published at `127.0.0.1:${ENRIQUE_PSP_PORT:-9090}`.
- `paymentUrl` uses `http://localhost:${ENRIQUE_PSP_PORT}`, so links open from the host browser.
- Callbacks go to `http://backend:8080`; the backend reaches the PSP at `http://enrique-psp:9090`.
- State is kept in the `enrique_data` volume at `/data/enrique_psp_state.json`.
- `ENRIQUE_PSP_ARGS` holds extra `serve` flags, default `--proper-pay`; empty gives the outcome-button page.
- Setting only one of the two variables leaves the PSP unused, or makes every hold fail because the backend calls a PSP that is not running.
- `depends_on ... required: false` needs Docker Compose 2.20 or newer.

## Backend → PSP

### `POST /api/intents`
Creates a payment intent. Used by `createPaymentIntent`.

Request:
```json
{ "bookingId": 123, "message": "Ve xe Ha Noi - Hai Phong", "amountVnd": 300000, "expiresAtMs": 1797224632891 }
```
| Field | Rule |
|---|---|
| `bookingId` | integer |
| `message` | string, shown on the pay page |
| `amountVnd` | integer > 0 |
| `expiresAtMs` | epoch ms, in the future |

Response `201`:
```json
{ "txnId": "TXN-<uuid>", "paymentUrl": "http://localhost:9090/pay/gateway/TXN-<uuid>" }
```
- `paymentUrl` starts with `--public-url` (default `http://localhost:<port>`).
- An intent still unpaid at `expiresAtMs` gets a `TIMED_OUT` callback.

| Status | When |
|---|---|
| 400 | Body is not a JSON object, or a field breaks its rule |

### `POST /api/refunds`
Refunds an approved payment. Used by `issueRefund`.

Request:
```json
{ "refundLedgerId": 5, "refundingForTxnId": "TXN-<uuid>", "amountVnd": 300000 }
```
Response `200`:
```json
{ "txnId": "TXN-REFUND-<uuid>" }
```
- A payment that was already refunded returns the same `txnId` with `200` and pays nothing.
- After responding, the PSP sends an `APPROVED` callback for the refund `txnId`, retrying until the backend has saved that `txnId`.

| Status | When |
|---|---|
| 400 | Bad body or fields |
| 404 | `refundingForTxnId` matches no intent |
| 409 | That payment was not `APPROVED` |
| 422 | `amountVnd` is more than was paid |

## Customer (browser) → PSP

### `GET /pay/gateway/{txnId}`
Pay page.
- Default mode: buttons `APPROVED`, `DECLINED`, `TIMED_OUT`.
- `--proper-pay` mode: Enrique popup with the QR, a PAY button and a countdown to `expiresAtMs` (gateway clock). At zero the PAY button is removed. Clicking the face (not while the loading gif plays) swaps it for a random `enrique_pay_0.png`–`enrique_pay_4.png`.

| Status | When |
|---|---|
| 404 | Unknown `txnId` |
| 409 | Intent already settled |

### `POST /pay/gateway/{txnId}`
Form field `outcome=APPROVED|DECLINED|TIMED_OUT`. Settles the intent and sends that outcome as a callback. Works in both modes.

| Status | When |
|---|---|
| 400 | Unknown outcome |
| 404 | Unknown `txnId` |
| 409 | Already settled |

### `POST /pay/gateway/{txnId}/process`
`--proper-pay` mode only; called by the PAY button. Waits a random time between `--process-seconds-min` and `--process-seconds-max` (default 2–6 s), then settles as `APPROVED`.

Response `200`:
```json
{ "outcome": "APPROVED" }
```
| Status | When |
|---|---|
| 404 | Unknown `txnId` |
| 409 | Already settled, or the intent expired during the wait |

### `GET /enrique/{file}`
Serves any file directly inside `tools/enrique/` (page images, loading gif, QR, Comic Neue font, `enrique_pay_<n>.png` faces). Subfolders and dot-files are not served.

## PSP → backend (callback)

`POST {--backend}/api/payments/callback`; `--backend` defaults to `$BACKEND_URL` or `http://localhost:8080`.

```
Content-Type: application/json
X-Gateway-Signature: base64(HMAC-SHA256(base64decode(PSP_WEBHOOK_SECRET), raw body))

{ "txnId": "TXN-...", "outcome": "APPROVED" }
```
- 5xx responses and network errors are retried with exponential backoff (1 s, 2 s, 4 s, ..., capped at 30 s), up to `--attempts` tries (default 8).
- A 4xx response stops the retries.

## State
Intents and refunds are saved to `tools/enrique_psp_state.json` (`--state-file`) after every change. On restart they are loaded back, and unpaid intents get their expiry timers again.

`comic_neue_bold.ttf` is Comic Neue Bold, SIL Open Font License (https://github.com/crozynski/comicneue).
