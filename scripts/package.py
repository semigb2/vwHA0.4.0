#!/usr/bin/env python3
"""Build public artifacts from allowlisted files; credentials are never included."""
import json
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'dist'
COMPONENT = ROOT / 'custom_components/vwha_phone'
VERSION = json.loads((COMPONENT / 'manifest.json').read_text())['version']


def files(directory):
    return [p for p in directory.rglob('*') if p.is_file() and '__pycache__' not in p.parts and p.suffix != '.pyc']


def archive(path, entries):
    with ZipFile(path, 'w', ZIP_DEFLATED) as result:
        for source, target in entries:
            result.write(source, target)
    token_file = ROOT / 'secrets/api-token.txt'
    token = token_file.read_bytes().strip() if token_file.exists() else None
    with ZipFile(path) as result:
        for name in result.namelist():
            assert 'secrets/' not in name and '__pycache__' not in name
            if token:
                assert token not in result.read(name), f'Credential found in {name}'
    print(path.name)


def main():
    OUT.mkdir(exist_ok=True)
    archive(OUT / 'vwha_phone.zip', [(p, p.relative_to(COMPONENT).as_posix()) for p in files(COMPONENT)])
    source_files = [ROOT / p for p in ('README.md', 'LICENSE', '.gitignore', 'hacs.json', 'requirements-test.txt')]
    for folder in ('bridge', 'android', 'scripts', 'tests', 'config', 'custom_components', '.github'):
        source_files += files(ROOT / folder)
    archive(OUT / f'vwHA-source-{VERSION}.zip', [(p, p.relative_to(ROOT).as_posix()) for p in source_files])
    jar = OUT / 'vwha-phone-bridge.jar'
    bridge_version = ET.parse(ROOT / 'android/AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')
    apk = OUT / f'vwHA-bridge-{bridge_version}.apk'
    if jar.exists() or apk.exists():
        entries = [(p, p.relative_to(ROOT).as_posix()) for p in source_files if not p.is_relative_to(COMPONENT)]
        if jar.exists():entries.append((jar, 'dist/vwha-phone-bridge.jar'))
        if apk.exists():entries.append((apk,apk.relative_to(ROOT).as_posix()))
        archive(OUT / f'vwHA-phone-{VERSION}.zip', entries)


if __name__ == '__main__':
    main()
