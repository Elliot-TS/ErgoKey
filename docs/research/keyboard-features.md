# What other keyboards do, and what ErgoKey takes from them

A survey of [Thumb-Key](https://github.com/dessalines/thumb-key) (see its [F-Droid page](https://f-droid.org/en/packages/com.dessalines.thumbkey/)), [MessagEase](https://en.wikipedia.org/wiki/MessagEase) ([review](https://philhosoft.github.io/Software/MessagEase-Android-keyboard-review)) and Gboard ([Engadget tips](https://www.engadget.com/2305040/how-to-use-gboard-boost-productivity-android-phone/), [Android Authority](https://www.androidauthority.com/gboard-features-3533885/)), judged against what ErgoKey is: a one-thumb keyboard that is private by design (no network, no stored text, no logging), small, and shaped by real millimetres. A feature is taken when it helps one-thumb typing and costs no privacy; it is skipped when it needs stored text, a network, or a strip of UI above the keys (decision 0010).

## What they have

| Feature | Thumb-Key | MessagEase | Gboard |
|---|---|---|---|
| Swipe or flick for extra characters | yes | yes | long press |
| Word swipe typing | no | no | yes (glide) |
| Spacebar slide moves the cursor | yes | yes (gestures) | yes (setting) |
| Backspace slide deletes whole words | yes | gesture | gesture delete, shows what was deleted |
| Select all, cut, copy, paste, undo, redo on a key | yes (symbol key swipes) | side bar | clipboard panel |
| Caps lock, capitals by gesture | swipe up on a letter | circle gesture | shift double tap |
| Language switch | swipe on space | languages | globe key |
| Clipboard history | no | no | yes, stored |
| Emoji panel, stickers, GIFs | system emoji | emoji | built in, with search |
| Voice input | via another app | no | built in, cloud |
| One-handed / resize / float | size settings | size settings | docked and floating |
| Prediction and learning | basic | basic | stored personal dictionary |
| Double space gives a period | yes | yes | yes |
| Custom layouts | yes (YAML) | no | no |

## Decisions

**Taken now** (small, privacy-neutral, and they use the editable actions and long presses that already exist):

- **Editing commands as actions**: select all, cut, copy, paste, undo, redo. The editor does the work (`performContextMenuAction`); ErgoKey never reads the clipboard or the selection. Any key's tap, dart or long press can be set to one in the mapping editor.
- **Caps lock** as an action, and the default long press of a shift key.
- **Next keyboard** and **Hide keyboard** as actions (a multi-keyboard user needs a way out; the system switcher is reached through the same call).
- **Double space gives a period and a space**, a setting, on by default, as in all three.

**Next, worth doing:**

- **Cursor slide on the space key** (Thumb-Key, Gboard). Fits one-thumb use better than far-away cursor keys. It needs care so a word swipe that starts on space is not taken for a slide; planned as a long press then slide, using the existing hold.
- **Several languages**: switching a keyboard's mapping and word list from the space key. Needs more word lists first (the English list is built from wordfreq under CC BY-SA).
- **Circle gesture for capitals** (MessagEase, Thumb-Key). Distinctive and fast, but a new gesture class for the core to separate from the word swipe; research it with real recordings first.

**Not taken, and why:**

- **Clipboard history, next-word prediction, frequency learning**: all need stored text. ErgoKey keeps only a personal dictionary of words the person taught it (decision 0011: on the phone, visible, removable).
- **Voice input, GIF and sticker search, cloud features**: need network or another app; the app asks for no network permission.
- **A suggestion strip above the keys**: decision 0010 keeps everything inside the keyboard; the menu fan carries the alternatives.
- **Floating and docked one-handed modes**: the fit screen already places, sizes and turns the keyboard to the thumb, which is more than either mode.
- **Built-in emoji panel**: large and a UI of its own; the system emoji picker and a mapped key cover it. Revisit after the design pass.
- **Sound on key press**: low value, and haptics are already there.
