# 0005. No network access and no text logging

## Context
A keyboard sees everything typed, including passwords. Android warns users of this when enabling any keyboard. Trust is part of the product.

## Decision
v1 requests no network permission, stores no typed text and logs no keystrokes (the one exception is the words the person teaches the personal dictionary, decision 0011). The app never records swipes (decision 0008). Password fields get no suggestions or swipe.

## Consequences
- No telemetry or crash upload; bugs need user-supplied reports.
- Any later contribution or sync feature needs a new decision and clear consent.

## Revisit when
We build opt-in data collection.
