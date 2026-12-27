"""Prepares captures of the real apps for the replica pages in lab/, and joins pictures of them.

  replica.py bundle <app>                 converts every capture that the app's journeys name, into lab's assets
  replica.py convert <capture> <file>     converts one, such as Hush/explore_grid
  replica.py check <alone> <mask> <with Dimmer> page|grid button    whether everything is blank that has to be, in the right colour
  replica.py film <video>                 when the page and its top bar changed, in milliseconds since the first change
  replica.py join <out.png> <title> <what went wrong, or nothing> <picture and its caption>...

The captures are in D:/AndroidDev/captures, outside git, because some hold names and messages. What is converted has only
the names, classes, places and flags of elements. A label is kept if it is a word of the app itself, else it becomes "Text".
"""
import json
import os
import pathlib
import sys

root = pathlib.Path(__file__).parent.parent
captures = pathlib.Path(os.environ.get("DIMMER_CAPTURES", "D:/AndroidDev/captures"))
own_words = {"Home", "Shorts", "Subscriptions", "You", "Create", "Library", "Following", "For You", "For you", "Friends", "Live", "Inbox",
             "Profile", "Shop", "Explore", "Search", "Spotlight", "Map", "Chat", "Camera", "Stories", "Marketplace", "Notifications", "Menu",
             "Back", "Popular", "Latest", "Answers", "Communities", "Video", "More options"}
prefixes = set()


def collect(match):
    """The labels that Dimmer's rules look for."""
    if isinstance(match, dict):
        own_words.update(match.get("labels", []))
        prefixes.update(match.get("labelPrefixes", []))
    for part in match.values() if isinstance(match, dict) else match if isinstance(match, list) else []:
        collect(part)


collect(json.loads((root / "core/src/main/resources/rules.json").read_text(encoding="utf-8")))


def label(text):
    if not text or text in own_words:
        return text or ""
    found = [word for word in prefixes | own_words if text.startswith(word + ",")] + [word for word in prefixes if text.startswith(word)]
    return max(found, key=len) if found else "Text"


def shape(node, scale=1.0, down=0):
    b = node["bounds"]
    flags = "".join(sign for sign, on in (("s", node["selected"]), ("r", node["scrollable"]), ("c", node["clickable"]), ("h", not node["visible"])) if on)
    # Snapchat names its list buttons after what the owner called them.
    name = "list-picker-pill" if (node["viewId"] or "").startswith("list-picker-pill") else node["viewId"] or ""
    return [name, node["className"] or "android.view.View", label(node["label"]), flags,
            round(b["left"] * scale), round(b["top"] * scale) + down, round(b["right"] * scale), round(b["bottom"] * scale) + down,
            [shape(child, scale, down) for child in node["children"]]]


def nodes(node):
    yield node
    for child in node["children"]:
        yield from nodes(child)


def load(name):
    """What follows a + only keeps two pages apart that are made from the same capture."""
    return json.loads((captures / f"{name.partition('+')[0]}.json").read_text(encoding="utf-8"))


def main_list(tree):
    lists = [n for n in nodes(tree["root"]) if n["visible"] and len(n["children"]) > 1 and (n["scrollable"] or n["viewId"] == "list") and "ViewPager" not in (n["className"] or "")
             and n["bounds"]["bottom"] - n["bounds"]["top"] > 0.35 * (tree["window"]["bottom"] - tree["window"]["top"])]
    return lists[-1]


def inside(tree):
    """The page without the windows and frames that Android puts around it, because the practice app has those itself."""
    node = tree["root"]
    while node["viewId"] != "content":
        if len(node["children"]) != 1:
            return tree["root"]
        node = node["children"][0]
    return node["children"][0] if len(node["children"]) == 1 else tree["root"]


def convert(name, page, links=()):
    tree = load(name)
    window = tree["window"]
    if page.get("rows"):
        into = main_list(tree)
        wide = window["right"] - window["left"]
        bottom = max(n["bounds"]["bottom"] for n in into["children"] if n["visible"])
    out_root = inside(tree)
    if not page.get("rows"):
        out = shape(out_root)
    else:
        extra = []
        for source, wanted in page["rows"]:
            other = load(source)
            rows = [row for row in main_list(other)["children"] if row["visible"]]
            scale = wide / (other["window"]["right"] - other["window"]["left"])
            for pick in wanted:
                row = rows[pick] if isinstance(pick, int) else next(r for r in rows if any(n["viewId"] == pick for n in nodes(r)))
                down = bottom - round(row["bounds"]["top"] * scale)
                extra.append(shape(row, scale, down))
                bottom = extra[-1][7]
        # The list is found again in the converted page by being the same dictionary.
        def build(node):
            made = shape({**node, "children": []})
            made[8] = [build(child) for child in node["children"]] + (extra if node is into else [])
            return made
        out = build(out_root)
    change(out, page)
    if not any(n["clickable"] for n in nodes(tree["root"])):
        make_clickable(out, {link.split("#")[0].lstrip("=") for link in (*links, *page.get("links", {}))})
    box = [window[side] for side in ("left", "top", "right", "bottom")]
    return {"source": name, "screen": page.get("screen", box[2:]), "window": box, "root": out}


def change(node, page, chosen=None):
    """Adds what the capture lacks: labels that its maker removed, and another selected tab. Places are of the capture."""
    place = node[4:6]
    for left, top, text in page.get("labels", []):
        if "c" in node[3] and place == [left, top]:
            node[2] = text
    if "select" in page and "c" in node[3] and place in page["select"]:
        chosen = place == page["select"][1]
    if chosen is not None:
        node[3] = node[3].replace("s", "") + ("s" if chosen else "")
    for child in node[8]:
        change(child, page, chosen)


def make_clickable(node, names):
    """For captures that don't say what can be pressed. "*" stands for the rows of the lists."""
    button = node[1].rsplit(".", 1)[-1] in ("Button", "ImageButton", "EditText")
    if button or node[0] in names or node[2] in names and node[2]:
        node[3] += "c"
    for child in node[8]:
        make_clickable(child, names)
        if "*" in names and "r" in node[3] and "ViewPager" not in node[1] and "c" not in child[3]:
            child[3] += "c"


def write(path, page):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(page, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def bundle(app):
    folder = root / "lab/src/main/assets/replica" / app
    journeys = [json.loads(file.read_text(encoding="utf-8")) for file in folder.glob("*.json")]
    for page, links in [(page, journey["links"]) for journey in journeys for page in journey.get("pages", {}).values()]:
        for key in ("capture", "upwards"):
            if key in page:
                write(folder / (page[key].replace("/", "_") + ".json"), convert(page[key], page if key == "capture" else {}, links))
                print(app, page[key])


def join(out, title, fault, *parts):
    from PIL import Image, ImageDraw, ImageFont
    font = ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf", 26)
    pictures = [(Image.open(path).convert("RGB"), caption) for path, caption in zip(parts[::2], parts[1::2])]
    pictures = [(p.resize((540, round(p.height * 540 / p.width))), caption) for p, caption in pictures]
    gap, head = 24, 100
    sheet = Image.new("RGB", (gap + sum(p.width + gap for p, _ in pictures), head + max(p.height for p, _ in pictures) + gap), "#8a8a8a")
    draw = ImageDraw.Draw(sheet)
    draw.text((gap, 10), title, font=font, fill="black")
    if fault:
        draw.rectangle([0, 0, sheet.width, 52], fill="#d00000")
        draw.text((gap, 10), f"{fault}   ({title})", font=font, fill="white")
    x = gap
    for picture, caption in pictures:
        draw.text((x, 54), caption, font=font, fill="white")
        sheet.paste(picture, (x, head))
        x += picture.width + gap
    pathlib.Path(out).parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out)


def check(alone, mask, rest, *what):
    """Compares what is left with Dimmer to the colour of the page or bar itself. Prints what is wrong."""
    from collections import Counter
    from PIL import Image
    alone, mask, rest = (Image.open(path).convert("RGB") for path in (alone, mask, rest))
    a, m, r = alone.load(), mask.load(), rest.load()
    # Of a grid the tiles are black and the lines between them stay.
    marks = {"page": (255, 0, 0), "grid": (255, 0, 0), "button": (0, 255, 0)}
    faults = []
    for part in dict.fromkeys(what):
        # Not the edges, which are drawn softly, nor Android's own line at the bottom.
        spots = [(x, y) for y in range(4, alone.height - 4, 2) for x in range(4, alone.width - 4, 2)
                 if all(m[x + i, y + j] == marks[part] for i, j in ((0, 0), (-4, 0), (4, 0), (0, -4), (0, 4)))
                 and not (y > alone.height - 60 and abs(x - alone.width / 2) < 170)]
        if not spots:
            continue
        # Between rows and around an icon the app's own colour is seen, also where pictures fill most of the page.
        around = [a[x, y] for x, y in spots] if part == "button" else [a[x, round(alone.height * 0.03)] for x in range(0, alone.width, 3)]
        own = Counter(around).most_common(1)[0][0]
        now = [r[x, y] for x, y in spots]
        cover = Counter(now).most_common(1)[0][0]
        def apart(one, two):
            return max(abs(p - q) for p, q in zip(one, two))
        right = [own, (0, 0, 0)] if part == "grid" else [own]
        if all(apart(cover, one) > 2 for one in right):
            faults.append(f"the {part} is #{bytes(cover).hex()} instead of #{bytes(own).hex()}")
        left = [spot for spot, colour in zip(spots, now) if all(apart(colour, one) > 2 for one in {cover, *right})]
        if len(left) > len(spots) * 0.0005:
            ys = [y for _, y in left]
            faults.append(f"{100 * len(left) / len(spots):.1f} % of the {part} is not blank, from {min(ys)} to {max(ys)}")
    print("FAIL: " + ", ".join(faults) if faults else "")


def film(path):
    import re
    import subprocess
    wide, high = 90, 200
    run = subprocess.run(["ffmpeg", "-hide_banner", "-i", path, "-fps_mode", "passthrough", "-vf", f"showinfo,scale={wide}:{high}", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], capture_output=True)
    times = [float(t) for t in re.findall(rb"pts_time:([\d.]+)", run.stderr)]
    size = wide * high * 3
    before, start = None, None
    for i, time in enumerate(times):
        frame = run.stdout[i * size:(i + 1) * size]
        def colours(top, bottom):
            return [frame[(y * wide + x) * 3:(y * wide + x) * 3 + 3] for y in range(round(top * high), round(bottom * high), 3) for x in range(3, wide - 3, 6)]
        def differs(a, b):
            return sum(max(abs(p - q) for p, q in zip(one, two)) > 24 for one, two in zip(a, b)) > len(a) * 0.02
        parts = {"top bar": colours(0.05, 0.11), "stories": colours(0.13, 0.25), "page": colours(0.38, 0.85), "behind the tabs": colours(0.9, 0.99)}
        if before:
            changed = []
            for name, part in parts.items():
                if differs(before[name], part):
                    usual = max(set(part), key=part.count)
                    flat = sum(max(abs(p - q) for p, q in zip(one, usual)) <= 12 for one in part) > 0.97 * len(part)
                    changed.append(f"{name} {'one colour ' + usual.hex() if flat else 'has content'}")
                    before[name] = part
            if changed:
                start = time if start is None else start
                print(f"  film +{round((time - start) * 1000)} ms: {', '.join(changed)}")
        else:
            before = parts


if __name__ == "__main__":
    command, *rest = sys.argv[1:] or [""]
    if command == "bundle":
        for app in rest:
            bundle(app)
    elif command == "convert":
        write(pathlib.Path(rest[1]), convert(rest[0], {}))
    elif command == "check":
        check(*rest)
    elif command == "film":
        film(*rest)
    elif command == "join":
        join(*rest)
    else:
        sys.exit(__doc__)
