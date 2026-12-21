#!/usr/bin/env bash
# Grype scans the Docker image in addition to Trivy (security.yml, release.yml, scheduled_scans.yml): the two read
# different advisory databases and don't report the same vulnerabilities. Grype matches the NVD, e.g. for a GitHub
# advisory without the affected versions, which Trivy and Dependabot don't report (Tomcat 11.0.27 in matchbox 5.0.2).
#
# Filters the results of Grype (run with -o json=<json> -o sarif=<sarif>) to the HIGH and CRITICAL findings, as Trivy is
# run with --severity CRITICAL,HIGH: writes them as SARIF to <out>, for the Security tab, and prints them as Markdown
# links for Zulip (a CVE to the NVD, a GitHub advisory to github.com/advisories, a CRITICAL one marked with ❕), or an
# empty line if there are none.
#
# Usage: grype-high.sh <json> <sarif> <out>
#
# Grype's SARIF has a rule per vulnerability and package, '<id>-<package name>'. Without a finding, it has no 'rules',
# the filter then writes an empty list.
set -euo pipefail

JSON=$1
SARIF=$2
OUT=$3

HIGH=$(jq '[.matches[] | select(.vulnerability.severity == "High" or .vulnerability.severity == "Critical")]' "$JSON")
RULES=$(jq -c 'map(.vulnerability.id + "-" + .artifact.name) | unique' <<< "$HIGH")

# To a temporary file first, so that a failed filter doesn't leave an empty SARIF file for the upload
jq --argjson rules "$RULES" '
  .runs |= map(
    .results |= ((. // []) | map(select(.ruleId as $id | $rules | index($id))))
    | .tool.driver.rules |= ((. // []) | map(select(.id as $id | $rules | index($id)))))' \
  "$SARIF" > "$OUT.tmp"
mv "$OUT.tmp" "$OUT"

echo "$(jq length <<< "$HIGH") HIGH or CRITICAL findings with a fix" >&2

jq -r '
  map({id: .vulnerability.id, critical: (.vulnerability.severity == "Critical")})
  | group_by(.id)
  | map({id: .[0].id, critical: any(.[]; .critical)})
  | map((if .critical then "❕" else "" end)
        + (if (.id | startswith("CVE-")) then "[\(.id)](https://nvd.nist.gov/vuln/detail/\(.id))"
           elif (.id | startswith("GHSA-")) then "[\(.id)](https://github.com/advisories/\(.id))"
           else .id end))
  | join(", ")' <<< "$HIGH"
