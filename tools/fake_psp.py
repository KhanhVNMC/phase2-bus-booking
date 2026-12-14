#!/usr/bin/env python3
# Assisted by: Claude Opus 5.5 via Claude Code
#
# Fake payment gateway for local testing. Standard library only.
#
# Callbacks are signed the way HmacWebhookSignatures expects:
#   X-Gateway-Signature = base64(HMAC-SHA256(base64decode(PSP_WEBHOOK_SECRET), raw body))
#
# Endpoints (serve mode):
#   POST /api/intents           {bookingId, message, amountVnd, expiresAtMs} -> 201 {txnId, paymentUrl}
#   POST /api/refunds           {refundLedgerId, refundingForTxnId, amountVnd} -> 200 {txnId}
#   GET  /pay/gateway/{txnId}   pay page
#   POST /pay/gateway/{txnId}   form field outcome = APPROVED | DECLINED | TIMED_OUT
#   POST /pay/gateway/{txnId}/process   proper_pay mode only: random delay, then APPROVED
# Unpaid intents get a TIMED_OUT callback at expiresAtMs. Approved refunds get an APPROVED callback.
# Intents and refunds are kept in tools/enrique_psp_state.json (--state-file).
#
# Usage:
#   export PSP_WEBHOOK_SECRET=...            (same value the backend uses)
#   python3 tools/fake_psp.py serve [--port 9090] [--public-url http://localhost:9090]
#   python3 tools/fake_psp.py serve --proper-pay [--process-seconds-min 2 --process-seconds-max 6]
#   python3 tools/fake_psp.py send TXN-xxxx APPROVED [--repeat 3]
#
# Backend URL defaults to http://localhost:8080, override with --backend or BACKEND_URL.

import argparse
import base64
import hashlib
import hmac
import html
import json
import mimetypes
import os
import random
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs

CALLBACK_PATH = "/api/payments/callback"
SIGNATURE_HEADER = "X-Gateway-Signature"
PAY_PAGE_PREFIX = "/pay/gateway/"
PROCESS_SUFFIX = "/process"
OUTCOMES = ["APPROVED", "DECLINED", "TIMED_OUT"]
MIN_KEY_BYTES = 32


def load_signing_key():
    base64_secret = os.environ.get("PSP_WEBHOOK_SECRET", "").strip()
    if base64_secret == "":
        sys.exit("PSP_WEBHOOK_SECRET is not set")
    try:
        key = base64.b64decode(base64_secret, validate=True)
    except ValueError:
        sys.exit("PSP_WEBHOOK_SECRET must be base64")
    if len(key) < MIN_KEY_BYTES:
        sys.exit("PSP_WEBHOOK_SECRET must decode to at least " + str(MIN_KEY_BYTES) + " bytes")
    return key


def sign_body(signing_key, body_bytes):
    digest = hmac.new(signing_key, body_bytes, hashlib.sha256).digest()
    return base64.b64encode(digest).decode("ascii")


# Sends one callback. Returns the HTTP status, or 0 when the backend is unreachable.
def post_callback(backend_url, signing_key, txn_id, outcome):
    body_bytes = json.dumps({"txnId": txn_id, "outcome": outcome}).encode("utf-8")
    request = urllib.request.Request(
        backend_url.rstrip("/") + CALLBACK_PATH,
        data=body_bytes,
        method="POST",
        headers={
            "Content-Type": "application/json",
            SIGNATURE_HEADER: sign_body(signing_key, body_bytes),
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return response.status, ""
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")
    except urllib.error.URLError as e:
        return 0, str(e.reason)


# Retries until a 2xx, matching the gateway behaviour PaymentController assumes.
# A 4xx (bad signature or body) is final.
def deliver_with_retry(backend_url, signing_key, txn_id, outcome, max_attempts):
    delay_seconds = 1
    for attempt in range(1, max_attempts + 1):
        status, error_text = post_callback(backend_url, signing_key, txn_id, outcome)
        print("[psp] " + txn_id + " " + outcome + " attempt " + str(attempt) + " -> " + str(status) + " " + error_text)
        if 200 <= status < 300:
            return True
        if 400 <= status < 500:
            return False
        if attempt < max_attempts:
            time.sleep(delay_seconds)
            delay_seconds = min(delay_seconds * 2, 30)
    return False


def run_send(arguments):
    signing_key = load_signing_key()
    all_delivered = True
    for i in range(arguments.repeat):
        delivered = deliver_with_retry(arguments.backend, signing_key, arguments.txn_id, arguments.outcome, arguments.attempts)
        if not delivered:
            all_delivered = False
    if not all_delivered:
        sys.exit(1)



TOOLS_DIRECTORY = os.path.dirname(os.path.abspath(__file__))
DEFAULT_STATE_FILE = os.path.join(TOOLS_DIRECTORY, "enrique_psp_state.json")
# Every file in tools/enrique/ is served at /enrique/<file name>.
STATIC_DIRECTORY = os.path.join(TOOLS_DIRECTORY, "enrique")
STATIC_PREFIX = "/enrique/"
# Number of enrique_pay_<n>.png faces the brand image can swap to, n from 0 to FACE_MAX.
FACE_MAX = 4


# Gateway state, persisted to a JSON file after every change.
# Callers hold the lock while reading or changing the dicts, and call save() before releasing it.
class GatewayState:
    def __init__(self, state_file):
        self.lock = threading.Lock()
        self.state_file = state_file
        self.intents_by_txn_id = {}  # txnId -> intent dict
        self.refund_txn_id_by_payment_txn_id = {}  # paid txnId -> refund txnId
        if os.path.exists(state_file):
            with open(state_file, "r", encoding="utf-8") as file:
                saved = json.load(file)
            self.intents_by_txn_id = saved.get("intents", {})
            self.refund_txn_id_by_payment_txn_id = saved.get("refunds", {})

    # Writes to a temporary file first, so a crash mid-write leaves the old file intact.
    def save(self):
        temporary_file = self.state_file + ".tmp"
        with open(temporary_file, "w", encoding="utf-8") as file:
            json.dump({"intents": self.intents_by_txn_id, "refunds": self.refund_txn_id_by_payment_txn_id}, file, indent=2)
        os.replace(temporary_file, self.state_file)


def now_ms():
    return int(time.time() * 1000)


def is_integer(value):
    # bool is a subclass of int in Python, reject it explicitly
    return isinstance(value, int) and not isinstance(value, bool)


def render_pay_page(intent):
    buttons = ""
    for outcome in OUTCOMES:
        buttons += '<button name="outcome" value="' + outcome + '">' + outcome + "</button> "
    return (
        "<!doctype html><html><head><meta charset=\"utf-8\"><title>Fake gateway</title></head>"
        "<body style=\"font-family:sans-serif;max-width:32rem;margin:3rem auto\">"
        "<h1>Fake payment gateway</h1>"
        "<p>Transaction: <code>" + html.escape(intent["txnId"]) + "</code></p>"
        "<p>Booking: " + str(intent["bookingId"]) + "</p>"
        "<p>Amount: " + "{:,}".format(intent["amountVnd"]) + " VND</p>"
        "<p>" + html.escape(intent["message"]) + "</p>"
        "<form method=\"post\">" + buttons + "</form>"
        "</body></html>"
    )


# proper_pay mode: Enrique-branded popup with a single PAY button.
# PAY calls POST /pay/gateway/{txnId}/process, which sleeps for a random time and approves.
# Font: the installed Comic Sans if present, otherwise the bundled Comic Neue (OFL).
def render_proper_pay_page(intent):
    txn_id_json = json.dumps(intent["txnId"])
    # Time left by the gateway's clock, so a skewed browser clock does not shift the countdown.
    remaining_ms = max(0, intent["expiresAtMs"] - now_ms())
    return (
        "<!doctype html><html><head><meta charset=\"utf-8\"><title>Enrique Pay</title>"
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        "<style>"
        "@font-face{font-family:'Comic Neue Bundled';src:url('/enrique/comic_neue_bold.ttf') format('truetype')}"
        "*{font-family:'Comic Sans MS','Comic Sans','Comic Neue Bundled',cursive}"
        "body{margin:0;min-height:100vh;background:#00ff00;"
        "display:flex;align-items:center;justify-content:center}"
        ".popup{background:#ffff00;border:5px solid #ff00ff;padding:24px;width:min(90vw,360px);text-align:center}"
        ".popup img{width:160px;height:auto}"
        "#brand{cursor:pointer}"
        ".popup img.qr{display:block;width:200px;margin:8px auto;border:3px solid #000}"
        ".popup h1{margin:8px 0 4px;font-size:28px;color:#ff0000}"
        ".amount{font-size:24px;font-weight:bold;margin:8px 0;color:#0000ff}"
        ".pay{font-size:22px;padding:10px 40px;border:3px outset #888;"
        "background:#ff8800;color:#00ffff;cursor:pointer}"
        ".timer{font-size:20px;font-weight:bold;color:#ff0000;background:#00ffff;border:3px dashed #0000ff;padding:4px;margin:8px 0}"
        ".hidden{display:none !important}"
        "</style></head><body>"
        "<div class=\"popup\">"
        "<img id=\"brand\" src=\"/enrique/enrique_branding.png\" alt=\"Enrique\">"
        "<img id=\"loading\" class=\"hidden\" src=\"/enrique/enrique_loading.gif\" alt=\"processing\">"
        "<h1>Enrique Pay</h1>"
        "<p>" + html.escape(intent["message"]) + "</p>"
        "<p class=\"amount\">" + "{:,}".format(intent["amountVnd"]) + " VND</p>"
        "<p id=\"timer\" class=\"timer\"></p>"
        # Decorative only, the QR is not tied to the transaction.
        "<img class=\"qr\" src=\"/enrique/payment_qr.png\" alt=\"payment QR\">"
        "<p id=\"status\"></p>"
        "<button id=\"pay\" class=\"pay\">PAY</button>"
        "</div>"
        "<script>"
        "const txnId=" + txn_id_json + ";"
        "const payButton=document.getElementById('pay');"
        "const statusText=document.getElementById('status');"
        "const timerText=document.getElementById('timer');"
        # Clicking the face swaps it for a random enrique_pay_<n>.png; ignored while the loading gif shows.
        "const brand=document.getElementById('brand');"
        "brand.addEventListener('click',function(){"
        "if(brand.classList.contains('hidden')){return;}"
        "brand.src='/enrique/enrique_pay_'+Math.floor(Math.random()*" + str(FACE_MAX + 1) + ")+'.png';"
        "});"
        "const deadline=Date.now()+" + str(remaining_ms) + ";"
        "function tick(){"
        "const left=Math.max(0,Math.ceil((deadline-Date.now())/1000));"
        "if(left===0){"
        "clearInterval(timerId);"
        "timerText.textContent='TIME IS UP!!';"
        "if(!payButton.classList.contains('hidden')){"
        "payButton.classList.add('hidden');"
        "document.querySelector('.qr').classList.add('hidden');"
        "statusText.textContent='Enrique says: this payment has expired.';"
        "}"
        "return;"
        "}"
        "timerText.textContent='Pay within '+Math.floor(left/60)+':'+String(left%60).padStart(2,'0');"
        "}"
        "const timerId=setInterval(tick,1000);"
        "tick();"
        "payButton.addEventListener('click',async function(){"
        "payButton.classList.add('hidden');"
        "document.getElementById('brand').classList.add('hidden');"
        "document.getElementById('loading').classList.remove('hidden');"
        "statusText.textContent='Enrique is processing your payment...';"
        "let resultText;"
        "try{"
        "const response=await fetch('/pay/gateway/'+encodeURIComponent(txnId)+'/process',{method:'POST'});"
        "const result=await response.json();"
        "resultText=response.ok?'Payment successful!':('Payment failed: '+result.error);"
        "}catch(e){resultText='Payment failed: '+e;}"
        "document.getElementById('loading').classList.add('hidden');"
        "document.getElementById('brand').classList.remove('hidden');"
        "statusText.textContent=resultText;"
        "clearInterval(timerId);"
        "timerText.classList.add('hidden');"
        "document.querySelector('.qr').classList.add('hidden');"
        "});"
        "</script></body></html>"
    )


def make_handler(state, backend_url, public_url, signing_key, max_attempts, proper_pay, process_seconds_min, process_seconds_max):
    def deliver_in_background(txn_id, outcome):
        worker = threading.Thread(
            target=deliver_with_retry,
            args=(backend_url, signing_key, txn_id, outcome, max_attempts),
            daemon=True,
        )
        worker.start()

    # Marks the intent settled and sends the callback. False if it was already settled.
    def settle_intent(txn_id, outcome):
        with state.lock:
            intent = state.intents_by_txn_id.get(txn_id)
            if intent is None or intent["outcome"] is not None:
                return False
            intent["outcome"] = outcome
            state.save()
        deliver_in_background(txn_id, outcome)
        return True

    # Sends TIMED_OUT once expiresAtMs passes without a payment.
    def schedule_expiry(txn_id, expires_at_ms):
        delay_seconds = max(0, (expires_at_ms - now_ms()) / 1000)
        timer = threading.Timer(delay_seconds, settle_intent, args=(txn_id, "TIMED_OUT"))
        timer.daemon = True
        timer.start()

    # Intents left unsettled by a previous run get their expiry timers back.
    with state.lock:
        for txn_id in state.intents_by_txn_id:
            intent = state.intents_by_txn_id[txn_id]
            if intent["outcome"] is None:
                schedule_expiry(txn_id, intent["expiresAtMs"])

    class GatewayHandler(BaseHTTPRequestHandler):
        def request_path(self):
            return self.path.split("?")[0]

        def read_pay_page_txn_id(self):
            path = self.request_path()
            if not path.startswith(PAY_PAGE_PREFIX):
                return None
            txn_id = path[len(PAY_PAGE_PREFIX):].strip()
            if txn_id == "":
                return None
            return txn_id

        def read_body(self):
            length = int(self.headers.get("Content-Length", "0"))
            return self.rfile.read(length)

        def read_json_object(self):
            try:
                body = json.loads(self.read_body().decode("utf-8"))
            except ValueError:
                return None
            if not isinstance(body, dict):
                return None
            return body

        def write_bytes(self, status, content_type, body_bytes):
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body_bytes)))
            self.end_headers()
            self.wfile.write(body_bytes)

        def write_html(self, status, page):
            self.write_bytes(status, "text/html; charset=utf-8", page.encode("utf-8"))

        def write_json(self, status, payload):
            self.write_bytes(status, "application/json", json.dumps(payload).encode("utf-8"))

        def write_error(self, status, message):
            self.write_json(status, {"error": message})

        # Only plain file names directly inside tools/enrique/; anything with a path separator or a leading dot is refused.
        def serve_static_file(self, path):
            file_name = path[len(STATIC_PREFIX):]
            if file_name == "" or "/" in file_name or "\\" in file_name or file_name.startswith("."):
                self.write_error(404, "not found")
                return
            file_path = os.path.join(STATIC_DIRECTORY, file_name)
            if not os.path.isfile(file_path):
                self.write_error(404, file_name + " is missing from tools/enrique/")
                return
            content_type = mimetypes.guess_type(file_name)[0]
            if content_type is None:
                content_type = "application/octet-stream"
            with open(file_path, "rb") as file:
                self.write_bytes(200, content_type, file.read())

        def do_GET(self):
            path = self.request_path()
            if path.startswith(STATIC_PREFIX):
                self.serve_static_file(path)
                return
            txn_id = self.read_pay_page_txn_id()
            if txn_id is None:
                self.write_html(404, "<p>not found</p>")
                return
            with state.lock:
                intent = state.intents_by_txn_id.get(txn_id)
                if intent is not None:
                    intent = dict(intent)
            if intent is None:
                self.write_html(404, "<p>unknown transaction</p>")
                return
            if intent["outcome"] is not None:
                self.write_html(409, "<p>already settled: " + html.escape(intent["outcome"]) + "</p>")
                return
            if proper_pay:
                self.write_html(200, render_proper_pay_page(intent))
                return
            self.write_html(200, render_pay_page(intent))

        def do_POST(self):
            path = self.request_path()
            if proper_pay and path.startswith(PAY_PAGE_PREFIX) and path.endswith(PROCESS_SUFFIX):
                self.process_proper_pay(path[len(PAY_PAGE_PREFIX):-len(PROCESS_SUFFIX)])
                return
            if path == "/api/intents":
                self.create_intent()
                return
            if path == "/api/refunds":
                self.issue_refund()
                return
            if self.read_pay_page_txn_id() is not None:
                self.submit_pay_page()
                return
            self.write_error(404, "not found")

        # POST /api/intents
        # in:  {bookingId, message, amountVnd, expiresAtMs}
        # out: 201 {txnId, paymentUrl}
        def create_intent(self):
            body = self.read_json_object()
            if body is None:
                self.write_error(400, "body must be a JSON object")
                return
            booking_id = body.get("bookingId")
            message = body.get("message")
            amount_vnd = body.get("amountVnd")
            expires_at_ms = body.get("expiresAtMs")
            if not is_integer(booking_id):
                self.write_error(400, "bookingId must be an integer")
                return
            if not isinstance(message, str):
                self.write_error(400, "message must be a string")
                return
            if not is_integer(amount_vnd) or amount_vnd <= 0:
                self.write_error(400, "amountVnd must be a positive integer")
                return
            if not is_integer(expires_at_ms) or expires_at_ms <= now_ms():
                self.write_error(400, "expiresAtMs must be a future epoch millisecond")
                return
            txn_id = "TXN-" + str(uuid.uuid4())
            intent = {
                "txnId": txn_id,
                "bookingId": booking_id,
                "message": message,
                "amountVnd": amount_vnd,
                "expiresAtMs": expires_at_ms,
                "outcome": None,
            }
            with state.lock:
                state.intents_by_txn_id[txn_id] = intent
                state.save()
            schedule_expiry(txn_id, expires_at_ms)
            print("[psp] intent " + txn_id + " booking " + str(booking_id) + " " + str(amount_vnd) + " VND")
            self.write_json(201, {"txnId": txn_id, "paymentUrl": public_url.rstrip("/") + PAY_PAGE_PREFIX + txn_id})

        # POST /api/refunds
        # in:  {refundLedgerId, refundingForTxnId, amountVnd}
        # out: 200 {txnId}
        # A payment refunded before returns the same refund txnId and pays nothing again.
        # The APPROVED callback for the refund txnId follows in the background.
        def issue_refund(self):
            body = self.read_json_object()
            if body is None:
                self.write_error(400, "body must be a JSON object")
                return
            refund_ledger_id = body.get("refundLedgerId")
            payment_txn_id = body.get("refundingForTxnId")
            amount_vnd = body.get("amountVnd")
            if not is_integer(refund_ledger_id):
                self.write_error(400, "refundLedgerId must be an integer")
                return
            if not isinstance(payment_txn_id, str) or payment_txn_id.strip() == "":
                self.write_error(400, "refundingForTxnId is required")
                return
            if not is_integer(amount_vnd) or amount_vnd <= 0:
                self.write_error(400, "amountVnd must be a positive integer")
                return
            with state.lock:
                existing_refund_txn_id = state.refund_txn_id_by_payment_txn_id.get(payment_txn_id)
                if existing_refund_txn_id is not None:
                    self.write_json(200, {"txnId": existing_refund_txn_id})
                    return
                payment = state.intents_by_txn_id.get(payment_txn_id)
                if payment is None:
                    self.write_error(404, "unknown refundingForTxnId")
                    return
                if payment["outcome"] != "APPROVED":
                    self.write_error(409, "payment was not approved, nothing to refund")
                    return
                if amount_vnd > payment["amountVnd"]:
                    self.write_error(422, "amountVnd exceeds the paid amount")
                    return
                refund_txn_id = "TXN-REFUND-" + str(uuid.uuid4())
                state.refund_txn_id_by_payment_txn_id[payment_txn_id] = refund_txn_id
                state.save()
            print("[psp] refund " + refund_txn_id + " for " + payment_txn_id + " ledger " + str(refund_ledger_id) + " " + str(amount_vnd) + " VND")
            self.write_json(200, {"txnId": refund_txn_id})
            # The backend stamps the txnId after this response; until then the callback
            # gets a 5xx and is retried.
            deliver_in_background(refund_txn_id, "APPROVED")

        # POST /pay/gateway/{txnId}/process (proper_pay mode only)
        # Sleeps for a random time, then approves. Responds 200 {outcome} or an error.
        def process_proper_pay(self, txn_id):
            with state.lock:
                intent = state.intents_by_txn_id.get(txn_id)
                if intent is not None:
                    intent = dict(intent)
            if intent is None:
                self.write_error(404, "unknown transaction")
                return
            if intent["outcome"] is not None:
                self.write_error(409, "already settled: " + intent["outcome"])
                return
            process_seconds = random.uniform(process_seconds_min, process_seconds_max)
            print("[psp] processing " + txn_id + " for " + str(round(process_seconds, 1)) + "s")
            time.sleep(process_seconds)
            # The expiry timer may have fired during the sleep; settle_intent decides.
            if not settle_intent(txn_id, "APPROVED"):
                self.write_error(409, "payment expired while processing")
                return
            self.write_json(200, {"outcome": "APPROVED"})

        # POST /pay/gateway/{txnId}, form field outcome
        def submit_pay_page(self):
            txn_id = self.read_pay_page_txn_id()
            form = parse_qs(self.read_body().decode("utf-8"))
            outcome = form.get("outcome", [""])[0]
            if outcome not in OUTCOMES:
                self.write_html(400, "<p>unknown outcome</p>")
                return
            with state.lock:
                known = txn_id in state.intents_by_txn_id
            if not known:
                self.write_html(404, "<p>unknown transaction</p>")
                return
            if not settle_intent(txn_id, outcome):
                self.write_html(409, "<p>already settled</p>")
                return
            self.write_html(200, "<p>" + html.escape(outcome) + " sent for <code>" + html.escape(txn_id) + "</code>.</p>")

    return GatewayHandler


def run_serve(arguments):
    signing_key = load_signing_key()
    public_url = arguments.public_url
    if public_url is None:
        public_url = "http://localhost:" + str(arguments.port)
    if arguments.process_seconds_min < 0 or arguments.process_seconds_max < arguments.process_seconds_min:
        sys.exit("--process-seconds-min must be >= 0 and <= --process-seconds-max")
    handler = make_handler(
        GatewayState(arguments.state_file), arguments.backend, public_url, signing_key, arguments.attempts,
        arguments.proper_pay, arguments.process_seconds_min, arguments.process_seconds_max,
    )
    server = ThreadingHTTPServer((arguments.host, arguments.port), handler)
    print("[psp] listening on http://localhost:" + str(arguments.port))
    print("[psp] pay urls start with " + public_url.rstrip("/") + PAY_PAGE_PREFIX)
    print("[psp] callbacks go to " + arguments.backend.rstrip("/") + CALLBACK_PATH)
    print("[psp] state file " + arguments.state_file)
    if arguments.proper_pay:
        print("[psp] proper_pay on, processing takes " + str(arguments.process_seconds_min) + "-" + str(arguments.process_seconds_max) + "s")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


def main():
    parser = argparse.ArgumentParser(description="Fake payment gateway for the bus-booking backend")
    parser.add_argument("--backend", default=os.environ.get("BACKEND_URL", "http://localhost:8080"))
    parser.add_argument("--attempts", type=int, default=8, help="max delivery attempts per callback")
    commands = parser.add_subparsers(dest="command", required=True)

    send_parser = commands.add_parser("send", help="sign and POST one callback")
    send_parser.add_argument("txn_id")
    send_parser.add_argument("outcome", choices=OUTCOMES)
    send_parser.add_argument("--repeat", type=int, default=1, help="send the same callback N times (duplicate webhook test)")

    serve_parser = commands.add_parser("serve", help="run the gateway (intents, refunds, pay page)")
    serve_parser.add_argument("--host", default="127.0.0.1", help="bind address, 0.0.0.0 inside Docker")
    serve_parser.add_argument("--port", type=int, default=9090)
    serve_parser.add_argument("--public-url", default=None, help="base of the paymentUrl handed to clients, default http://localhost:<port>")
    serve_parser.add_argument("--state-file", default=DEFAULT_STATE_FILE, help="JSON file holding intents and refunds")
    serve_parser.add_argument("--proper-pay", action="store_true", help="Enrique popup with a PAY button instead of the outcome buttons")
    serve_parser.add_argument("--process-seconds-min", type=float, default=2.0)
    serve_parser.add_argument("--process-seconds-max", type=float, default=6.0)

    arguments = parser.parse_args()
    if arguments.command == "send":
        run_send(arguments)
    else:
        run_serve(arguments)


if __name__ == "__main__":
    main()
