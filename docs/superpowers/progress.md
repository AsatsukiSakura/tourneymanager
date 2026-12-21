# Execution ledger — plan: plans/2026-11-13-minimal-tournament.md

- Ruling: User's response 「先最小」 to the offer to choose a minimal scope is treated as delegation to proceed with that scope. The design records implementer choices.
- Ruling: No Git repository exists; retain the requested checkout and make a complete local backup instead of creating a worktree or commits.
- Backup: all 10 prior top-level entries moved into .local-backups/before-rebuild-20261113 after path checks.
- Pre-flight: Task 2 consumes the JSON routes and field names from Task 1; both use the shared spec.
- Task 1: complete. RED: 19/19 expected HTTP failures against bootstrap (missing routes). GREEN: 19 tests, 0 failures/errors, real H2 + MockMvc, Maven verify on JDK 21.
- Environment: sandboxed JVM stalled during Mockito instrumentation; outside-sandbox rerun passed. Generated target files had read-only attributes; clearing only generated file attributes resolved Maven resource-copy failure.
- Task 2: page implemented and node --check passed; packaging/Wrapper and runtime smoke verification in progress.
- Review confirmed numeric/boolean JSON text coercion: 6 new regression cases failed with 201 instead of 400. Added strict textual coercion configuration.
- Runtime smoke RED: same database path confirmed before/after force-stopping the server, recently committed tournament missing after restart. H2 default write delay is 500 ms; schema now sets WRITE_DELAY 0 on every startup. Smoke to be rerun unchanged.
- Review UI correction: detail reload errors now remain visible instead of being overwritten by the subsequent success notice; low-impact notification change verified by syntax check and control-flow inspection.
- Review rulings: OAuth/public auth/schedules/scores are intentionally excluded; backups not reviewed or accessed; pagination/migrations deferred for this local minimal scope; persistence is verified separately by runtime smoke. Browser UI verification unavailable after two CUA connection timeouts.
