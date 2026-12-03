#!/usr/bin/env python3
"""Submit an idempotent command and observe its recorded outcome."""
import argparse
import json
from pathlib import Path
import time
import urllib.request
import uuid

parser = argparse.ArgumentParser()
parser.add_argument('--host', required=True)
parser.add_argument('--port', type=int, default=8129)
parser.add_argument('--action', choices=['charge_limit', 'climate', 'temperature'], required=True)
parser.add_argument('--percent', type=int)
parser.add_argument('--temperature', type=float)
parser.add_argument('--enabled', choices=['on', 'off'])
parser.add_argument('--dry-run', action='store_true')
parser.add_argument('--id', default=None)
args = parser.parse_args()
token = (Path(__file__).resolve().parents[1] / 'secrets/api-token.txt').read_text().strip()
payload = {'id': args.id or uuid.uuid4().hex, 'action': args.action}
if args.percent is not None:
    payload['percent'] = args.percent
if args.temperature is not None:
    payload['temperature_c'] = args.temperature
if args.enabled is not None:
    payload['enabled'] = args.enabled == 'on'
if args.dry_run:
    payload['dry_run'] = True


def api(path, body=None):
    request = urllib.request.Request(
        f'http://{args.host}:{args.port}{path}',
        headers={'X-Token': token, 'Content-Type': 'application/json'},
        data=json.dumps(body).encode() if body is not None else None,
    )
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


job = api('/v1/commands', payload)
print('ID:', payload['id'], flush=True)
for _ in range(150):
    if job['status'] not in ['pending', 'running']:
        print(json.dumps(job, ensure_ascii=False, indent=2))
        raise SystemExit(0 if job['status'] in ['ready', 'app_confirmed'] else 1)
    time.sleep(2)
    job = api('/v1/commands/' + payload['id'])
raise SystemExit('Operacja trwa. Odczytaj jej status przez API; nie wysyłaj nowego ID.')
