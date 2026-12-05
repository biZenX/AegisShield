import re
import sys
from pathlib import Path

lines = Path(sys.argv[1]).read_text(encoding="utf-8", errors="replace").splitlines()
patterns = re.compile(
    r"(^e: | error: |^FAILURE:|^\* What went wrong:|^\* Where:|"
    r"^Execution failed|^Could not |^Caused by: )",
    re.IGNORECASE,
)
indices = set()
for index, line in enumerate(lines):
    if patterns.search(line):
        indices.update(range(max(0, index - 1), min(len(lines), index + 12)))
selected = [lines[index] for index in sorted(indices)] or lines[-30:]
message = "\n".join(selected)[:30000]
message = message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print(f"::error title=Gradle diagnostics::{message}")
