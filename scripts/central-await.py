#!/usr/bin/env python3
"""Wait until Maven Central has validated a release deployment; exit 1 if it failed.

`SonatypeCentralPublishModule/publishAll` returns after the upload, before validation, so a
rejected deployment (e.g. a snapshot dependency) would otherwise look like a success.

Usage: central-await.py <deployment name>   (Mill names it `<checkout dir>-<version>`)
Env: MILL_SONATYPE_USERNAME, MILL_SONATYPE_PASSWORD (Central Portal token).
"""

import base64
import json
import os
import sys
import time
import urllib.request

API = "https://central.sonatype.com/api/v1/publisher"
DONE = {"PUBLISHED"}
FAILED = {"FAILED"}


def post(path: str, token: str, body: dict | None = None) -> dict:
    data = json.dumps(body).encode() if body is not None else None
    headers = {"Authorization": f"Bearer {token}", "Content-Type": "application/json"}
    req = urllib.request.Request(f"{API}/{path}", data=data, method="POST", headers=headers)
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.load(resp)


def main() -> int:
    name = sys.argv[1]
    user = os.environ["MILL_SONATYPE_USERNAME"]
    password = os.environ["MILL_SONATYPE_PASSWORD"]
    token = base64.b64encode(f"{user}:{password}".encode()).decode()

    query = {"page": 0, "size": 20, "sortField": "createTimestamp", "sortDirection": "desc"}
    deployments = post("deployments/files", token, query).get("deployments", [])
    match = next((d for d in deployments if d.get("deploymentName") == name), None)
    if match is None:
        print(f"no Central deployment named {name}", file=sys.stderr)
        return 1
    deployment_id = match["deploymentId"]
    print(f"deployment {deployment_id} ({name})")

    deadline = time.monotonic() + 45 * 60
    while time.monotonic() < deadline:
        status = post(f"status?id={deployment_id}", token)
        state = status.get("deploymentState")
        print(f"state: {state}", flush=True)
        if state in DONE:
            return 0
        if state in FAILED:
            print(json.dumps(status.get("errors"), indent=1), file=sys.stderr)
            return 1
        time.sleep(30)
    print("timed out waiting for Central", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
