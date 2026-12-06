"""Check version bumps and preservation of the source manifest."""
import tempfile
from pathlib import Path
import unittest

from bump_version import bump_version


class BumpVersionTest(unittest.TestCase):
    def test_bumps_and_explicit_versions(self):
        for bump, expected in [('patch', '1.2.4'), ('minor', '1.3.0'), ('major', '2.0.0'),
                               ('2.0.0-beta.1', '2.0.0-beta.1')]:
            with self.subTest(bump=bump), tempfile.TemporaryDirectory() as tmp:
                path = Path(tmp) / 'manifest.json'
                source = '{\n  "version": "1.2.3",\n  "apiVersion": 1\n}\n'
                path.write_text(source)
                self.assertEqual(bump_version(path, bump), ('1.2.3', expected))
                self.assertEqual(path.read_text(), source.replace('1.2.3', expected))

    def test_prerelease_bump(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'manifest.json'
            path.write_text('{"version": "1.2.3-beta.1"}')
            self.assertEqual(bump_version(path, 'minor'), ('1.2.3-beta.1', '1.3.0'))

    def test_dry_run_and_invalid_input_do_not_write(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'manifest.json'
            original = b'{"version": "1.2.3"}\n'
            path.write_bytes(original)
            self.assertEqual(bump_version(path, 'patch', dry_run=True), ('1.2.3', '1.2.4'))
            self.assertEqual(path.read_bytes(), original)
            for value in ['oops', 'v1.2.3', '1.2', '../1.2.3', '1.2.3\n']:
                with self.subTest(value=value), self.assertRaises(ValueError):
                    bump_version(path, value)
                self.assertEqual(path.read_bytes(), original)


if __name__ == '__main__':
    unittest.main()
