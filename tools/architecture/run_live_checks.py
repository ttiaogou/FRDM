"""Run current architecture checks separately from explicit historical audits.

Every listed historical case executes unchanged in the historical checkout CI
step. All other discovered cases run on the current checkout. Missing mappings
fail closed. Do not route safety or behavior checks here merely to pass CI.
"""
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
HISTORICAL_CASES = {
    "PpR00FreezeTest.test_checkout_matches_pre_migration_freeze",
    "PpR01ContractFreezeTest.test_existing_tests_rules_and_ci_gates_are_unchanged",
    "PpR01ContractFreezeTest.test_d01b_floating_export_contract_exact_migration",
    "PpR01ContractFreezeTest.test_g01e_agents_exact_append_only_migration",
    "PpR02TraceEvidenceTest.test_trace_oracles_are_unchanged",
    "M04MediaClickFreezeTest.test_device_verified_click_baseline",
    "M04MediaClickFreezeTest.test_changed_missing_or_duplicate_action_is_rejected",
    "M04MediaClickFreezeTest.test_changed_selector_and_reordered_steps_are_rejected",
    "M04MediaClickFreezeTest.test_unrelated_adapter_code_is_not_frozen",
}


def flatten(suite):
    for case in suite:
        if isinstance(case, unittest.TestSuite):
            yield from flatten(case)
        else:
            yield case


def main():
    discovered = unittest.defaultTestLoader.discover(
        str(ROOT / "tools/architecture"), pattern="test_*.py")
    live = unittest.TestSuite()
    historical = set()
    for case in flatten(discovered):
        key = ".".join(case.id().split(".")[-2:])
        if key in HISTORICAL_CASES:
            if key in historical:
                raise RuntimeError("Duplicate historical case: " + key)
            historical.add(key)
        else:
            live.addTest(case)
    if historical != HISTORICAL_CASES:
        raise RuntimeError("Historical case mapping mismatch: " + str(HISTORICAL_CASES - historical))
    print("Historical checkout audit cases:", ", ".join(sorted(historical)), flush=True)
    result = unittest.TextTestRunner(verbosity=2).run(live)
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    raise SystemExit(main())
