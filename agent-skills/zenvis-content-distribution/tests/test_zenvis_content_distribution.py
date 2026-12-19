import importlib.util
import json
import os
import struct
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


SKILL_ROOT = Path(__file__).resolve().parents[1]
SCRIPT_PATH = SKILL_ROOT / "scripts" / "zenvis_content_distribution.py"
SPEC = importlib.util.spec_from_file_location("zenvis_content_distribution", SCRIPT_PATH)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
sys.modules[SPEC.name] = MODULE
SPEC.loader.exec_module(MODULE)


def png_bytes(width: int, height: int) -> bytes:
    return (
        b"\x89PNG\r\n\x1a\n"
        + struct.pack(">I", 13)
        + b"IHDR"
        + struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
        + b"\x00\x00\x00\x00"
    )


class RepoFixture:
    def __init__(self, root: Path):
        self.root = root
        self.article_dir = root / "doc" / "11-文章分享"
        self.order = "01"
        self.article_path = self.article_dir / f"{self.order}-产品介绍.md"
        self.assets = self.article_dir / "assets" / self.order
        self.article_dir.mkdir(parents=True)
        self.assets.mkdir(parents=True)
        (root / "doc").mkdir(exist_ok=True)
        (root / "agent-skills").mkdir(exist_ok=True)
        (root / ".zenvis").mkdir(exist_ok=True)
        (root / "doc" / "_sidebar.md").write_text(
            "- [文章分享](/11-文章分享/README.md)\n", encoding="utf-8"
        )
        (root / ".zenvis" / ".env").write_text(
            "ZENVIS_WECHAT_APPID='test-appid'\n"
            "ZENVIS_WECHAT_APPSECRET='test-secret'\n",
            encoding="utf-8",
        )
        self.write_images()
        self.write_article()

    def write_images(self):
        (self.assets / "cover.png").write_bytes(png_bytes(235, 100))
        (self.assets / "hero.png").write_bytes(png_bytes(160, 90))

    def article_text(self, title="ZenVis 产品介绍", digest="了解 ZenVis 如何连接数据与应用。") -> str:
        return f"""# {title}

ZenVis 是面向企业数据分析场景的配置化应用框架。

![产品主题图](assets/{self.order}/hero.png)

## 核心能力

- 统一元数据与检索
- 插件化扩展
- 受控 AI 分析

## 快速开始

```bash
docker compose up -d
```

<!-- zenvis-wechat
title: {title}
category: product
tags: 产品介绍, 数据分析
author: ZenVis 团队
digest: {digest}
cover: assets/{self.order}/cover.png
need_open_comment: 0
only_fans_can_comment: 0
-->
"""

    def write_article(self):
        self.article_path.write_text(self.article_text(), encoding="utf-8")
        (self.article_dir / "README.md").write_text(
            "# 文章分享\n\n<!-- articles:start -->\n"
            f"- [ZenVis 产品介绍]({self.article_path.name})\n"
            "<!-- articles:end -->\n",
            encoding="utf-8",
        )


class FakeTransport:
    def __init__(self, uncertain_draft=False):
        self.calls = []
        self.uncertain_draft = uncertain_draft
        self.draft_count = 0
        self.token_count = 0

    def post_json(self, url, payload):
        self.calls.append((url, payload))
        if "/stable_token" in url:
            self.token_count += 1
            return {"access_token": "test-token", "expires_in": 7200}
        if "/draft/add" in url:
            if self.uncertain_draft:
                raise MODULE.WeChatTransportError("network timeout", uncertain=True)
            self.draft_count += 1
            return {"media_id": f"draft-{self.draft_count}"}
        raise AssertionError(f"unexpected JSON URL: {url}")

    def post_multipart(self, url, path):
        self.calls.append((url, path))
        if "/material/add_material" in url:
            return {"media_id": "cover-media", "url": "https://img.example/cover.png"}
        if "/media/uploadimg" in url:
            return {"url": "https://img.example/hero.png"}
        raise AssertionError(f"unexpected multipart URL: {url}")


def successful_run(calls):
    def run(arguments, **kwargs):
        calls.append(list(arguments))
        return subprocess.CompletedProcess(arguments, 0, stdout="", stderr="")

    return run


class ContentDistributionTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.repo = RepoFixture(self.root)

    def tearDown(self):
        self.temp.cleanup()

    def prepare(self):
        return MODULE.prepare(
            self.root, self.repo.article_path.relative_to(self.root).as_posix()
        )

    def test_prepare_creates_plan_preview_and_confirmation_tokens(self):
        article, plan = self.prepare()

        self.assertEqual(article.category, "product")
        self.assertEqual(article.tags, ["产品介绍", "数据分析"])
        self.assertTrue(article.plan_path.is_file())
        self.assertTrue(article.preview_path.is_file())
        self.assertEqual(len(plan["site_confirm"]), 12)
        self.assertEqual(len(plan["wechat_confirm"]), 12)
        self.assertIn("产品介绍", article.preview_path.read_text(encoding="utf-8"))
        self.assertEqual(
            plan["source_url"],
            "https://zenvis.coolxer.com/#/11-文章分享/01-%E4%BA%A7%E5%93%81%E4%BB%8B%E7%BB%8D",
        )

    def test_article_filename_requires_number_and_chinese_title(self):
        for name in ("02-产品 介绍.md", "2026-12-13-product-intro.md"):
            invalid = self.repo.article_dir / name
            invalid.write_text(self.repo.article_text(), encoding="utf-8")
            with self.assertRaisesRegex(MODULE.PublishingError, "文章文件名必须为"):
                MODULE.prepare(self.root, invalid.relative_to(self.root).as_posix())
            invalid.unlink()

    def test_article_assets_use_sequence_directory(self):
        article, _ = self.prepare()

        self.assertEqual(article.slug, "01")
        self.assertEqual(
            article.assets_dir, (self.repo.article_dir / "assets" / "01").resolve()
        )

    def test_unknown_metadata_field_is_rejected(self):
        text = self.repo.article_text().replace(
            "only_fans_can_comment: 0", "only_fans_can_comment: 0\nunknown: value"
        )
        self.repo.article_path.write_text(text, encoding="utf-8")

        with self.assertRaisesRegex(MODULE.PublishingError, "未知元数据字段"):
            self.prepare()

    def test_metadata_block_must_be_at_article_end(self):
        text = self.repo.article_text()
        marker = "<!-- zenvis-wechat"
        block_start = text.index(marker)
        block_end = text.index("-->", block_start) + 3
        block = text[block_start:block_end]
        text = text[:block_start] + text[block_end:] + "\n" + block + "\n\n尾部文字。\n"
        self.repo.article_path.write_text(text, encoding="utf-8")

        with self.assertRaisesRegex(MODULE.PublishingError, "元数据块必须位于文章末尾"):
            self.prepare()

    def test_article_requires_an_inline_theme_image(self):
        text = self.repo.article_text().replace(
            "![产品主题图](assets/01/hero.png)\n", ""
        )
        self.repo.article_path.write_text(text, encoding="utf-8")

        with self.assertRaisesRegex(MODULE.PublishingError, "至少需要一张正文主题图"):
            self.prepare()

    def test_image_outside_article_assets_is_rejected(self):
        outside = self.root / "doc" / "outside.png"
        outside.write_bytes(png_bytes(160, 90))
        text = self.repo.article_text().replace(
            "assets/01/hero.png", "../outside.png"
        )
        self.repo.article_path.write_text(text, encoding="utf-8")

        with self.assertRaisesRegex(MODULE.PublishingError, "文章资产目录"):
            self.prepare()

    def test_inline_image_size_limit_is_checked(self):
        oversized = self.repo.assets / "hero.png"
        oversized.write_bytes(png_bytes(160, 90) + b"\0" * (1024 * 1024))

        with self.assertRaisesRegex(MODULE.PublishingError, "超过限制"):
            self.prepare()

    def test_index_entry_is_required(self):
        (self.repo.article_dir / "README.md").write_text(
            "# 文章分享\n\n<!-- articles:start -->\n<!-- articles:end -->\n",
            encoding="utf-8",
        )

        with self.assertRaisesRegex(MODULE.PublishingError, "文章索引尚未登记"):
            self.prepare()

    def test_title_and_digest_limits_are_enforced(self):
        self.repo.article_path.write_text(
            self.repo.article_text(title="T" * 33), encoding="utf-8"
        )
        with self.assertRaisesRegex(MODULE.PublishingError, "公众号标题"):
            self.prepare()

        self.repo.article_path.write_text(
            self.repo.article_text(digest="D" * 129), encoding="utf-8"
        )
        with self.assertRaisesRegex(MODULE.PublishingError, "公众号摘要"):
            self.prepare()

    def test_fenced_code_images_are_not_treated_as_article_assets(self):
        text = self.repo.article_text().replace(
            "```bash\ndocker compose up -d\n```",
            "```markdown\n![not-an-asset](missing.png)\n```",
        )
        self.repo.article_path.write_text(text, encoding="utf-8")

        article, _ = self.prepare()
        self.assertEqual([path.name for path in article.inline_images], ["hero.png"])

    def test_inline_code_images_are_not_treated_as_article_assets(self):
        text = self.repo.article_text().replace(
            "ZenVis 是面向企业数据分析场景的配置化应用框架。",
            "ZenVis 是面向企业数据分析场景的配置化应用框架。示例：`![not-an-asset](missing.png)`",
        )
        self.repo.article_path.write_text(text, encoding="utf-8")

        article, _ = self.prepare()
        self.assertEqual([path.name for path in article.inline_images], ["hero.png"])

    def test_markdown_renderer_supports_lists_tables_code_and_escapes_html(self):
        markdown = """# 标题

<script>alert(1)</script>

## 表格

| 名称 | 值 |
| --- | --- |
| A | `1` |

1. 第一项
2. 第二项
"""
        rendered = MODULE.render_markdown(
            markdown,
            lambda value: "https://img.example/image.png",
            lambda value: value,
            skip_first_h1=True,
        )

        self.assertNotIn("<h1", rendered)
        self.assertIn("&lt;script&gt;", rendered)
        self.assertIn("<table", rendered)
        self.assertIn("<ol", rendered)
        self.assertIn("<code", rendered)

    def test_mermaid_is_rejected_for_wechat(self):
        markdown = """# 标题

```mermaid
graph TD
```
"""
        with self.assertRaisesRegex(MODULE.PublishingError, "Mermaid"):
            MODULE.render_markdown(
                markdown, lambda value: value, lambda value: value
            )

    def test_prepare_digest_invalidates_on_article_change(self):
        _, plan = self.prepare()
        self.repo.article_path.write_text(
            self.repo.article_text().replace("核心能力", "核心能力与场景"),
            encoding="utf-8",
        )
        calls = []

        with self.assertRaisesRegex(MODULE.PublishingError, "旧确认已失效"):
            MODULE.deploy_site(
                self.root,
                self.repo.article_path.relative_to(self.root).as_posix(),
                plan["site_confirm"],
                run=successful_run(calls),
                status_checker=lambda url: 200,
            )
        self.assertEqual(calls, [])

    def test_deploy_site_uses_expected_scp_and_verifies_remote_files(self):
        _, plan = self.prepare()
        calls = []
        checked_urls = []

        result = MODULE.deploy_site(
            self.root,
            self.repo.article_path.relative_to(self.root).as_posix(),
            plan["site_confirm"],
            run=successful_run(calls),
            status_checker=lambda url: checked_urls.append(url) or 200,
        )

        self.assertIn(
            ["scp", "-r", "doc", "doc_server:/usr/share/zenvis-page"], calls
        )
        self.assertEqual(len(checked_urls), 2)
        self.assertTrue(result["article_url"].startswith("https://zenvis.coolxer.com/"))
        saved = json.loads(
            (
                self.root
                / ".zenvis"
                / "publishing"
                / self.repo.order
                / "plan.json"
            ).read_text(encoding="utf-8")
        )
        self.assertIn("site_deployed_at", saved["status"])

    def test_wechat_payload_and_duplicate_guard(self):
        _, plan = self.prepare()
        transport = FakeTransport()
        client = MODULE.WeChatClient("test-appid", "test-secret", transport=transport)

        result = MODULE.create_wechat_draft(
            self.root,
            self.repo.article_path.relative_to(self.root).as_posix(),
            plan["wechat_confirm"],
            client=client,
        )
        self.assertEqual(result["media_id"], "draft-1")
        draft_call = next(
            payload for url, payload in transport.calls if "/draft/add" in url
        )
        article_payload = draft_call["articles"][0]
        self.assertEqual(article_payload["title"], "ZenVis 产品介绍")
        self.assertEqual(article_payload["thumb_media_id"], "cover-media")
        self.assertIn("https://img.example/hero.png", article_payload["content"])
        self.assertNotIn("<h1", article_payload["content"])

        again = MODULE.create_wechat_draft(
            self.root,
            self.repo.article_path.relative_to(self.root).as_posix(),
            plan["wechat_confirm"],
            client=client,
        )
        self.assertTrue(again["already_created"])
        self.assertEqual(transport.draft_count, 1)

        _, refreshed_plan = self.prepare()
        refreshed = MODULE.create_wechat_draft(
            self.root,
            self.repo.article_path.relative_to(self.root).as_posix(),
            refreshed_plan["wechat_confirm"],
            client=client,
        )
        self.assertTrue(refreshed["already_created"])
        self.assertEqual(transport.draft_count, 1)

    def test_wechat_uncertain_failure_requires_manual_check(self):
        _, plan = self.prepare()
        transport = FakeTransport(uncertain_draft=True)
        client = MODULE.WeChatClient("test-appid", "test-secret", transport=transport)

        with self.assertRaises(MODULE.WeChatTransportError):
            MODULE.create_wechat_draft(
                self.root,
                self.repo.article_path.relative_to(self.root).as_posix(),
                plan["wechat_confirm"],
                client=client,
            )

        with self.assertRaisesRegex(MODULE.PublishingError, "草稿箱"):
            MODULE.create_wechat_draft(
                self.root,
                self.repo.article_path.relative_to(self.root).as_posix(),
                plan["wechat_confirm"],
                client=client,
            )

    def test_wechat_rejects_changed_article(self):
        _, plan = self.prepare()
        self.repo.article_path.write_text(
            self.repo.article_text().replace("受控 AI 分析", "受控 AI 分析与审计"),
            encoding="utf-8",
        )

        with self.assertRaisesRegex(MODULE.PublishingError, "旧确认已失效"):
            MODULE.create_wechat_draft(
                self.root,
                self.repo.article_path.relative_to(self.root).as_posix(),
                plan["wechat_confirm"],
                client=MODULE.WeChatClient(
                    "test-appid", "test-secret", transport=FakeTransport()
                ),
            )


if __name__ == "__main__":
    unittest.main()
