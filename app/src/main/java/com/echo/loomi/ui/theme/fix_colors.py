#!/usr/bin/env python3
"""Run from the repo root. Makes fixed colors follow your theme. Safe to run twice."""
import os, re

BASE = "app/src/main/java/com/echo/loomi/"
C = "MaterialTheme.colorScheme."

def edit(name, pairs):
    path = BASE + name
    if not os.path.exists(path):
        print("MISSING", name); return
    text = open(path, encoding="utf-8").read()
    for old, new in pairs:
        count = text.count(old)
        text = text.replace(old, new)
        if count == 0 and new not in text:
            print("  not found in", name, ":", old[:70])
    open(path, "w", encoding="utf-8").write(text)
    print("done", name)

# 2. fixed colors on the main screen become theme colors
edit("MainActivity.kt", [
    ("if (isDark) Color.White else Color(0xFFFFFCDC)", f"if (isDark) Color.White else {C}primaryContainer"),
    ("if (isDark) Color(0xFF1B1B1A).copy(alpha = 0.94f) else Color(0xFFFFFFFF).copy(alpha = 0.96f)", f"{C}surfaceContainer.copy(alpha = 0.96f)"),
    ("if (isDark) Color(0xFF1D1D22).copy(alpha = 0.92f) else Color(0xFFFFFBF2).copy(alpha = 0.95f)", f"{C}surfaceContainerHigh.copy(alpha = 0.95f)"),
    ("if (isDark) Color.White else Color(0xFF121215)", f"{C}onSurface"),
    ("Color(0xFF1A1A19).copy(alpha = 0.08f)", f"{C}primary.copy(alpha = 0.14f)"),
    ("selected && isDark -> Color.White\n", f"selected && isDark -> {C}primary\n"),
    ("Color(0xFF111110)", f"{C}primary"),
    ("Color(0xFF9E9D99)", f"{C}onSurfaceVariant"),
    ("Color(0xFF706F6A)", f"{C}onSurfaceVariant"),
])

# 4. the rest of the screens
BLACK_WHITE = "if (isDark) Color.White else Color.Black"
SYS = "isSystemInDarkTheme()"

def add_import(name, line):
    path = BASE + name
    if not os.path.exists(path):
        return
    text = open(path, encoding="utf-8").read()
    if line not in text and "import androidx.compose.material3.*" not in text:
        text = text.replace("\nimport ", f"\n{line}\nimport ", 1)
        open(path, "w", encoding="utf-8").write(text)


edit("Call.kt", [
    (f"color = {BLACK_WHITE}\n", f"color = {C}onSurface\n"),
    ("color = (if (isDark) Color.White else Color.Black).copy(alpha = 0.6f)", f"color = {C}onSurfaceVariant"),
])

edit("LoginActivity.kt", [
    ("if (isDark) Color(0xFF121212) else Color(0xFFFFFFFF)", f"{C}surface"),
    (f"val contentColor = {BLACK_WHITE}", f"val contentColor = {C}onSurface"),
    ("if (isDark) Color.White else Color(0xFF1C1C1C)", f"{C}primary"),
    ("if (isDark) Color.Black else Color.White", f"{C}onPrimary"),
    ("if (isDark) Color.LightGray.copy(0.6f) else Color(0xFF6E6E6E)", f"{C}onSurfaceVariant"),
    ("if (isDark) Color.White.copy(0.6f) else Color.Black", f"{C}onSurfaceVariant"),
    ("Brush.verticalGradient(listOf(Color.Black, Color.Black))",
     f"Brush.verticalGradient(listOf({C}primary, {C}primary))"),
])

edit("WelcomeActivity.kt", [
    (f"if ({SYS}) Color.Black else Color(0xFFC8E6C9)", f"{C}background"),
    (f"if ({SYS}) Color(0xFFC8E6C9) else Color.White", f"{C}primaryContainer"),
    (f"else if ({SYS}) Color.White else Color(0xFFF5F5F5)", f"else {C}surfaceVariant"),
    ("Color.Black\n", f"{C}primary\n"),
    (f"(if ({SYS}) Color.White else Color.Black) else Color.LightGray", f"{C}onPrimary else {C}onSurfaceVariant"),
    ("if (isSelected) Color.White else Color.Black,", f"if (isSelected) {C}onPrimary else {C}onSurfaceVariant,"),
    (f"if (isGallerySelected) Color.White else {C}primary", f"if (isGallerySelected) {C}onPrimary else {C}onSurfaceVariant"),
    (f"if ({SYS}) Color.White else Color(0xFF1C1C1C)", f"{C}primary"),
    (f"if ({SYS}) Color.Black else Color.White\n", f"{C}onPrimary\n"),
])

edit("permissions.kt", [
    (".background(Color(0xFFFFFFFF))", f".background({C}background)"),
    ("tint = Color.Black)", f"tint = {C}onSurface)"),
    ("color = Color.Black,", f"color = {C}onSurface,"),
    ("color = Color(0xCC000000)", f"color = {C}onSurfaceVariant"),
    ("checkedTrackColor = Color(0xFFFFE0B2)", f"checkedTrackColor = {C}primary"),
    ("checkedThumbColor = Color.White,\n                uncheckedThumbColor = Color.White,",
     f"checkedThumbColor = {C}onPrimary,\n                uncheckedThumbColor = {C}outline,"),
    ("uncheckedTrackColor = Color(0xFFC8E6C9)", f"uncheckedTrackColor = {C}surfaceVariant"),
    # bug: status bar icons were invisible in dark mode
    ("isAppearanceLightStatusBars = true\n", "isAppearanceLightStatusBars = (resources.configuration.uiMode and 0x30) != 0x20\n"),
    ("isAppearanceLightNavigationBars = true\n", "isAppearanceLightNavigationBars = (resources.configuration.uiMode and 0x30) != 0x20\n"),
])

edit("Camera.kt", [
    ("if (isDark) Color.Black else Color(0xFFEFB600)", f"{C}background"),
    ("if (isDark) Color.Black else Color(0xFFFFFBF6)", f"{C}background"),
    (f".background({BLACK_WHITE})", f".background({C}primary)"),
    ("tint = if (isDark) Color.Black else Color.White", f"tint = {C}onPrimary"),
    (BLACK_WHITE, f"{C}onBackground"),
    ("if (isDark) Color.White.copy(0.7f) else Color.Black.copy(0.7f)", f"{C}onSurfaceVariant"),
    ("if (isDark) Color.White.copy(0.15f) else Color.Gray.copy(alpha = 0.1f)", f"{C}surfaceVariant"),
    ("if (isDark) Color(0xFF2A2A2A) else Color(0xFFFFAB91)", f"{C}primaryContainer"),
    ("if (isDark) Color(0xFF121212) else Color(0xFFE8F5E9)", f"{C}surface"),
    ("color = Color.Black.copy(0.4f)", f"color = {C}onSurfaceVariant"),
    (".border(1.dp, Color.Black, RoundedCornerShape(28.dp))", f".border(1.dp, {C}outline, RoundedCornerShape(28.dp))"),
])

edit("user.kt", [
    ("            HelloWorld()\n", "            AppTheme { HelloWorld() }\n"),
    ("val backgroundGreen = Color(0xFF66BB6A)", f"val backgroundGreen = {C}primary"),
    ("val white = Color(0xFFFFFFFF)", f"val white = {C}onPrimary"),
])

getter = lambda n, role: f"private val {n}: Color\n    @Composable get() = {C}{role}"
edit("Shorts.kt", [
    ("private val InkColor = Color(0xFF0B0B0F)", getter("InkColor", "onSurface")),
    ("private val MutedColor = Color(0xFF6E6E7A)", getter("MutedColor", "onSurfaceVariant")),
    ("private val ChipColor = Color(0xFFF1F1F4)", getter("ChipColor", "surfaceVariant")),
    ("private val SkeletonColor = Color(0xFFEDEDF0)", getter("SkeletonColor", "surfaceVariant")),
    ("Color(0xFFF8F8FA)", f"{C}surface"),
    ("fillMaxSize().background(Color.White)", f"fillMaxSize().background({C}surface)"),
    ("listOf(Color.White.copy(alpha = 0f), Color.White, Color.White)",
     f"listOf({C}surface.copy(alpha = 0f), {C}surface, {C}surface)"),
    ("if (selected) Color.White else Color(0xFF1B1B22)", f"if (selected) {C}surface else {C}onSurface"),
    ("CheckIcon(color = Color.White)", f"CheckIcon(color = {C}surface)"),
    ("Color(0xFFD5D5DC)", f"{C}outlineVariant"),
    ("PlayTriangle(color = Color.White, size = 16.dp)", f"PlayTriangle(color = {C}surface, size = 16.dp)"),
    ("text = text,\n            color = Color.White,", f"text = text,\n            color = {C}surface,"),
])
add_import("Shorts.kt", "import androidx.compose.material3.MaterialTheme")
for name in ["Call.kt", "Camera.kt", "user.kt", "permissions.kt", "WelcomeActivity.kt", "LoginActivity.kt"]:
    add_import(name, "import androidx.compose.material3.MaterialTheme")
