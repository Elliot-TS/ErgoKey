# 0005. No network access and no text logging

**Status:** Proposed.

## Context
A keyboard sees everything typed, including passwords. Android warns users of this when enabling any keyboard. Trust is part of the product.

## Decision
v1 requests no network permission, stores no typed text and logs no keystrokes. Recordings for testing exist only by explicit opt-in. Password fields get no suggestions or swipe.

## Consequences
- No telemetry or crash upload; bugs need user-supplied reports.
- Any later contribution or sync feature needs a new decision and clear consent.

## Revisit when
We build opt-in data collection.
