---
name: regex
description: Checks regular expressions for catastrophic backtracking (ReDoS) and correctness. Use when a regex is mentioned in a prompt or added or changed in the current branch, and when code compiles a regex that comes from a request, a package or a resource.
---

# Regex

Adapted from the `regex` skill of hapifhir/org.hl7.fhir.core. Regexes need to be safe and correct: not vulnerable to
catastrophic backtracking, and anchored when they must match the whole string.

## Guides

- Security: the OpenSSF guide https://best.openssf.org/Correctly-Using-Regular-Expressions
- Catastrophic backtracking: OWASP https://owasp.org/www-community/attacks/Regular_expression_Denial_of_Service_-_ReDoS
- SonarQube's check (`RegexStackOverflowCheck` in https://github.com/SonarSource/sonar-java/) shows which patterns
  it considers vulnerable.

## safe-regex2

```shell
npx safe-regex2 'myregex'
```

It has false positives and false negatives: it detects the basic cases, it is not a full checker.

## Java in matchbox

- A regex that comes from outside, from a request, a ValueSet filter (`regex` operator), a profile, a package or the
  configuration, can't be checked in advance. Evaluate it with a time limit: org.hl7.fhir.core has
  `org.hl7.fhir.utilities.regex.RegexTimeout` (`matches`, `find`, `replaceAll` with a timeout). Check whether the
  limit applies per call, and how many times the regex runs per request (e.g. once per code of an expansion).
- Compile a constant regex once (`private static final Pattern`), not on every call or in a loop.
- `matches()` anchors the whole string, `find()` doesn't: check which one the code needs. `String.matches(regex)`
  compiles the regex on every call.
- `String.split(regex)` drops trailing empty strings; use `split(regex, -1)` when an empty last field matters.
