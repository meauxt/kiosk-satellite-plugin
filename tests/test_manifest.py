"""Check numeric settings against the host's range/step requirements.

The SDK packaging tests validate version overrides, not host setting schemas.
These checks prevent a buildable ZIP from missing required numeric bounds.
"""
import json
import math
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class ManifestTest(unittest.TestCase):
    def test_numeric_settings_have_host_required_bounds(self):
        manifest = json.loads((ROOT / 'kiosk-satellite-plugin.json').read_text())
        for setting in manifest['settings']:
            if setting['type'] != 'number':
                continue
            with self.subTest(key=setting['key']):
                for key in ['min', 'max', 'default']:
                    self.assertIn(key, setting, f'Missing required numeric {key}')
                    self.assertIsInstance(setting[key], (int, float))
                    self.assertTrue(math.isfinite(setting[key]))
                low, high = setting['min'], setting['max']
                step = setting.get('step', 1)
                self.assertTrue(math.isfinite(step) and step > 0)
                self.assertLess(low, high)
                self.assertTrue(low <= setting['default'] <= high)
                stops = (high - low) / step
                if setting.get('input', 'slider') == 'slider':
                    self.assertTrue(1 <= stops <= 10000)
                    self.assertAlmostEqual(stops, round(stops), places=5)
                default_stop = (setting['default'] - low) / step
                self.assertAlmostEqual(default_stop, round(default_stop), places=5)

    def test_refresh_range_matches_runtime_limits(self):
        manifest = json.loads((ROOT / 'kiosk-satellite-plugin.json').read_text())
        refresh = next(s for s in manifest['settings'] if s['key'] == 'refreshSeconds')
        self.assertEqual((refresh['min'], refresh['max'], refresh['step']), (30, 3600, 1))


if __name__ == '__main__':
    unittest.main()
