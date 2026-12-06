#!/usr/bin/env python3
"""Bump the source plugin version without creating commits or tags."""
import argparse
import json
from pathlib import Path
import re

from plugin_manifest import build_manifest

ROOT = Path(__file__).resolve().parents[1]


def bump_version(path, bump, dry_run=False):
    source = build_manifest(path).decode('utf-8')
    current = json.loads(source)['version']
    if bump in ('major', 'minor', 'patch'):
        parts = [int(part) for part in current.split('-')[0].split('.')]
        index = ('major', 'minor', 'patch').index(bump)
        parts[index] += 1
        parts[index + 1:] = [0] * (2 - index)
        version = '.'.join(map(str, parts))
    else:
        version = bump
    # Apply the same validation used by release builds.
    build_manifest(path, version)
    # Preserve the manifest's existing formatting and all unrelated fields.
    updated, count = re.subn(
        r'("version"\s*:\s*)' + re.escape(json.dumps(current)),
        lambda match: match.group(1) + json.dumps(version),
        source,
    )
    if count != 1:
        raise ValueError('Expected exactly one version field in the manifest.')
    if not dry_run:
        path.write_bytes(updated.encode('utf-8'))
    return current, version


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('bump', help='major, minor, patch, or an explicit version (e.g. 1.2.0-beta.1)')
    parser.add_argument('--dry-run', action='store_true', help='Show the new version without editing the manifest')
    args = parser.parse_args()
    try:
        current, version = bump_version(ROOT / 'kiosk-satellite-plugin.json', args.bump, args.dry_run)
    except (ValueError, OSError) as exc:
        parser.error(str(exc))
    print(f'{current} -> {version}' + (' (dry run)' if args.dry_run else ''))


if __name__ == '__main__':
    main()
