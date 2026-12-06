---
paths:
  - "**/src/test/**"
---

# Test code

Writing tests:
- JUnit Jupiter (JUnit 6). Use `@Disabled` with a reason, not `@Ignore`. Don't make test classes or methods `public` unless
  they have to be.
- Tests that need profiles, examples or a package use the matchbox test IG (`matchbox.health.test.ig.r4`, see
  "Test implementation guide" in `CLAUDE.md`), not a real IG from the registry. Add what the test needs to the test IG.
- A test that depends on a terminology server or the package registry is flaky in CI; avoid it, or make the
  dependency explicit.
- Show that a test for a fix fails without the fix: put the old code back, run the test, and restore the fix.
- Run `mvn test -Dtest=<Class>` in the module after changing a test, and report the result.

Reviewing tests:
- Don't suggest defensive programming such as null checks or `list.get(0)` guards. An exception in a test is a valid
  test failure.
- Focus on whether the test checks the intended behaviour. Flag assertions that can't fail (e.g. `assertTrue(a || b)`
  when one side is always true, or comparing an object with itself), and assertions on the wrong object.
- Flag tests that were disabled without a reason, and new behaviour that has no test.
- Expected outputs and fixtures under `src/test/resources` should change only as the code change explains. A changed
  expected OperationOutcome that the change doesn't explain may hide a regression.
