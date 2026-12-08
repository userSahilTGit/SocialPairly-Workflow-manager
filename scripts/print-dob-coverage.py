import csv
from pathlib import Path

p = Path("target/site/jacoco/jacoco.csv")
rows = list(csv.DictReader(p.open(encoding="utf-8")))


def pct(covered: int, missed: int) -> float:
    total = covered + missed
    return 100.0 * covered / total if total else 100.0


focus = [
    "IdentityOnboardingService",
    "IdentityOnboardingController",
    "GlobalExceptionHandler",
]

print(f"{'CLASS':42} {'INSTR%':>8} {'BRANCH%':>8} {'LINE%':>8}")
print("-" * 72)
for name in focus:
    matches = [r for r in rows if r["CLASS"] == name]
    if not matches:
        print(f"{name:42} NOT IN REPORT")
        continue
    for r in matches:
        im, ic = int(r["INSTRUCTION_MISSED"]), int(r["INSTRUCTION_COVERED"])
        bm, bc = int(r["BRANCH_MISSED"]), int(r["BRANCH_COVERED"])
        lm, lc = int(r["LINE_MISSED"]), int(r["LINE_COVERED"])
        print(
            f"{r['CLASS']:42} {pct(ic, im):7.1f}% {pct(bc, bm):7.1f}% {pct(lc, lm):7.1f}%  "
            f"(branch {bc}/{bc + bm})"
        )
