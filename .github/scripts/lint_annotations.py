"""Turn an Android Lint XML report into GitHub annotations and a job summary."""
import os
import sys
import xml.etree.ElementTree as ET

LEVEL = {"Fatal": "error", "Error": "error", "Warning": "warning", "Information": "notice"}


def escape(text):
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def main(report):
    if not os.path.exists(report):
        print(f"No lint report at {report}")
        return
    workspace = os.environ.get("GITHUB_WORKSPACE", os.getcwd())
    counts = {}
    rows = []
    for issue in ET.parse(report).getroot().iter("issue"):
        severity = issue.get("severity", "Warning")
        counts[severity] = counts.get(severity, 0) + 1
        loc = issue.find("location")
        path = os.path.relpath(loc.get("file"), workspace) if loc is not None and loc.get("file") else ""
        line = loc.get("line", "") if loc is not None else ""
        msg = f"[{issue.get('id')}] {issue.get('message', '')}"
        props = f"file={path}" + (f",line={line}" if line else "") + f",title=Lint {severity}"
        print(f"::{LEVEL.get(severity, 'warning')} {props}::{escape(msg)}")
        rows.append(f"| {severity} | `{issue.get('id')}` | `{path}{':' + line if line else ''}` | {msg} |")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("## Android Lint\n\n")
            if not rows:
                f.write("No issues.\n")
            else:
                f.write(", ".join(f"{n} {s.lower()}" for s, n in sorted(counts.items())) + "\n\n")
                f.write("| Severity | Check | Location | Message |\n|---|---|---|---|\n")
                f.write("\n".join(rows) + "\n")
    print("Lint:", counts or "no issues")


if __name__ == "__main__":
    main(sys.argv[1])
