#!/usr/bin/env python3
"""Run from the repo root. Adds the music player to MainActivity. Safe to run twice."""
import re

PATH = "app/src/main/java/com/echo/loomi/MainActivity.kt"
text = open(PATH, encoding="utf-8").read()
C = "MaterialTheme.colorScheme."


def change(label, pattern, new, done, required=True):
    global text
    if done and done in text:
        print("already done:", label)
        return
    text, count = re.subn(pattern, new, text, count=1)
    print(("done: " if count else ("NOT FOUND: " if required else "skipped: ")) + label)


# the video icon now starts and stops music
change("icon plays music", r"onShortsClick = \{\s*isShortsVisible = true\s*\}",
       "onShortsClick = { MusicPlayer.toggle() }", "MusicPlayer.toggle()")
if "ShortsScreen(" in text:
    change("remove video screen",
       r"[ \t]*if \(isShortsVisible\) \{\s*Box\([^\n]*\) \{\s*ShortsScreen\([^\n]*\)\s*\}\s*\}\n",
       "", None)
change("icon highlight", r'(contentDescription = "Shorts",\s*)selected = false,',
       r"\1selected = MusicPlayer.visible,", "selected = MusicPlayer.visible")

# player pill above the nav bar
change("mini player",
       r"(isStoryActive = isStoriesVisible,\s*modifier = Modifier\.align\(Alignment\.BottomCenter\)\s*\)\n)",
       r"\1                MusicMiniPlayer(\n"
       r"                    modifier = Modifier.align(Alignment.BottomCenter)\n"
       r"                        .navigationBarsPadding().padding(bottom = 70.dp)\n"
       r"                )\n",
       "MusicMiniPlayer(")

# search bar: only the icon, no round background, theme colors
change("search icon circle",
       r"\n[ \t]*\.clip\(CircleShape\)\s*\.background\(if \(isDark\) Color\.Black else Color\.White\.copy\(0\.35f\)\)"
       r"(?=\s*\.clickable \{ isSearchVisible = false \})",
       "", None, required=False)
change("search border",
       r"if \(isDark\) Color\.White else Color\.Black,(\s*RoundedCornerShape\(600\.dp\))",
       C + r"outlineVariant,\1", None, required=False)
change("search icon color",
       r"tint = if \(isDark\) Color\.White else MaterialTheme\.colorScheme\.onSurface\.copy\(\s*alpha = 0\.6f\s*\)",
       "tint = " + C + "onSurfaceVariant", None, required=False)
change("nav bar color",
       r"val dockBg = if \(isDark\) Color\(0xFF1B1B1A\)[^\n]*",
       "val dockBg = " + C + "surfaceContainer.copy(alpha = 0.96f)", None, required=False)

open(PATH, "w", encoding="utf-8").write(text)
