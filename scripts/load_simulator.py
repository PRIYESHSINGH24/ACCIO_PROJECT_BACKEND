#!/usr/bin/env python3
"""
Tomato Live Load Simulator (stdlib only — zero external dependencies).

Supports:
  - Standard scenario:   python3 scripts/load_simulator.py --riders 100 --orders 200 --duration-seconds 60
  - Evaluation scenario: python3 scripts/load_simulator.py --riders 100 --orders 300 --duration-seconds 120

Requirements:
  - Running Tomato Live backend with ENABLE_EVAL_ACTORS=true and PAYMENT_WEBHOOK_SECRET set.
  - Note: Pass --menu-item-id if overriding, or use PostgreSQL/API to look up a seeded restaurant menu item.
"""

import argparse
import concurrent.futures
import hashlib
import hmac
import json
import random
import statistics
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Dict, List, Optional, Tuple
from urllib.parse import urlparse

LOOPBACK_HOSTS = {"localhost", "127.0.0.1", "::1"}


class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    """Block HTTP redirects so a local simulator cannot be sent to another host."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D102
        raise urllib.error.HTTPError(req.full_url, code, "Redirects are not allowed", headers, fp)


_OPENER = urllib.request.build_opener(_NoRedirectHandler)


def validate_base_url(raw: str) -> str:
    """Accept only http(s) URLs on the local machine."""
    parsed = urlparse(raw)
    if parsed.scheme not in ("http", "https"):
        raise SystemExit("--base-url must use http or https")
    if parsed.username or parsed.password:
        raise SystemExit("--base-url must not contain credentials")
    host = (parsed.hostname or "").lower()
    if host not in LOOPBACK_HOSTS:
        raise SystemExit(
            f"--base-url host '{host}' is not allowed; "
            "use localhost, 127.0.0.1, or ::1"
        )
    return raw.rstrip("/")


def resolve_output_path(raw: str) -> Path:
    """Accept only output files inside the ./reports directory."""
    reports_root = (Path.cwd() / "reports").resolve()
    candidate = (Path.cwd() / raw).resolve()
    if reports_root != candidate and reports_root not in candidate.parents:
        raise SystemExit("--output-json must point inside the ./reports directory")
    return candidate


def http_json(
    method: str,
    url: str,
    body: Optional[bytes] = None,
    headers: Optional[Dict[str, str]] = None,
    timeout: float = 10.0,
) -> Tuple[int, dict]:
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    req = urllib.request.Request(url, data=body, headers=req_headers, method=method)
    try:
        with _OPENER.open(req, timeout=timeout) as resp:  # NOSONAR(S8703) URL is validated as local loopback by validate_base_url
            raw = resp.read().decode("utf-8")
            return resp.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as err:
        raw = err.read().decode("utf-8")
        try:
            payload = json.loads(raw) if raw else {}
        except json.JSONDecodeError:
            payload = {"raw": raw}
        return err.code, payload


def sign_webhook(secret: str, raw_body: bytes) -> str:
    ts = int(time.time())
    signed = f"{ts}.".encode("utf-8") + raw_body
    digest = hmac.new(secret.encode("utf-8"), signed, hashlib.sha256).hexdigest()
    return f"t={ts},v1={digest}"


def percentile(values: List[float], pct: float) -> Optional[float]:
    if not values:
        return None
    ordered = sorted(values)
    idx = min(len(ordered) - 1, max(0, int(round((pct / 100.0) * (len(ordered) - 1)))))
    return round(ordered[idx], 2)


def main() -> None:
    parser = argparse.ArgumentParser(description="Tomato Live load & dispatch simulator")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--webhook-secret", required=True)
    parser.add_argument("--menu-item-id", required=True, help="Seeded menu_item UUID for the eval restaurant")
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--orders", type=int, default=300)
    parser.add_argument("--rider-capacity", type=int, default=2)
    parser.add_argument("--duration-seconds", type=int, default=120)
    parser.add_argument("--center-lat", type=float, default=12.9716)
    parser.add_argument("--center-lng", type=float, default=77.5946)
    parser.add_argument("--output-json", default="")
    args = parser.parse_args()
    base_url = validate_base_url(args.base_url)
    output_path = resolve_output_path(args.output_json) if args.output_json else None

    print(
        f"Seeding {args.riders} riders, 1 restaurant, 20 customers near "
        f"({args.center_lat}, {args.center_lng})..."
    )
    eval_body = json.dumps(
        {
            "riders": args.riders,
            "restaurants": 1,
            "customers": 20,
            "near": {"lat": args.center_lat, "lng": args.center_lng},
            "rider_capacity": args.rider_capacity,
        }
    ).encode("utf-8")
    code, actors = http_json("POST", f"{base_url}/api/eval/actors", eval_body)
    if code not in (200, 201):
        raise SystemExit(f"Failed to seed eval actors: HTTP {code} {actors}")

    riders = actors["riders"]
    restaurant = actors["restaurants"][0]
    customers = actors["customers"]

    def ping_rider(r: dict) -> int:
        lat = args.center_lat + random.uniform(-0.02, 0.02)
        lng = args.center_lng + random.uniform(-0.02, 0.02)
        payload = json.dumps({"lat": lat, "lng": lng}).encode("utf-8")
        st, _ = http_json(
            "POST",
            f"{base_url}/api/riders/{r['id']}/location",
            payload,
            {"Authorization": f"Bearer {r['token']}"},
        )
        return st

    print("Sending initial rider GPS pings...")
    with concurrent.futures.ThreadPoolExecutor(max_workers=20) as pool:
        list(pool.map(ping_rider, riders))

    create_latencies_ms: List[float] = []
    dispatch_latencies_ms: List[float] = []
    order_failures = 0
    assigned_by_order: Dict[str, str] = {}
    rider_assignments: Dict[str, int] = {r["id"]: 0 for r in riders}
    duplicate_assignments = 0
    capacity_violations = 0
    order_ids_ready: List[Tuple[str, float]] = []
    start_time = time.time()

    def create_and_ready_order(idx: int) -> None:
        nonlocal order_failures
        customer = customers[idx % len(customers)]
        t0 = time.time()
        order_body = json.dumps(
            {
                "restaurant_id": restaurant["id"],
                "items": [{"menu_item_id": args.menu_item_id, "quantity": 1}],
                "delivery_lat": args.center_lat + random.uniform(-0.02, 0.02),
                "delivery_lng": args.center_lng + random.uniform(-0.02, 0.02),
                "delivery_address": f"Sim Addr {idx}",
            }
        ).encode("utf-8")
        st, created = http_json(
            "POST",
            f"{base_url}/api/orders",
            order_body,
            {
                "Authorization": f"Bearer {customer['token']}",
                "Idempotency-Key": f"sim-order-{int(start_time)}-{idx}",
            },
        )
        create_latencies_ms.append((time.time() - t0) * 1000.0)
        if st != 201 or "id" not in created:
            order_failures += 1
            return

        oid = created["id"]
        total = created["total"]
        wh_body = json.dumps(
            {
                "id": f"evt_sim_{int(start_time)}_{idx}",
                "type": "payment.succeeded",
                "data": {"order_id": oid, "amount": total},
            }
        ).encode("utf-8")
        sig = sign_webhook(args.webhook_secret, wh_body)
        wh_st, _ = http_json(
            "POST", f"{base_url}/api/payments/webhook", wh_body, {"X-Signature": sig}
        )
        if wh_st != 200:
            order_failures += 1
            return

        for next_status in ("ACCEPTED", "READY"):
            st2, _ = http_json(
                "POST",
                f"{base_url}/api/orders/{oid}/status",
                json.dumps({"status": next_status}).encode("utf-8"),
                {"Authorization": f"Bearer {restaurant['token']}"},
            )
            if st2 != 200:
                order_failures += 1
                return
        order_ids_ready.append((oid, time.time()))

    interval = max(0.01, args.duration_seconds / max(1, args.orders))
    print(f"Submitting {args.orders} orders over ~{args.duration_seconds}s...")
    with concurrent.futures.ThreadPoolExecutor(max_workers=20) as pool:
        futs = []
        for i in range(args.orders):
            futs.append(pool.submit(create_and_ready_order, i))
            if i % 10 == 0:
                pool.submit(ping_rider, riders[i % len(riders)])
            time.sleep(interval)
        concurrent.futures.wait(futs)

    print("Polling rider offers and accepting atomically...")
    ready_ts = {oid: ts for oid, ts in order_ids_ready}
    poll_deadline = time.time() + 45.0
    while time.time() < poll_deadline and len(assigned_by_order) < len(order_ids_ready):
        for r in riders:
            st, res = http_json(
                "GET",
                f"{base_url}/api/riders/{r['id']}/offers",
                headers={"Authorization": f"Bearer {r['token']}"},
            )
            if st != 200:
                continue
            for offer in res.get("offers", []):
                oid = offer["order_id"]
                acc_st, _ = http_json(
                    "POST",
                    f"{base_url}/api/riders/{r['id']}/offers/{offer['offer_id']}/accept",
                    b"{}",
                    {"Authorization": f"Bearer {r['token']}"},
                )
                if acc_st == 200:
                    if oid in assigned_by_order:
                        duplicate_assignments += 1
                    else:
                        assigned_by_order[oid] = r["id"]
                        if oid in ready_ts:
                            dispatch_latencies_ms.append((time.time() - ready_ts[oid]) * 1000.0)
                    rider_assignments[r["id"]] = rider_assignments.get(r["id"], 0) + 1
                    if rider_assignments[r["id"]] > args.rider_capacity:
                        capacity_violations += 1
        time.sleep(0.5)

    elapsed = max(0.001, time.time() - start_time)
    report = {
        "riders": args.riders,
        "orders_requested": args.orders,
        "orders_ready": len(order_ids_ready),
        "orders_assigned": len(assigned_by_order),
        "order_failures": order_failures,
        "duplicate_assignments": duplicate_assignments,
        "capacity_violations": capacity_violations,
        "throughput_orders_per_sec": round(len(order_ids_ready) / elapsed, 3),
        "create_latency_ms": {
            "p50": percentile(create_latencies_ms, 50),
            "p95": percentile(create_latencies_ms, 95),
            "p99": percentile(create_latencies_ms, 99),
            "mean": round(statistics.mean(create_latencies_ms), 2) if create_latencies_ms else None,
        },
        "dispatch_latency_ms": {
            "p50": percentile(dispatch_latencies_ms, 50),
            "p95": percentile(dispatch_latencies_ms, 95),
            "p99": percentile(dispatch_latencies_ms, 99),
            "mean": round(statistics.mean(dispatch_latencies_ms), 2)
            if dispatch_latencies_ms
            else None,
        },
    }
    print(json.dumps(report, indent=2))
    if output_path is not None:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        with open(output_path, "w", encoding="utf-8") as f:  # NOSONAR(S8707) path is confined to ./reports by resolve_output_path
            json.dump(report, f, indent=2)


if __name__ == "__main__":
    main()
