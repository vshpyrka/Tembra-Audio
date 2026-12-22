# Specification Quality Checklist: Automation

**Purpose**: Validate specification completeness and quality before proceeding to planning

**Created**: 2026-12-22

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

- Validated on 2026-12-22 in two iterations. The first found three defects, all corrected: the
  rule for a count-in and a take contradicted itself (the automation switch now keeps working,
  as mute and solo do, FR-038); a plot's handle was given a menu that a handle moving two
  settings could not offer cleanly (the menu is on faders, sliders and knobs, FR-008); and six
  statements about other apps were worded more strongly than the research supports (quotation
  marks around paraphrases, a count of desktop DAWs, one tutorial's advice). The second
  iteration passed every item.
- Mechanical checks: 65 requirements numbered without a gap, 15 success criteria, 9 user stories
  with 66 acceptance scenarios, every internal reference resolves, every reference to an earlier
  specification was read against that specification, no line over 100 characters outside the
  two tables.
- No implementation details: the spec names no language, framework or library. Three things
  read as technical and are kept on purpose, as specs 013 and 014 keep them: the curve toolkit
  (a product of feature 013 that the constitution tells this feature to draw with), the
  "Performance instrumentation declared by this feature" section (required of every feature
  since 2026-10-08) and the audio health figures in SC-005 to SC-007.
- No [NEEDS CLARIFICATION] markers were needed. Three decisions rest on a judgement between
  conventions that the apps compared do not agree on, and are the ones worth the owner's eye in
  `/speckit-clarify`; each is recorded under Assumptions with its alternative:
  1. A hand on an automated control switches that setting's automation off until it is turned on
     again (FR-041 to FR-043), in place of a control that fights the finger or a trim on top of
     the curve.
  2. Automation stays at its place in the song when clips move (FR-017); most desktop DAWs move
     it with the clip by default.
  3. Recording needs "Record moves" on the one setting, and that ends with the pass that wrote
     it (FR-031, FR-036); switches such as mute are not automated in this version (FR-003).
- Not verified here, by design of this step: the lane's sizes on real devices (FR-053) and the
  thinning's bounds (SC-004) are targets for the plan to confirm.
- Items marked incomplete require spec updates before `/speckit-clarify` or `/speckit-plan`
