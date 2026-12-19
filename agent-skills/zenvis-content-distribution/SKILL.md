---
name: zenvis-content-distribution
description: Create, review, and publish ZenVis articles, including product introductions, technical sharing, version releases, event recaps, and other content. Use when an agent must draft or edit a Markdown article under doc/11-文章分享, generate theme-matched visuals, deploy the Docsify site to doc_server, or create a WeChat Official Account draft after the user has reviewed and explicitly confirmed the exact article and publish action.
---

# ZenVis Content Distribution

Turn source material into one publishable article, update the ZenVis documentation site, and create a WeChat Official Account draft. Website deployment and WeChat draft creation are separate, explicit actions. Never mass-send or publish the WeChat article directly.

## Configuration

- Configure passwordless SSH for the `doc_server` alias in the user's SSH config. The default remote root is `/usr/share/zenvis-page`.
- Put `ZENVIS_WECHAT_APPID` and `ZENVIS_WECHAT_APPSECRET` in `.zenvis/.env` or the process environment. Process environment values win. The file is gitignored.
- Optional overrides are `ZENVIS_DOC_HOST`, `ZENVIS_DOC_TARGET`, and `ZENVIS_DOC_BASE_URL`. Defaults are `doc_server`, `/usr/share/zenvis-page`, and `https://zenvis.coolxer.com`.
- Confirm the WeChat Official Account API IP whitelist and draft/material permissions before creating a draft. Follow [references/wechat-draft.md](references/wechat-draft.md) for setup and error handling.
- Never write real credentials into the repository, article, plan, preview, command example, or final report.

## Establish the Source

Choose the source mode from the user's request:

| Source mode | Use when | Required behavior |
| --- | --- | --- |
| Existing draft | The user provides Markdown or a file | Preserve meaning and substance; improve structure, metadata, visuals, and publish fields only |
| Topic or outline | The user provides a topic, outline, notes, links, or references | Write a complete article from those materials; do not invent facts, metrics, capabilities, quotes, or citations |
| Version release | The user asks for a version announcement | Read `doc/10-版本发布/<version>.md` completely; retain every substantive change and link back to the release note |

Read the full source before writing. For technical or product claims, verify against the current repository, supplied references, or another authoritative source. If a material fact is missing, ask one concise question rather than guessing.

## Create the Article

1. Pick the next sequence number in publish order and the Chinese article title. Use `doc/11-文章分享/NN-<中文标题>.md` with no spaces in the title part, and put every image in `doc/11-文章分享/assets/<NN>/`.
2. Read [references/article-playbook.md](references/article-playbook.md) for the article structure, hidden metadata schema, category rules, index format, and visual guidance.
3. Write a complete article in Chinese unless the user requests another language. Use a descriptive title, a short lead, clear sections, and a practical closing or call to action.
4. Preserve all material content. For release articles, keep all user-facing additions, fixes, optimizations, documentation, and engineering changes; remove only commit hashes and other internal noise.
5. Add the hidden `<!-- zenvis-wechat ... -->` metadata block. The article remains normal Docsify Markdown because HTML comments are hidden at render time.
6. Generate a 2.35:1 cover and at least one 16:9 in-article image from the article's dominant theme. Use the built-in image generation capability when available. Read [references/article-playbook.md](references/article-playbook.md) for prompts, storage names, brand colors, and factual-image exceptions.
7. Update `doc/11-文章分享/README.md` between the article index markers and ensure `doc/_sidebar.md` contains the article section link. Keep the index ordered by date, newest first.
8. Inspect the article and every generated image. Reject images with garbled text, fake UI, inaccurate diagrams, unrelated subjects, or brand mismatches.

Do not publish while the article is still changing. All file edits, image generation, index updates, and local review happen before either external action.

## Prepare and Review

Run:

```bash
python3 agent-skills/zenvis-content-distribution/scripts/zenvis_content_distribution.py prepare \
  --article doc/11-文章分享/NN-<中文标题>.md
```

`prepare` validates the article, metadata, images, index, sidebar, and size limits. It writes an ignored plan and an HTML preview under `.zenvis/publishing/<NN>/`. It does not access SSH or the WeChat API.

Present the user with:

- the article path and a concise outline;
- the generated image paths;
- the local HTML preview path;
- the 12-character site and WeChat confirmation tokens;
- any warnings, especially image aspect ratio or missing publish configuration.

Ask the user to review the complete article and images. Do not treat invocation of the skill as review or deployment authorization.

## Deploy the Website

After the user explicitly confirms the website update for the reviewed article, run:

```bash
python3 agent-skills/zenvis-content-distribution/scripts/zenvis_content_distribution.py deploy-site \
  --article doc/11-文章分享/NN-<中文标题>.md \
  --confirm <site_confirm>
```

The script refuses changed content, runs the configured `scp -r doc doc_server:/usr/share/zenvis-page` deployment, verifies the remote article and homepage, and records the result in the ignored plan. Do not replace this with an ad hoc deployment command.

## Create a WeChat Draft

After the website is verified, show the final draft title, digest, cover, and source URL. Ask for a separate explicit confirmation to create the WeChat draft, then run:

```bash
python3 agent-skills/zenvis-content-distribution/scripts/zenvis_content_distribution.py create-wechat-draft \
  --article doc/11-文章分享/NN-<中文标题>.md \
  --confirm <wechat_confirm>
```

The script fetches a stable access token, uploads the cover and inline images, converts the Markdown subset to WeChat-compatible HTML, and calls `draft/add`. It never calls mass-send or publish APIs.

If a draft was already created, the script returns the saved `media_id` instead of creating a duplicate. If a network failure leaves the draft state uncertain, stop and ask the user to inspect the WeChat draft box before retrying. Use `--retry-uncertain` only after that check. Use `--force-new-draft` only when the user explicitly wants another draft.

Read [references/wechat-draft.md](references/wechat-draft.md) for configuration, metadata, API behavior, limits, and failure handling.

## Safety and Delivery

- Never read, print, commit, or include AppSecret, access tokens, or real credentials in articles, plans, previews, command output, or reports.
- Do not create a Git commit, branch, tag, or push unless the user separately authorizes it. This skill only edits article/document files and may create ignored local plan state.
- Do not deploy an article that still contains placeholder text, unverified claims, generated fake screenshots, broken local images, or an unreviewed edit.
- Do not delete remote files. `scp -r` merges the current `doc/` tree; stale remote files remain until a separate, explicitly authorized cleanup.
- If SSH, image generation, WeChat authorization, IP whitelist, or API permissions fail, stop and report the exact blocker. Do not bypass authentication or fall back to another account.

