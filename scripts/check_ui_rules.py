#!/usr/bin/env python3
"""静态检查 Compose UI 与桌面小组件布局中的常见排版与设计规范红线。"""

from __future__ import annotations

import pathlib
import re
import sys
import xml.sax
import xml.sax.handler

ROOT = pathlib.Path(__file__).resolve().parent.parent
APP_SRC_DIR = ROOT / "app" / "src" / "main" / "java"
UI_DIR = APP_SRC_DIR / "app" / "goke" / "ui"
WIDGET_DIR = APP_SRC_DIR / "app" / "goke" / "widget"
LAYOUT_DIR = ROOT / "app" / "src" / "main" / "res" / "layout"
STRINGS_XML = ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml"

KT_OPT_OUT = "// ui-lint-ok:"
XML_OPT_OUT = "<!-- ui-lint-ok:"

RAW_EXCEPTION_PATTERNS = (
    (
        re.compile(r"\b(?:err|e|ex|error|throwable|te|failure)\s*\??\.message\b"),
        "UI 层禁止直接使用原始异常 .message，请改用 ErrorMessageMapper.mapMessage / mapJxfwMessage（诊断用途请加 // ui-lint-ok:）",
    ),
    (
        re.compile(r"\bexceptionOrNull\s*\(\s*\)\s*\??\.message\b"),
        "UI 层禁止直接使用 exceptionOrNull()?.message，请改用 ErrorMessageMapper.mapMessage / mapJxfwMessage（诊断用途请加 // ui-lint-ok:）",
    ),
    (
        re.compile(r"\.javaClass\.simpleName\b"),
        "UI 层禁止直接暴露 Kotlin 类名 .javaClass.simpleName，请改用 ErrorMessageMapper.mapMessage（诊断用途请加 // ui-lint-ok:）",
    ),
)
BANNED_INTERNAL_JARGON_RE = re.compile(r"(半开源|逆向|协议适配器|私有协议)")
TONAL_FIELD_SEARCH_ARG_RE = re.compile(
    r"\b(?:placeholder|label)\s*=\s*(?:[A-Za-z0-9_.]+\s*\(\s*)?R\.string\.[A-Za-z0-9_]*search[A-Za-z0-9_]*",
    re.IGNORECASE,
)
SPATIAL_TOKEN_NAMES = (
    "spec|press|expressivePop|tuckExit|layoutSettle|"
    "layoutSettleSpec|gestureSettleSpec|liquidGlideSpec|"
    "overlayEnterSpec|routeSettleSpec|pressSpec|expressivePopSpec|tuckExitSpec"
)
SPATIAL_TOKEN_RE = re.compile(rf"\bMintTheme\.(?:{SPATIAL_TOKEN_NAMES})\b")
FADE_ASSIGN_SPATIAL_RE = re.compile(
    rf"\b[A-Za-z0-9_]*fade[A-Za-z0-9_]*\s*=\s*MintTheme\.(?:{SPATIAL_TOKEN_NAMES})\b",
    re.IGNORECASE,
)
EFFECTS_TOKEN_RE = re.compile(r"\bMintTheme\.(?:effects|fastEffects)\b")
SLIDE_ASSIGN_EFFECTS_RE = re.compile(
    r"\b[A-Za-z0-9_]*(?:slide|scale)[A-Za-z0-9_]*\s*=\s*MintTheme\.(?:effects|fastEffects)\b",
    re.IGNORECASE,
)
SPATIAL_TYPE_EFFECTS_RE = re.compile(
    r"\bMintTheme\.(?:effects|fastEffects)\s*<\s*(?:[A-Za-z0-9_.]+\.)?(?:IntOffset|IntSize|Dp)\s*>"
)
MINT_THEME_VAR_RE = re.compile(r"\b(?:val|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*MintTheme\.")
USING_TRANSFORM_RE = re.compile(r"(?:\.\s*using\s*\(|\busing\b)")
REDUCE_IF_RE = re.compile(r"\bif\s*\([^)]*reduce[^)]*\)\s*\{")
REDUCE_GUARD_IF_RE = re.compile(r"\bif\s*\([^)]*(?:LocalReduceMotion|[Rr]educe)[^)]*\)\s*\{")
REDUCE_GUARD_INLINE_IF_RE = re.compile(r"\bif\s*\([^)]*(?:LocalReduceMotion|[Rr]educe)[^)]*\)")
ELSE_BLOCK_RE = re.compile(r"\s*else\s*\{")
DETERMINATE_PROGRESS_ARG_RE = re.compile(r"\bprogress\s*=")
DETERMINATE_PROGRESS_LAMBDA_RE = re.compile(r"^(?:Circular|Linear)ProgressIndicator\s*\(\s*\{")
REDUCE_GUARD_RE = re.compile(
    r"\b(?:current)?[A-Za-z0-9_]*[Rr]educe[A-Za-z0-9_]*\b|\bLocalReduceMotion\b|\breduceMotion\s*\("
)
NAMED_ARG_PREFIX_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*\s*=(?!=)")
ANIMATION_SPEC_NAMED_ARG_RE = re.compile(r"^animationSpec\s*=(?!=)")
BARE_ANIMATION_SPEC_POSITIONS: dict[str, int] = {
    "animateFloatAsState": 1,
    "animateDpAsState": 1,
    "animateColorAsState": 1,
    "animateIntAsState": 1,
    "animateSizeAsState": 1,
    "animateOffsetAsState": 1,
    "animateIntOffsetAsState": 1,
    "animateIntSizeAsState": 1,
    "animateRectAsState": 1,
    "animateValueAsState": 2,
    "fadeIn": 0,
    "fadeOut": 0,
    "scaleIn": 0,
    "scaleOut": 0,
    "slideIn": 0,
    "slideOut": 0,
    "slideInHorizontally": 0,
    "slideOutHorizontally": 0,
    "slideInVertically": 0,
    "slideOutVertically": 0,
    "expandIn": 0,
    "shrinkOut": 0,
    "expandHorizontally": 0,
    "shrinkHorizontally": 0,
    "expandVertically": 0,
    "shrinkVertically": 0,
    "animateContentSize": 0,
    "Crossfade": 2,
    "animateTo": 1,
    "animateScrollToPage": 2,
}
ALPHA_IDENTIFIER_RE = re.compile(r"(?:alpha|opacity)", re.IGNORECASE)
LABEL_ARG_RE = re.compile(r'\blabel\s*=\s*"([^"]*)"')
ADHOC_MOTION_SPEC_RE = re.compile(
    r"(?<![.\w])(?:spring|tween|exponentialDecay)\s*(?:<[^>]+>\s*)?\("
)
ANIMATED_VISIBILITY_NULL_GUARD_RE = re.compile(r"([A-Za-z_][A-Za-z0-9_.]*)\s*!=\s*null\b")
ANIMATED_VISIBILITY_NONEMPTY_GUARD_RE = re.compile(
    r"([A-Za-z_][A-Za-z0-9_.]*)\.(?:isNotEmpty|isNotBlank)\s*\(\s*\)"
)
COLLECTION_READ_METHODS = (
    "forEach|forEachIndexed|map|mapIndexed|take|first|firstOrNull|"
    "last|lastOrNull|size|count|joinToString|filter|sortedBy|indices"
)
MINT_CONTENT_SWAP_EARLY_RETURN_RE = re.compile(
    r"\?:\s*return@(?:MintContentSwap|Column|Row|Box|Surface|MintCard|AnimatedContent|Crossfade)\b"
)
OVERLAY_ZERO_ANIMATABLE_RE = re.compile(
    r"\b(?:val|var)\s+("
    r"(?:overlay|dialog|sheet|modal|popup|scrim|enter|fade|box)(?:Progress|Alpha)"
    r"|progress|alpha"
    r")\s*=\s*remember(?:\s*\([^)]*\))?\s*\{\s*Animatable\s*\(\s*0f\s*\)\s*\}"
)
COMPOSE_FILE_RE = re.compile(r"@Composable\b|(?<![.\w])setContent\s*[\({]")
TOUCH_TARGET_DIM_RE = re.compile(
    r"\.(size|height|width)\(\s*(\d+(?:\.\d+)?)\.dp\s*\)"
    r"|\.(size)\(\s*(?:(?:width|height)\s*=\s*)?(\d+(?:\.\d+)?)\.dp\s*,\s*(?:(?:width|height)\s*=\s*)?(\d+(?:\.\d+)?)\.dp\s*,?\s*\)"
    r"|\.(heightIn|widthIn|sizeIn)\(\s*([^)]*)\)"
)
TOUCH_TARGET_MIN_ARG_RE = re.compile(r"\b(?:min|minWidth|minHeight)\s*=\s*(\d+(?:\.\d+)?)\.dp\b")
TOUCH_TARGET_ALWAYS_INTERACTIVE = (
    "IconButton",
    "FilledTonalButton",
    "Button",
    "TextButton",
    "OutlinedButton",
)
TOUCH_TARGET_COMPOSABLES = (
    *TOUCH_TARGET_ALWAYS_INTERACTIVE,
    "Box",
    "Row",
    "Column",
    "Surface",
    "Text",
)
CLICKABLE_MODIFIER_RE = re.compile(r"\b(?:mintClickable|mintPressable)\b")
MIN_TOUCH_TARGET_DP = 48.0
COURSE_COLOR_BYPASS_RE = re.compile(r"\bMintTheme\.colors\.(bg|fg)\s*\(([^)]*)\)")


def is_compose_kotlin_file(path: pathlib.Path) -> bool:
    """判断 Kotlin 文件是否包含 Compose UI（@Composable 或 setContent）。"""
    return bool(COMPOSE_FILE_RE.search(path.read_text(encoding="utf-8")))


def discover_ui_kotlin_files() -> list[pathlib.Path]:
    """收集 ui/ 下全部 Kotlin 文件以及 widget/ 下的 Compose Kotlin 文件。"""
    kt_files = sorted(UI_DIR.rglob("*.kt")) if UI_DIR.exists() else []
    if WIDGET_DIR.exists():
        kt_files.extend(p for p in sorted(WIDGET_DIR.rglob("*.kt")) if is_compose_kotlin_file(p))
    return kt_files


def has_opt_out(lines: list[str], line_no: int, marker: str) -> bool:
    idx = line_no - 1
    if 0 <= idx < len(lines) and marker in lines[idx]:
        return True
    return idx - 1 >= 0 and marker in lines[idx - 1]


def find_balanced_parens(text: str, open_paren_idx: int) -> int | None:
    """从 '(' 位置起扫描匹配的 ')'，跳过双引号字符串与注释。"""
    depth = 0
    i = open_paren_idx
    n = len(text)
    in_str = False
    while i < n:
        ch = text[i]
        if in_str:
            if ch == "\\" and i + 1 < n:
                i += 2
                continue
            if ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
            elif ch == "/" and i + 1 < n and text[i + 1] == "/":
                nl = text.find("\n", i)
                if nl == -1:
                    return None
                i = nl + 1
                continue
            elif ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    return i + 1
        i += 1
    return None


def find_balanced_braces(text: str, open_brace_idx: int) -> int | None:
    """从 '{' 位置起扫描匹配的 '}'，跳过双引号字符串与注释。"""
    depth = 0
    i = open_brace_idx
    n = len(text)
    in_str = False
    while i < n:
        ch = text[i]
        if in_str:
            if ch == "\\" and i + 1 < n:
                i += 2
                continue
            if ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
            elif ch == "/" and i + 1 < n and text[i + 1] == "/":
                nl = text.find("\n", i)
                if nl == -1:
                    return None
                i = nl + 1
                continue
            elif ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0:
                    return i + 1
        i += 1
    return None


def iter_calls(text: str, names: tuple[str, ...]):
    pattern = re.compile(r"\b(" + "|".join(names) + r")\s*\(")
    for m in pattern.finditer(text):
        open_idx = m.end() - 1
        end_idx = find_balanced_parens(text, open_idx)
        if end_idx is None:
            continue
        yield m.group(1), m.start(), text[m.start() : end_idx]


def _iter_top_level_calls(
    text: str,
    start_offset: int,
    end_offset: int,
    names: tuple[str, ...],
):
    """在 [start_offset, end_offset) 内仅扫描顶层（花括号/圆括号深度均为 0）的指定调用。"""
    pattern = re.compile(r"(" + "|".join(names) + r")\s*\(")
    brace_depth = 0
    paren_depth = 0
    in_str = False
    i = start_offset
    while i < end_offset:
        ch = text[i]
        if in_str:
            if ch == "\\" and i + 1 < end_offset:
                i += 2
                continue
            if ch == '"':
                in_str = False
            i += 1
            continue
        if ch == '"':
            in_str = True
            i += 1
            continue
        if ch == "/" and i + 1 < end_offset and text[i + 1] == "/":
            nl = text.find("\n", i, end_offset)
            if nl == -1:
                break
            i = nl + 1
            continue
        if ch == "/" and i + 1 < end_offset and text[i + 1] == "*":
            end_comment = text.find("*/", i + 2, end_offset)
            if end_comment == -1:
                break
            i = end_comment + 2
            continue
        if brace_depth == 0 and paren_depth == 0:
            prev_ch = text[i - 1] if i > 0 else ""
            if not (prev_ch.isalnum() or prev_ch in "._"):
                m = pattern.match(text, i, end_offset)
                if m:
                    open_idx = m.end() - 1
                    call_end = find_balanced_parens(text, open_idx)
                    if call_end is not None and call_end <= end_offset:
                        yield m.group(1), i, text[i:call_end]
                        i = call_end
                        continue
        if ch == "{":
            brace_depth += 1
        elif ch == "}":
            brace_depth = max(0, brace_depth - 1)
        elif ch == "(":
            paren_depth += 1
        elif ch == ")":
            paren_depth = max(0, paren_depth - 1)
        i += 1


def _check_touch_target_dims(
    name: str,
    start: int,
    code_call: str,
    text: str,
    lines: list[str],
    rel: str,
    violations: list[tuple[str, str, int, str]],
    extra_opt_out_lines: tuple[int, ...] = (),
) -> None:
    call_start_line = text[:start].count("\n") + 1
    for m_dim in TOUCH_TARGET_DIM_RE.finditer(code_call):
        if m_dim.group(1):
            dim_fn = m_dim.group(1)
            candidates = [m_dim.group(2)]
        elif m_dim.group(3):
            dim_fn = m_dim.group(3)
            candidates = [m_dim.group(4), m_dim.group(5)]
        else:
            dim_fn = m_dim.group(6)
            candidates = [m.group(1) for m in TOUCH_TARGET_MIN_ARG_RE.finditer(m_dim.group(7))]
        undersized = [val for val in candidates if float(val) < MIN_TOUCH_TARGET_DP]
        if not undersized:
            continue
        dp_raw = min(undersized, key=float)
        match_line = text[: start + m_dim.start()].count("\n") + 1
        if (
            has_opt_out(lines, call_start_line, KT_OPT_OUT)
            or has_opt_out(lines, match_line, KT_OPT_OUT)
            or any(has_opt_out(lines, line_no, KT_OPT_OUT) for line_no in extra_opt_out_lines)
        ):
            continue
        violations.append(
            (
                "no-undersized-touch-target",
                rel,
                match_line,
                f"{name} 交互热区使用 .{dim_fn}({dp_raw}.dp)（小于 48dp 无障碍最小触控热区），请扩大至 >= 48.dp、移除缩窄覆盖或使用外层 48dp 容器 / minimumInteractiveComponentSize()（确需豁免请加 // ui-lint-ok:）",
            )
        )


def _split_top_level_args(inner: str) -> list[str]:
    """按顶层逗号拆分 Kotlin 函数调用参数，跳过字符串、注释与嵌套括号。"""
    args: list[str] = []
    depth = 0
    in_str = False
    start = 0
    i = 0
    n = len(inner)
    while i < n:
        ch = inner[i]
        if in_str:
            if ch == "\\" and i + 1 < n:
                i += 2
                continue
            if ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
            elif ch in "([{":
                depth += 1
            elif ch in ")]}":
                depth -= 1
            elif ch == "," and depth == 0:
                piece = inner[start:i].strip()
                if piece:
                    args.append(piece)
                start = i + 1
        i += 1
    tail = inner[start:].strip()
    if tail:
        args.append(tail)
    return args


def _has_explicit_animation_spec(args: list[str], positional_index: int) -> bool:
    """判断调用参数中是否通过命名参数 animationSpec 或对应位置参数显式传入了动画规格。"""
    if any(ANIMATION_SPEC_NAMED_ARG_RE.match(arg) for arg in args):
        return True
    if len(args) <= positional_index:
        return False
    return all(not NAMED_ARG_PREFIX_RE.match(args[idx]) for idx in range(positional_index + 1))


def _is_inside_reduce_if(body_code: str, offset: int) -> bool:
    """判断 body_code 中指定偏移位置是否被包含在检测 reduce 标志的 if (...) { ... } 块内。"""
    for m_if in re.finditer(r"\bif\s*\(", body_code):
        if m_if.start() > offset:
            break
        cond_end = find_balanced_parens(body_code, m_if.end() - 1)
        if cond_end is None:
            continue
        cond = body_code[m_if.end() : cond_end - 1]
        if not REDUCE_GUARD_RE.search(cond):
            continue
        m_brace = re.match(r"\s*\{", body_code[cond_end:])
        if not m_brace:
            continue
        brace_open = cond_end + m_brace.end() - 1
        brace_end = find_balanced_braces(body_code, brace_open)
        if brace_end is not None and brace_open < offset < brace_end:
            return True
    return False


def check_kotlin_file(path: pathlib.Path, violations: list[tuple[str, str, int, str]]) -> None:
    rel = path.relative_to(ROOT).as_posix()
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()

    # 1. no-fixed-text-width & 3. no-unellipsized-constrained-single-line-text
    seen_unellipsized_text_lines: set[int] = set()
    for name, start, call in iter_calls(text, ("Column", "Row", "Text")):
        call_start_line = text[:start].count("\n") + 1
        for m in re.finditer(r"\.(width|requiredWidth)\((\d+)\.dp\)", call):
            dp_val = int(m.group(2))
            if dp_val < 16:
                continue
            line_no = text[: start + m.start()].count("\n") + 1
            if not has_opt_out(lines, line_no, KT_OPT_OUT):
                violations.append(
                    (
                        "no-fixed-text-width",
                        rel,
                        line_no,
                        f"{name} 使用固定 .{m.group(1)}({dp_val}.dp)，大字号或宽字体下易裁切；请改用 .widthIn(min = {dp_val}.dp)",
                    )
                )

        code_call = re.sub(r"//[^\n]*", "", call)
        if (
            name == "Text"
            and re.search(r"\bmaxLines\s*=\s*1\b", code_call)
            and "overflow" not in code_call
            and re.search(
                r"(\bweight\(|fillMaxWidth|\.width\(|\bsoftWrap\s*=\s*false\b)", code_call
            )
            and not has_opt_out(lines, call_start_line, KT_OPT_OUT)
        ):
            seen_unellipsized_text_lines.add(call_start_line)
            violations.append(
                (
                    "no-unellipsized-constrained-single-line-text",
                    rel,
                    call_start_line,
                    "受限宽度或禁用折行的单行 Text(maxLines = 1) 缺少 overflow = TextOverflow.Ellipsis",
                )
            )

    constrained_button_names = (
        "Button",
        "FilledTonalButton",
        "TextButton",
        "ElevatedButton",
        "OutlinedButton",
    )
    for b_name, b_start, b_call in iter_calls(text, constrained_button_names):
        b_line = text[:b_start].count("\n") + 1
        b_stripped = lines[b_line - 1].lstrip()
        if (
            b_stripped.startswith("//")
            or b_stripped.startswith("*")
            or b_stripped.startswith("import ")
        ):
            continue
        if not re.search(r"(\bweight\(|fillMaxWidth|\.width\()", b_call):
            continue
        if has_opt_out(lines, b_line, KT_OPT_OUT):
            continue
        b_call_end = b_start + len(b_call)
        body_slices: list[tuple[int, int]] = []
        m_content = re.search(r"\bcontent\s*=\s*\{", b_call)
        if m_content:
            c_open = b_start + m_content.end() - 1
            c_end = find_balanced_braces(text, c_open)
            if c_end is not None:
                body_slices.append((c_open + 1, c_end - 1))
        m_ws = re.match(r"\s*\{", text[b_call_end:])
        if m_ws:
            br_open = b_call_end + m_ws.end() - 1
            br_end = find_balanced_braces(text, br_open)
            if br_end is not None:
                body_slices.append((br_open + 1, br_end - 1))
        for body_start, body_end in body_slices:
            body_text = text[body_start:body_end]
            for _, t_start, t_call in iter_calls(body_text, ("Text",)):
                t_line = text[: body_start + t_start].count("\n") + 1
                if t_line in seen_unellipsized_text_lines:
                    continue
                if (
                    re.search(r"\bmaxLines\s*=\s*1\b", t_call)
                    and "overflow" not in t_call
                    and not has_opt_out(lines, t_line, KT_OPT_OUT)
                ):
                    seen_unellipsized_text_lines.add(t_line)
                    violations.append(
                        (
                            "no-unellipsized-constrained-single-line-text",
                            rel,
                            t_line,
                            f"受限宽度按钮 {b_name} 内的单行 Text(maxLines = 1) 缺少 overflow = TextOverflow.Ellipsis",
                        )
                    )

    # 4. no-bare-clickable & no-raw-switch
    if path.name != "Kit.kt":
        for i, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if (
                stripped.startswith("//")
                or stripped.startswith("*")
                or stripped.startswith("import ")
            ):
                continue
            code_part = line.split("//", 1)[0]
            if re.search(r"(?<!mint)(?<!combined)\.clickable\s*(\(|\{)", line) and not has_opt_out(
                lines, i, KT_OPT_OUT
            ):
                violations.append(
                    (
                        "no-bare-clickable",
                        rel,
                        i,
                        "禁止使用裸 .clickable，请改用 mintClickable / mintPressable",
                    )
                )
            if re.search(r"(?<![.\w])Switch\s*\(", code_part) and not has_opt_out(
                lines, i, KT_OPT_OUT
            ):
                violations.append(
                    (
                        "no-raw-switch",
                        rel,
                        i,
                        "禁止直接使用原始 Switch，请改用 SwitchRow（拆分点击行需用 // ui-lint-ok: 显式豁免）",
                    )
                )

    # 5. no-hardcoded-color
    if path.name != "Theme.kt":
        for i, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if stripped.startswith("//") or stripped.startswith("*"):
                continue
            if re.search(r"\bColor\(0x[0-9A-Fa-f]{8}\)", line) and not has_opt_out(
                lines, i, KT_OPT_OUT
            ):
                violations.append(
                    (
                        "no-hardcoded-color",
                        rel,
                        i,
                        "禁止硬编码 Color(0xFF...)，请使用 MaterialTheme.colorScheme / MintTheme.colors",
                    )
                )

    # 6. no-forbidden-horizontal-divider
    for _name, start, call in iter_calls(text, ("HorizontalDivider",)):
        line_no = text[:start].count("\n") + 1
        if re.search(r"\bthickness\s*=\s*0\.5\.dp\b", call):
            continue
        if not has_opt_out(lines, line_no, KT_OPT_OUT):
            violations.append(
                (
                    "no-forbidden-horizontal-divider",
                    rel,
                    line_no,
                    "禁止使用行间或分段 HorizontalDivider，请改用 ExpressiveGroup 或留白分隔（仅固定栏交界允许 0.5.dp）",
                )
            )

    # 7. no-unauthorized-shadow-elevation
    current_top_fun: str | None = None
    for i, line in enumerate(lines, 1):
        top_fun_match = re.match(
            r"^(?:(?:private|internal|public)\s+)?fun\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(", line
        )
        if top_fun_match:
            current_top_fun = top_fun_match.group(1)
        stripped = line.lstrip()
        if stripped.startswith("//") or stripped.startswith("*"):
            continue
        shadow_match = re.search(r"\bshadowElevation\s*=\s*(\d+(?:\.\d+)?)\.dp\b(?!\.toPx\b)", line)
        if shadow_match:
            dp_val = float(shadow_match.group(1))
            if dp_val <= 0.0:
                continue
            if path.name == "Kit.kt" and current_top_fun in ("FloatingNavBar", "MintFab"):
                continue
            if not has_opt_out(lines, i, KT_OPT_OUT):
                violations.append(
                    (
                        "no-unauthorized-shadow-elevation",
                        rel,
                        i,
                        f"禁止非零 shadowElevation = {shadow_match.group(1)}.dp（仅 FloatingNavBar / MintFab 允许 3.dp 轻阴影）",
                    )
                )
    # 8. Primitive guardrails outside canonical primitive files (FormKit.kt, Kit.kt)
    in_canonical_primitives = False
    if path.is_relative_to(UI_DIR):
        rel_parts = path.relative_to(UI_DIR).parts
        in_canonical_primitives = (
            len(rel_parts) >= 2
            and rel_parts[0] == "components"
            and path.name in ("FormKit.kt", "Kit.kt")
        )
    if not in_canonical_primitives:
        primitive_rules = (
            (
                "no-raw-m3-input",
                re.compile(r"(?<![.\w])(OutlinedTextField|TextField)\s*\("),
                "禁止直接使用原始 Material 3 输入框，请改用 TonalField / FieldText",
            ),
            (
                "no-raw-radio-button",
                re.compile(r"(?<![.\w])RadioButton\s*\("),
                "禁止直接使用原始 RadioButton，请改用 FlatOptionGroup / FlatOptionRow",
            ),
            (
                "no-screen-basic-text-field",
                re.compile(r"(?<![.\w])BasicTextField\s*\("),
                "页面层禁止直接使用 BasicTextField，请改用 MintSearchBar / TonalField / FieldText",
            ),
            (
                "no-raw-dropdown-menu",
                re.compile(r"(?<![.\w])DropdownMenu\s*\("),
                "禁止直接使用原始 DropdownMenu，工具栏高频档位请改用 HoldDragMenu，溢出菜单请改用 MintOverflowMenu（确需豁免请加 // ui-lint-ok:）",
            ),
            (
                "no-raw-chip",
                re.compile(r"(?<![.\w])(FilterChip|AssistChip|InputChip|SuggestionChip)\s*\("),
                "禁止直接使用原始 Material 3 Chip，请改用 InlineTabStrip / SegmentedPill / FlatOptionGroup（确需豁免请加 // ui-lint-ok:）",
            ),
            (
                "no-raw-alert-dialog",
                re.compile(r"(?<![.\w])(AlertDialog|BasicAlertDialog|Dialog)\s*\("),
                "禁止直接使用原始 Material 3 AlertDialog / Dialog，请改用 ConfirmDialog / MintAlertDialog（确需豁免请加 // ui-lint-ok:）",
            ),
            (
                "no-legacy-picker-dialog",
                re.compile(
                    r"(?:(?<![.\w])|android\.app\.)(TimePickerDialog|DatePickerDialog)\s*\("
                ),
                "禁止直接使用旧版 Android TimePickerDialog / DatePickerDialog，请改用 TimePickerDlg / DatePickerDlg（确需豁免请加 // ui-lint-ok:）",
            ),
        )
        for i, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if (
                stripped.startswith("//")
                or stripped.startswith("*")
                or stripped.startswith("import ")
            ):
                continue
            for rule_id, pattern, message in primitive_rules:
                if pattern.search(line) and not has_opt_out(lines, i, KT_OPT_OUT):
                    violations.append((rule_id, rel, i, message))

    # 8b. Direct MintSheetOverlay calls outside FormKit.kt
    is_form_kit = path.is_relative_to(UI_DIR) and path.relative_to(UI_DIR).parts == (
        "components",
        "FormKit.kt",
    )
    if not is_form_kit:
        for i, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if (
                stripped.startswith("//")
                or stripped.startswith("*")
                or stripped.startswith("import ")
            ):
                continue
            code_part = line.split("//", 1)[0]
            if re.search(r"\bMintSheetOverlay\s*\(", code_part) and not has_opt_out(
                lines, i, KT_OPT_OUT
            ):
                violations.append(
                    (
                        "no-direct-mint-sheet-overlay",
                        rel,
                        i,
                        "禁止在 FormKit.kt 之外直接调用 MintSheetOverlay，底部抽屉请统一使用 MintBottomSheet（非抽屉浮层确需豁免请加 // ui-lint-ok:）",
                    )
                )

    # 8c. MintScreen action cap, custom MintDialog confirmation layout, and Course color bypass
    # Scoped to ui/ files outside canonical primitive files (Kit.kt, FormKit.kt).
    if path.is_relative_to(UI_DIR) and not in_canonical_primitives:
        for _name, start, call in iter_calls(text, ("MintScreen",)):
            call_start_line = text[:start].count("\n") + 1
            m_actions = re.search(r"\bactions\s*=\s*\{", call)
            if not m_actions:
                continue
            brace_open = m_actions.end() - 1
            brace_end = find_balanced_braces(call, brace_open)
            if brace_end is None:
                continue
            actions_body = re.sub(r"//[^\n]*", "", call[brace_open:brace_end])
            icon_btn_count = len(re.findall(r"(?<![.\w])IconButton\s*\(", actions_body))
            if icon_btn_count > 2:
                actions_line = text[: start + m_actions.start()].count("\n") + 1
                if not has_opt_out(lines, call_start_line, KT_OPT_OUT) and not has_opt_out(
                    lines, actions_line, KT_OPT_OUT
                ):
                    violations.append(
                        (
                            "no-mint-screen-excess-actions",
                            rel,
                            actions_line,
                            f"MintScreen 顶栏右侧动作超过 2 个（当前 {icon_btn_count} 个 IconButton），请将次要操作收拢进 MoreVert 溢出菜单（确需豁免请加 // ui-lint-ok:）",
                        )
                    )

        for _name, start, call in iter_calls(text, ("MintDialog",)):
            call_start_line = text[:start].count("\n") + 1
            stripped = lines[call_start_line - 1].lstrip()
            if (
                stripped.startswith("//")
                or stripped.startswith("*")
                or stripped.startswith("import ")
            ):
                continue
            end_of_call = start + len(call)
            m_ws = re.match(r"\s*\{", text[end_of_call:])
            if not m_ws:
                continue
            brace_open = end_of_call + m_ws.end() - 1
            brace_end = find_balanced_braces(text, brace_open)
            if brace_end is None:
                continue
            dialog_body = re.sub(r"//[^\n]*", "", text[brace_open:brace_end])
            has_surface = bool(re.search(r"(?<![.\w])Surface\s*[\({]", dialog_body))
            has_button = bool(re.search(r"(?<![.\w])Button\s*\(", dialog_body))
            has_text_button = bool(re.search(r"(?<![.\w])TextButton\s*\(", dialog_body))
            has_confirm_cue = bool(
                re.search(r"\b(?:R\.string\.cancel|onConfirm|confirmButton)\b", dialog_body)
            )
            is_confirm_layout = has_surface and (
                (has_button and has_text_button)
                or (has_confirm_cue and (has_button or has_text_button))
            )
            if is_confirm_layout and not has_opt_out(lines, call_start_line, KT_OPT_OUT):
                violations.append(
                    (
                        "no-custom-mint-dialog-confirm",
                        rel,
                        call_start_line,
                        "禁止用 MintDialog 手写确认弹窗 Surface 布局，请改用 ConfirmDialog 或 MintAlertDialog（确需豁免请加 // ui-lint-ok:）",
                    )
                )

        for _name, start, call in iter_calls(text, ("MintAlertDialog",)):
            call_start_line = text[:start].count("\n") + 1
            stripped = lines[call_start_line - 1].lstrip()
            if (
                stripped.startswith("//")
                or stripped.startswith("*")
                or stripped.startswith("import ")
            ):
                continue
            for m_slot in re.finditer(r"\b(?:confirmButton|dismissButton)\s*=\s*\{", call):
                brace_open = m_slot.end() - 1
                brace_end = find_balanced_braces(call, brace_open)
                if brace_end is None:
                    continue
                slot_line = text[: start + m_slot.start()].count("\n") + 1
                slot_body = re.sub(
                    r"//[^\n]*", lambda m: " " * len(m.group(0)), call[brace_open:brace_end]
                )
                for m_btn in re.finditer(r"(?<![.\w])Button\s*\(", slot_body):
                    btn_line = text[: start + brace_open + m_btn.start()].count("\n") + 1
                    if (
                        not has_opt_out(lines, call_start_line, KT_OPT_OUT)
                        and not has_opt_out(lines, slot_line, KT_OPT_OUT)
                        and not has_opt_out(lines, btn_line, KT_OPT_OUT)
                    ):
                        violations.append(
                            (
                                "no-filled-button-in-alert-dialog",
                                rel,
                                btn_line,
                                "MintAlertDialog 的 confirmButton / dismissButton 禁止使用填充 Button，请改用 TextButton 保持弹窗按钮语义一致（确需豁免请加 // ui-lint-ok:）",
                            )
                        )

        if path.name != "Theme.kt":
            for i, line in enumerate(lines, 1):
                stripped = line.lstrip()
                if (
                    stripped.startswith("//")
                    or stripped.startswith("*")
                    or stripped.startswith("import ")
                ):
                    continue
                code_part = line.split("//", 1)[0]
                for m_color in COURSE_COLOR_BYPASS_RE.finditer(code_part):
                    arg = m_color.group(2)
                    if re.search(r"course", arg, re.IGNORECASE) and not has_opt_out(
                        lines, i, KT_OPT_OUT
                    ):
                        violations.append(
                            (
                                "no-course-color-bypass",
                                rel,
                                i,
                                f"课程取色禁止直接调用 MintTheme.colors.{m_color.group(1)}(...) 绕过 Course.customColor，请改用 MintTheme.colors.resolveBg / resolveFg（确需豁免请加 // ui-lint-ok:）",
                            )
                        )

    # 8b. no-tonal-field-search (all ui/ files excluding FormKit.kt)
    if path.name != "FormKit.kt":
        for _name, start, call in iter_calls(text, ("TonalField",)):
            call_start_line = text[:start].count("\n") + 1
            code_call = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), call)
            m_search = TONAL_FIELD_SEARCH_ARG_RE.search(code_call)
            if m_search:
                match_line = text[: start + m_search.start()].count("\n") + 1
                if not has_opt_out(lines, call_start_line, KT_OPT_OUT) and not has_opt_out(
                    lines, match_line, KT_OPT_OUT
                ):
                    violations.append(
                        (
                            "no-tonal-field-search",
                            rel,
                            call_start_line,
                            "搜索输入禁止使用 TonalField，请改用 MintSearchBar（确需豁免请加 // ui-lint-ok:）",
                        )
                    )

    # 8c. no-outlined-button, no-surface-border-stroke, no-modifier-border-surface, no-nested-mint-card
    tonal_hierarchy_rules = (
        (
            "no-outlined-button",
            re.compile(r"(?<![.\w])OutlinedButton\s*\("),
            "禁止直接使用 OutlinedButton，请改用 FilledTonalButton 或 TextButton 遵循无描边色调层级（确需豁免请加 // ui-lint-ok:）",
        ),
        (
            "no-surface-border-stroke",
            re.compile(r"(?<![.\w])BorderStroke\s*\("),
            "禁止在 UI 表面使用 BorderStroke 描边，请改用 surfaceContainer* 色调分层（确需豁免请加 // ui-lint-ok:）",
        ),
    )
    for i, line in enumerate(lines, 1):
        stripped = line.lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        code_part = line.split("//", 1)[0]
        for rule_id, pattern, message in tonal_hierarchy_rules:
            if pattern.search(code_part) and not has_opt_out(lines, i, KT_OPT_OUT):
                violations.append((rule_id, rel, i, message))

    for m_border in re.finditer(r"\.border\s*\(", text):
        open_idx = m_border.end() - 1
        end_idx = find_balanced_parens(text, open_idx)
        if end_idx is None:
            continue
        call_start_line = text[: m_border.start()].count("\n") + 1
        line_text = lines[call_start_line - 1]
        stripped = line_text.lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        line_start_offset = text.rfind("\n", 0, m_border.start()) + 1
        prefix_on_line = text[line_start_offset : m_border.start()]
        if "//" in prefix_on_line:
            continue
        call = text[m_border.start() : end_idx]
        code_call = re.sub(r"//[^\n]*", "", call)
        if re.search(r"\bCircleShape\b", code_call):
            continue
        if not has_opt_out(lines, call_start_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-modifier-border-surface",
                    rel,
                    call_start_line,
                    "禁止在非色块表面使用 Modifier.border(...) 描边，请改用 surfaceContainer* 色调分层（焦点/选区/课表样式等确需豁免请加 // ui-lint-ok:）",
                )
            )

    seen_nested_mint_card_lines: set[int] = set()
    seen_switch_in_mint_card_lines: set[int] = set()
    for m_card in re.finditer(r"(?<![.\w])MintCard\s*(?:\(|\{)", text):
        outer_start = m_card.start()
        outer_line = text[:outer_start].count("\n") + 1
        outer_line_text = lines[outer_line - 1]
        outer_stripped = outer_line_text.lstrip()
        if (
            outer_stripped.startswith("//")
            or outer_stripped.startswith("*")
            or outer_stripped.startswith("import ")
        ):
            continue
        line_start_offset = text.rfind("\n", 0, outer_start) + 1
        prefix_on_line = text[line_start_offset:outer_start]
        if "//" in prefix_on_line or re.search(r"\bfun\s+$", prefix_on_line):
            continue

        body_slices: list[tuple[int, int]] = []
        if text[m_card.end() - 1] == "(":
            call_end = find_balanced_parens(text, m_card.end() - 1)
            if call_end is None:
                continue
            call_text = text[m_card.end() : call_end - 1]
            m_content = re.search(r"\bcontent\s*=\s*\{", call_text)
            if m_content:
                c_open = m_card.end() + m_content.end() - 1
                c_end = find_balanced_braces(text, c_open)
                if c_end is not None:
                    body_slices.append((c_open + 1, c_end - 1))
            m_ws = re.match(r"\s*\{", text[call_end:])
            if m_ws:
                b_open = call_end + m_ws.end() - 1
                b_end = find_balanced_braces(text, b_open)
                if b_end is not None:
                    body_slices.append((b_open + 1, b_end - 1))
        else:
            b_open = m_card.end() - 1
            b_end = find_balanced_braces(text, b_open)
            if b_end is not None:
                body_slices.append((b_open + 1, b_end - 1))

        for body_start, body_end in body_slices:
            body_raw = text[body_start:body_end]
            body_code = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), body_raw)
            for m_inner in re.finditer(r"(?<![.\w])MintCard\s*(?:\(|\{)", body_code):
                inner_line = text[: body_start + m_inner.start()].count("\n") + 1
                if inner_line in seen_nested_mint_card_lines:
                    continue
                if has_opt_out(lines, outer_line, KT_OPT_OUT) or has_opt_out(
                    lines, inner_line, KT_OPT_OUT
                ):
                    continue
                seen_nested_mint_card_lines.add(inner_line)
                violations.append(
                    (
                        "no-nested-mint-card",
                        rel,
                        inner_line,
                        "禁止在 MintCard 内嵌套 MintCard（卡中卡），请改用 ExpressiveGroup / ExpressiveGroupItem 或扁平色调排版（确需豁免请加 // ui-lint-ok:）",
                    )
                )

            for _sw_name, sw_start, _sw_call in _iter_top_level_calls(
                text, body_start, body_end, ("SwitchRow",)
            ):
                sw_line = text[:sw_start].count("\n") + 1
                if sw_line in seen_switch_in_mint_card_lines:
                    continue
                if has_opt_out(lines, outer_line, KT_OPT_OUT) or has_opt_out(
                    lines, sw_line, KT_OPT_OUT
                ):
                    continue
                seen_switch_in_mint_card_lines.add(sw_line)
                violations.append(
                    (
                        "no-switch-row-in-mint-card",
                        rel,
                        sw_line,
                        "禁止在 MintCard 内直接嵌套 SwitchRow（会叠加双重内边距并绕过 LocalInExpressiveGroup），请改用单选 ExpressiveGroup { item { SwitchRow(...) } }（确需豁免请加 // ui-lint-ok:）",
                    )
                )

    # 8d. no-private-chip-or-pill-composable (outside ui/components/)
    components_dir = UI_DIR / "components"
    if not path.is_relative_to(components_dir):
        for m_fun in re.finditer(
            r"(?m)^[ \t]*(?:private|internal)\s+fun\s+(?:<[^>]+>\s+)?([A-Za-z_][A-Za-z0-9_]*(?:Chip|Pill))\s*\(",
            text,
        ):
            fun_line = text[: m_fun.start()].count("\n") + 1
            composable_line: int | None = None
            for check_line in range(fun_line, max(0, fun_line - 6), -1):
                raw_line = lines[check_line - 1].strip()
                if check_line < fun_line and (
                    not raw_line or raw_line.endswith("}") or raw_line.endswith(";")
                ):
                    break
                if re.search(r"@Composable\b", raw_line):
                    composable_line = check_line
                    break
            if composable_line is None:
                continue
            if has_opt_out(lines, fun_line, KT_OPT_OUT) or has_opt_out(
                lines, composable_line, KT_OPT_OUT
            ):
                continue
            violations.append(
                (
                    "no-private-chip-or-pill-composable",
                    rel,
                    fun_line,
                    f"禁止在 ui/components/ 之外定义私有/内部胶囊组件 {m_fun.group(1)}，请改用共享原语 SegmentedPill / InlineTabStrip / FlatOptionGroup / ExpressiveGroup（确需豁免请加 // ui-lint-ok:）",
                )
            )

    # 9. no-raw-exception-message & 10. no-internal-adapter-jargon
    if path.name != "ErrorMessageMapper.kt":
        for i, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if (
                stripped.startswith("//")
                or stripped.startswith("*")
                or stripped.startswith("import ")
            ):
                continue
            code_part = line.split("//", 1)[0]
            for pattern, message in RAW_EXCEPTION_PATTERNS:
                if pattern.search(code_part) and not has_opt_out(lines, i, KT_OPT_OUT):
                    violations.append(("no-raw-exception-message", rel, i, message))
            m_jargon = BANNED_INTERNAL_JARGON_RE.search(code_part)
            if m_jargon and not has_opt_out(lines, i, KT_OPT_OUT):
                violations.append(
                    (
                        "no-internal-adapter-jargon",
                        rel,
                        i,
                        f"UI 代码禁止包含内部构建或逆向术语「{m_jargon.group(1)}」，请改用面向学生的平实中文文案",
                    )
                )

    # 11. no-bare-animated-visibility & no-bare-vertical-transition
    for _name, start, call in iter_calls(text, ("AnimatedVisibility",)):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        code_call = re.sub(r"//[^\n]*", "", call)
        has_enter = bool(re.search(r"\benter\s*=", code_call))
        has_exit = bool(re.search(r"\bexit\s*=", code_call))
        if (not has_enter or not has_exit) and not has_opt_out(lines, call_start_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-bare-animated-visibility",
                    rel,
                    call_start_line,
                    "AnimatedVisibility 必须显式指定 enter 与 exit（配合 MintTheme.spec() 等动效令牌以遵循系统减弱动态效果；确需豁免请加 // ui-lint-ok:）",
                )
            )

    for name, start, call in iter_calls(text, ("expandVertically", "shrinkVertically")):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        inner = re.sub(r"//[^\n]*", "", call[call.index("(") + 1 : -1]).strip()
        if inner == "" and not has_opt_out(lines, call_start_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-bare-vertical-transition",
                    rel,
                    call_start_line,
                    f"{name}() 禁止空参调用，请传入 MintTheme.spec() 等动效令牌以遵循系统减弱动态效果（确需豁免请加 // ui-lint-ok:）",
                )
            )

    # 12. no-undersized-touch-target
    for name, start, call in iter_calls(text, TOUCH_TARGET_COMPOSABLES):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        code_call = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), call)
        is_interactive = name in TOUCH_TARGET_ALWAYS_INTERACTIVE or bool(
            CLICKABLE_MODIFIER_RE.search(code_call)
        )
        if not is_interactive:
            continue
        _check_touch_target_dims(name, start, code_call, text, lines, rel, violations)

    for _name, start, call in iter_calls(text, ("HoldDragMenu",)):
        hold_drag_line = text[:start].count("\n") + 1
        stripped = lines[hold_drag_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        line_start_offset = text.rfind("\n", 0, start) + 1
        prefix_on_line = text[line_start_offset:start]
        if "//" in prefix_on_line or re.search(r"\bfun\s+(?:<[^>]+>\s*)?$", prefix_on_line):
            continue
        call_end = start + len(call)
        trigger_slices: list[tuple[int, int]] = []
        m_trigger = re.search(r"\btrigger\s*=\s*\{", call)
        if m_trigger:
            t_open = start + m_trigger.end() - 1
            t_end = find_balanced_braces(text, t_open)
            if t_end is not None:
                trigger_slices.append((t_open + 1, t_end - 1))
        m_ws = re.match(r"\s*\{", text[call_end:])
        if m_ws:
            b_open = call_end + m_ws.end() - 1
            b_end = find_balanced_braces(text, b_open)
            if b_end is not None:
                trigger_slices.append((b_open + 1, b_end - 1))
        for body_start, body_end in trigger_slices:
            for t_name, t_start, t_call in _iter_top_level_calls(
                text, body_start, body_end, TOUCH_TARGET_COMPOSABLES
            ):
                t_code_call = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), t_call)
                if t_name in TOUCH_TARGET_ALWAYS_INTERACTIVE or CLICKABLE_MODIFIER_RE.search(
                    t_code_call
                ):
                    continue
                _check_touch_target_dims(
                    f"HoldDragMenu {t_name}",
                    t_start,
                    t_code_call,
                    text,
                    lines,
                    rel,
                    violations,
                    extra_opt_out_lines=(hold_drag_line,),
                )


class _WidgetXmlHandler(xml.sax.handler.ContentHandler):
    def __init__(
        self, rel: str, lines: list[str], violations: list[tuple[str, str, int, str]]
    ) -> None:
        super().__init__()
        self.rel = rel
        self.lines = lines
        self.violations = violations
        self.locator: xml.sax.xmlreader.Locator | None = None
        # [tag, layout_width_str, line_no, has_textview_descendant]
        self.stack: list[list[object]] = []

    def setDocumentLocator(self, locator: xml.sax.xmlreader.Locator) -> None:
        self.locator = locator

    def startElement(self, name: str, attrs: xml.sax.xmlreader.Attributes) -> None:
        line_no = self.locator.getLineNumber() if self.locator else 1
        width_attr = attrs.get("android:layout_width", "")
        if name == "TextView":
            for frame in self.stack:
                if frame[0] == "LinearLayout":
                    frame[3] = True
        self.stack.append([name, width_attr, line_no, name == "TextView"])

    def endElement(self, name: str) -> None:
        frame = self.stack.pop()
        tag, width_attr, line_no, has_tv = frame[0], str(frame[1]), int(frame[2]), bool(frame[3])
        if tag not in ("TextView", "LinearLayout") or not has_tv:
            return
        m = re.fullmatch(r"(\d+)dp", width_attr.strip())
        if m and int(m.group(1)) > 0 and not has_opt_out(self.lines, line_no, XML_OPT_OUT):
            dp_val = int(m.group(1))
            self.violations.append(
                (
                    "no-fixed-xml-text-width",
                    self.rel,
                    line_no,
                    f'<{tag}> 含文本且使用固定 android:layout_width="{dp_val}dp"，请改用 wrap_content + android:minWidth',
                )
            )


def check_widget_xml(path: pathlib.Path, violations: list[tuple[str, str, int, str]]) -> None:
    rel = path.relative_to(ROOT).as_posix()
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()
    parser = xml.sax.make_parser()
    parser.setContentHandler(_WidgetXmlHandler(rel, lines, violations))
    parser.parse(str(path))


def check_no_collect_as_state(
    path: pathlib.Path, violations: list[tuple[str, str, int, str]]
) -> None:
    rel = path.relative_to(ROOT).as_posix()
    lines = path.read_text(encoding="utf-8").splitlines()
    for i, line in enumerate(lines, 1):
        stripped = line.lstrip()
        if stripped.startswith("//") or stripped.startswith("*"):
            continue
        if re.search(r"\bcollectAsState\s*\(", line) and not has_opt_out(lines, i, KT_OPT_OUT):
            violations.append(
                (
                    "no-collect-as-state",
                    rel,
                    i,
                    "禁止直接使用 collectAsState()，请改用 collectAsStateWithLifecycle()（或添加 // ui-lint-ok: 说明原因）",
                )
            )


def check_strings_xml(path: pathlib.Path, violations: list[tuple[str, str, int, str]]) -> None:
    if not path.exists():
        return
    rel = path.relative_to(ROOT).as_posix()
    lines = path.read_text(encoding="utf-8").splitlines()
    for i, line in enumerate(lines, 1):
        stripped = line.lstrip()
        if stripped.startswith("<!--"):
            continue
        m_jargon = BANNED_INTERNAL_JARGON_RE.search(line)
        if m_jargon and not has_opt_out(lines, i, XML_OPT_OUT):
            violations.append(
                (
                    "no-internal-adapter-jargon",
                    rel,
                    i,
                    f"面向用户的字符串资源禁止包含内部构建或逆向术语「{m_jargon.group(1)}」，请改用平实中文文案（关于页许可说明可加 <!-- ui-lint-ok: -->）",
                )
            )


def check_motion_rules(path: pathlib.Path, violations: list[tuple[str, str, int, str]]) -> None:
    rel = path.relative_to(ROOT).as_posix()
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()

    # 11. no-spatial-token-for-effects
    for name, start, call in iter_calls(text, ("fadeIn", "fadeOut", "animateColorAsState")):
        call_start_line = text[:start].count("\n") + 1
        code_call = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), call)
        m_spatial = SPATIAL_TOKEN_RE.search(code_call)
        if not m_spatial:
            continue
        match_line = text[: start + m_spatial.start()].count("\n") + 1
        if not has_opt_out(lines, call_start_line, KT_OPT_OUT) and not has_opt_out(
            lines, match_line, KT_OPT_OUT
        ):
            violations.append(
                (
                    "no-spatial-token-for-effects",
                    rel,
                    match_line,
                    f"{name} 属于视觉过渡，禁止使用空间弹簧 {m_spatial.group(0)}()，请改用 MintTheme.effects() 或 MintTheme.fastEffects()",
                )
            )

    for _name, start, call in iter_calls(text, ("animateFloatAsState",)):
        call_start_line = text[:start].count("\n") + 1
        code_call = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), call)
        m_spatial = SPATIAL_TOKEN_RE.search(code_call)
        if not m_spatial:
            continue
        current_line = lines[call_start_line - 1]
        prefix_before_call = current_line.split("animateFloatAsState", 1)[0]
        decl_context = prefix_before_call
        if (
            call_start_line >= 2
            and not re.search(r"\b(?:val|var)\b", prefix_before_call)
            and "=" not in prefix_before_call
            and " by " not in prefix_before_call
        ):
            decl_context = lines[call_start_line - 2] + " " + decl_context
        label_match = LABEL_ARG_RE.search(code_call)
        is_alpha = bool(ALPHA_IDENTIFIER_RE.search(decl_context)) or bool(
            label_match and ALPHA_IDENTIFIER_RE.search(label_match.group(1))
        )
        if not is_alpha:
            continue
        match_line = text[: start + m_spatial.start()].count("\n") + 1
        if not has_opt_out(lines, call_start_line, KT_OPT_OUT) and not has_opt_out(
            lines, match_line, KT_OPT_OUT
        ):
            violations.append(
                (
                    "no-spatial-token-for-effects",
                    rel,
                    match_line,
                    f"透明度 animateFloatAsState 禁止使用空间弹簧 {m_spatial.group(0)}()，请改用 MintTheme.effects() 或 MintTheme.fastEffects()",
                )
            )

    for i, line in enumerate(lines, 1):
        stripped = line.lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        code_part = line.split("//", 1)[0]
        m_fade = FADE_ASSIGN_SPATIAL_RE.search(code_part)
        if m_fade and not has_opt_out(lines, i, KT_OPT_OUT):
            violations.append(
                (
                    "no-spatial-token-for-effects",
                    rel,
                    i,
                    "淡入淡出过渡禁止使用空间弹簧令牌，请改用 MintTheme.effects() 或 MintTheme.fastEffects()",
                )
            )

    # 12. no-effects-token-for-spatial
    for name, start, call in iter_calls(
        text,
        (
            "slideIn",
            "slideInHorizontally",
            "slideInVertically",
            "slideOut",
            "slideOutHorizontally",
            "slideOutVertically",
            "scaleIn",
            "scaleOut",
        ),
    ):
        call_start_line = text[:start].count("\n") + 1
        code_call = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), call)
        m_effects = EFFECTS_TOKEN_RE.search(code_call)
        if not m_effects:
            continue
        match_line = text[: start + m_effects.start()].count("\n") + 1
        if not has_opt_out(lines, call_start_line, KT_OPT_OUT) and not has_opt_out(
            lines, match_line, KT_OPT_OUT
        ):
            violations.append(
                (
                    "no-effects-token-for-spatial",
                    rel,
                    match_line,
                    f"{name} 属于位移/缩放空间过渡，禁止使用视觉令牌 {m_effects.group(0)}()，请改用 MintTheme.spec() / press() / expressivePop() / tuckExit()",
                )
            )

    for i, line in enumerate(lines, 1):
        stripped = line.lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        code_part = line.split("//", 1)[0]
        if (
            SLIDE_ASSIGN_EFFECTS_RE.search(code_part) or SPATIAL_TYPE_EFFECTS_RE.search(code_part)
        ) and not has_opt_out(lines, i, KT_OPT_OUT):
            violations.append(
                (
                    "no-effects-token-for-spatial",
                    rel,
                    i,
                    "位移/缩放或空间类型过渡禁止使用 MintTheme.effects() / fastEffects()，请改用空间弹簧令牌如 MintTheme.spec() 或 MintTheme.press()",
                )
            )

    # 13. no-unguarded-animated-content-size-transform
    mint_theme_vars = set(MINT_THEME_VAR_RE.findall(text))
    for _name, start, call in iter_calls(text, ("AnimatedContent",)):
        call_start_line = text[:start].count("\n") + 1
        if has_opt_out(lines, call_start_line, KT_OPT_OUT):
            continue
        code_call = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), call)
        m_spec = re.search(r"\btransitionSpec\s*=\s*\{", code_call)
        if not m_spec:
            violations.append(
                (
                    "no-unguarded-animated-content-size-transform",
                    rel,
                    call_start_line,
                    "AnimatedContent 缺少显式 transitionSpec 与 .using(null) / SizeTransform 约束，会继承默认弹簧尺寸动画并绕过 LocalReduceMotion（如需豁免请加 // ui-lint-ok:）",
                )
            )
            continue

        spec_open_brace = m_spec.end() - 1
        spec_end = find_balanced_braces(code_call, spec_open_brace)
        if spec_end is None:
            continue
        spec_body = code_call[spec_open_brace:spec_end]
        spec_start_line = text[: start + m_spec.start()].count("\n") + 1
        if has_opt_out(lines, spec_start_line, KT_OPT_OUT):
            continue

        if not USING_TRANSFORM_RE.search(spec_body):
            violations.append(
                (
                    "no-unguarded-animated-content-size-transform",
                    rel,
                    spec_start_line,
                    "AnimatedContent 的 transitionSpec 缺少 .using(null) 或带 MintTheme 令牌的 SizeTransform，会继承默认 SizeTransform() 弹簧并绕过 LocalReduceMotion",
                )
            )
            continue

        # Check if an if (...reduce...) branch returns a ContentTransform without .using(...)
        for m_red in REDUCE_IF_RE.finditer(spec_body):
            prefix_before_if = spec_body[: m_red.start()].rstrip()
            if prefix_before_if.endswith("="):
                continue
            red_open = m_red.end() - 1
            red_end = find_balanced_braces(spec_body, red_open)
            if red_end is None:
                continue
            red_body = spec_body[red_open:red_end]
            red_line = text[: start + spec_open_brace + m_red.start()].count("\n") + 1
            if (
                "togetherWith" in red_body
                and not USING_TRANSFORM_RE.search(red_body)
                and not has_opt_out(lines, red_line, KT_OPT_OUT)
            ):
                violations.append(
                    (
                        "no-unguarded-animated-content-size-transform",
                        rel,
                        red_line,
                        "AnimatedContent 的 reduce 分支缺少 .using(null)，会继承默认 SizeTransform() 尺寸弹簧动画",
                    )
                )

        # Check SizeTransform(...) calls inside transitionSpec
        for _st_name, st_start, st_call in iter_calls(spec_body, ("SizeTransform",)):
            st_line = text[: start + spec_open_brace + st_start].count("\n") + 1
            if has_opt_out(lines, st_line, KT_OPT_OUT):
                continue
            st_end = st_start + len(st_call)
            rest = spec_body[st_end:]
            trailing_match = re.match(r"\s*\{", rest)
            size_spec_expr = ""
            if "sizeAnimationSpec" in st_call:
                size_spec_expr = st_call
            elif trailing_match:
                lam_open = st_end + trailing_match.end() - 1
                lam_end = find_balanced_braces(spec_body, lam_open)
                if lam_end is not None:
                    size_spec_expr = spec_body[lam_open:lam_end]
            if not size_spec_expr:
                violations.append(
                    (
                        "no-unguarded-animated-content-size-transform",
                        rel,
                        st_line,
                        "SizeTransform 禁止省略尺寸动画令牌，请传入 MintTheme.spec()（如 SizeTransform(clip = false) { _, _ -> sizeSpec }）或在 reduce 分支使用 .using(null)",
                    )
                )
            else:
                uses_mint = "MintTheme." in size_spec_expr or any(
                    re.search(rf"\b{re.escape(v)}\b", size_spec_expr) for v in mint_theme_vars
                )
                if not uses_mint:
                    violations.append(
                        (
                            "no-unguarded-animated-content-size-transform",
                            rel,
                            st_line,
                            "SizeTransform 的尺寸动画须使用 MintTheme 令牌（如 MintTheme.spec()），禁止使用未受控的动画规格",
                        )
                    )

    # 14. no-adhoc-motion-spec
    if path.name != "Theme.kt":
        for i, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if (
                stripped.startswith("//")
                or stripped.startswith("*")
                or stripped.startswith("import ")
            ):
                continue
            code_part = line.split("//", 1)[0]
            m_adhoc = ADHOC_MOTION_SPEC_RE.search(code_part)
            if m_adhoc and not has_opt_out(lines, i, KT_OPT_OUT):
                violations.append(
                    (
                        "no-adhoc-motion-spec",
                        rel,
                        i,
                        "禁止在 Theme.kt 外内联 spring() / tween() / exponentialDecay()，请复用 MintTheme 动效令牌（特殊物理效果请加 // ui-lint-ok:）",
                    )
                )

    code_text = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), text)

    # 15. no-unguarded-infinite-transition
    guarded_spans: list[tuple[int, int]] = []
    for m_guard in REDUCE_GUARD_IF_RE.finditer(code_text):
        open_brace = m_guard.end() - 1
        end_brace = find_balanced_braces(code_text, open_brace)
        if end_brace is None:
            continue
        guarded_spans.append((open_brace, end_brace))
        m_else = ELSE_BLOCK_RE.match(code_text, end_brace)
        if m_else:
            else_open = m_else.end() - 1
            else_end = find_balanced_braces(code_text, else_open)
            if else_end is not None:
                guarded_spans.append((else_open, else_end))

    for _name, start, _call in iter_calls(code_text, ("rememberInfiniteTransition",)):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("*") or stripped.startswith("import "):
            continue
        in_reduce_guard = any(
            span_start <= start < span_end for span_start, span_end in guarded_spans
        )
        if not in_reduce_guard and not has_opt_out(lines, call_start_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-unguarded-infinite-transition",
                    rel,
                    call_start_line,
                    "禁止无保护使用 rememberInfiniteTransition()，请在 LocalReduceMotion 分支内降级为静态表现或加 // ui-lint-ok:",
                )
            )

    # 16. no-unguarded-indeterminate-progress-indicator
    for name, start, call in iter_calls(
        code_text, ("CircularProgressIndicator", "LinearProgressIndicator")
    ):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("*") or stripped.startswith("import "):
            continue
        is_determinate = bool(
            DETERMINATE_PROGRESS_ARG_RE.search(call) or DETERMINATE_PROGRESS_LAMBDA_RE.match(call)
        )
        if not is_determinate and not has_opt_out(lines, call_start_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-unguarded-indeterminate-progress-indicator",
                    rel,
                    call_start_line,
                    f"禁止直接使用不确定 {name}()，请改用支持 LocalReduceMotion 的 MintProgressIndicator 或 MintLinearProgressIndicator（确定进度请传 progress 参数，特殊情况请加 // ui-lint-ok:）",
                )
            )

    # 15. no-unguarded-predictive-back
    for _name, start, call in iter_calls(text, ("PredictiveBackHandler",)):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        line_start_offset = text.rfind("\n", 0, start) + 1
        if "//" in text[line_start_offset:start]:
            continue

        body_start: int | None = None
        body_end: int | None = None
        end_of_call = start + len(call)
        m_trailing = re.match(r"\s*\{", text[end_of_call:])
        if m_trailing:
            b_open = end_of_call + m_trailing.end() - 1
            b_end = find_balanced_braces(text, b_open)
            if b_end is not None:
                body_start, body_end = b_open, b_end
        else:
            m_named = re.search(r"\bonBack\s*=\s*\{", call)
            if m_named:
                b_open = start + m_named.end() - 1
                b_end = find_balanced_braces(text, b_open)
                if b_end is not None:
                    body_start, body_end = b_open, b_end
        if body_start is None or body_end is None:
            continue

        body_code = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), text[body_start:body_end])
        for m_collect in re.finditer(r"\.\s*collect\s*\{", body_code):
            c_open = m_collect.end() - 1
            c_end = find_balanced_braces(body_code, c_open)
            if c_end is None:
                continue
            collect_body = body_code[c_open + 1 : c_end - 1]
            # Strip optional lambda parameter prefix `event ->`
            collect_stmts = re.sub(r"^\s*[A-Za-z_][A-Za-z0-9_]*\s*->", "", collect_body).strip()
            if not collect_stmts:
                continue
            if REDUCE_GUARD_RE.search(collect_body) or _is_inside_reduce_if(
                body_code, m_collect.start()
            ):
                continue
            collect_line = text[: body_start + m_collect.start()].count("\n") + 1
            if not has_opt_out(lines, call_start_line, KT_OPT_OUT) and not has_opt_out(
                lines, collect_line, KT_OPT_OUT
            ):
                violations.append(
                    (
                        "no-unguarded-predictive-back",
                        rel,
                        collect_line,
                        "PredictiveBackHandler 的 collect 块缺少减弱动态效果（LocalReduceMotion / currentReduce）门控，减弱动态效果下仍会驱动跟手位移或缩放（确需豁免请加 // ui-lint-ok:）",
                    )
                )

    # 16. no-bare-animation-spec
    for name, start, call in iter_calls(text, tuple(BARE_ANIMATION_SPEC_POSITIONS.keys())):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        line_start_offset = text.rfind("\n", 0, start) + 1
        prefix_on_line = text[line_start_offset:start]
        if "//" in prefix_on_line or re.search(r"\bfun\s+$", prefix_on_line):
            continue
        code_call = re.sub(r"//[^\n]*", "", call)
        inner = code_call[code_call.index("(") + 1 : -1].strip()
        args = _split_top_level_args(inner)
        if name in ("expandVertically", "shrinkVertically") and not args:
            # Empty-arg expandVertically() / shrinkVertically() is already checked by
            # no-bare-vertical-transition in check_kotlin_file.
            continue
        if _has_explicit_animation_spec(args, BARE_ANIMATION_SPEC_POSITIONS[name]):
            continue
        if not has_opt_out(lines, call_start_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-bare-animation-spec",
                    rel,
                    call_start_line,
                    f"{name} 缺少显式 animationSpec（会回退默认弹簧/补间并绕过 LocalReduceMotion），请传入 MintTheme 动效令牌（确需豁免请加 // ui-lint-ok:）",
                )
            )

    # 17. no-uncached-animated-visibility-exit
    for _name, start, call in iter_calls(text, ("AnimatedVisibility",)):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        line_start_offset = text.rfind("\n", 0, start) + 1
        if "//" in text[line_start_offset:start]:
            continue
        if has_opt_out(lines, call_start_line, KT_OPT_OUT):
            continue
        end_of_call = start + len(call)
        m_trailing = re.match(r"\s*\{", text[end_of_call:])
        if not m_trailing:
            continue
        b_open = end_of_call + m_trailing.end() - 1
        b_end = find_balanced_braces(text, b_open)
        if b_end is None:
            continue
        code_call = re.sub(r"//[^\n]*", "", call)
        inner = code_call[code_call.index("(") + 1 : -1].strip()
        args = _split_top_level_args(inner)
        vis_expr = ""
        for idx, arg in enumerate(args):
            if re.match(r"^visible\s*=(?!=)", arg):
                vis_expr = re.sub(r"^visible\s*=\s*", "", arg).strip()
                break
            if idx == 0 and not NAMED_ARG_PREFIX_RE.match(arg):
                vis_expr = arg.strip()
                break
        if not vis_expr:
            continue

        body_code = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), text[b_open:b_end])
        reported_vars: set[str] = set()
        for var in ANIMATED_VISIBILITY_NULL_GUARD_RE.findall(vis_expr):
            if var in reported_vars:
                continue
            pat = re.compile(rf"(?<![.\w]){re.escape(var)}(?:\s*\?\.|\s*!!|\s*\?:\s*return\b)")
            m_read = pat.search(body_code)
            if not m_read:
                continue
            match_line = text[: b_open + m_read.start()].count("\n") + 1
            if not has_opt_out(lines, match_line, KT_OPT_OUT):
                reported_vars.add(var)
                violations.append(
                    (
                        "no-uncached-animated-visibility-exit",
                        rel,
                        match_line,
                        f"AnimatedVisibility 退场期间直接读取可空状态 {var} 会导致首帧内容闪空，请先用 remember + SideEffect 缓存最后一次非空值再渲染（确需豁免请加 // ui-lint-ok:）",
                    )
                )

        for var in ANIMATED_VISIBILITY_NONEMPTY_GUARD_RE.findall(vis_expr):
            if var in reported_vars:
                continue
            pat = re.compile(
                rf"(?:(?<![.\w]){re.escape(var)}(?:\s*\.\s*(?:{COLLECTION_READ_METHODS})\b|\s*\[)"
                rf"|(?<![.\w])items(?:Indexed)?\s*\(\s*(?:items\s*=\s*)?{re.escape(var)}(?![.\w]))"
            )
            m_read = pat.search(body_code)
            if not m_read:
                continue
            match_line = text[: b_open + m_read.start()].count("\n") + 1
            if not has_opt_out(lines, match_line, KT_OPT_OUT):
                reported_vars.add(var)
                violations.append(
                    (
                        "no-uncached-animated-visibility-exit",
                        rel,
                        match_line,
                        f"AnimatedVisibility 退场期间直接读取集合/文本状态 {var} 会导致退场内容坍缩为空，请先用 remember + SideEffect 缓存最后一次非空快照并配合 ifEmpty/ifBlank 渲染（确需豁免请加 // ui-lint-ok:）",
                    )
                )

    # 18. no-unguarded-zero-animatable-overlay
    for m_anim in OVERLAY_ZERO_ANIMATABLE_RE.finditer(code_text):
        match_line = text[: m_anim.start()].count("\n") + 1
        stripped = lines[match_line - 1].lstrip()
        if stripped.startswith("*") or stripped.startswith("import "):
            continue
        if not has_opt_out(lines, match_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-unguarded-zero-animatable-overlay",
                    rel,
                    match_line,
                    f"浮层进度/透明度 {m_anim.group(1)} 直接初始化为 Animatable(0f) 会在 LocalReduceMotion 下首帧闪白/闪透明，请改为根据 reduce/visible 初始化（如 Animatable(if (reduce && visible) 1f else 0f)，确需豁免请加 // ui-lint-ok:）",
                )
            )

    # 19. no-early-return-in-mint-content-swap
    reported_swap_return_lines: set[int] = set()
    for _name, start, call in iter_calls(text, ("MintContentSwap",)):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        line_start_offset = text.rfind("\n", 0, start) + 1
        if "//" in text[line_start_offset:start]:
            continue
        if has_opt_out(lines, call_start_line, KT_OPT_OUT):
            continue
        end_of_call = start + len(call)
        m_trailing = re.match(r"\s*\{", text[end_of_call:])
        if not m_trailing:
            continue
        b_open = end_of_call + m_trailing.end() - 1
        b_end = find_balanced_braces(text, b_open)
        if b_end is None:
            continue
        body_code = re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), text[b_open:b_end])
        for m_ret in MINT_CONTENT_SWAP_EARLY_RETURN_RE.finditer(body_code):
            match_line = text[: b_open + m_ret.start()].count("\n") + 1
            if match_line in reported_swap_return_lines:
                continue
            if not has_opt_out(lines, match_line, KT_OPT_OUT):
                reported_swap_return_lines.add(match_line)
                violations.append(
                    (
                        "no-early-return-in-mint-content-swap",
                        rel,
                        match_line,
                        f"MintContentSwap 内容分支内使用 {m_ret.group(0)} 会在退场首帧直接提前返回导致内容消失，请将负载装入 sealed stage 并配合稳定 contentKey，或用 remember + SideEffect 缓存快照（确需豁免请加 // ui-lint-ok:）",
                    )
                )

    # 20. no-unguarded-animate-scroll
    for name, start, _call in iter_calls(code_text, ("animateScrollTo", "animateScrollToItem")):
        call_start_line = text[:start].count("\n") + 1
        stripped = lines[call_start_line - 1].lstrip()
        if stripped.startswith("*") or stripped.startswith("import "):
            continue
        line_start_offset = code_text.rfind("\n", 0, start) + 1
        prefix_on_line = code_text[line_start_offset:start]
        if re.search(r"\bfun\s+$", prefix_on_line):
            continue
        in_reduce_guard = any(
            span_start <= start < span_end for span_start, span_end in guarded_spans
        ) or bool(REDUCE_GUARD_INLINE_IF_RE.search(prefix_on_line))
        if not in_reduce_guard:
            prev_line = (
                lines[call_start_line - 2].split("//", 1)[0].strip() if call_start_line >= 2 else ""
            )
            if REDUCE_GUARD_INLINE_IF_RE.search(prev_line) and not prev_line.endswith("{"):
                in_reduce_guard = True
            elif prev_line == "else" and call_start_line >= 3:
                for back in range(call_start_line - 3, max(-1, call_start_line - 6), -1):
                    cand = lines[back].split("//", 1)[0].strip()
                    if not cand:
                        continue
                    if REDUCE_GUARD_INLINE_IF_RE.search(cand):
                        in_reduce_guard = True
                        break
        if not in_reduce_guard and not has_opt_out(lines, call_start_line, KT_OPT_OUT):
            violations.append(
                (
                    "no-unguarded-animate-scroll",
                    rel,
                    call_start_line,
                    f"禁止无保护使用 {name}()，请在 LocalReduceMotion / reduce 分支内降级为 scrollTo / scrollToItem（确需豁免请加 // ui-lint-ok:）",
                )
            )


def main() -> int:
    violations: list[tuple[str, str, int, str]] = []
    app_kt_files = sorted(APP_SRC_DIR.rglob("*.kt"))
    kt_files = discover_ui_kotlin_files()
    xml_files = sorted(LAYOUT_DIR.glob("widget_*.xml"))
    for p in app_kt_files:
        check_no_collect_as_state(p, violations)
    for p in kt_files:
        check_kotlin_file(p, violations)
        check_motion_rules(p, violations)
    for p in xml_files:
        check_widget_xml(p, violations)
    check_strings_xml(STRINGS_XML, violations)

    if violations:
        for rule, rel, line_no, msg in violations:
            print(f"[{rule}] {rel}:{line_no}: {msg}")
        print(f"\nFound {len(violations)} UI rule violation(s).")
        return 1

    print(f"UI rules OK ({len(kt_files)} Kotlin files, {len(xml_files)} widget XMLs checked).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
