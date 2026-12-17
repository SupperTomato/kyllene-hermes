#pragma once

// Dictation, for the whole app: one session, its result going to whoever started it.

#include <pebble.h>

// Called with what was said, once it's confirmed.
typedef void (*Dictated)(const char *text);

// Starts dictating, the result going to [dictated]; false when it can't (no phone, or no dictation there).
bool dictate(Dictated dictated);

// [dictated] no longer wants a result (its screen closed): one still coming goes nowhere.
void dictate_forget(Dictated dictated);

// Called when dictation can't be had (no connection, the speech service down or turned off), not when the
// person cancels or says nothing (wear3: the question is then recorded for the phone to write down).
void dictate_on_unavailable(void (*unavailable)(void));

void dictate_deinit(void);
