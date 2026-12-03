#!/usr/bin/env python3
"""Install the native, boot-enabled Android bridge, preserving API credentials."""
import argparse
from pathlib import Path
import subprocess
import secrets
import re
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser()
parser.add_argument('--adb',default='adb')
parser.add_argument('--serial',required=True)
args=parser.parse_args()
adb=[args.adb,'-s',args.serial]


def call(*parts,input=None):
    result=subprocess.run(adb+list(parts),input=input,capture_output=True)
    if result.returncode:
        raise SystemExit(result.stderr.decode(errors='replace')+result.stdout.decode(errors='replace'))
    return result.stdout


version=ET.parse(ROOT/'android/AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')
apk=ROOT/f'dist/vwHA-bridge-{version}.apk'
if not apk.exists():raise SystemExit('Zbuduj APK przez scripts/build_android.sh')
folder=ROOT/'secrets';folder.mkdir(exist_ok=True)
token=folder/'api-token.txt'
if not token.exists():token.write_text(secrets.token_hex(32)+'\n')
call('install','-r',str(apk))
for row in call('shell','ps -A -o PID,ARGS').decode().splitlines():
    parts=row.strip().split(None,1)
    if len(parts)==2 and parts[0].isdigit() and 'pl.vwha.PhoneBridge /data/local/tmp/vwha/token 8129' in parts[1]:call('shell','kill '+parts[0])
call('shell','run-as pl.vwha.bridge mkdir -p files')
call('shell',"run-as pl.vwha.bridge sh -c 'cat > files/import-token'",input=token.read_bytes())
legacy=subprocess.run(adb+['shell','cat /data/local/tmp/vwha/bridge-id'],capture_output=True).stdout.decode().strip()
if re.fullmatch(r'[0-9a-f-]{36}',legacy):
    call('shell',"run-as pl.vwha.bridge sh -c 'cat > files/bridge-id'",input=legacy.encode())
call('shell','am start -n pl.vwha.bridge/pl.vwha.app.MainActivity')
print('Zainstalowano vwHA Most. Token zachowany. Włącz usługę dostępności vwHA w telefonie.')
