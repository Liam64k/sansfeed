"""What tools/tap-times.sh recorded, one line per tap. Usage: tap-times.py <film.mp4 or trace.txt>...

A film: how long pictures stand in the place of the stories row after Explore has come, and when its tiles are black.
A trace: from the touch, when Dimmer ordered its window, and what its first frame after that was made of. "Finished" is
when Dimmer hands the frame in, not when it is on the glass.
"""
import re
import subprocess
import sys

W, H = 135, 300


def film(path):
    from PIL import Image
    times = subprocess.run(["ffprobe", "-v", "error", "-select_streams", "v", "-show_entries", "frame=pts_time", "-of", "csv=p=0", path],
                           capture_output=True, text=True, check=True).stdout.replace(",", "").split()
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-fps_mode", "passthrough", "-vf", f"scale={W}:{H}",
                          "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], capture_output=True, check=True).stdout

    def kind(image, top, bottom):
        spots = [image.getpixel((x, y)) for y in range(int(H * top), int(H * bottom)) for x in range(W)]
        if sum(max(spot) - min(spot) > 40 for spot in spots) > 0.6 * len(spots):
            return "pictures"
        return "black" if sum(max(spot) < 25 for spot in spots) > 0.6 * len(spots) else "blank"

    start = row = tiles = None
    for i, time in enumerate(map(float, times)):
        image = Image.frombytes("RGB", (W, H), raw[i * W * H * 3:(i + 1) * W * H * 3])
        stories, page = kind(image, .13, .25), kind(image, .30, .87)
        if stories == "pictures" and start is None:
            start = time
        if start is not None and stories != "pictures" and row is None:
            row = f"{(time - start) * 1000:.0f} ms, then {stories}"
        if start is not None and stories == page == "black" and tiles is None:
            tiles = f"{(time - start) * 1000:.0f} ms"
    return f"pictures in the row {row or 'never seen' if start is None or row else 'until the end'}, black tiles {tiles or 'never'}"


def trace(path):
    events, parent, real = [], None, None
    for line in open(path, encoding="utf-8", errors="replace"):
        found = re.match(r"\s*(.+?)-(\d+)\s+\(\s*(\S+)\)\s+\[\d+\]\s+\S+\s+([\d.]+): tracing_mark_write: (.*)", line)
        if not found:
            continue
        thread, tid, process, time, text = found[1], found[2], found[3], float(found[4]), found[5].strip()
        if "parent_ts=" in text:
            parent = float(text.split("=")[1])
        elif "realtime_ts=" in text:
            real = int(text.split("=")[1]) / 1000
        else:
            events.append((time, thread, tid, process, text))
    if parent is None or real is None:
        return "no clock marker in this trace"
    touches = [int(line.split(" ", 1)[0]) / 1000 - real + parent
               for line in open(path.replace("-trace.txt", "-log.txt"), encoding="utf-8") if " touch on " in line]
    dimmer = [event for event in events if event[1].endswith("dimmer.debug") and event[2] == event[3]]
    if not touches or not dimmer:
        return "no touch" if not touches else "Dimmer did nothing"
    touch, process = touches[-1], dimmer[0][3]
    after = lambda time: round((time - touch) * 1000)
    order = next((time for time, *_, text in dimmer if time > touch and "scheduleVsync" in text), None)
    done, parts, open_parts = None, {}, {}
    for time, thread, tid, owner, text in events:
        if order is None or done is not None or owner != process or tid == process or time < order:
            continue
        stack = open_parts.setdefault(tid, [])
        if text.startswith("B|"):
            stack.append((time, text.split("|", 2)[2].split()[0]))
        elif text.startswith("E|") and stack:
            began, name = stack.pop()
            if name in ("setSurface", "Drawing"):
                parts[name] = parts.get(name, 0) + (time - began) * 1000
            # Also for a window that is only painted, which Android isn't told about.
            if name == "DrawFrames":
                done = time
    if done is None:
        return "no new frame of Dimmer"
    inside = ", ".join(f"{name} {spent:.0f} ms" for name, spent in parts.items())
    return f"order {after(order)} ms, finished {after(done)} ms, so {after(done) - after(order)} ms for the frame ({inside or 'no details'})"


for path in sys.argv[1:]:
    print(re.split(r"[\\/]", path)[-1][:9], trace(path) if path.endswith("-trace.txt") else film(path))
