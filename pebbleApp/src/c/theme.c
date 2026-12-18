#include "theme.h"

// 0x00, 0x55, 0xAA or 0xFF: the palette's step nearest [c].
static int prv_step(int c) {
  return ((c + 42) / 85) * 85;
}

GColor theme_accent(int hex) {
  int r = (hex >> 16) & 0xFF;
  int g = (hex >> 8) & 0xFF;
  int b = hex & 0xFF;
  if (r >= 0xC0 && g >= 0x80 && b < g && r - b >= 0x40) return GColorRajah;
  return GColorFromRGB(prv_step(r), prv_step(g), prv_step(b));
}

void theme_draw_moon(GContext *ctx, GPoint center, int r, GColor moon, GColor shade) {
  graphics_context_set_fill_color(ctx, moon);
  graphics_fill_circle(ctx, center, r);
  // The shade, a little smaller and up and to the right, as the mark's offset disc.
  graphics_context_set_fill_color(ctx, shade);
  graphics_fill_circle(ctx, GPoint(center.x + r / 2 + 1, center.y - r / 2), r - r / 5);
}

void theme_text_layer(TextLayer *layer, GColor color) {
  text_layer_set_background_color(layer, GColorClear);
  text_layer_set_text_color(layer, color);
}
