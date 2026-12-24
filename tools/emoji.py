"""Makes app/src/main/assets/emoji.txt from Unicode's emoji-test.txt.

    python3 tools/emoji.py emoji-test.txt > app/src/main/assets/emoji.txt

One line for each group. A "+" after an emoji means that it has skin tones, made by putting the
tone after its first character.
"""
import sys

TONES = range(0x1F3FB, 0x1F400)
GROUPS = [["Smileys & Emotion", "People & Body"], ["Animals & Nature"], ["Food & Drink"], ["Travel & Places"],
          ["Activities"], ["Objects"], ["Symbols"], ["Flags"]]


def toned(emoji, tone):
    rest = emoji[1:].removeprefix("\uFE0F")
    return emoji[0] + chr(tone) + rest


found, everything, group = {}, set(), None
for line in open(sys.argv[1], encoding="utf-8"):
    if line.startswith("# group: "):
        group = line[9:].strip()
    elif "; fully-qualified" in line:
        emoji = "".join(chr(int(c, 16)) for c in line.split(";")[0].split())
        everything.add(emoji)
        if not any(ord(c) in TONES for c in emoji):
            found.setdefault(group, []).append(emoji)
for names in GROUPS:
    print(" ".join(e + "+" * all(toned(e, t) in everything for t in TONES) for n in names for e in found[n]))
