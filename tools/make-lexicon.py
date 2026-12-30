#!/usr/bin/env python3
"""Regenerate lexicon/en.txt: the 40,000 most frequent English words (wordfreq), as `word:zipf*10`.

    python3 -m venv /tmp/wf && /tmp/wf/bin/pip install wordfreq && /tmp/wf/bin/python tools/make-lexicon.py
"""
import re
from wordfreq import top_n_list, zipf_frequency

pattern = re.compile(r"^[a-z]+(['’][a-z]+)?$")
skip = {"dont", "cant", "aint", "arent", "isnt", "wasnt", "werent", "didnt", "doesnt", "couldnt",
        "wouldnt", "shouldnt", "hasnt", "havent", "hadnt", "im", "ive", "youre", "theyre", "thats",
        "theres", "whats", "wouldve", "couldve", "shouldve", "youve", "weve", "theyve", "hed",
        "youll", "theyll", "itll", "thatll", "whos", "heres", "wheres", "hows", "http", "https", "www", "com", "org", "net", "html", "php", "jpg", "png", "gif", "pdf",
        "url", "nbsp", "amp", "lol", "omg", "btw", "wtf", "xxx", "sex", "porn"}
out = []
for w in top_n_list("en", 120000):
    if not pattern.match(w):
        continue
    w = w.replace("’", "'")
    if (len(w) == 1 and w not in ("a", "i")) or w in skip or len(w) > 20 or re.search(r"(.)\1\1", w):
        continue
    out.append((w, round(zipf_frequency(w, "en") * 10)))
with open("lexicon/en.txt", "w") as f:
    f.writelines(f"{w}:{z}\n" for w, z in out[:40000])
