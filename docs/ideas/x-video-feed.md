# Idea: block X's video feed

Not built. The owner decides, because it also closes videos opened on purpose.

**Why.** A tapped video on X opens a full-screen player where swiping up goes on to other videos without end. So someone who blocks Home or For You still gets an endless feed after one tap, from Following, a profile, search or a post.

**What it would do.** X gets the section "Video feed". Its player is always left with Back, like Reddit's. The rule: `VideoTab` at 60% of the window's height or more. `X_VIDEOS` is already in the catalog, so only `rules.json` and tests change.

**Evidence.** `VideoTab` was seen in 12.33.1 (TimeHUD), 12.52.0 (slowth) and 12.53 (Scrolless, which leaves it with Back too). In 12.33.1 one Back led to the timeline. According to Scrolless's source, videos playing in the feed, photos and posts that mix both don't use it. None of this was tried with Dimmer on a real X.

**Risks**

- A video opened on purpose can only be watched within its post, not full screen.
- No capture shows a video in a message, a live video or the preview while posting. If they use `VideoTab`, they close too.
- The player shows for a moment before Back.
- X joins the "Short videos" group and "Only in short videos" greyscale. An old saved `x_videos: BLOCK` takes effect with the update.

**Allowing the first video and closing after a swipe** needs a sign that a second one was reached. The captures have none that is usable: before and after a swipe the page has the same names and structure. During a swipe two `ImmersiveVideo` are partly visible (Scrolless, 12.53), but only for a moment.

To check on a real phone: does the player's scrolling element offer "scroll backward" on the second video but not on the first? If so, the first could stay open, and the same might work for Reddit.
