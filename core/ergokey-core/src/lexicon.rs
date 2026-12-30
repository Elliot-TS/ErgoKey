//! The word list the decoder chooses from: lowercase words with a frequency.
//!
//! File format, one word per line: `word:zipf10`, where `zipf10` is the Zipf frequency times 10
//! (the = 77). Words are letters a-z with at most one apostrophe inside. The file is parsed
//! defensively even though it ships with the app: limits on size and word count, bad lines skipped.

/// Largest lexicon file accepted, in bytes.
pub const MAX_LEXICON_BYTES: usize = 4 * 1024 * 1024;
/// Most words kept.
pub const MAX_WORDS: usize = 120_000;
/// Longest word kept, in letters.
pub const MAX_WORD_LEN: usize = 32;
/// Most words in a personal dictionary.
pub const MAX_PERSONAL: usize = 2000;
/// Frequency (Zipf times 10) given to a personal word: an ordinary word, so a word you taught beats a rare one.
pub const PERSONAL_ZIPF10: u32 = 55;

#[derive(Debug, Clone, PartialEq)]
pub struct Entry {
    pub word: String,
    /// Zipf frequency, 0 (rare) to about 8 (very common).
    pub zipf: f32,
}

#[derive(Debug, Clone, Default)]
pub struct Lexicon {
    pub entries: Vec<Entry>,
}

fn valid_word(w: &str) -> bool {
    if w.is_empty() || w.len() > MAX_WORD_LEN || w.starts_with('\'') || w.ends_with('\'') {
        return false;
    }
    w.bytes().all(|b| b.is_ascii_lowercase() || b == b'\'')
        && w.bytes().filter(|&b| b == b'\'').count() <= 1
}

impl Lexicon {
    /// Parse a lexicon. Returns an empty lexicon if the text is too large; skips bad lines.
    pub fn parse(text: &str) -> Lexicon {
        if text.len() > MAX_LEXICON_BYTES {
            return Lexicon::default();
        }
        let mut entries = Vec::new();
        for line in text.lines() {
            if entries.len() >= MAX_WORDS {
                break;
            }
            let Some((w, z)) = line.split_once(':') else {
                continue;
            };
            let Ok(z) = z.trim().parse::<u32>() else {
                continue;
            };
            if z > 90 || !valid_word(w) {
                continue;
            }
            entries.push(Entry {
                word: w.to_string(),
                zipf: z as f32 / 10.0,
            });
        }
        Lexicon { entries }
    }

    /// The words of a personal dictionary file, one per line: valid, at least two letters, no repeats, at most
    /// `MAX_PERSONAL`. Anything else is skipped.
    pub fn parse_personal(text: &str) -> Vec<String> {
        let mut out: Vec<String> = Vec::new();
        if text.len() > MAX_PERSONAL * (MAX_WORD_LEN + 2) {
            return out;
        }
        for line in text.lines() {
            let w = line.trim();
            if out.len() >= MAX_PERSONAL {
                break;
            }
            if w.len() >= 2 && valid_word(w) && !out.iter().any(|x| x == w) {
                out.push(w.to_string());
            }
        }
        out
    }

    /// This lexicon plus personal words (a word already present keeps the higher frequency).
    pub fn with_personal(&self, personal: &[String]) -> Lexicon {
        let zipf = PERSONAL_ZIPF10 as f32 / 10.0;
        let mut entries = self.entries.clone();
        let index: std::collections::HashMap<&str, usize> = self
            .entries
            .iter()
            .enumerate()
            .map(|(i, e)| (e.word.as_str(), i))
            .collect();
        let mut added = Vec::new();
        for w in personal {
            match index.get(w.as_str()) {
                Some(&i) => entries[i].zipf = entries[i].zipf.max(zipf),
                None => added.push(Entry {
                    word: w.clone(),
                    zipf,
                }),
            }
        }
        entries.extend(added);
        Lexicon { entries }
    }

    pub fn contains(&self, word: &str) -> bool {
        self.entries.iter().any(|e| e.word == word)
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }
}
