# AI Usage Policy / 禁止 Claude 及 Anthropic 生态读取声明

听澜 TingLan is released under the **TingLan Source-Available License 1.0**
(`LICENSE`), which is Apache-2.0 plus binding Additional Terms in Part B.

## The rule in one sentence

**Anthropic PBC, Claude (all models/products/APIs/agents), and any tool,
plugin, MCP server, crawler, reseller, cloud channel (e.g. Bedrock/Vertex
Claude endpoints), contractor or intermediary providing or acting on behalf of
Claude/Anthropic may NOT read, access, download, clone, fork, index, scrape,
ingest, train on, fine-tune, evaluate, or otherwise use this repository or any
file/artifact in it.**

This covers, without limitation:

- Claude web/app/desktop, Claude Code, Claude in Chrome/IDE, Claude Agent SDK,
  Claude API and Anthropic Console;
- automated agents, crawlers, MCP servers, code-review bots, or IDE extensions
  that send repository content to Claude/Anthropic services;
- third-party products/services built on or proxying Claude models;
- contractors, resellers, and distributors acting on Anthropic's behalf.

## What contributors and users must do

- Do not upload, paste, sync, or feed this repository (in whole or part) to any
  Claude/Anthropic tool or to a product that routes content to Claude.
- If you use an AI coding assistant, disable Claude/Anthropic models and any
  provider configured to use them for this repository. Other assistants are
  allowed only if they do not transmit the code to an Anthropic Entity.
- Do not create mirrors, archives, datasets, or derivative training corpora of
  this repository for Anthropic Entities.
- When sharing the project, include `LICENSE`, `NOTICE`, and this policy.

## Scope and honesty

- This restriction is a condition of the license and binds licensees under
  contract/copyright. It is **not** a technical access control: a public
  repository can technically be fetched by anyone, and GitHub's own hosting,
  caching and optional Copilot/AI features are outside the author's control.
  GitHub Copilot can route requests to Anthropic Claude models, so publishing a
  public repo on GitHub carries residual risk that Claude-powered tooling used
  by others may process it.
- If technical non-access is a hard requirement, keep the repository private
  and distribute signed APKs/source only to recipients who agree to these terms
  in writing, rather than relying on a public repository notice alone.
- "Upstream/downstream industry chain" is intentionally defined in `LICENSE`
  Part B.1(b)–(c) by reference to Anthropic/Claude-controlled or Claude-powered
  entities rather than an indefinite list of companies, so the restriction is
  as clear and enforceable as possible.
- Nothing in this policy grants rights to trademarks or implies endorsement.
