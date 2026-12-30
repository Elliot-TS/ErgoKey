# 0002. One decoder for all layouts: Direction match

**Status:** Proposed.

## Context
Research built four decoders. On real swipes of a 12-key dart layout: Direction match 83% top-1 / 94% top-5, FUTO+flicks 79/92, shape match 72/86, FUTO on virtual points 59/78. On tap-only words Direction match scored 100% top-1 (35 words, one person). No real data exists for regular layouts.

## Decision
Ship Direction match for every layout. Keep decoding behind a trait. Leave FUTO, Direction+ and any language model out of v1.

## Consequences
- One code path; no per-layout decoder choice.
- No model file or FUTO licence duties.
- Evidence for QWERTY is thin; a real QWERTY recording is a decision gate in M4.
- Speed work is required (research baseline 745 ms in JS).

## Revisit when
Real QWERTY data shows Direction match is weak there, or latency cannot be brought down.
