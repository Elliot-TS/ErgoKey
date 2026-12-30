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

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }
}
