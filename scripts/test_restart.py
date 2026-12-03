#!/usr/bin/env python3
"""Explicit device tests. Neither mode starts the app after the interruption."""
import argparse
import json
from pathlib import Path
import subprocess
import time
import urllib.request

parser=argparse.ArgumentParser()
parser.add_argument('--adb',default='adb')
parser.add_argument('--serial',required=True)
parser.add_argument('--host',required=True)
parser.add_argument('--mode',choices=['process','reboot'],required=True)
args=parser.parse_args()
token=(Path(__file__).resolve().parents[1]/'secrets/api-token.txt').read_text().strip()
adb=[args.adb,'-s',args.serial]


def health():
    request=urllib.request.Request(f'http://{args.host}:8129/health',headers={'X-Token':token})
    with urllib.request.urlopen(request,timeout=2) as response:return json.load(response)


before=health()
if not before.get('accessibility_ready'):raise SystemExit('Najpierw włącz dostępność i sprawdź odczyt.')
if args.mode=='reboot':
    subprocess.run(adb+['reboot'],check=True)
else:
    subprocess.run(adb+['shell','am','broadcast','-a','pl.vwha.TEST_PROCESS_RESTART','-n','pl.vwha.bridge/pl.vwha.app.RestartTestReceiver'],check=True,capture_output=True)
deadline=time.monotonic()+240
offline=False
time.sleep(2)
while time.monotonic()<deadline:
    try:
        after=health()
        restarted=offline or after.get('uptime_s',999999)<before.get('uptime_s',0)
        if restarted and after.get('accessibility_ready') and after.get('serial')==before.get('serial'):
            print('PASS:',args.mode,'— API i dostępność wróciły samodzielnie, token i identyfikator zachowane.')
            break
    except (OSError,ValueError):offline=True
    time.sleep(2)
else:
    raise SystemExit('Brak potwierdzenia w 240 s. Sprawdź odblokowanie telefonu, dostępność, baterię i Autostart Xiaomi.')
