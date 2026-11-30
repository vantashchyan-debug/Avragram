"""Wraps Russian Swift string literals of AvraUI in L("ru", "en").
   avra_l10n.py list <Sources dir>                 → prints JSON {literal source: [locations]} still to translate
   avra_l10n.py apply <Sources dir> <map.json>     → rewrites files using {literal source: english source}
A literal's "source" is its text between the quotes exactly as written in Swift (escapes, \\(…) included)."""
import glob, json, os, re, sys

CYR = re.compile("[А-Яа-яЁё]")
SKIP_FILES = {"AvraL10n.swift", "AvraChessNet.swift", "AvraDemo.swift"}
# lines whose text goes to the chat (must stay as Android expects) or is not UI
SKIP_LINE = re.compile(r'human:|static let letters|^\s*case\s+"|NSLog|print\(|forKey:|\bL\(\s*"')
# AvraSeaNet: only its screens (below this marker) are UI; above it are chat cards
SEA_UI_MARKER = "struct AvraSeaOnlineScreen"

def literals(src):
    """Yields (start, end, inner) for top-level single-line string literals."""
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if src.startswith("//", i):
            j = src.find("\n", i); i = n if j < 0 else j; continue
        if src.startswith("/*", i):
            j = src.find("*/", i + 2); i = n if j < 0 else j + 2; continue
        if src.startswith('"""', i):
            j = src.find('"""', i + 3); i = n if j < 0 else j + 3; continue
        if c == '"':
            j = skip_string(src, i)
            yield i, j, src[i + 1:j - 1]
            i = j; continue
        i += 1

def skip_string(src, i):
    """src[i] is the opening quote; returns the index after the closing quote."""
    i += 1
    while i < len(src):
        c = src[i]
        if c == "\\":
            if src[i + 1] == "(":
                i = skip_interp(src, i + 2); continue
            i += 2; continue
        if c == '"':
            return i + 1
        if c == "\n":
            raise ValueError("newline in string at %d" % i)
        i += 1
    raise ValueError("unterminated string")

def skip_interp(src, i):
    depth = 1
    while depth:
        c = src[i]
        if c == '"':
            i = skip_string(src, i); continue
        if c == "(": depth += 1
        elif c == ")": depth -= 1
        i += 1
    return i

def candidates(path, src):
    base = os.path.basename(path)
    if base in SKIP_FILES: return
    ui_from = src.find(SEA_UI_MARKER) if base == "AvraSeaNet.swift" else 0
    for s, e, inner in literals(src):
        if s < ui_from or not CYR.search(inner): continue
        ls = src.rfind("\n", 0, s) + 1; le = src.find("\n", e)
        line = src[ls:le]
        if SKIP_LINE.search(line): continue
        # already wrapped: L( "…"
        if re.search(r'\bL\(\s*$', src[max(0, s - 10):s]): continue
        yield s, e, inner, src.count("\n", 0, s) + 1

def main():
    mode, d = sys.argv[1], sys.argv[2]
    files = sorted(glob.glob(os.path.join(d, "*.swift")))
    if mode == "list":
        out = {}
        for f in files:
            src = open(f).read()
            for s, e, inner, ln in candidates(f, src):
                out.setdefault(inner, []).append("%s:%d" % (os.path.basename(f), ln))
        print(json.dumps(out, ensure_ascii=False, indent=1))
    else:
        tr = json.load(open(sys.argv[3]))
        missing = 0
        for f in files:
            src = open(f).read()
            parts, last = [], 0
            for s, e, inner, ln in candidates(f, src):
                if inner not in tr:
                    missing += 1; print("missing:", os.path.basename(f), ln, inner); continue
                parts.append(src[last:s]); parts.append('L("%s", "%s")' % (inner, tr[inner])); last = e
            parts.append(src[last:])
            new = "".join(parts)
            if new != src: open(f, "w").write(new)
        print("missing", missing)

main()
