#!/usr/bin/env python3
"""Install or restart the bridge on one explicitly selected USB device."""
import argparse
import os
from pathlib import Path
import secrets
import subprocess
import json
import time
import urllib.request
import urllib.error

ROOT = Path(__file__).resolve().parents[1]
REMOTE = '/data/local/tmp/vwha'


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--adb', default='adb')
    parser.add_argument('--serial', required=True)
    args = parser.parse_args()
    adb = [args.adb, '-s', args.serial]

    def call(*parts):
        return subprocess.run(adb + list(parts), check=True, capture_output=True, text=True).stdout

    jar = ROOT / 'dist/vwha-phone-bridge.jar'
    if not jar.exists():
        raise SystemExit('Najpierw uruchom scripts/build.sh')
    secret_dir = ROOT / 'secrets'
    secret_dir.mkdir(exist_ok=True)
    token_file = secret_dir / 'api-token.txt'
    if not token_file.exists():
        fd = os.open(token_file, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        with os.fdopen(fd, 'w') as stream:
            stream.write(secrets.token_hex(32) + '\n')
    call('shell', f'mkdir -p {REMOTE}; chmod 700 {REMOTE}')
    call('push', str(jar), REMOTE + '/bridge.jar')
    call('push', str(ROOT / 'bridge/dashboard.html'), REMOTE + '/dashboard.html')
    call('push', str(token_file), REMOTE + '/token')
    call('shell', f'chmod 600 {REMOTE}/token; chmod 644 {REMOTE}/bridge.jar')
    # Match the complete known process command, never kill a PID from an unchecked file.
    processes = call('shell', 'ps -A -o PID,ARGS')
    for row in processes.splitlines():
        parts = row.strip().split(None, 1)
        if len(parts) == 2 and 'pl.vwha.PhoneBridge ' + REMOTE + '/token 8129' in parts[1] and parts[0].isdigit():
            call('shell', 'kill ' + parts[0])
            time.sleep(0.3)
    command = (f'CLASSPATH={REMOTE}/bridge.jar nohup app_process /system/bin '
               f'pl.vwha.PhoneBridge {REMOTE}/token 8129 '
               f'>{REMOTE}/bridge.log 2>&1 </dev/null &')
    call('shell', command)
    # app_process starts asynchronously. Verify authenticated readiness before success.
    local_port = call('forward', 'tcp:0', 'tcp:8129').strip()
    try:
        for attempt in range(30):
            try:
                request = urllib.request.Request(
                    f'http://127.0.0.1:{local_port}/health',
                    headers={'X-Token': token_file.read_text().strip()},
                )
                with urllib.request.urlopen(request, timeout=2) as response:
                    if json.load(response).get('connected'):
                        break
            except (OSError, ValueError, urllib.error.URLError):
                time.sleep(0.3)
        else:
            raise SystemExit('Most nie uruchomił się. Sprawdź /data/local/tmp/vwha/bridge.log na telefonie.')
    finally:
        call('forward', '--remove', 'tcp:' + local_port)
    print('Most uruchomiony na telefonie, port 8129.')
    print('Token pozostaje w secrets/api-token.txt (nie jest wypisywany w logu).')
    print('Po restarcie telefonu ponownie uruchom ten instalator przez USB.')


if __name__ == '__main__':
    main()
