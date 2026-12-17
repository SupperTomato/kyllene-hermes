package dev.hermeskotlin.core.appearance3

// Generated from Hermes Desktop's apps/shared/src/theme-presets.ts (MIT, Nous Research) by port3/appearance3
// tools/gen_presets.py: the built-in themes with a full palette, in Desktop's own colour slots.

/** One of Hermes Desktop's built-in themes: its light palette and, when it has one, its dark one. */
data class Appearance3DesktopTheme(val id: String, val label: String, val light: Appearance3DesktopColors, val dark: Appearance3DesktopColors?)

/** Desktop's built-in themes the app can be pinned to (Settings › Appearance › Theme colours). */
val appearance3DesktopThemes: List<Appearance3DesktopTheme> = listOf(
    Appearance3DesktopTheme(
        "github", "GitHub",
        light = Appearance3DesktopColors(background = 0xFFFFFF, foreground = 0x1F2328, card = 0xF6F8FA, muted = 0xF6F6F6, mutedForeground = 0x656D76, popover = 0xFFFFFF, primary = 0x196D31, primaryForeground = 0xFFFFFF, border = 0xD0D7DE, input = 0xFFFFFF, destructive = 0xCF222E, sidebarBackground = 0xF6F8FA, userBubble = 0xDBE7E2, userBubbleBorder = 0xD0D7DE),
        dark = Appearance3DesktopColors(background = 0x0D1117, foreground = 0xE6EDF3, card = 0x010409, muted = 0x1A1E24, mutedForeground = 0x7D8590, popover = 0x161B22, primary = 0x4F9E5E, primaryForeground = 0xFFFFFF, border = 0x30363D, input = 0x0D1117, destructive = 0xF85149, sidebarBackground = 0x010409, userBubble = 0x0F2018, userBubbleBorder = 0x30363D),
    ),
    Appearance3DesktopTheme(
        "nous", "Nous",
        light = Appearance3DesktopColors(background = 0xFFFFFF, foreground = 0x1F2328, card = 0xF6F8FA, muted = 0xF6F6F6, mutedForeground = 0x656D76, popover = 0xFFFFFF, primary = 0x0053FD, primaryForeground = 0xFFFFFF, border = 0xD0D7DE, input = 0xFFFFFF, destructive = 0xCF222E, sidebarBackground = 0xF6F8FA, userBubble = 0xDAE7FD, userBubbleBorder = 0xD0D7DE),
        dark = Appearance3DesktopColors(background = 0x0D1117, foreground = 0xE6EDF3, card = 0x010409, muted = 0x1A1E24, mutedForeground = 0x7D8590, popover = 0x161B22, primary = 0x4A84FE, primaryForeground = 0x161616, border = 0x30363D, input = 0x0D1117, destructive = 0xF85149, sidebarBackground = 0x010409, userBubble = 0x07162C, userBubbleBorder = 0x30363D),
    ),
    Appearance3DesktopTheme(
        "catppuccin", "Catppuccin",
        light = Appearance3DesktopColors(background = 0xEFF1F5, foreground = 0x4C4F69, card = 0xE6E9EF, muted = 0xE8EBEF, mutedForeground = 0x4C4F69, popover = 0xE6E9EF, primary = 0x6D2EBF, primaryForeground = 0xFFFFFF, border = 0xACB0BE, input = 0xCCD0DA, destructive = 0xD20F39, sidebarBackground = 0xE6E9EF, userBubble = 0xD7D3E9, userBubbleBorder = 0xACB0BE),
        dark = Appearance3DesktopColors(background = 0x1E1E2E, foreground = 0xCDD6F4, card = 0x181825, muted = 0x29293A, mutedForeground = 0xCDD6F4, popover = 0x181825, primary = 0xCBA6F7, primaryForeground = 0xFFFFFF, border = 0x585B70, input = 0x313244, destructive = 0xF38BA8, sidebarBackground = 0x181825, userBubble = 0x38324B, userBubbleBorder = 0x585B70),
    ),
    Appearance3DesktopTheme(
        "everforest", "Everforest",
        light = Appearance3DesktopColors(background = 0xFDF6E3, foreground = 0x5C6A72, card = 0xFDF6E3, muted = 0xF7F0DE, mutedForeground = 0x939F91, popover = 0xFDF6E3, primary = 0x586B35, primaryForeground = 0xFFFFFF, border = 0xFDF6E3, input = 0xFDF6E3, destructive = 0xF1706F, sidebarBackground = 0xFDF6E3, userBubble = 0xE9E5CE, userBubbleBorder = 0xFDF6E3),
        dark = Appearance3DesktopColors(background = 0x2D353B, foreground = 0xD3C6AA, card = 0x2D353B, muted = 0x373E42, mutedForeground = 0x859289, popover = 0x2D353B, primary = 0xA7C080, primaryForeground = 0xFFFFFF, border = 0x2D353B, input = 0x2D353B, destructive = 0xDA6362, sidebarBackground = 0x2D353B, userBubble = 0x434E47, userBubbleBorder = 0x2D353B),
    ),
    Appearance3DesktopTheme(
        "solarized", "Solarized",
        light = Appearance3DesktopColors(background = 0xFDF6E3, foreground = 0x1F1F1F, card = 0xD3CBB7, muted = 0xF4EDDB, mutedForeground = 0x9CA8A6, popover = 0xEEE8D5, primary = 0x675E34, primaryForeground = 0xFFFFFF, border = 0xDDD6C1, input = 0xDDD6C1, destructive = 0xE25563, sidebarBackground = 0xEEE8D5, userBubble = 0xC6BEA7, userBubbleBorder = 0xDDD6C1),
        dark = Appearance3DesktopColors(background = 0x002B36, foreground = 0x839496, card = 0x002B36, muted = 0x08313C, mutedForeground = 0x586E75, popover = 0x001F26, primary = 0x6EA1C4, primaryForeground = 0xFFFFFF, border = 0x234751, input = 0x073642, destructive = 0xE35957, sidebarBackground = 0x001F26, userBubble = 0x144050, userBubbleBorder = 0x234751),
    ),
    Appearance3DesktopTheme(
        "midnight", "Midnight",
        light = Appearance3DesktopColors(background = 0x08081C, foreground = 0xDDD6FF, card = 0x0D0D28, muted = 0x13133A, mutedForeground = 0x7C7AB0, popover = 0x0F0F2E, primary = 0xDDD6FF, primaryForeground = 0x08081C, border = 0x1E1E52, input = 0x1E1E52, destructive = 0xB03060, sidebarBackground = 0x06061A, userBubble = 0x14143A, userBubbleBorder = 0x242466),
        dark = null,
    ),
    Appearance3DesktopTheme(
        "ember", "Ember",
        light = Appearance3DesktopColors(background = 0x160800, foreground = 0xFFD8B0, card = 0x1E0E04, muted = 0x2A1408, mutedForeground = 0xAA7A56, popover = 0x221008, primary = 0xFFD8B0, primaryForeground = 0x160800, border = 0x3A1C08, input = 0x3A1C08, destructive = 0xC43010, sidebarBackground = 0x100600, userBubble = 0x2A1000, userBubbleBorder = 0x4A2010),
        dark = null,
    ),
    Appearance3DesktopTheme(
        "mono", "Mono",
        light = Appearance3DesktopColors(background = 0x0E0E0E, foreground = 0xEAEAEA, card = 0x141414, muted = 0x1E1E1E, mutedForeground = 0x808080, popover = 0x181818, primary = 0xEAEAEA, primaryForeground = 0x0E0E0E, border = 0x2A2A2A, input = 0x2A2A2A, destructive = 0xA84040, sidebarBackground = 0x0A0A0A, userBubble = 0x1A1A1A, userBubbleBorder = 0x363636),
        dark = null,
    ),
    Appearance3DesktopTheme(
        "cyberpunk", "Cyberpunk",
        light = Appearance3DesktopColors(background = 0x000A00, foreground = 0x00FF41, card = 0x001200, muted = 0x001A00, mutedForeground = 0x1A8A30, popover = 0x001000, primary = 0x00FF41, primaryForeground = 0x000A00, border = 0x003000, input = 0x003000, destructive = 0xFF003C, sidebarBackground = 0x000600, userBubble = 0x001400, userBubbleBorder = 0x004800),
        dark = null,
    ),
    Appearance3DesktopTheme(
        "slate", "Slate",
        light = Appearance3DesktopColors(background = 0x0D1117, foreground = 0xC9D1D9, card = 0x161B22, muted = 0x21262D, mutedForeground = 0x8B949E, popover = 0x1C2128, primary = 0xC9D1D9, primaryForeground = 0x0D1117, border = 0x30363D, input = 0x30363D, destructive = 0xCF4848, sidebarBackground = 0x090D13, userBubble = 0x1E2A38, userBubbleBorder = 0x2E4060),
        dark = null,
    ),
)
