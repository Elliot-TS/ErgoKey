# 0011. A personal dictionary that stays on the phone

## Context
Names, slang and jargon are missing from the shipped word list, so a swipe for them lands on the wrong word every time. Until now the keyboard kept no words of its own (decision 0005: it stores no typed text). The owner asked for a personal dictionary, visible in the app and never shared over a network.

## Decision
- The keyboard keeps a **personal dictionary**: words the person taught it, as one lowercase word per line in a private file of the app. It is merged into the decoder's word list, so those words can be swiped.
- **It is the only text the keyboard keeps.** It is never sent anywhere (the app has no network permission), is left out of backups, and is shown in the app, where a word can be removed, a word can be added by hand and the whole list cleared.
- **Words enter it two ways only:** typed in the dictionary screen, or learned when the person swipes a word, deletes it and types a different word by taps that is in neither the word list nor the dictionary. A small bubble then says the word was added, and tapping it removes the word again. The letters of the word being typed are held in memory until the word ends and are never written anywhere else.
- **Where it applies:** learning and use happen only in fields that allow word features. Password, no-learning and unknown fields never learn a word and never use the dictionary. A setting turns learning off.
- **Limits:** at most 2000 words, 2 to 32 letters, lowercase letters with at most one apostrophe. The core validates every word again before the decoder sees it; the file is read defensively (size cap, bad lines skipped).
- Decision 0008 still stands: no swipe, touch path or typed text is recorded.

## Consequences
- Principles and the privacy notice change from "stores no typed text" to "stores only the words you taught it".
- A word typed once after a swipe and a delete is kept until removed; the bubble and the screen are the way back.
- There is no frequency learning, no next-word prediction and no stored sentences. Those remain out of scope.
