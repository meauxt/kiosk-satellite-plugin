#!/usr/bin/env python3
"""Compile all plugin/SDK sources and run JVM model + HTTP integration tests.

Uses a checksum-pinned org.json implementation for tests only. Android supplies
org.json at runtime; no dependency is included in the plugin package.
Set JSON_JAR to an existing copy to test without internet access.
"""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import urllib.request

from android_sdk import android_platform

ROOT = Path(__file__).resolve().parents[1]
JSON_SHA256 = '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'
sdk_root = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', str(Path.home() / 'android-sdk'))))
platform = android_platform(sdk_root)
def tool(name):
    return str(Path(os.environ['JAVA_HOME']) / 'bin' / name) if os.environ.get('JAVA_HOME') else name

with tempfile.TemporaryDirectory(prefix='donetick-tests-') as tmp:
    tmp = Path(tmp)
    jar = Path(os.environ.get('JSON_JAR', str(tmp / 'json.jar')))
    if not jar.exists():
        with urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar', timeout=30) as response:
            jar.write_bytes(response.read())
    if hashlib.sha256(jar.read_bytes()).hexdigest() != JSON_SHA256:
        raise SystemExit('Test JSON JAR checksum mismatch')
    classes = tmp / 'classes'
    classes.mkdir()
    sources = sorted(path for folder in ['sdk/src', 'src', 'tests'] for path in (ROOT / folder).rglob('*.java'))
    subprocess.run([tool('javac'), '--release', '8', '-cp', os.pathsep.join([str(jar), str(platform)]), '-d', str(classes), *map(str, sources)], check=True)
    subprocess.run([tool('java'), '-ea', '-cp', os.pathsep.join([str(classes), str(jar), str(platform)]), 'com.donetick.kiosk.DonetickTest'], check=True)

subprocess.run([sys.executable, str(ROOT / 'tests' / 'test_manifest.py')], check=True)

for test in ['test_android_sdk.py', 'test_plugin_manifest.py', 'test_plugin_assets.py', 'test_bump_version.py']:
    subprocess.run([sys.executable, str(ROOT / 'tools' / test)], check=True)
