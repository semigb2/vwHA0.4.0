#!/usr/bin/env python3
"""Stop only the known vwHA bridge process on a selected phone."""
import argparse
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--adb', default='adb')
parser.add_argument('--serial', required=True)
args = parser.parse_args()
adb = [args.adb, '-s', args.serial]
listing = subprocess.check_output(adb + ['shell', 'ps -A -o PID,ARGS'], text=True)
for row in listing.splitlines():
    parts = row.strip().split(None, 1)
    if len(parts) == 2 and 'pl.vwha.PhoneBridge /data/local/tmp/vwha/token 8129' in parts[1] and parts[0].isdigit():
        subprocess.run(adb + ['shell', 'kill ' + parts[0]], check=True)
        print('Zatrzymano most vwHA.')
