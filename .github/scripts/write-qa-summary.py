"""Writes QA results to the job summary instead of an Actions artifact.

Artifact uploads are blocked once the account's storage quota is spent, so the QA workflows
report what can be read as text: JUnit suite counts, the one-line result/title files the QA
scripts write, and how many other files (screenshots, logs) each path produced.
Usage: write-qa-summary.py <title> <path>...
"""
import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

TEXT_RESULTS = {'result.txt', 'window-title.txt'}

title, paths = sys.argv[1], [Path(p) for p in sys.argv[2:]]
lines = [f'### {title}', '']
for root in paths:
    if not root.exists():
        lines.append(f'- `{root}`: not produced')
        continue
    files = sorted(p for p in ([root] if root.is_file() else root.rglob('*')) if p.is_file())
    other = 0
    for path in files:
        if path.name.startswith('TEST-') and path.suffix == '.xml':
            try:
                suite = ET.parse(path).getroot()
                counts = ', '.join(f'{key} {suite.attrib.get(key, 0)}' for key in ['tests', 'failures', 'errors', 'skipped'])
                lines.append(f'- `{path}`: {counts}')
            except ET.ParseError:
                lines.append(f'- `{path}`: unreadable test report')
        elif path.name in TEXT_RESULTS:
            text = path.read_text(encoding='utf-8-sig', errors='replace').strip()
            lines.append(f'- `{path}`: {text}')
        else:
            other += 1
    if other:
        lines.append(f'- `{root}`: {other} other file(s), not kept (no artifact storage)')
summary = os.environ.get('GITHUB_STEP_SUMMARY')
text = '\n'.join(lines) + '\n'
if summary:
    with open(summary, 'a', encoding='utf-8') as out:
        out.write(text)
print(text)
