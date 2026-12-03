#!/usr/bin/env python3
"""Set repository URLs from an explicit argument or GitHub Actions context."""
import argparse
import json
import os
from pathlib import Path
import re

parser = argparse.ArgumentParser()
parser.add_argument('--repo', default=os.environ.get('GITHUB_REPOSITORY'))
args = parser.parse_args()
if not args.repo or not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', args.repo):
    parser.error('Podaj --repo LOGIN/REPO albo uruchom w GitHub Actions.')
path = Path(__file__).resolve().parents[1] / 'custom_components/vwha_phone/manifest.json'
data = json.loads(path.read_text())
data.update(documentation=f'https://github.com/{args.repo}#readme',
            issue_tracker=f'https://github.com/{args.repo}/issues',
            codeowners=['@' + args.repo.split('/')[0]])
path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n')
print('Ustawiono metadane repozytorium:', args.repo)
