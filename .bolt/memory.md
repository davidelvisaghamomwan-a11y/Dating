# Project memory

## Product intent & audience

- Mobile app (Android) with social engagement features — users can post comments and threaded replies with @mentions, likes, and delete actions.
- Comments are presented in a dedicated comments screen/sheet.

## Brand personality & voice

- Not yet inferred from available context.

## Visual design & UX direction

- Comments screen/sheet contains: comment list, comment input bar, reply indicator, timestamps, like and delete icons.
- Reply indicator shown above/inside the input bar as a subtle "Replying to @Username" banner with a cancel/clear button.
- Preferred pattern: keep metadata (reply target) visually separated from user-typed text; never concatenate mention strings into message bodies.

## Decisions, constraints & rationale

- Backend: Firestore used for comment/reply persistence; existing Firestore document structure and state behavior must be preserved.
- Language/platform: Kotlin/Android (type-safety matters; nullable-safe checks required).
- Reply state refactor: introduced dedicated `replyToUser` state instead of injecting `@Username` into the input value; only user-typed text is saved as reply body; reply target and input cleared on submit or cancel.
- Existing historically duplicated reply text in stored data is left unchanged; only new replies are affected.
- Workspace constraint: full Android build could not be run (required build tool unavailable).

## Open questions & assumptions

- No `.bolt/prompt` authoritative instructions present; all context is inferred from this turn.
- Exact state-management library/framework in use not yet confirmed (assume standard Android patterns until verified).
- Whether a migration or cleanup pass is needed for previously stored duplicated mention text is unaddressed.
- iOS/web targets, if any, not yet evident.