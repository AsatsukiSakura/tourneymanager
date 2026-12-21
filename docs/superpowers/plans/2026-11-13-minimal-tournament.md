# Minimal Tournament Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A local osu! tournament manager with persistent tournaments and participant rosters.
**Architecture:** Spring Boot REST API, JDBC repositories, H2 file storage, same-origin static UI.
**Tech Stack:** Java 17, Spring Boot 3.5.16, Maven, H2, HTML/CSS/JS.
**Spec:** ../specs/2026-11-13-minimal-tournament-design.md

## Global Constraints

- Local single-user application, bound to 127.0.0.1:8080 by default.
- No osu! credentials, API access, or external frontend dependencies needed.
- Backup old files before replacing them. No old source reuse.
- No Git repository exists; work in the requested directory, without commits/worktrees.

## Review Focus

- Invalid, missing, whitespace-only and excessive inputs return 400 without writes.
- Missing or cross-tournament IDs do not expose or remove other rosters.
- Duplicate osu! IDs are rejected by a database uniqueness constraint.
- User-supplied names are rendered as text, never HTML.
- Failed network requests preserve form input and display recoverable errors.

### Task 1: Persistent tournament API

Files: pom.xml; src/main/java/com/tourneymanager/TourneyManagerApplication.java; tournament/{Tournament,Participant,TournamentRepository,TournamentService,TournamentController}.java; common/ApiExceptionHandler.java; resources/{application.yml,schema.sql}; src/test/java/com/tourneymanager/TournamentApiTest.java.

Interfaces: GET/POST /api/tournaments, GET /api/tournaments/{id}; GET/POST /api/tournaments/{id}/participants; DELETE /api/tournaments/{id}/participants/{participantId}. JSON errors contain message. DTO field definitions follow spec.

- [ ] Write real MockMvc/H2 integration tests: create/list/details, normalize input, 400 invalid inputs, 404 missing IDs, 409 duplicate entrant, per-tournament isolation, participant counts and removal.
- [ ] Run Maven test with only the bootstrap: expect HTTP 404 failures because routes do not exist.
- [ ] Implement records, repository SQL, service checks, validated controller DTOs and error handling.
- [ ] Run full Maven test: expect all passing.

### Task 2: Local administration page and delivery

Files: src/main/resources/static/{index.html,app.css,app.js}; README.md; Maven Wrapper files.

Interfaces: consumes Task 1 API; list view, create form, selected tournament roster with add/remove participant actions.

- [ ] Build a responsive Chinese UI with empty/loading/error states, accessible forms and text-only rendering of user data.
- [ ] Check JavaScript syntax; exercise create/select/add/duplicate/remove flows in browser if browser tools are available.
- [ ] Package via Maven verify; start JAR with a separate smoke database and check persistence across restart.
- [ ] Document commands, database location, manual osu! identity input and local-only scope.
- [ ] Review final implementation, resolve material defects and record verification.
