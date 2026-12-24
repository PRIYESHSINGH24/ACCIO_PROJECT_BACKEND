#!/usr/bin/env python3
"""End-to-end smoke test for a locally running Tomato Live backend.

Prerequisites:
  - App running on BASE_URL (default http://localhost:8080)
  - ENABLE_EVAL_ACTORS=true on the app
  - Local PostgreSQL reachable with psql for menu lookup
Run:
  python3 scripts/smoke_test.py
"""

import hashlib
import hmac
import json
import os
import subprocess
import time
import urllib.error
import urllib.request

BASE = os.environ.get("BASE_URL", "http://localhost:8080")
SECRET = os.environ.get("PAYMENT_WEBHOOK_SECRET", "local-webhook-secret").encode()
DATABASE_PASSWORD = os.environ.get("DATABASE_PASSWORD", "tomatolive")
DATABASE_USERNAME = os.environ.get("DATABASE_USERNAME", "tomatolive")
DATABASE_NAME = os.environ.get("DATABASE_NAME", "tomatolive")
PSQL_URL = f"postgresql://{DATABASE_USERNAME}:{DATABASE_PASSWORD}@localhost:5432/{DATABASE_NAME}"


def call(method, path, body=None, token=None, headers=None, raw=None):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(BASE + path, data=data, method=method)
    if data is not None:
        req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    for key, value in (headers or {}).items():
        req.add_header(key, value)
    try:
        with urllib.request.urlopen(req) as response:
            text = response.read().decode()
            try:
                return response.status, json.loads(text)
            except ValueError:
                return response.status, text
    except urllib.error.HTTPError as error:
        text = error.read().decode()
        try:
            return error.code, json.loads(text)
        except ValueError:
            return error.code, text


def main():
    # 1. Create test actors and get real JWTs.
    code, actors = call(
        "POST",
        "/api/eval/actors",
        {
            "riders": 1,
            "restaurants": 1,
            "customers": 1,
            "near": {"lat": 12.9716, "lng": 77.5946},
            "rider_capacity": 2,
        },
    )
    print("1 actors:", code)
    rider = actors["riders"][0]
    restaurant = actors["restaurants"][0]
    customer = actors["customers"][0]
    rider_id, rider_token = rider["id"], rider["token"]
    restaurant_id, restaurant_token = restaurant["id"], restaurant["token"]
    customer_token = customer["token"]

    menu_id = subprocess.check_output(
        [
            "psql",
            PSQL_URL,
            "-tAc",
            f"SELECT id FROM menu_items WHERE restaurant_id='{restaurant_id}' LIMIT 1",
        ]
    ).decode().strip()
    print("  menu_item:", menu_id)

    # 2. Rider GPS ping makes the rider available for dispatch.
    code, body = call(
        "POST",
        f"/api/riders/{rider_id}/location",
        {"lat": 12.9717, "lng": 77.5947, "seq": 1},
        token=rider_token,
    )
    print("2 location:", code, body.get("online") if isinstance(body, dict) else body)

    # 3. Customer creates an order.
    order_body = {
        "restaurant_id": restaurant_id,
        "items": [{"menu_item_id": menu_id, "quantity": 1}],
        "delivery_lat": 12.98,
        "delivery_lng": 77.60,
        "delivery_address": "Indiranagar",
    }
    code, order = call(
        "POST",
        "/api/orders",
        order_body,
        token=customer_token,
        headers={"Idempotency-Key": "smoke-" + str(int(time.time()))},
    )
    order_id = order["id"]
    print("3 order:", code, order["status"], order["total"])

    # 4. Signed payment webhook moves the order to PLACED.
    payload = {
        "id": "evt_smoke_" + str(int(time.time())),
        "type": "payment.succeeded",
        "data": {"order_id": order_id, "amount": float(order["total"])},
    }
    raw = json.dumps(payload, separators=(",", ":")).encode()
    timestamp = str(int(time.time()))
    signature = hmac.new(SECRET, timestamp.encode() + b"." + raw, hashlib.sha256).hexdigest()
    code, body = call(
        "POST",
        "/api/payments/webhook",
        raw=raw,
        headers={"X-Signature": f"t={timestamp},v1={signature}"},
    )
    print("4 webhook:", code, body)

    # 5. Restaurant accepts and marks the order READY.
    code, body = call(
        "POST", f"/api/orders/{order_id}/status", {"status": "ACCEPTED"}, token=restaurant_token
    )
    print("5 accept:", code, body.get("status"))
    code, body = call(
        "POST", f"/api/orders/{order_id}/status", {"status": "READY"}, token=restaurant_token
    )
    print("6 ready:", code, body.get("status"))

    # 6. Wait for the RabbitMQ dispatch worker to create an offer for the rider.
    offer_id = None
    for _ in range(15):
        time.sleep(1)
        code, offers = call("GET", f"/api/riders/{rider_id}/offers", token=rider_token)
        if code == 200 and offers.get("offers"):
            offer_id = offers["offers"][0]["offer_id"]
            print("7 offers:", code, offers)
            break
    if not offer_id:
        print("7 offers: NONE (worker did not create an offer)")
    else:
        code, body = call(
            "POST", f"/api/riders/{rider_id}/offers/{offer_id}/accept", token=rider_token
        )
        print("8 accept offer:", code, body)
        code, body = call(
            "POST", f"/api/orders/{order_id}/status", {"status": "PICKED_UP"}, token=rider_token
        )
        print("9 picked up:", code, body.get("status"))
        code, body = call(
            "POST", f"/api/orders/{order_id}/status", {"status": "DELIVERED"}, token=rider_token
        )
        print("10 delivered:", code, body.get("status"))

    # 7. Grounded AI support answer for the owning customer.
    code, body = call(
        "POST",
        "/api/support/ask",
        {"order_id": order_id, "question": "Where is my order?"},
        token=customer_token,
    )
    print("11 support:", code, body.get("grounded"), body.get("provider"))

    # 8. Tracking SSE stream sends an initial snapshot event.
    stream = subprocess.run(
        [
            "curl",
            "-sN",
            "--max-time",
            "2",
            "-H",
            "Authorization: Bearer " + customer_token,
            f"{BASE}/api/orders/{order_id}/track",
        ],
        capture_output=True,
        text=True,
    ).stdout
    print("12 track event:", stream.strip().splitlines()[:3])


if __name__ == "__main__":
    main()
