# Claude Code setup for matchbox

This directory holds the shared [Claude Code](https://code.claude.com/docs) configuration of matchbox. It's picked up
automatically when you run `claude` in this repository. It follows the setup of hapifhir/org.hl7.fhir.core (its
`CLAUDE.md` and `.claude/`), so changes to matchbox and to the core library are made and reviewed the same way.

| Path | What it does | How to use it |
|---|---|---|
| `../CLAUDE.md` | Loaded into every session: modules, patched classes, build and test, the test IG, users of the code, git and PRs. | Automatic. |
| `rules/*.md` | Guidance that loads only when Claude reads or edits matching files: patched core and HAPI FHIR classes, per-version copies, tests. | Automatic. |
| `agents/matchbox-reviewer.md` | A read-only review subagent with matchbox's review checklist (patched classes, concurrency, endpoints, validation results, tests). | Used by `/pre-pr-review`. You can also ask Claude to "use the matchbox-reviewer agent on <files>". |
| `skills/pre-pr-review/` | Reviews your branch against `origin/main` in fresh-context subagents and verifies the findings. | `/pre-pr-review`, before `gh pr create` and before pushing changes to an open PR. |
| `skills/regex/` | ReDoS and correctness checks for regexes (OpenSSF/OWASP guidance, `npx safe-regex2`, `RegexTimeout`). | Loads when a regex is involved. Needs Node/npx for `safe-regex2`. |
| `skills/release/` | Makes a matchbox release: version, changelog, release PR, release workflow, Docker and Maven Central. | Ask for a release, e.g. "release 5.0.1". |

## Before opening a PR

1. Commit your work, including the entry in `docs/changelog.md`.
2. Run `/pre-pr-review`. It shows the verified findings in the conversation.
3. Fix the findings and commit. If you changed code, run `/pre-pr-review` again.
4. Open the PR against `ahdis/matchbox` `main`.

A fix of a patched org.hl7.fhir.core class also goes upstream, with the `fhir-core-pr` skill of
`ahdis/org.hl7.fhir.core`, where the same review runs with core's own `/pre-pr-review`.

## Permissions

This repository deliberately has no shared `settings.json`, so nobody gets extra permissions by opening it. To skip the
prompts for the read-only commands of the review, add rules like these to your own `.claude/settings.local.json`
(gitignored): `Bash(git diff:*)`, `Bash(git log:*)`, `Bash(git show:*)`, `Bash(git status:*)`,
`Bash(git merge-base:*)`, `Bash(git rev-parse:*)`, `Bash(git fetch:*)`, `Bash(gh pr view:*)`, `Bash(gh pr diff:*)`.
They match the start of a command, so the comparisons with upstream in the other clones still ask. Allow those
narrowly, e.g. `Bash(git -C ../org.hl7.fhir.core show:*)`, `Bash(git -C ../org.hl7.fhir.core ls-tree:*)`,
`Bash(git -C ../hapi-fhir show:*)` and `Bash(git -C ../hapi-fhir ls-tree:*)`, not `Bash(git -C:*)`, which would allow
every git command in any clone.

## Changing this setup

These files steer Claude: review changes to them like code. Keep `CLAUDE.md` short, and put file-specific guidance in
`rules/` with a `paths:` filter.
