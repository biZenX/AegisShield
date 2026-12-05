import re
import sys
from pathlib import Path

lines = Path(sys.argv[1]).read_text(encoding="utf-8", errors="replace").splitlines()
patterns = re.compile(
    r"(^e: |^e: file:| error: |^FAILURE:|^\* What went wrong:|^\* Where:|"
    r"^> |^Caused by: |^Execution failed|^Could not |^\* Try:)",
    re.IGNORECASE,
)
selected = [line for line in lines if patterns.search(line)]
if not selected:
    selected = lines[-30:]
message = "\n".join(selected[:60])[:12000]
message = message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print(f"::error title=Gradle diagnostics::{message}")
