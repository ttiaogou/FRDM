"""Compatibility command for the live architecture suite.

Historical methods are not test-discovered. Their original executable versions
and inputs remain available in Git history for optional forensic review.
No source fingerprints, exemptions or historical worktree checks are used.
"""
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))


def main():
    suite = unittest.defaultTestLoader.discover(
        str(ROOT / "tools/architecture"), pattern="test_*.py")
    return 0 if unittest.TextTestRunner(verbosity=2).run(suite).wasSuccessful() else 1


if __name__ == "__main__":
    raise SystemExit(main())
