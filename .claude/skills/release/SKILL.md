---
name: release
description: Make a new matchbox release (e.g. 5.0.1) - bump the version in the POMs and package.json, date the changelog, open and merge the release PR, run the release workflow and follow the Docker and Maven Central publishing. Use when the user asks to release, cut or publish a new matchbox version.
---

# Making a matchbox release

A release is one PR that only sets the version and the release date, then the `Create a release` workflow
(`.github/workflows/release.yml`), which builds the Docker image and scans it with Trivy and Grype, creates the tag
`vX.Y.Z` and the GitHub release with the notes of the version from `docs/changelog.md`, and starts the Docker
(`googleregistry.yml`), Maven Central (`central_repository.yml`) and documentation (`documentation.yml`) workflows on
the tag. A HIGH or CRITICAL vulnerability with a fix stops the release before anything is published.

The user asking for a release authorizes the whole procedure (PR, merge, release workflow). Stop and ask if a check
fails, if `main` has unexpected changes, or if the version isn't obvious.

Always work against `origin` (`ahdis/matchbox`), never `upstream` (the HAPI FHIR starter), and pass
`--repo ahdis/matchbox` to `gh`.

## 1. Check the state

```bash
git switch main && git pull --ff-only origin main && git fetch origin --tags
git tag --sort=-v:refname | head -3                      # last release
mvn -q help:evaluate -Dexpression=project.version -DforceStdout --batch-mode --no-transfer-progress; echo
head -1 docs/changelog.md                                # e.g. "2026/11/xx Release 5.0.0"
gh run list --repo ahdis/matchbox --commit $(git rev-parse HEAD)   # all green?
gh pr list --repo ahdis/matchbox --state open            # anything the user may want in the release?
# HIGH or CRITICAL findings of the image scans of main (Trivy, Grype): they don't fail the checks, but the release
# workflow stops for one
gh api --paginate "repos/ahdis/matchbox/code-scanning/alerts?state=open&ref=refs/heads/main&per_page=100" \
  --jq '.[] | select(.most_recent_instance.category | test("image"))
    | select(.rule.security_severity_level == "high" or .rule.security_severity_level == "critical")
    | [.tool.name, .rule.id, .rule.security_severity_level] | @tsv'
```

The version to release is the one of the top section of `docs/changelog.md` (it's added with an `xx` day while the
changes are made); otherwise the patch version after the last tag. The POMs still have the previous version.

## 2. The release PR

On a branch `release-X.Y.Z`, set the version (`OLD` → `NEW`) and the date:

```bash
sed -i '' "s#<version>$OLD</version>#<version>$NEW</version>#" pom.xml matchbox-engine/pom.xml matchbox-server/pom.xml
(cd matchbox-frontend && npm version $NEW --no-git-tag-version)   # package.json and package-lock.json
sed -i '' "1s#^[0-9x/]* Release $NEW\$#$(date +%Y/%m/%d) Release $NEW#" docs/changelog.md
```

- Check with `git diff` that each POM changed only the project/parent `<version>`, not a dependency with the same
  version.
- The first line of the changelog must be exactly `YYYY/MM/DD Release X.Y.Z`: the release workflow finds the notes
  with this pattern, a date with `xx` isn't found.
- `mvn help:evaluate` (above) must print the new version: the release workflow compares it with its input.

Commit as `vX.Y.Z`, push, and open the PR titled `vX.Y.Z` (see PR #601 and #623), with the changes and what happens
after the merge in the body. Wait for all checks (`gh pr checks <nr> --repo ahdis/matchbox --watch`, about 20 min, in
the background).

## 3. Merge and release

1. Merge with rebase (merge commits are disabled on the repository):
   `gh pr merge <nr> --repo ahdis/matchbox --rebase --delete-branch`
2. The change of `matchbox-frontend/package.json` starts `Build the Angular GUI and commit` (`angular_build.yml`) on
   `main`, which rebuilds `matchbox-server/src/main/resources/static` and commits it if it changed. Wait until it has
   completed successfully (`gh run list --repo ahdis/matchbox --workflow angular_build.yml --limit 1`,
   `gh run watch <id> --repo ahdis/matchbox`): the release is made from the `main` commit at the time the workflow is
   started.
3. Run the release workflow:
   `gh workflow run release.yml --repo ahdis/matchbox --ref main -f version=X.Y.Z`
4. Follow the release run and then the three runs it starts on the tag (`googleregistry.yml`, `central_repository.yml`,
   `documentation.yml`)
   until they complete: `gh run list --repo ahdis/matchbox --limit 5`, `gh run watch <id> --repo ahdis/matchbox`.
5. Check the release: `gh release view vX.Y.Z --repo ahdis/matchbox`.

Report the release URL and the outcome of the Docker, Maven Central and documentation workflows. Creating the tag and release
by hand in GitHub also starts these three workflows, if the release workflow can't be used.

The Docker workflow (`googleregistry.yml`, named after the Google Artifact Registry used up to 5.0.0-rc6) publishes
the image to `ghcr.io/ahdis/matchbox` (check it with `docker buildx imagetools inspect ghcr.io/ahdis/matchbox:vX.Y.Z`),
builds it with an SBOM attestation and uploads the SBOM of the server to the release (asset
`matchbox-server-X.Y.Z.cdx.json`, check it with `gh release view`).

## 4. Inform the FOPH about a security release

The FOPH (BAG) builds `matchbox-ch-elm` on the matchbox image. The process agreed with them:

1. ahdis scans matchbox twice a day and informs S&O through the Infreport mailbox (`infreport@bag.admin.ch`) when a
   new HIGH or CRITICAL issue appears.
2. ahdis makes a new version as soon as the patches are available and informs S&O through the same mailbox that a new
   version is available, with a short explanation of what triggered the change.
3. S&O forwards the information to the responsible person, who decides how `matchbox-ch-elm` is rebuilt and deployed.

So when a release fixes or mitigates a HIGH or CRITICAL vulnerability (a CVE in the changelog section of the version, a
release made because of a Trivy or Dependabot finding), prepare the e-mail of step 2 once the Docker image is
published. A release without such a change needs no e-mail, and a release candidate only if the user asks for it.

- Create it as a **draft** to `infreport@bag.admin.ch` (Gmail `create_draft`, with the signature) and give the user the
  link: the user reviews and sends it, never send it yourself. Without the Gmail tool, give the text in the reply.
- In German with Swiss spelling (`ss`, no `ß`), plain text, short. Subject e.g.
  `Matchbox X.Y.Z verfügbar: behebt CVE-YYYY-NNNNN`.
- Content: the new version with the link to the release and the Docker tag; the trigger (CVE id, severity, the
  affected component, e.g. the JDK of the base image or a dependency, and why matchbox is exposed); whether it is the
  fix or only a mitigation, and what is still open; what can be done on running deployments without the new image, if
  anything. Say whether the scans reported the issue or it was assessed from a public disclosure.
- Only state what is verified, and don't announce further versions the user hasn't decided on.

The same mailbox gets the e-mail of step 1 when a new HIGH or CRITICAL issue is found and no patch is available yet
(what is affected, the exposure, an immediate measure, the state of the patches): prepare it as a draft in the same way
when the user asks for it.
