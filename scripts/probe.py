#!/usr/bin/env python3
"""Read the API without printing the access token or raw UI."""
import argparse
import json
from pathlib import Path
import urllib.request

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--host', required=True)
    parser.add_argument('--port', type=int, default=8129)
    parser.add_argument('--state', action='store_true')
    parser.add_argument('--full', action='store_true', help='Odczytaj szczegóły i ustawienia przez nawigację UI')
    args = parser.parse_args()
    token = (ROOT / 'secrets/api-token.txt').read_text().strip()
    for path in ['/health', '/v1/device'] + (['/v1/state/full'] if args.full else ['/v1/state'] if args.state else []):
        request = urllib.request.Request(f'http://{args.host}:{args.port}{path}', headers={'X-Token': token})
        with urllib.request.urlopen(request, timeout=90) as response:
            print(path, json.dumps(json.load(response), ensure_ascii=False))


if __name__ == '__main__':
    main()
