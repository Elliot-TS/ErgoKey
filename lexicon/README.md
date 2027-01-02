# Lexicon

`en.txt` is the word list the swipe decoder chooses from: 40,000 English words, one per line as `word:zipf*10` (`the:77`).

- **Source:** the [wordfreq](https://github.com/rspeer/wordfreq) package (code Apache-2.0), whose frequency data is licensed [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). The list is derived from that data, so the same licence applies to `en.txt` and the app shows this attribution on its Privacy and licences screen (M6-2, done).
- **Made by:** `tools/make-lexicon.py` (top 120,000 words, lowercase letters with one inner apostrophe, no URL or web-junk tokens, no triple letters, then the top 40,000).
- **Not yet:** a spelling filter (the research list also required the word to be in Hunspell en_US). Names and slang from the source remain.
- **Safety:** the core parses it defensively (size and word-count limits, bad lines skipped).
