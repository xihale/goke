#!/usr/bin/env python3
"""Zero-dependency minifier for Goke LAN Web static assets (JS, CSS, HTML).

Strips comments and redundant whitespace while keeping repository source files
readable and untouched. Designed to run as a pre-package step (e.g. writing
into a Gradle build output directory) without external npm/node tools.

Usage:
    python3 scripts/minify_lanweb.py --src app/src/main/assets/lanweb/app --out build/lanweb-min
    python3 scripts/minify_lanweb.py --report
"""

from __future__ import annotations

import argparse
import sys
import zlib
from pathlib import Path

DEFAULT_SRC_DIR = Path("app/src/main/assets/lanweb/app")
TARGET_FILES = ("index.html", "styles.css", "app.js")

_JS_REGEX_PREFIX_KEYWORDS = frozenset(
    {
        "await",
        "case",
        "default",
        "delete",
        "do",
        "else",
        "export",
        "in",
        "instanceof",
        "new",
        "of",
        "return",
        "throw",
        "typeof",
        "void",
        "yield",
    }
)

_JS_CONDITIONAL_KEYWORDS = frozenset({"for", "if", "while", "with"})

_HTML_RAW_TAGS = frozenset({"code", "pre", "script", "style", "textarea"})

_HTML_BLOCK_TAGS = frozenset(
    {
        "article",
        "aside",
        "body",
        "circle",
        "defs",
        "div",
        "fieldset",
        "footer",
        "form",
        "g",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "head",
        "header",
        "hr",
        "html",
        "li",
        "line",
        "link",
        "main",
        "meta",
        "nav",
        "ol",
        "p",
        "path",
        "polygon",
        "polyline",
        "rect",
        "script",
        "section",
        "style",
        "svg",
        "table",
        "tbody",
        "td",
        "tfoot",
        "th",
        "thead",
        "title",
        "tr",
        "ul",
    }
)

_CSS_MATH_FUNCS = frozenset({"calc", "clamp", "max", "min"})


def _is_js_ident_start(ch: str) -> bool:
    return ch.isalpha() or ch in ("_", "$") or ord(ch) >= 0x80


def _is_js_ident_part(ch: str) -> bool:
    return ch.isalnum() or ch in ("_", "$") or ord(ch) >= 0x80


def _needs_js_separator(prev_ch: str, next_ch: str) -> bool:
    """Return True when omitting whitespace between prev_ch and next_ch could merge tokens."""
    if not prev_ch or not next_ch:
        return False
    if _is_js_ident_part(prev_ch) and _is_js_ident_part(next_ch):
        return True
    if prev_ch == "+" and next_ch == "+":
        return True
    if prev_ch == "-" and next_ch == "-":
        return True
    return prev_ch == "/" and next_ch in ("/", "*")


def _emit_js_token(out: list[str], token: str, pending_ws: str, prev_sig: str) -> tuple[str, str]:
    """Append a JS token with minimal safe separator and return (new_pending_ws, new_prev_sig)."""
    if not token:
        return pending_ws, prev_sig
    if out:
        if "\n" in pending_ws:
            # Preserve a single newline so Automatic Semicolon Insertion (ASI) stays exact.
            if prev_sig and prev_sig != "\n":
                out.append("\n")
        elif pending_ws and _needs_js_separator(prev_sig, token[0]):
            out.append(" ")
    out.append(token)
    return "", token[-1]


def _scan_quoted_string(src: str, start: int, quote: str) -> int:
    """Scan a single- or double-quoted string literal starting at start."""
    n = len(src)
    i = start + 1
    while i < n:
        ch = src[i]
        if ch == "\\":
            i += 2
            continue
        if ch == quote:
            return i + 1
        i += 1
    return n


def _scan_js_regex(src: str, start: int) -> int:
    """Scan a JS regex literal `/pattern/flags` starting at start."""
    n = len(src)
    i = start + 1
    in_char_class = False
    while i < n:
        ch = src[i]
        if ch == "\\":
            i += 2
            continue
        if ch == "[":
            in_char_class = True
            i += 1
            continue
        if ch == "]":
            in_char_class = False
            i += 1
            continue
        if ch == "/" and not in_char_class:
            i += 1
            while i < n and _is_js_ident_part(src[i]):
                i += 1
            return i
        if ch in ("\n", "\r"):
            # Unterminated regex on line; bail out conservatively.
            return start + 1
        i += 1
    return n


def _is_js_number_start(src: str, i: int) -> bool:
    ch = src[i]
    if ch.isdigit():
        return True
    return ch == "." and i + 1 < len(src) and src[i + 1].isdigit()


def _scan_js_number(src: str, start: int) -> int:
    n = len(src)
    i = start
    if src[i] == "0" and i + 1 < n and src[i + 1] in ("x", "X", "b", "B", "o", "O"):
        i += 2
        while i < n and (src[i].isalnum() or src[i] == "_"):
            i += 1
        return i
    while i < n and (src[i].isdigit() or src[i] == "_"):
        i += 1
    if i < n and src[i] == ".":
        i += 1
        while i < n and (src[i].isdigit() or src[i] == "_"):
            i += 1
    if i < n and src[i] in ("e", "E"):
        j = i + 1
        if j < n and src[j] in ("+", "-"):
            j += 1
        if j < n and src[j].isdigit():
            i = j
            while i < n and (src[i].isdigit() or src[i] == "_"):
                i += 1
    if i < n and src[i] == "n":
        i += 1
    return i


def minify_js(source: str) -> str:
    """Safely minify JavaScript by stripping comments and redundant whitespace.

    Preserves string literals, template literals (including nested ``${...}``
    expressions), regex literals, token separation, and ASI-significant newlines.
    License comments starting with ``/*!`` are preserved.
    """
    src = source.replace("\r\n", "\n").replace("\r", "\n")
    n = len(src)
    i = 0
    out: list[str] = []
    pending_ws = ""
    prev_sig = ""
    regex_allowed = True
    # Track template literal nesting: each entry is the brace depth of its `${...}`.
    template_brace_stack: list[int] = []
    brace_depth = 0
    # Track whether an open `(` belongs to if/while/for/with so `)` allows a regex next.
    paren_is_cond_stack: list[bool] = []
    last_word = ""

    def scan_template_chunk(pos: int) -> tuple[int, bool]:
        """Copy template text from pos until closing backtick or `${`. Returns (new_pos, entered_expr)."""
        start = pos
        while pos < n:
            ch = src[pos]
            if ch == "\\":
                pos += 2
                continue
            if ch == "`":
                out.append(src[start : pos + 1])
                return pos + 1, False
            if ch == "$" and pos + 1 < n and src[pos + 1] == "{":
                out.append(src[start : pos + 2])
                return pos + 2, True
            pos += 1
        out.append(src[start:n])
        return n, False

    while i < n:
        ch = src[i]

        # Whitespace
        if ch in (" ", "\t", "\n", "\f", "\v"):
            j = i + 1
            while j < n and src[j] in (" ", "\t", "\n", "\f", "\v"):
                j += 1
            pending_ws += src[i:j]
            i = j
            continue

        # Comments
        if ch == "/" and i + 1 < n:
            nxt = src[i + 1]
            if nxt == "/":
                j = src.find("\n", i + 2)
                if j == -1:
                    i = n
                else:
                    pending_ws += "\n"
                    i = j + 1
                continue
            if nxt == "*":
                end = src.find("*/", i + 2)
                if end == -1:
                    end = n
                    comment = src[i:n]
                else:
                    end += 2
                    comment = src[i:end]
                if comment.startswith("/*!"):
                    pending_ws, prev_sig = _emit_js_token(out, comment, pending_ws, prev_sig)
                elif "\n" in comment:
                    pending_ws += "\n"
                else:
                    pending_ws += " "
                i = end
                continue

        # Template literal
        if ch == "`":
            pending_ws, prev_sig = _emit_js_token(out, "`", pending_ws, prev_sig)
            i, entered_expr = scan_template_chunk(i + 1)
            if entered_expr:
                brace_depth += 1
                template_brace_stack.append(brace_depth)
                pending_ws = ""
                prev_sig = "{"
                regex_allowed = True
                last_word = ""
            else:
                prev_sig = "`"
                regex_allowed = False
                last_word = ""
            continue

        # Closing brace of a template `${...}` expression
        if ch == "}" and template_brace_stack and brace_depth == template_brace_stack[-1]:
            template_brace_stack.pop()
            brace_depth -= 1
            out.append("}")
            i, entered_expr = scan_template_chunk(i + 1)
            if entered_expr:
                brace_depth += 1
                template_brace_stack.append(brace_depth)
                pending_ws = ""
                prev_sig = "{"
                regex_allowed = True
                last_word = ""
            else:
                pending_ws = ""
                prev_sig = "`"
                regex_allowed = False
                last_word = ""
            continue

        # Strings
        if ch in ("'", '"'):
            end = _scan_quoted_string(src, i, ch)
            pending_ws, prev_sig = _emit_js_token(out, src[i:end], pending_ws, prev_sig)
            i = end
            regex_allowed = False
            last_word = ""
            continue

        # Regex literal
        if ch == "/" and regex_allowed:
            end = _scan_js_regex(src, i)
            if end > i + 1:
                pending_ws, prev_sig = _emit_js_token(out, src[i:end], pending_ws, prev_sig)
                i = end
                regex_allowed = False
                last_word = ""
                continue

        # Numbers
        if _is_js_number_start(src, i):
            end = _scan_js_number(src, i)
            pending_ws, prev_sig = _emit_js_token(out, src[i:end], pending_ws, prev_sig)
            i = end
            regex_allowed = False
            last_word = ""
            continue

        # Identifiers / keywords
        if _is_js_ident_start(ch):
            end = i + 1
            while end < n and _is_js_ident_part(src[end]):
                end += 1
            word = src[i:end]
            pending_ws, prev_sig = _emit_js_token(out, word, pending_ws, prev_sig)
            i = end
            regex_allowed = word in _JS_REGEX_PREFIX_KEYWORDS
            last_word = word
            continue

        # Multi-char operators that affect regex/separator rules
        if ch in ("+", "-") and i + 1 < n and src[i + 1] == ch:
            op = ch + ch
            pending_ws, prev_sig = _emit_js_token(out, op, pending_ws, prev_sig)
            i += 2
            last_word = ""
            # Postfix `++`/`--` keeps regex_allowed False; prefix keeps it True.
            continue

        # Punctuation / single-char operators
        if ch == "{":
            brace_depth += 1
            pending_ws, prev_sig = _emit_js_token(out, ch, pending_ws, prev_sig)
            regex_allowed = True
        elif ch == "}":
            brace_depth = max(0, brace_depth - 1)
            pending_ws, prev_sig = _emit_js_token(out, ch, pending_ws, prev_sig)
            regex_allowed = True
        elif ch == "(":
            paren_is_cond_stack.append(last_word in _JS_CONDITIONAL_KEYWORDS)
            pending_ws, prev_sig = _emit_js_token(out, ch, pending_ws, prev_sig)
            regex_allowed = True
        elif ch == ")":
            is_cond = paren_is_cond_stack.pop() if paren_is_cond_stack else False
            pending_ws, prev_sig = _emit_js_token(out, ch, pending_ws, prev_sig)
            regex_allowed = is_cond
        elif ch in ("]", "."):
            pending_ws, prev_sig = _emit_js_token(out, ch, pending_ws, prev_sig)
            regex_allowed = False
        else:
            pending_ws, prev_sig = _emit_js_token(out, ch, pending_ws, prev_sig)
            regex_allowed = True

        last_word = ""
        i += 1

    result = "".join(out).strip()
    return result + "\n" if result else ""


def minify_css(source: str) -> str:
    """Safely minify CSS by stripping comments and redundant whitespace.

    Preserves string literals, ``url(...)`` contents, descendant selector
    spacing before ``:``, and whitespace around ``+``/``-`` inside ``calc()``,
    ``min()``, ``max()``, and ``clamp()``. License comments ``/*!`` are kept.
    """
    src = source.replace("\r\n", "\n").replace("\r", "\n")
    n = len(src)
    i = 0
    out: list[str] = []
    pending_space = False
    suppress_next_space = True
    # Track active paren scopes; value is True when inside calc/min/max/clamp.
    math_paren_stack: list[bool] = []
    last_ident = ""

    def emit(text: str) -> None:
        nonlocal pending_space, suppress_next_space
        if pending_space and not suppress_next_space and out:
            out.append(" ")
        out.append(text)
        pending_space = False
        suppress_next_space = False

    def trim_trailing_space() -> None:
        while out and out[-1] == " ":
            out.pop()

    def in_math_func() -> bool:
        return any(math_paren_stack)

    while i < n:
        ch = src[i]

        # Comments
        if ch == "/" and i + 1 < n and src[i + 1] == "*":
            end = src.find("*/", i + 2)
            if end == -1:
                comment = src[i:n]
                i = n
            else:
                comment = src[i : end + 2]
                i = end + 2
            if comment.startswith("/*!"):
                emit(comment)
            else:
                pending_space = pending_space or bool(out)
            continue

        # Strings
        if ch in ("'", '"'):
            end = _scan_quoted_string(src, i, ch)
            emit(src[i:end])
            i = end
            last_ident = ""
            continue

        # Whitespace
        if ch in (" ", "\t", "\n", "\f", "\v"):
            if out and not suppress_next_space:
                pending_space = True
            i += 1
            while i < n and src[i] in (" ", "\t", "\n", "\f", "\v"):
                i += 1
            continue

        # `url(...)` — preserve raw argument intact
        if (ch == "u" or ch == "U") and src[i : i + 4].lower() == "url(":
            j = i + 4
            depth = 1
            while j < n and depth > 0:
                c = src[j]
                if c in ("'", '"'):
                    j = _scan_quoted_string(src, j, c)
                    continue
                if c == "(":
                    depth += 1
                elif c == ")":
                    depth -= 1
                j += 1
            emit(src[i:j])
            i = j
            last_ident = ""
            continue

        # Identifiers (to detect calc/min/max/clamp) and CSS custom properties (`--foo`)
        if ch.isalpha() or ch in ("_", "-"):
            if ch == "-" and in_math_func() and (i + 1 >= n or src[i + 1].isspace()):
                # Keep surrounding whitespace around binary `-` in math functions,
                # while keeping negative numbers (`-8px`) and custom props (`--x`) intact.
                emit(ch)
                i += 1
                last_ident = ""
                continue
            j = i + 1
            while j < n and (src[j].isalnum() or src[j] in ("_", "-")):
                j += 1
            ident = src[i:j]
            emit(ident)
            last_ident = ident.lower()
            i = j
            continue

        # Structural punctuation
        if ch == "{":
            trim_trailing_space()
            pending_space = False
            suppress_next_space = True
            out.append("{")
        elif ch == "}":
            trim_trailing_space()
            if out and out[-1] == ";":
                out.pop()
            pending_space = False
            suppress_next_space = True
            out.append("}")
        elif ch == ";":
            trim_trailing_space()
            pending_space = False
            suppress_next_space = True
            out.append(";")
        elif ch == ",":
            trim_trailing_space()
            pending_space = False
            suppress_next_space = True
            out.append(",")
        elif ch == ":":
            # Only strip space after `:`; preserve space before `:` so `a :hover` stays intact.
            if pending_space and not suppress_next_space and out:
                out.append(" ")
            pending_space = False
            suppress_next_space = True
            out.append(":")
        elif ch == "(":
            is_math = last_ident in _CSS_MATH_FUNCS
            math_paren_stack.append(is_math)
            if not is_math and last_ident == "" and pending_space and not suppress_next_space:
                out.append(" ")
            pending_space = False
            suppress_next_space = True
            out.append("(")
        elif ch == ")":
            if math_paren_stack:
                math_paren_stack.pop()
            trim_trailing_space()
            pending_space = False
            suppress_next_space = False
            out.append(")")
        elif ch in (">", "~"):
            trim_trailing_space()
            pending_space = False
            suppress_next_space = True
            out.append(ch)
        elif ch == "+":
            if in_math_func():
                emit(ch)
            else:
                trim_trailing_space()
                pending_space = False
                suppress_next_space = True
                out.append("+")
        else:
            emit(ch)

        last_ident = ""
        i += 1

    return "".join(out).strip()


def _collapse_html_tag(tag_text: str) -> str:
    """Collapse redundant whitespace inside an HTML opening/self-closing tag."""
    n = len(tag_text)
    i = 0
    out: list[str] = []
    pending_space = False
    while i < n:
        ch = tag_text[i]
        if ch in ("'", '"'):
            end = _scan_quoted_string(tag_text, i, ch)
            if pending_space:
                out.append(" ")
                pending_space = False
            out.append(tag_text[i:end])
            i = end
            continue
        if ch in (" ", "\t", "\n", "\r", "\f"):
            pending_space = True
            i += 1
            continue
        if ch == ">" or (ch == "/" and i + 1 < n and tag_text[i + 1] == ">"):
            pending_space = False
            out.append(ch)
            i += 1
            continue
        if pending_space:
            out.append(" ")
            pending_space = False
        out.append(ch)
        i += 1
    return "".join(out)


def _extract_tag_name(tag_text: str) -> tuple[str, bool]:
    """Return (lowercase_tag_name, is_closing) for an HTML tag like `<div ...>` or `</div>`."""
    s = tag_text[1:-1].strip()
    is_closing = s.startswith("/")
    if is_closing:
        s = s[1:].lstrip()
    name_end = 0
    while name_end < len(s) and (s[name_end].isalnum() or s[name_end] in ("-", ":")):
        name_end += 1
    return s[:name_end].lower(), is_closing


def minify_html(source: str) -> str:
    """Safely minify HTML by stripping comments and redundant whitespace.

    Preserves raw/preformatted elements (``<pre>``, ``<code>``, ``<textarea>``,
    ``<script>``, ``<style>``), quoted attribute values, doctype, and inline
    whitespace between phrasing elements.
    """
    src = source.replace("\r\n", "\n").replace("\r", "\n")
    n = len(src)
    i = 0
    tokens: list[tuple[str, str]] = []  # (kind, value): "comment", "tag", "raw", "text"
    raw_stack: list[str] = []

    while i < n:
        if raw_stack:
            close_tag = f"</{raw_stack[-1]}"
            idx = src.lower().find(close_tag, i)
            if idx == -1:
                tokens.append(("raw", src[i:n]))
                break
            tokens.append(("raw", src[i:idx]))
            i = idx
            raw_stack.pop()
            continue

        if src.startswith("<!--", i):
            end = src.find("-->", i + 4)
            if end == -1:
                i = n
            else:
                comment = src[i : end + 3]
                if comment.startswith("<!--[if"):
                    tokens.append(("comment", comment))
                i = end + 3
            continue

        if src[i] == "<":
            # Scan until closing `>` outside quotes
            j = i + 1
            while j < n:
                c = src[j]
                if c in ("'", '"'):
                    j = _scan_quoted_string(src, j, c)
                    continue
                if c == ">":
                    j += 1
                    break
                j += 1
            tag = src[i:j]
            if tag.upper().startswith("<!DOCTYPE"):
                tokens.append(("tag", _collapse_html_tag(tag)))
            else:
                collapsed = _collapse_html_tag(tag)
                tokens.append(("tag", collapsed))
                tag_name, is_closing = _extract_tag_name(collapsed)
                if not is_closing and not collapsed.endswith("/>") and tag_name in _HTML_RAW_TAGS:
                    raw_stack.append(tag_name)
            i = j
            continue

        next_lt = src.find("<", i)
        if next_lt == -1:
            tokens.append(("text", src[i:n]))
            break
        tokens.append(("text", src[i:next_lt]))
        i = next_lt

    def is_block_tag_token(tok: tuple[str, str] | None) -> bool:
        if tok is None or tok[0] != "tag":
            return False
        if tok[1].upper().startswith("<!DOCTYPE"):
            return True
        name, _ = _extract_tag_name(tok[1])
        return name in _HTML_BLOCK_TAGS

    out: list[str] = []
    num_tokens = len(tokens)
    for idx, (kind, value) in enumerate(tokens):
        if kind != "text":
            out.append(value)
            continue
        if not value:
            continue
        if value.strip() == "":
            prev_tok = tokens[idx - 1] if idx > 0 else None
            next_tok = tokens[idx + 1] if idx + 1 < num_tokens else None
            if prev_tok is None or next_tok is None:
                continue
            if is_block_tag_token(prev_tok) or is_block_tag_token(next_tok):
                continue
            out.append(" ")
            continue
        # Collapse runs of whitespace in text nodes to single space.
        collapsed_text = " ".join(value.split())
        if value[0].isspace():
            prev_tok = tokens[idx - 1] if idx > 0 else None
            if prev_tok is not None and not is_block_tag_token(prev_tok):
                collapsed_text = " " + collapsed_text
        if value[-1].isspace():
            next_tok = tokens[idx + 1] if idx + 1 < num_tokens else None
            if next_tok is not None and not is_block_tag_token(next_tok):
                collapsed_text = collapsed_text + " "
        out.append(collapsed_text)

    return "".join(out).strip()


def minify_asset(filename: str, content: str) -> str:
    """Dispatch minification based on file extension."""
    suffix = Path(filename).suffix.lower()
    if suffix == ".js":
        return minify_js(content)
    if suffix == ".css":
        return minify_css(content)
    if suffix in (".html", ".htm"):
        return minify_html(content)
    raise ValueError(f"Unsupported asset type: {filename}")


def _deflate_size(data: bytes, level: int = 9) -> int:
    return len(zlib.compress(data, level=level))


def format_report(src_dir: Path) -> tuple[str, dict[str, dict[str, int]]]:
    """Minify target files in memory and format a raw vs deflate savings report."""
    lines = [
        f"{'File':<14} {'Raw Orig':>10} {'Raw Min':>10} {'Saved':>8} {'Defl9 Orig':>11} {'Defl9 Min':>10} {'Saved':>8}"
    ]
    stats: dict[str, dict[str, int]] = {}
    tot_raw_orig = tot_raw_min = tot_d9_orig = tot_d9_min = 0

    for name in TARGET_FILES:
        src_path = src_dir / name
        orig_text = src_path.read_text(encoding="utf-8")
        min_text = minify_asset(name, orig_text)
        orig_bytes = orig_text.encode("utf-8")
        min_bytes = min_text.encode("utf-8")

        raw_orig = len(orig_bytes)
        raw_min = len(min_bytes)
        d9_orig = _deflate_size(orig_bytes, level=9)
        d9_min = _deflate_size(min_bytes, level=9)

        tot_raw_orig += raw_orig
        tot_raw_min += raw_min
        tot_d9_orig += d9_orig
        tot_d9_min += d9_min

        raw_pct = (1.0 - raw_min / raw_orig) * 100.0 if raw_orig else 0.0
        d9_pct = (1.0 - d9_min / d9_orig) * 100.0 if d9_orig else 0.0
        stats[name] = {
            "raw_orig": raw_orig,
            "raw_min": raw_min,
            "deflate9_orig": d9_orig,
            "deflate9_min": d9_min,
        }
        lines.append(
            f"{name:<14} {raw_orig:>10} {raw_min:>10} {raw_pct:>7.1f}% {d9_orig:>11} {d9_min:>10} {d9_pct:>7.1f}%"
        )

    tot_raw_pct = (1.0 - tot_raw_min / tot_raw_orig) * 100.0 if tot_raw_orig else 0.0
    tot_d9_pct = (1.0 - tot_d9_min / tot_d9_orig) * 100.0 if tot_d9_orig else 0.0
    lines.append(
        f"{'TOTAL':<14} {tot_raw_orig:>10} {tot_raw_min:>10} {tot_raw_pct:>7.1f}% {tot_d9_orig:>11} {tot_d9_min:>10} {tot_d9_pct:>7.1f}%"
    )
    return "\n".join(lines), stats


def minify_directory(src_dir: Path, out_dir: Path) -> None:
    """Minify target files from src_dir into out_dir without modifying src_dir."""
    if src_dir.resolve() == out_dir.resolve():
        raise ValueError("Output directory must not be the same as source directory")
    out_dir.mkdir(parents=True, exist_ok=True)
    for name in TARGET_FILES:
        src_path = src_dir / name
        if not src_path.is_file():
            raise FileNotFoundError(f"Missing source asset: {src_path}")
        orig_text = src_path.read_text(encoding="utf-8")
        min_text = minify_asset(name, orig_text)
        (out_dir / name).write_text(min_text, encoding="utf-8")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Zero-dependency minifier for Goke LAN Web assets")
    parser.add_argument(
        "--src",
        type=Path,
        default=DEFAULT_SRC_DIR,
        help="Source directory containing index.html, styles.css, app.js",
    )
    parser.add_argument(
        "--out",
        type=Path,
        default=None,
        help="Output directory for minified assets (must differ from --src)",
    )
    parser.add_argument(
        "--report",
        action="store_true",
        help="Print raw and deflate-9 byte savings report",
    )
    args = parser.parse_args(argv)

    if args.out is None and not args.report:
        parser.error("Provide --out <dir> and/or --report")

    if args.out is not None:
        minify_directory(args.src, args.out)
    if args.report:
        report_text, _ = format_report(args.src)
        print(report_text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
