#pragma once

// Luna on the Pebble. Colour models get the night sky and moonlight gold as near as their 64-colour palette comes:
// Oxford blue (#000055) for the sky, Rajah (#FFAA55) for the gold and pastel yellow (#FFFFAA) for the moon. Black-and-
// white models keep black text on white under a black header, which reads as before.

#include <pebble.h>

#define THEME_SKY PBL_IF_COLOR_ELSE(GColorOxfordBlue, GColorWhite)
#define THEME_HEADER PBL_IF_COLOR_ELSE(GColorOxfordBlue, GColorBlack)
#define THEME_RULE PBL_IF_COLOR_ELSE(GColorDukeBlue, GColorBlack)
#define THEME_TEXT PBL_IF_COLOR_ELSE(GColorWhite, GColorBlack)
#define THEME_TEXT_2 PBL_IF_COLOR_ELSE(GColorLightGray, GColorBlack)
#define THEME_GOLD PBL_IF_COLOR_ELSE(GColorRajah, GColorBlack)
#define THEME_ON_GOLD PBL_IF_COLOR_ELSE(GColorBlack, GColorWhite)
#define THEME_DANGER PBL_IF_COLOR_ELSE(GColorMelon, GColorBlack)
#define THEME_MOON PBL_IF_COLOR_ELSE(GColorPastelYellow, GColorWhite)

// The phone's accent ([hex], 0xRRGGBB) in the palette: each channel to its nearest step, except a gold or amber, which
// plain rounding turns pink (#F2CE86 to melon): that is Rajah, the palette's moonlight gold.
GColor theme_accent(int hex);

// Luna's moon at [center], radius [r]: a disc in [moon] with a disc in [shade] slid over it from the right, which
// leaves the crescent of the app's mark.
void theme_draw_moon(GContext *ctx, GPoint center, int r, GColor moon, GColor shade);

// A text layer on the sky: nothing behind it, [color] ink.
void theme_text_layer(TextLayer *layer, GColor color);
