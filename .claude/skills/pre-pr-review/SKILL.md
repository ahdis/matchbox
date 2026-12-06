---
name: pre-pr-review
description: Review the current branch against origin/main before opening a pull request in matchbox, or before pushing changes to an open one. Use when the user asks to review their own changes or branch, or before running gh pr create.
---

# Pre-PR review

Review the committed changes on this branch the way a separate reviewer would, before a PR is opened (adapted from the
`pre-pr-review` skill of hapifhir/org.hl7.fhir.core). The reviewers are `matchbox-reviewer` subagents, which start
with a fresh context. They don't see this conversation, so they aren't anchored on the reasoning that produced the
code. Don't pass them your opinion of the change; give them the diff range and the files.

## 1. Scope

```bash
git fetch -q origin main
BASE=$(git merge-base origin/main HEAD)
HEAD_SHA=$(git rev-parse HEAD)
git status --porcelain --untracked-files=no
git diff --stat "$BASE" HEAD
git log --oneline "$BASE"..HEAD
```

- If tracked files have uncommitted changes, tell the user. The review covers HEAD only, so ask whether to commit
  first or continue with the committed changes only.
- If `$BASE` equals HEAD, there is nothing to review. Say so and stop.
- Split the changed files into: patched core and HAPI FHIR classes, other Java code (engine, server), tests and test
  resources, frontend, documentation and build/CI.

## 2. Review in parallel

Ask the user with AskUserQuestion which model the reviewers should run on: **Opus (Recommended)**, best quality but the
most usage; **Sonnet**, cheaper; **Same as this session**. Pass the choice as the Agent tool's `model` parameter
(`opus` or `sonnet`) on every reviewer; for "Same as this session", omit it. If the user already named a model, use
it without asking.

Start the reviewers with the Agent tool, `subagent_type: matchbox-reviewer`, all in one message so they run at the same
time. If that agent type isn't available (the session started in another repository), use a general-purpose agent
and tell it to read and follow `.claude/agents/matchbox-reviewer.md` of this repository, with the absolute path.

- Up to about 15 files: one agent with all of them.
- More: up to 3 agents, split by area: (a) patched core and HAPI FHIR classes and the engine; (b) the server
  (providers, interceptors, terminology, packages, Gazelle/ITB/MCP APIs, configuration); (c) tests, test resources,
  frontend, documentation and CI.
- Each brief contains: the repository path, the base and head SHAs, the file list for that agent, and the instruction
  "Review `git diff <BASE> <HEAD_SHA> -- <files>` following your instructions and return your tables." Nothing else,
  except: if the change touches patched core classes, the path of the org.hl7.fhir.core clone (usually
  `../org.hl7.fhir.core`, check it with `git -C ../org.hl7.fhir.core remote -v`) and `fhir.core.version` from
  `pom.xml`; if it touches patched HAPI FHIR classes, the path of the hapi-fhir clone (usually `../hapi-fhir`) and
  `hapi.fhir.version`. Say when a clone isn't there.

## 3. Verify before reporting

For each finding the agents return:
- Open the cited `path:line` on HEAD and check that the claim holds. Drop findings that don't. Reviewers have been
  wrong, e.g. about a "missing" row that was in the table.
- For Med or High logic findings marked unverified, write a focused test or run an existing one when that's
  practical.
- Drop duplicates between agents; keep the clearer one.

## 4. Report

Show the user the merged tables (Sev / Location / Problem / Fix / Verified) and the "Unsure" list, with the base and
head SHAs that were reviewed. Say whether any Med or High findings remain.

If the findings are fixed and committed, HEAD changes: run the review again on the new commits before pushing.
