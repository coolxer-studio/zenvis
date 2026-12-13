#!/usr/bin/env python3
"""Prepare, deploy, and create WeChat drafts for ZenVis share articles."""

from __future__ import annotations

import argparse
import hashlib
import html
import json
import os
import posixpath
import re
import shlex
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable, Dict, Iterable, List, Optional, Sequence, Tuple


DOC_DIR = "doc"
ARTICLE_DIR = Path("doc/11-文章分享")
STATE_DIR = Path(".zenvis/publishing")
DEFAULT_DOC_HOST = "doc_server"
DEFAULT_DOC_TARGET = "/usr/share/zenvis-page"
DEFAULT_DOC_BASE_URL = "https://zenvis.coolxer.com"
DEFAULT_AUTHOR = "ZenVis 团队"

MAX_WECHAT_TITLE = 32
MAX_WECHAT_AUTHOR = 16
MAX_WECHAT_DIGEST = 128
MAX_WECHAT_CONTENT = 20000
MAX_COVER_BYTES = 10 * 1024 * 1024
MAX_INLINE_IMAGE_BYTES = 1024 * 1024

CATEGORIES = {"product", "technical", "release", "other"}
META_KEYS = {
    "title",
    "category",
    "tags",
    "author",
    "digest",
    "cover",
    "content_source_url",
    "need_open_comment",
    "only_fans_can_comment",
}

ARTICLE_NAME_RE = re.compile(r"^(\d{4}-\d{2}-\d{2})-([a-z0-9][a-z0-9-]{0,59})\.md$")
META_BLOCK_RE = re.compile(
    r"<!--\s*zenvis-wechat\s*\r?\n(.*?)\r?\n\s*-->\s*\Z", re.DOTALL
)
H1_RE = re.compile(r"^#\s+(.+?)\s*$", re.MULTILINE)
IMAGE_RE = re.compile(r"!\[([^\]]*)\]\(([^)\s]+)(?:\s+[\"'][^\"']*[\"'])?\)")
LINK_RE = re.compile(r"\[([^\]]+)\]\(([^)\s]+)(?:\s+[\"'][^\"']*[\"'])?\)")
INLINE_CODE_RE = re.compile(r"`([^`\n]+)`")
BOLD_RE = re.compile(r"\*\*([^*\n]+)\*\*")
STRIKE_RE = re.compile(r"~~([^~\n]+)~~")
ITALIC_RE = re.compile(r"(?<!\*)\*([^*\n]+)\*(?!\*)")

WECHAT_API = "https://api.weixin.qq.com"


class PublishingError(Exception):
    """A user-actionable publishing failure."""


class WeChatAPIError(PublishingError):
    def __init__(self, code: int, message: str):
        self.code = code
        self.message = message
        super().__init__(f"WeChat API error {code}: {message}")


class WeChatTransportError(PublishingError):
    def __init__(self, message: str, uncertain: bool = False):
        self.uncertain = uncertain
        super().__init__(message)


@dataclass
class RuntimeConfig:
    root: Path
    env_file_values: Dict[str, str]
    doc_host: str
    doc_target: str
    doc_base_url: str
    wechat_appid: Optional[str]
    wechat_appsecret: Optional[str]


@dataclass
class ImageInfo:
    path: Path
    width: int
    height: int
    size: int
    suffix: str

    @property
    def aspect_ratio(self) -> float:
        return self.width / self.height if self.height else 0.0


@dataclass
class Article:
    root: Path
    path: Path
    stem: str
    slug: str
    raw: str
    body: str
    meta: Dict[str, str]
    title: str
    category: str
    tags: List[str]
    author: str
    digest: str
    cover: Path
    cover_info: ImageInfo
    source_url: str
    need_open_comment: int
    only_fans_can_comment: int
    inline_images: List[Path] = field(default_factory=list)
    inline_image_info: List[ImageInfo] = field(default_factory=list)
    warnings: List[str] = field(default_factory=list)

    @property
    def doc_relative(self) -> Path:
        return self.path.relative_to(self.root / DOC_DIR)

    @property
    def assets_dir(self) -> Path:
        return self.root / ARTICLE_DIR / "assets" / self.slug

    @property
    def state_dir(self) -> Path:
        return self.root / STATE_DIR / self.slug

    @property
    def preview_path(self) -> Path:
        return self.state_dir / "preview.html"

    @property
    def plan_path(self) -> Path:
        return self.state_dir / "plan.json"


def now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat()


def discover_root(start: Optional[Path] = None) -> Path:
    candidate = (start or Path.cwd()).resolve()
    for current in (candidate, *candidate.parents):
        if (current / DOC_DIR).is_dir() and (current / "agent-skills").is_dir():
            return current
    raise PublishingError(
        "无法定位 ZenVis 仓库根目录；请在包含 doc/ 和 agent-skills/ 的目录内运行。"
    )


def load_env_values(root: Path) -> Dict[str, str]:
    path = root / ".zenvis" / ".env"
    values: Dict[str, str] = {}
    if not path.is_file():
        return values
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[7:].strip()
        if "=" not in line:
            continue
        key, value = line.split("=", 1)
        key = key.strip()
        if not key.startswith("ZENVIS_"):
            continue
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in ("'", '"'):
            value = value[1:-1]
        values[key] = value
    return values


def setting(env_values: Dict[str, str], key: str, default: str = "") -> str:
    return os.environ.get(key, env_values.get(key, default)).strip()


def build_config(root: Path) -> RuntimeConfig:
    env_values = load_env_values(root)
    host = setting(env_values, "ZENVIS_DOC_HOST", DEFAULT_DOC_HOST)
    target = setting(env_values, "ZENVIS_DOC_TARGET", DEFAULT_DOC_TARGET)
    base_url = setting(env_values, "ZENVIS_DOC_BASE_URL", DEFAULT_DOC_BASE_URL).rstrip("/")
    appid = setting(env_values, "ZENVIS_WECHAT_APPID") or None
    appsecret = setting(env_values, "ZENVIS_WECHAT_APPSECRET") or None

    if not re.fullmatch(r"[A-Za-z0-9_.@-]+", host):
        raise PublishingError("ZENVIS_DOC_HOST 只能使用 SSH 别名或合法主机名。")
    if not target.startswith("/"):
        raise PublishingError("ZENVIS_DOC_TARGET 必须是绝对路径。")
    parsed = urllib.parse.urlparse(base_url)
    if parsed.scheme not in {"http", "https"} or not parsed.netloc:
        raise PublishingError("ZENVIS_DOC_BASE_URL 必须是 http/https 站点地址。")

    return RuntimeConfig(
        root=root,
        env_file_values=env_values,
        doc_host=host,
        doc_target=target,
        doc_base_url=base_url,
        wechat_appid=appid,
        wechat_appsecret=appsecret,
    )


def resolve_article_path(root: Path, value: str) -> Path:
    path = Path(value)
    if not path.is_absolute():
        path = root / path
    path = path.resolve()
    article_root = (root / ARTICLE_DIR).resolve()
    if article_root not in (path, *path.parents):
        raise PublishingError(f"文章必须位于 {ARTICLE_DIR.as_posix()}/ 下。")
    return path


def strip_inline_markdown(value: str) -> str:
    value = IMAGE_RE.sub(lambda m: m.group(1), value)
    value = LINK_RE.sub(lambda m: m.group(1), value)
    value = INLINE_CODE_RE.sub(lambda m: m.group(1), value)
    value = BOLD_RE.sub(lambda m: m.group(1), value)
    value = STRIKE_RE.sub(lambda m: m.group(1), value)
    value = ITALIC_RE.sub(lambda m: m.group(1), value)
    return re.sub(r"\s+", " ", value).strip()


def parse_metadata(raw: str) -> Tuple[Dict[str, str], str]:
    matches = list(META_BLOCK_RE.finditer(raw))
    if len(matches) > 1:
        raise PublishingError("文章中只能有一个 zenvis-wechat 元数据块。")
    if not matches:
        if "<!-- zenvis-wechat" in raw:
            raise PublishingError("zenvis-wechat 元数据块必须位于文章末尾。")
        return {}, raw

    match = matches[0]
    meta: Dict[str, str] = {}
    for line_number, raw_line in enumerate(match.group(1).splitlines(), start=1):
        line = raw_line.strip()
        if not line:
            continue
        if ":" not in line:
            raise PublishingError(f"元数据块第 {line_number} 行缺少冒号：{line}")
        key, value = line.split(":", 1)
        key = key.strip()
        value = value.strip()
        if not key:
            raise PublishingError(f"元数据块第 {line_number} 行缺少字段名。")
        if key not in META_KEYS:
            raise PublishingError(f"未知元数据字段：{key}")
        if key in meta:
            raise PublishingError(f"元数据字段重复：{key}")
        if len(value) >= 2 and value[0] == value[-1] and value[0] in ("'", '"'):
            value = value[1:-1]
        meta[key] = value
    body = raw[: match.start()].rstrip() + "\n"
    return meta, body


def first_h1(body: str) -> Optional[str]:
    match = H1_RE.search(body)
    return strip_inline_markdown(match.group(1)) if match else None


def derive_digest(body: str) -> str:
    lines = body.splitlines()
    for line in lines:
        stripped = line.strip()
        if not stripped or stripped.startswith(("#", "!", ">", "-", "*", "+", "|", "```")):
            continue
        if re.match(r"^\d+[.)]\s+", stripped):
            continue
        value = strip_inline_markdown(stripped)
        if value:
            return value[:125] + "..." if len(value) > 128 else value
    raise PublishingError("无法从文章第一段推导摘要，请显式填写 digest。")


def parse_tags(value: str) -> List[str]:
    value = value.strip().strip("[]")
    if not value:
        return []
    tags = [item.strip() for item in re.split(r"[,，]", value)]
    return [item for item in tags if item]


def parse_binary_flag(meta: Dict[str, str], key: str) -> int:
    value = meta.get(key, "0").strip() or "0"
    if value not in {"0", "1"}:
        raise PublishingError(f"{key} 只能是 0 或 1。")
    return int(value)


def is_within(path: Path, parent: Path) -> bool:
    return parent == path or parent in path.parents


def resolve_asset(article_path: Path, assets_dir: Path, value: str, field_name: str) -> Path:
    cleaned = value.strip()
    if not cleaned:
        raise PublishingError(f"{field_name} 不能为空。")
    if re.match(r"^[A-Za-z][A-Za-z0-9+.-]*:", cleaned) or cleaned.startswith("//"):
        raise PublishingError(f"{field_name} 必须是文章资产目录内的本地图片：{cleaned}")
    candidate = Path(cleaned)
    if candidate.is_absolute():
        candidate = candidate.resolve()
    else:
        candidate = (article_path.parent / candidate).resolve()
    if not is_within(candidate, assets_dir):
        raise PublishingError(f"{field_name} 必须位于文章资产目录 {assets_dir} 下。")
    if not candidate.is_file():
        raise PublishingError(f"{field_name} 图片不存在：{candidate}")
    return candidate


def image_info(path: Path, max_bytes: int, field_name: str) -> ImageInfo:
    size = path.stat().st_size
    if size > max_bytes:
        raise PublishingError(
            f"{field_name} 图片 {path.name} 为 {size} 字节，超过限制 {max_bytes} 字节。"
        )
    suffix = path.suffix.lower()
    if suffix not in {".png", ".jpg", ".jpeg"}:
        raise PublishingError(f"{field_name} 只支持 JPG/PNG：{path}")

    data = path.read_bytes()
    width = height = 0
    if data.startswith(b"\x89PNG\r\n\x1a\n") and len(data) >= 24:
        width = int.from_bytes(data[16:20], "big")
        height = int.from_bytes(data[20:24], "big")
    elif data.startswith(b"\xff\xd8"):
        index = 2
        while index + 4 <= len(data):
            if data[index] != 0xFF:
                index += 1
                continue
            while index < len(data) and data[index] == 0xFF:
                index += 1
            if index >= len(data):
                break
            marker = data[index]
            index += 1
            if marker in (0xD8, 0xD9):
                continue
            if marker == 0xDA:
                break
            if index + 2 > len(data):
                break
            segment_length = int.from_bytes(data[index : index + 2], "big")
            if segment_length < 2 or index + segment_length > len(data):
                break
            if marker in {
                0xC0,
                0xC1,
                0xC2,
                0xC3,
                0xC5,
                0xC6,
                0xC7,
                0xC9,
                0xCA,
                0xCB,
                0xCD,
                0xCE,
                0xCF,
            }:
                height = int.from_bytes(data[index + 3 : index + 5], "big")
                width = int.from_bytes(data[index + 5 : index + 7], "big")
                break
            index += segment_length
    else:
        raise PublishingError(f"{field_name} 图片格式无法识别：{path}")

    if width <= 0 or height <= 0:
        raise PublishingError(f"{field_name} 图片尺寸无法读取：{path}")
    return ImageInfo(path=path, width=width, height=height, size=size, suffix=suffix)


def parse_article(root: Path, article_path: Path, config: RuntimeConfig) -> Article:
    raw = article_path.read_text(encoding="utf-8")
    if not raw.strip():
        raise PublishingError("文章为空。")

    match = ARTICLE_NAME_RE.fullmatch(article_path.name)
    if not match:
        raise PublishingError(
            "文章文件名必须为 YYYY-MM-DD-<slug>.md，slug 只能包含小写字母、数字和连字符。"
        )
    date_text, slug = match.groups()
    try:
        datetime.strptime(date_text, "%Y-%m-%d")
    except ValueError as exc:
        raise PublishingError(f"文章文件名日期无效：{date_text}") from exc
    if "--" in slug or slug.startswith("-") or slug.endswith("-"):
        raise PublishingError("slug 不能以连字符开头/结尾，也不能包含连续连字符。")

    meta, body = parse_metadata(raw)
    title = meta.get("title", "").strip() or first_h1(body)
    if not title:
        raise PublishingError("文章缺少 H1 标题，或元数据中缺少 title。")
    title = strip_inline_markdown(title)
    if len(title) > MAX_WECHAT_TITLE:
        raise PublishingError(
            f"公众号标题 {len(title)} 字，超过 {MAX_WECHAT_TITLE} 字；请用元数据 title 指定短标题。"
        )

    category = meta.get("category", "").strip()
    if category not in CATEGORIES:
        raise PublishingError(
            "元数据 category 必填，且只能为 product、technical、release、other。"
        )
    tags = parse_tags(meta.get("tags", ""))
    author = meta.get("author", "").strip() or DEFAULT_AUTHOR
    if len(author) > MAX_WECHAT_AUTHOR:
        raise PublishingError(f"公众号作者 {len(author)} 字，超过 {MAX_WECHAT_AUTHOR} 字。")
    digest = meta.get("digest", "").strip() or derive_digest(body)
    if len(digest) > MAX_WECHAT_DIGEST:
        raise PublishingError(
            f"公众号摘要 {len(digest)} 字，超过 {MAX_WECHAT_DIGEST} 字。"
        )

    source_url = meta.get("content_source_url", "").strip()
    if not source_url:
        source_url = (
            f"{config.doc_base_url}/#/11-文章分享/{urllib.parse.quote(article_path.stem)}"
        )
    parsed_source = urllib.parse.urlparse(source_url)
    if parsed_source.scheme not in {"http", "https"} or not parsed_source.netloc:
        raise PublishingError("content_source_url 必须是 http/https 地址。")

    assets_dir = (root / ARTICLE_DIR / "assets" / slug).resolve()
    cover_value = meta.get("cover", "").strip()
    if not cover_value:
        raise PublishingError("元数据 cover 必填，请先生成并指定文章封面。")
    cover = resolve_asset(article_path, assets_dir, cover_value, "cover")
    cover_info = image_info(cover, MAX_COVER_BYTES, "cover")

    warnings: List[str] = []
    if not (2.0 <= cover_info.aspect_ratio <= 2.8):
        warnings.append(
            f"封面比例为 {cover_info.aspect_ratio:.2f}:1，建议使用 2.35:1；公众号后台仍可裁剪。"
        )

    inline_paths: List[Path] = []
    seen_inline: set[Path] = set()
    image_source = INLINE_CODE_RE.sub("", strip_fenced_code(body))
    for image_match in IMAGE_RE.finditer(image_source):
        image_path = resolve_asset(
            article_path, assets_dir, image_match.group(2), "正文图片"
        )
        if image_path not in seen_inline:
            seen_inline.add(image_path)
            inline_paths.append(image_path)
    if not inline_paths:
        raise PublishingError(
            "文章至少需要一张正文主题图，并放在 assets/<slug>/ 目录中。"
        )
    inline_infos = [
        image_info(path, MAX_INLINE_IMAGE_BYTES, "正文图片") for path in inline_paths
    ]
    if cover not in inline_paths:
        warnings.append("封面未出现在正文中；请确认这是预期设计。")

    return Article(
        root=root,
        path=article_path,
        stem=article_path.stem,
        slug=slug,
        raw=raw,
        body=body,
        meta=meta,
        title=title,
        category=category,
        tags=tags,
        author=author,
        digest=digest,
        cover=cover,
        cover_info=cover_info,
        source_url=source_url,
        need_open_comment=parse_binary_flag(meta, "need_open_comment"),
        only_fans_can_comment=parse_binary_flag(meta, "only_fans_can_comment"),
        inline_images=inline_paths,
        inline_image_info=inline_infos,
        warnings=warnings,
    )


def validate_index(root: Path, article: Article) -> None:
    readme = root / ARTICLE_DIR / "README.md"
    if not readme.is_file():
        raise PublishingError(f"缺少文章索引：{readme.relative_to(root).as_posix()}")
    text = readme.read_text(encoding="utf-8")
    if "<!-- articles:start -->" not in text or "<!-- articles:end -->" not in text:
        raise PublishingError("文章索引缺少 articles:start/articles:end 标记。")
    if article.path.name not in text:
        raise PublishingError(
            f"文章索引尚未登记 {article.path.name}；请先更新 "
            f"{readme.relative_to(root).as_posix()}。"
        )

    sidebar = root / DOC_DIR / "_sidebar.md"
    if not sidebar.is_file() or "/11-文章分享/README.md" not in sidebar.read_text(
        encoding="utf-8"
    ):
        raise PublishingError("doc/_sidebar.md 缺少“文章分享”栏目入口。")


def tree_digest(root: Path) -> str:
    doc_root = root / DOC_DIR
    digest = hashlib.sha256()
    for path in sorted(doc_root.rglob("*")):
        if not path.is_file() or path.name == ".DS_Store":
            continue
        relative = path.relative_to(doc_root).as_posix().encode("utf-8")
        digest.update(relative)
        digest.update(b"\0")
        digest.update(path.read_bytes())
        digest.update(b"\0")
    return digest.hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def wechat_digest(article: Article) -> str:
    payload = {
        "article": article.path.relative_to(article.root).as_posix(),
        "title": article.title,
        "category": article.category,
        "tags": article.tags,
        "author": article.author,
        "digest": article.digest,
        "source_url": article.source_url,
        "need_open_comment": article.need_open_comment,
        "only_fans_can_comment": article.only_fans_can_comment,
        "body": article.body,
        "images": [
            {
                "path": path.relative_to(article.root).as_posix(),
                "sha256": sha256_file(path),
            }
            for path in [article.cover, *article.inline_images]
        ],
    }
    serialized = json.dumps(
        payload, ensure_ascii=False, sort_keys=True, separators=(",", ":")
    )
    return hashlib.sha256(serialized.encode("utf-8")).hexdigest()


def confirm_token(digest: str) -> str:
    return digest[:12]


def link_url(article: Article, base_url: str, value: str) -> str:
    cleaned = html.unescape(value.strip())
    lowered = cleaned.lower()
    if lowered.startswith(("javascript:", "data:", "file:", "blob:")):
        raise PublishingError("文章包含不安全的链接协议。")
    if cleaned.startswith("//"):
        raise PublishingError("文章包含不允许的协议相对链接。")
    if cleaned.startswith(("http://", "https://", "mailto:")):
        return cleaned
    if cleaned.startswith("#"):
        return cleaned

    article_dir = posixpath.dirname(article.doc_relative.as_posix())
    if cleaned.startswith("/"):
        target = cleaned.lstrip("/")
    else:
        target = posixpath.normpath(posixpath.join(article_dir, cleaned))
    if target.startswith("../"):
        raise PublishingError(f"链接超出文档目录：{cleaned}")
    quoted = urllib.parse.quote(target, safe="/#?=&%")
    return f"{base_url.rstrip('/')}/{quoted}"


def strip_fenced_code(markdown: str) -> str:
    lines = markdown.splitlines()
    kept: List[str] = []
    marker: Optional[str] = None
    for line in lines:
        stripped = line.strip()
        if marker is None:
            fence = re.match(r"^\s*(`{3,}|~{3,})", line)
            if fence:
                marker = fence.group(1)[0]
                continue
            kept.append(line)
            continue
        if stripped.startswith(marker * 3) and set(stripped) <= {marker}:
            marker = None
    return "\n".join(kept)


def render_inline(
    text: str,
    image_resolver: Callable[[str], str],
    link_resolver: Callable[[str], str],
) -> str:
    placeholders: Dict[str, str] = {}

    def stash(fragment: str) -> str:
        token = f"\x00ZENVIS{len(placeholders)}\x00"
        placeholders[token] = fragment
        return token

    def image_replacement(match: re.Match[str]) -> str:
        alt = html.escape(strip_inline_markdown(match.group(1)), quote=True)
        src = image_resolver(match.group(2))
        return stash(
            f'<img src="{html.escape(src, quote=True)}" alt="{alt}" '
            'style="max-width:100%;height:auto;display:block;margin:18px auto;">'
        )

    def code_replacement(match: re.Match[str]) -> str:
        code = html.escape(match.group(1).strip())
        return stash(
            '<code style="background:#f2f5fa;padding:2px 5px;border-radius:4px;'
            f'font-family:monospace;">{code}</code>'
        )

    replaced = INLINE_CODE_RE.sub(code_replacement, text)
    replaced = IMAGE_RE.sub(image_replacement, replaced)
    escaped = html.escape(replaced, quote=False)

    def link_replacement(match: re.Match[str]) -> str:
        label = match.group(1)
        target = link_resolver(html.unescape(match.group(2)))
        return (
            f'<a href="{html.escape(target, quote=True)}" '
            f'style="color:#2f5ee5;text-decoration:none;">{label}</a>'
        )

    escaped = LINK_RE.sub(link_replacement, escaped)
    escaped = BOLD_RE.sub(r"<strong>\1</strong>", escaped)
    escaped = STRIKE_RE.sub(r"<del>\1</del>", escaped)
    escaped = ITALIC_RE.sub(r"<em>\1</em>", escaped)
    for token, fragment in placeholders.items():
        escaped = escaped.replace(token, fragment)
    return escaped


def is_table_separator(line: str) -> bool:
    cells = split_table_row(line)
    return bool(cells) and all(re.fullmatch(r":?-{3,}:?", cell) for cell in cells)


def split_table_row(line: str) -> List[str]:
    value = line.strip()
    if value.startswith("|"):
        value = value[1:]
    if value.endswith("|"):
        value = value[:-1]
    return [cell.strip() for cell in value.split("|")]


def render_markdown(
    markdown: str,
    image_resolver: Callable[[str], str],
    link_resolver: Callable[[str], str],
    skip_first_h1: bool = True,
) -> str:
    lines = markdown.splitlines()
    output: List[str] = []
    paragraph: List[str] = []
    seen_first_h1 = False

    def flush_paragraph() -> None:
        if not paragraph:
            return
        content = render_inline("\n".join(paragraph), image_resolver, link_resolver)
        output.append(f'<p style="margin:0 0 16px;">{content.replace(chr(10), "<br>")}</p>')
        paragraph.clear()

    index = 0
    while index < len(lines):
        line = lines[index]
        stripped = line.strip()

        if not stripped:
            flush_paragraph()
            index += 1
            continue

        fence = re.match(r"^\s*(`{3,}|~{3,})(.*)$", line)
        if fence:
            flush_paragraph()
            marker = fence.group(1)
            language = fence.group(2).strip().lower()
            if language == "mermaid":
                raise PublishingError(
                    "微信不支持 Mermaid 代码块；请改为真实图片或预先渲染的图。"
                )
            code_lines: List[str] = []
            index += 1
            while index < len(lines):
                closing = lines[index].strip()
                if closing.startswith(marker[0] * len(marker)) and set(closing) <= {
                    marker[0]
                }:
                    break
                code_lines.append(lines[index])
                index += 1
            if index >= len(lines):
                raise PublishingError("代码块未闭合。")
            code = html.escape("\n".join(code_lines))
            output.append(
                '<pre style="background:#15233a;color:#f7f9fc;padding:14px;'
                "border-radius:8px;overflow-x:auto;font-size:13px;line-height:1.6;"
                f'"><code>{code}</code></pre>'
            )
            index += 1
            continue

        heading = re.match(r"^(#{1,6})\s+(.*)$", stripped)
        if heading:
            flush_paragraph()
            level = len(heading.group(1))
            title = render_inline(heading.group(2), image_resolver, link_resolver)
            if level == 1 and skip_first_h1 and not seen_first_h1:
                seen_first_h1 = True
                index += 1
                continue
            if level == 1 and skip_first_h1:
                seen_first_h1 = True
                level = 2
            tag = f"h{min(level, 4)}"
            font_size = {1: 26, 2: 22, 3: 18, 4: 16}.get(level, 16)
            output.append(
                f'<{tag} style="font-size:{font_size}px;line-height:1.4;'
                f'margin:28px 0 12px;color:#15233a;">{title}</{tag}>'
            )
            index += 1
            continue

        if re.fullmatch(r"\s*(?:-{3,}|\*{3,}|_{3,})\s*", stripped):
            flush_paragraph()
            output.append('<hr style="border:0;border-top:1px solid #dce4ef;margin:24px 0;">')
            index += 1
            continue

        if stripped.startswith(">"):
            flush_paragraph()
            quote_lines: List[str] = []
            while index < len(lines) and lines[index].strip().startswith(">"):
                quote_lines.append(re.sub(r"^\s*>\s?", "", lines[index]))
                index += 1
            quote = render_inline("<br>".join(quote_lines), image_resolver, link_resolver)
            output.append(
                '<blockquote style="border-left:4px solid #2f5ee5;padding:8px 14px;'
                'margin:16px 0;background:#f2f5fa;color:#47556b;">'
                f'<p style="margin:0;">{quote}</p></blockquote>'
            )
            continue

        list_match = re.match(r"^\s*([-+*]|\d+[.)])\s+(.*)$", line)
        if list_match:
            flush_paragraph()
            ordered = list_match.group(1)[0].isdigit()
            items: List[str] = []
            while index < len(lines):
                item_match = re.match(r"^\s*([-+*]|\d+[.)])\s+(.*)$", lines[index])
                if not item_match or item_match.group(1)[0].isdigit() != ordered:
                    break
                items.append(
                    render_inline(item_match.group(2), image_resolver, link_resolver)
                )
                index += 1
            tag = "ol" if ordered else "ul"
            list_style = "margin:0 0 16px;padding-left:24px;"
            output.append(f'<{tag} style="{list_style}">')
            output.extend(f'<li style="margin:6px 0;">{item}</li>' for item in items)
            output.append(f"</{tag}>")
            continue

        if "|" in line and index + 1 < len(lines) and is_table_separator(lines[index + 1]):
            flush_paragraph()
            headers = split_table_row(line)
            index += 2
            rows: List[List[str]] = []
            while index < len(lines) and "|" in lines[index] and lines[index].strip():
                rows.append(split_table_row(lines[index]))
                index += 1
            output.append(
                '<table style="width:100%;border-collapse:collapse;margin:16px 0;'
                'font-size:14px;">'
            )
            output.append("<thead><tr>")
            for header in headers:
                rendered = render_inline(header, image_resolver, link_resolver)
                output.append(
                    '<th style="border:1px solid #dce4ef;padding:8px;'
                    f'text-align:left;background:#f2f5fa;">{rendered}</th>'
                )
            output.append("</tr></thead><tbody>")
            for row in rows:
                output.append("<tr>")
                for cell in row:
                    rendered = render_inline(cell, image_resolver, link_resolver)
                    output.append(
                        '<td style="border:1px solid #dce4ef;padding:8px;'
                        f'text-align:left;">{rendered}</td>'
                    )
                output.append("</tr>")
            output.append("</tbody></table>")
            continue

        paragraph.append(line)
        index += 1

    flush_paragraph()
    return "\n".join(output)


def preview_html(article: Article, config: RuntimeConfig) -> str:
    image_resolver = lambda value: resolve_asset(
        article.path, article.assets_dir, value, "正文图片"
    ).as_uri()
    body = render_markdown(
        article.body,
        image_resolver,
        lambda value: link_url(article, config.doc_base_url, value),
        skip_first_h1=False,
    )
    return f"""<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{html.escape(article.title)}</title>
  <style>
    body {{ margin: 0; background: #f2f5fa; color: #15233a; }}
    main {{ max-width: 760px; margin: 40px auto; padding: 32px; background: #fff;
      border: 1px solid #dce4ef; border-radius: 12px;
      font: 16px/1.8 -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; }}
  </style>
</head>
<body><main>{body}</main></body>
</html>
"""


def write_plan(article: Article, plan: Dict[str, object]) -> None:
    article.state_dir.mkdir(parents=True, exist_ok=True)
    article.plan_path.write_text(
        json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )


def prepare(root: Path, article_value: str) -> Tuple[Article, Dict[str, object]]:
    root = root.resolve()
    config = build_config(root)
    article_path = resolve_article_path(root, article_value)
    if not article_path.is_file():
        raise PublishingError(f"文章不存在：{article_path}")
    article = parse_article(root, article_path, config)
    validate_index(root, article)

    site_digest_value = tree_digest(root)
    wechat_digest_value = wechat_digest(article)
    preview = preview_html(article, config)
    article.state_dir.mkdir(parents=True, exist_ok=True)
    article.preview_path.write_text(preview, encoding="utf-8")

    preserved_status: Dict[str, object] = {}
    previous_plan_path = article.plan_path
    article_relative = article.path.relative_to(root).as_posix()
    if previous_plan_path.is_file():
        try:
            previous_plan = json.loads(previous_plan_path.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            previous_plan = {}
        if isinstance(previous_plan, dict):
            previous_article = previous_plan.get("article")
            if previous_article and previous_article != article_relative:
                raise PublishingError(
                    f"slug “{article.slug}” 已被 {previous_article} 使用；请更换 slug。"
                )
            previous_status = previous_plan.get("status", {})
            if isinstance(previous_status, dict):
                if previous_plan.get("site", {}).get("digest") == site_digest_value:
                    preserved_status.update(
                        {
                            key: value
                            for key, value in previous_status.items()
                            if key.startswith("site_")
                        }
                    )
                if previous_plan.get("wechat", {}).get("digest") == wechat_digest_value:
                    preserved_status.update(
                        {
                            key: value
                            for key, value in previous_status.items()
                            if not key.startswith("site_")
                        }
                    )

    plan: Dict[str, object] = {
        "schema_version": 1,
        "article": article_relative,
        "article_name": article.path.name,
        "stem": article.stem,
        "slug": article.slug,
        "category": article.category,
        "tags": article.tags,
        "title": article.title,
        "digest": article.digest,
        "author": article.author,
        "source_url": article.source_url,
        "cover": article.cover.relative_to(root).as_posix(),
        "inline_images": [
            path.relative_to(root).as_posix() for path in article.inline_images
        ],
        "warnings": article.warnings,
        "site": {
            "host": config.doc_host,
            "target": config.doc_target,
            "base_url": config.doc_base_url,
            "digest": site_digest_value,
        },
        "wechat": {"digest": wechat_digest_value},
        "site_confirm": confirm_token(site_digest_value),
        "wechat_confirm": confirm_token(wechat_digest_value),
        "status": preserved_status,
        "created_at": now_iso(),
    }
    write_plan(article, plan)
    return article, plan


def load_plan(root: Path, article_path: Path) -> Dict[str, object]:
    state_dir = root / STATE_DIR / slug_from_article_path(article_path)
    plan_path = state_dir / "plan.json"
    if not plan_path.is_file():
        raise PublishingError(
            f"未找到发布计划；请先执行 prepare --article {article_path.relative_to(root).as_posix()}"
        )
    try:
        plan = json.loads(plan_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise PublishingError(f"发布计划损坏：{plan_path}") from exc
    if not isinstance(plan, dict):
        raise PublishingError("发布计划格式无效。")
    return plan


def save_plan(root: Path, article_path: Path, plan: Dict[str, object]) -> None:
    state_dir = root / STATE_DIR / slug_from_article_path(article_path)
    state_dir.mkdir(parents=True, exist_ok=True)
    (state_dir / "plan.json").write_text(
        json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )


def slug_from_article_path(article_path: Path) -> str:
    match = ARTICLE_NAME_RE.fullmatch(article_path.name)
    if not match:
        raise PublishingError("文章文件名无效，无法确定 slug。")
    return match.group(2)


def run_command(
    arguments: Sequence[str],
    root: Path,
    timeout: int = 180,
    run: Callable[..., subprocess.CompletedProcess] = subprocess.run,
) -> subprocess.CompletedProcess:
    try:
        return run(
            list(arguments),
            cwd=str(root),
            capture_output=True,
            text=True,
            timeout=timeout,
        )
    except FileNotFoundError as exc:
        raise PublishingError(f"命令不存在：{arguments[0]}") from exc
    except subprocess.TimeoutExpired as exc:
        raise PublishingError(f"命令超时：{' '.join(arguments[:2])}") from exc


def http_status(url: str) -> int:
    request = urllib.request.Request(
        url, headers={"User-Agent": "ZenVis-Content-Distribution/1.0"}, method="GET"
    )
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return int(response.status)
    except urllib.error.HTTPError as exc:
        return int(exc.code)
    except (urllib.error.URLError, TimeoutError) as exc:
        raise PublishingError(f"站点验证失败：{url}") from exc


def deploy_site(
    root: Path,
    article_value: str,
    confirmation: str,
    skip_http_check: bool = False,
    run: Callable[..., subprocess.CompletedProcess] = subprocess.run,
    status_checker: Callable[[str], int] = http_status,
) -> Dict[str, object]:
    root = root.resolve()
    article_path = resolve_article_path(root, article_value)
    plan = load_plan(root, article_path)
    current_site_digest = tree_digest(root)
    expected_digest = str(plan.get("site", {}).get("digest", ""))
    if current_site_digest != expected_digest:
        raise PublishingError("doc/ 内容已变化，旧确认已失效；请重新执行 prepare 并审核。")
    if confirmation != plan.get("site_confirm"):
        raise PublishingError("官网确认码不匹配；请使用 prepare 输出的 site_confirm。")

    host = str(plan["site"]["host"])
    target = str(plan["site"]["target"])
    base_url = str(plan["site"]["base_url"]).rstrip("/")
    article_doc_rel = article_path.relative_to(root / DOC_DIR).as_posix()

    target_check = run_command(
        ["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=8", host, "test", "-d", target],
        root,
        timeout=20,
        run=run,
    )
    if target_check.returncode != 0:
        raise PublishingError(
            f"无法通过免密钥 SSH 访问 {host}:{target}；请先配置 ~/.ssh/config 和公钥。"
        )

    deployed = run_command(
        ["scp", "-r", DOC_DIR, f"{host}:{target}"], root, timeout=300, run=run
    )
    if deployed.returncode != 0:
        detail = (deployed.stderr or deployed.stdout or "").strip()
        raise PublishingError(f"官网部署失败：{detail or 'scp 返回非零状态'}")

    remote_article = posixpath.join(target, DOC_DIR, article_doc_rel)
    remote_index = posixpath.join(target, DOC_DIR, "index.html")
    for remote_path in (remote_article, remote_index):
        verify = run_command(
            ["ssh", "-o", "BatchMode=yes", host, "test", "-f", remote_path],
            root,
            timeout=20,
            run=run,
        )
        if verify.returncode != 0:
            raise PublishingError(f"远端文件验证失败：{remote_path}")

    if not skip_http_check:
        homepage = f"{base_url}/"
        article_url = (
            f"{base_url}/{urllib.parse.quote(article_doc_rel, safe='/')}"
        )
        for url in (homepage, article_url):
            status = status_checker(url)
            if not 200 <= status < 400:
                raise PublishingError(f"站点验证返回 HTTP {status}：{url}")

    status = plan.setdefault("status", {})
    status["site_deployed_at"] = now_iso()
    save_plan(root, article_path, plan)
    return {
        "article": article_path.relative_to(root).as_posix(),
        "host": host,
        "target": target,
        "article_url": f"{base_url}/{urllib.parse.quote(article_doc_rel, safe='/')}",
    }


def build_wechat_content(
    article: Article, image_urls: Dict[Path, str], base_url: str
) -> str:
    def image_resolver(value: str) -> str:
        path = resolve_asset(article.path, article.assets_dir, value, "正文图片")
        try:
            return image_urls[path]
        except KeyError as exc:
            raise PublishingError(f"正文图片尚未上传：{path}") from exc

    rendered = render_markdown(
        article.body,
        image_resolver,
        lambda value: link_url(article, base_url, value),
        skip_first_h1=True,
    )
    content = (
        '<section style="font-size:16px;line-height:1.8;color:#15233a;">'
        f"{rendered}</section>"
    )
    if len(content) >= MAX_WECHAT_CONTENT:
        raise PublishingError(
            f"公众号正文 HTML 为 {len(content)} 字符，超过 {MAX_WECHAT_CONTENT} 字符限制。"
        )
    return content


class UrllibTransport:
    def _request_json(self, request: urllib.request.Request) -> Dict[str, object]:
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                raw = response.read()
        except urllib.error.HTTPError as exc:
            raise WeChatTransportError(
                f"WeChat HTTP {exc.code}", uncertain=exc.code >= 500
            ) from exc
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            raise WeChatTransportError(
                "WeChat 网络请求失败", uncertain=True
            ) from exc
        try:
            data = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise WeChatTransportError("WeChat 返回了无法解析的响应。") from exc
        if not isinstance(data, dict):
            raise WeChatTransportError("WeChat 返回格式无效。")
        errcode = int(data.get("errcode", 0) or 0)
        if errcode:
            raise WeChatAPIError(errcode, str(data.get("errmsg", "unknown error")))
        return data

    def post_json(self, url: str, payload: Dict[str, object]) -> Dict[str, object]:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        request = urllib.request.Request(
            url,
            data=body,
            headers={"Content-Type": "application/json; charset=utf-8"},
            method="POST",
        )
        return self._request_json(request)

    def post_multipart(self, url: str, path: Path) -> Dict[str, object]:
        boundary = f"----ZenVis{uuid.uuid4().hex}"
        content_type = "image/png" if path.suffix.lower() == ".png" else "image/jpeg"
        body = bytearray()
        body.extend(f"--{boundary}\r\n".encode("ascii"))
        body.extend(
            (
                f'Content-Disposition: form-data; name="media"; filename="{path.name}"\r\n'
                f"Content-Type: {content_type}\r\n\r\n"
            ).encode("utf-8")
        )
        body.extend(path.read_bytes())
        body.extend(f"\r\n--{boundary}--\r\n".encode("ascii"))
        request = urllib.request.Request(
            url,
            data=bytes(body),
            headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
            method="POST",
        )
        return self._request_json(request)


class WeChatClient:
    def __init__(
        self,
        appid: str,
        appsecret: str,
        transport: Optional[UrllibTransport] = None,
    ):
        self.appid = appid
        self.appsecret = appsecret
        self.transport = transport or UrllibTransport()
        self.token: Optional[str] = None

    def refresh_token(self) -> str:
        data = self.transport.post_json(
            f"{WECHAT_API}/cgi-bin/stable_token",
            {
                "grant_type": "client_credential",
                "appid": self.appid,
                "secret": self.appsecret,
                "force_refresh": False,
            },
        )
        token = data.get("access_token")
        if not isinstance(token, str) or not token:
            raise PublishingError("微信 token 响应缺少 access_token。")
        self.token = token
        return token

    def ensure_token(self) -> str:
        return self.token or self.refresh_token()

    def _with_token(self, operation: Callable[[str], Dict[str, object]]) -> Dict[str, object]:
        token = self.ensure_token()
        try:
            return operation(token)
        except WeChatAPIError as exc:
            if exc.code in {40001, 40014, 42001}:
                token = self.refresh_token()
                return operation(token)
            raise

    def upload_cover(self, path: Path) -> Tuple[str, Optional[str]]:
        def operation(token: str) -> Dict[str, object]:
            query = urllib.parse.urlencode({"access_token": token, "type": "image"})
            return self.transport.post_multipart(
                f"{WECHAT_API}/cgi-bin/material/add_material?{query}", path
            )

        data = self._with_token(operation)
        media_id = data.get("media_id")
        if not isinstance(media_id, str) or not media_id:
            raise PublishingError("微信封面上传响应缺少 media_id。")
        url = data.get("url")
        return media_id, str(url) if url else None

    def upload_inline_image(self, path: Path) -> str:
        def operation(token: str) -> Dict[str, object]:
            query = urllib.parse.urlencode({"access_token": token})
            return self.transport.post_multipart(
                f"{WECHAT_API}/cgi-bin/media/uploadimg?{query}", path
            )

        data = self._with_token(operation)
        url = data.get("url")
        if not isinstance(url, str) or not url:
            raise PublishingError("微信正文图片上传响应缺少 url。")
        return url

    def add_draft(self, payload: Dict[str, object]) -> str:
        def operation(token: str) -> Dict[str, object]:
            query = urllib.parse.urlencode({"access_token": token})
            return self.transport.post_json(
                f"{WECHAT_API}/cgi-bin/draft/add?{query}", payload
            )

        data = self._with_token(operation)
        media_id = data.get("media_id")
        if not isinstance(media_id, str) or not media_id:
            raise PublishingError("草稿创建响应缺少 media_id。")
        return media_id


def create_wechat_draft(
    root: Path,
    article_value: str,
    confirmation: str,
    force_new_draft: bool = False,
    retry_uncertain: bool = False,
    client: Optional[WeChatClient] = None,
) -> Dict[str, object]:
    root = root.resolve()
    config = build_config(root)
    article_path = resolve_article_path(root, article_value)
    plan = load_plan(root, article_path)
    article = parse_article(root, article_path, config)
    current_digest = wechat_digest(article)
    if current_digest != str(plan.get("wechat", {}).get("digest", "")):
        raise PublishingError("文章或图片已变化，旧确认已失效；请重新执行 prepare 并审核。")
    if confirmation != plan.get("wechat_confirm"):
        raise PublishingError(
            "公众号确认码不匹配；请使用 prepare 输出的 wechat_confirm。"
        )

    status = plan.setdefault("status", {})
    existing_media_id = status.get("wechat_media_id")
    if existing_media_id and not force_new_draft:
        return {
            "media_id": existing_media_id,
            "already_created": True,
            "article": article_path.relative_to(root).as_posix(),
        }
    if status.get("draft_uncertain") and not retry_uncertain:
        raise PublishingError(
            "上一次草稿请求状态不确定，请先检查公众号草稿箱；确认未创建后使用 --retry-uncertain。"
        )

    if not config.wechat_appid or not config.wechat_appsecret:
        raise PublishingError(
            "缺少 ZENVIS_WECHAT_APPID 或 ZENVIS_WECHAT_APPSECRET；请配置 .zenvis/.env。"
        )
    wechat_client = client or WeChatClient(
        config.wechat_appid, config.wechat_appsecret
    )
    wechat_client.ensure_token()

    cover_sha = sha256_file(article.cover)
    cover_media_id = status.get("cover_media_id")
    cover_url = status.get("cover_url")
    if not cover_media_id or status.get("cover_sha") != cover_sha:
        cover_media_id, cover_url = wechat_client.upload_cover(article.cover)
        status["cover_media_id"] = cover_media_id
        status["cover_url"] = cover_url
        status["cover_sha"] = cover_sha
        save_plan(root, article_path, plan)

    image_urls: Dict[Path, str] = {}
    uploaded_images = status.setdefault("uploaded_images", {})
    if not isinstance(uploaded_images, dict):
        uploaded_images = {}
        status["uploaded_images"] = uploaded_images
    for path in article.inline_images:
        image_sha = sha256_file(path)
        if path == article.cover and cover_url:
            image_urls[path] = str(cover_url)
            continue
        cached = uploaded_images.get(image_sha)
        if isinstance(cached, str) and cached:
            image_urls[path] = cached
            continue
        url = wechat_client.upload_inline_image(path)
        uploaded_images[image_sha] = url
        image_urls[path] = url
        save_plan(root, article_path, plan)

    content = build_wechat_content(
        article, image_urls, str(plan["site"]["base_url"])
    )
    payload = {
        "articles": [
            {
                "article_type": "news",
                "title": article.title,
                "author": article.author,
                "digest": article.digest,
                "content": content,
                "content_source_url": article.source_url,
                "thumb_media_id": cover_media_id,
                "need_open_comment": article.need_open_comment,
                "only_fans_can_comment": article.only_fans_can_comment,
            }
        ]
    }

    status["draft_attempted_at"] = now_iso()
    save_plan(root, article_path, plan)
    try:
        media_id = wechat_client.add_draft(payload)
    except WeChatTransportError as exc:
        if exc.uncertain:
            status["draft_uncertain"] = True
            save_plan(root, article_path, plan)
        raise

    status["draft_uncertain"] = False
    status["wechat_media_id"] = media_id
    status["wechat_draft_created_at"] = now_iso()
    save_plan(root, article_path, plan)
    return {
        "media_id": media_id,
        "already_created": False,
        "article": article_path.relative_to(root).as_posix(),
        "title": article.title,
    }


def doctor(
    root: Path,
    article_value: Optional[str] = None,
    online: bool = False,
) -> Tuple[bool, List[str]]:
    root = root.resolve()
    messages: List[str] = []
    ok = True
    try:
        config = build_config(root)
        messages.append("OK 配置解析成功")
    except PublishingError as exc:
        return False, [f"ERROR {exc}"]

    article_root = root / ARTICLE_DIR
    if article_root.is_dir():
        messages.append(f"OK 文章目录存在：{article_root.relative_to(root).as_posix()}")
    else:
        ok = False
        messages.append("ERROR 缺少 doc/11-文章分享 目录")

    readme = article_root / "README.md"
    if readme.is_file() and "<!-- articles:start -->" in readme.read_text(
        encoding="utf-8"
    ):
        messages.append("OK 文章索引存在")
    else:
        ok = False
        messages.append("ERROR 文章索引缺失或未包含 articles 标记")

    sidebar = root / DOC_DIR / "_sidebar.md"
    if sidebar.is_file() and "/11-文章分享/README.md" in sidebar.read_text(
        encoding="utf-8"
    ):
        messages.append("OK 侧边栏包含文章分享入口")
    else:
        ok = False
        messages.append("ERROR 侧边栏缺少文章分享入口")

    env_file = root / ".zenvis" / ".env"
    if env_file.is_file():
        messages.append("OK .zenvis/.env 存在")
    else:
        messages.append("WARN .zenvis/.env 不存在；公众号发布前需配置环境变量")
    if config.wechat_appid and config.wechat_appsecret:
        messages.append("OK 公众号 AppID/AppSecret 已配置")
    else:
        messages.append("WARN 公众号 AppID/AppSecret 未完整配置")

    ssh_check = run_command(
        ["ssh", "-G", config.doc_host], root, timeout=10, run=subprocess.run
    )
    if ssh_check.returncode == 0:
        messages.append(f"OK SSH 别名可解析：{config.doc_host}")
    else:
        ok = False
        messages.append(f"ERROR SSH 别名不可解析：{config.doc_host}")

    if article_value:
        try:
            article_path = resolve_article_path(root, article_value)
            article = parse_article(root, article_path, config)
            validate_index(root, article)
            messages.append(f"OK 文章校验通过：{article.path.relative_to(root).as_posix()}")
            messages.extend(f"WARN {item}" for item in article.warnings)
        except PublishingError as exc:
            ok = False
            messages.append(f"ERROR {exc}")

    if online:
        remote_check = run_command(
            [
                "ssh",
                "-o",
                "BatchMode=yes",
                "-o",
                "ConnectTimeout=8",
                config.doc_host,
                "test",
                "-d",
                config.doc_target,
            ],
            root,
            timeout=20,
            run=subprocess.run,
        )
        if remote_check.returncode == 0:
            messages.append(f"OK 远端目录存在：{config.doc_host}:{config.doc_target}")
        else:
            ok = False
            messages.append("ERROR 无法通过免密钥 SSH 访问远端官网目录")
        try:
            status = http_status(f"{config.doc_base_url}/")
            if 200 <= status < 400:
                messages.append(f"OK 官网可访问：{config.doc_base_url}")
            else:
                ok = False
                messages.append(f"ERROR 官网返回 HTTP {status}")
        except PublishingError as exc:
            ok = False
            messages.append(f"ERROR {exc}")

    return ok, messages


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="ZenVis article publication and WeChat draft helper"
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    doctor_parser = subparsers.add_parser("doctor", help="check local and remote prerequisites")
    doctor_parser.add_argument("--article")
    doctor_parser.add_argument("--online", action="store_true")

    prepare_parser = subparsers.add_parser("prepare", help="validate and create local plan")
    prepare_parser.add_argument("--article", required=True)

    deploy_parser = subparsers.add_parser("deploy-site", help="deploy doc/ to doc_server")
    deploy_parser.add_argument("--article", required=True)
    deploy_parser.add_argument("--confirm", required=True)
    deploy_parser.add_argument("--skip-http-check", action="store_true")

    wechat_parser = subparsers.add_parser(
        "create-wechat-draft", help="create a WeChat Official Account draft"
    )
    wechat_parser.add_argument("--article", required=True)
    wechat_parser.add_argument("--confirm", required=True)
    wechat_parser.add_argument("--force-new-draft", action="store_true")
    wechat_parser.add_argument("--retry-uncertain", action="store_true")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        root = discover_root()
        if args.command == "doctor":
            ok, messages = doctor(root, args.article, args.online)
            print("\n".join(messages))
            return 0 if ok else 1
        if args.command == "prepare":
            article, plan = prepare(root, args.article)
            print(f"ARTICLE {article.path.relative_to(root).as_posix()}")
            print(f"TITLE {article.title}")
            print(f"PREVIEW {article.preview_path.relative_to(root).as_posix()}")
            print(f"SITE_CONFIRM {plan['site_confirm']}")
            print(f"WECHAT_CONFIRM {plan['wechat_confirm']}")
            for warning in article.warnings:
                print(f"WARN {warning}")
            return 0
        if args.command == "deploy-site":
            result = deploy_site(
                root,
                args.article,
                args.confirm,
                skip_http_check=args.skip_http_check,
            )
            print(f"DEPLOYED {result['host']}:{result['target']}")
            print(f"ARTICLE_URL {result['article_url']}")
            return 0
        if args.command == "create-wechat-draft":
            result = create_wechat_draft(
                root,
                args.article,
                args.confirm,
                force_new_draft=args.force_new_draft,
                retry_uncertain=args.retry_uncertain,
            )
            state = "EXISTING_DRAFT" if result["already_created"] else "DRAFT_CREATED"
            print(f"{state} media_id={result['media_id']}")
            return 0
        parser.error("unknown command")
    except PublishingError as exc:
        print(f"ERROR {exc}", file=sys.stderr)
        return 1
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
