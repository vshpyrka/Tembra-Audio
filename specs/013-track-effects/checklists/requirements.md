# Specification Quality Checklist: Track and Master Effects

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-11-11
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- Validated 2026-11-11 in two passes. The first pass found nineteen wording and evidence
  issues, all corrected: a handle described on a line the curve leaves once make-up is applied
  (FR-029); two different counts on the selector chip and the mixer's "FX" button (FR-005,
  FR-059); an unmeasurable "costs nothing" (FR-056); a counter that would have counted the
  ordinary master clamp (now "broken output"); a one-finger drag rule that contradicted the
  pinch (FR-020, FR-027); and five statements of evidence that were stronger than the sources
  (the height of the design's open cards, the competitor apps' master processing, the tablet's
  second figures, the 18 dB slope, a claim about feature 012's sessions that the repository does
  not record). The second pass confirmed 72 requirements and 12 success criteria in one
  sequence, every cross-reference resolving, and no technology named.
- The evidence is the two "Track Effects Suite" screens of the Tembra Audio Stitch project
  (listed live on 2026-11-11, identical to the export), the owner's original mockup 04,
  `DESIGN.md`, the DAW internals brief and the two articles. The first article ("Tools, not
  Rules", Compiler Explorer) was read in full twice and contains nothing about curves; the spec
  says so and takes the toolkit's abilities from the Bézier primer alone.
- No clarification markers were left: every open choice has a stated default in Assumptions.
  The choices most worth a `/speckit-clarify` question, in order of impact: (1) effects without
  automation, which splits the constitution's "effects and automation" step into two features;
  (2) Effects as a sixth navigation item after the Metronome, against a sheet over the timeline
  as the owner chose for the mixer (FR-001, FR-002); (3) one card open at a time on phones and a
  knob for every setting, both departures from the phone screen (FR-017, FR-018); (4) built-in
  presets per effect in scope, whole-rack and user presets out (FR-061, FR-072); (5) recording
  only from Timeline while Effects keeps the arm and the monitoring (FR-003, FR-004); (6) pause
  silencing rings and echoes (FR-053); (7) four equaliser bands and eight effects per rack
  (FR-009, FR-024); (8) the developer-only curve gallery (FR-042).
- Earlier specifications are amended by this one (002 FR-002; 009 FR-004, FR-008a, FR-026,
  FR-035, FR-041, FR-049; 010 FR-001, FR-016; 011 FR-017; 012 FR-002, FR-011); the list is in
  "Where this feature sits in the build order". Their texts are not edited by `/speckit-specify`;
  the plan's tasks carry the edits, as the earlier features did.
- A clarifying constitution amendment that names effects (013) and automation (014) as two
  features of one step is recommended before `/speckit-plan`; the build order itself is
  unchanged.
